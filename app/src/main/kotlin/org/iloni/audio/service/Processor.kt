package org.iloni.audio.service

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.iloni.audio.dsp.DeviceEffects
import org.iloni.audio.dsp.EffectController
import org.iloni.audio.dsp.SessionState
import org.iloni.audio.routing.DetectedOutput
import org.iloni.audio.routing.Playback
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/** What the effects should be like at one moment. */
data class ProcessingInput(
    val targets: EffectTargets,
    val active: ActiveProcessing,
    val playback: Playback,
    /** What the profile is chosen by, which can be a car that [playback] knows nothing of. Null as long as it is unknown. */
    val output: DetectedOutput? = null,
)

/** Keeps the effects on the sessions, the active profile and the output, for as long as the service runs. */
class Processor(
    private val controller: EffectController,
    private val targets: Flow<EffectTargets>,
    private val profile: ActiveProfile,
    private val playback: Flow<Playback>,
    /** Routing works while this is collected, so it does as long as this runs. */
    private val output: Flow<DetectedOutput?>,
    /** The controller blocks, so this is never the main thread. */
    private val worker: CoroutineDispatcher = Dispatchers.Default,
) {
    private val running = Mutex()
    private val mutableInput = MutableStateFlow<ProcessingInput?>(null)

    /** What is followed now, or null while it does not run. The effects can be a moment behind. */
    val input: StateFlow<ProcessingInput?> = mutableInput.asStateFlow()

    @Volatile
    private var device: DeviceEffects? = null

    /** See [EffectController.describeDevice]. It is found out once, or again as long as something is missing. */
    suspend fun describeDevice(): DeviceEffects =
        device ?: withContext(worker) {
            controller.describeDevice().also { if (it.limits != null && it.system != null) device = it }
        }

    /**
     * Processes until it is cancelled, and then releases every effect. One that is started meanwhile waits for that, so that
     * the end of the last run never takes the effects off the next one.
     */
    suspend fun run() =
        running.withLock {
            try {
                coroutineScope {
                    launch { giveUpWhatIsLost() }
                    launch { waitForOtherApps() }
                    follow()
                }
            } finally {
                mutableInput.value = null
                withContext(NonCancellable + worker) {
                    controller.setSessions(emptySet())
                    controller.apply(null)
                    // Another app has just taken one over, and may not have finished setting it up.
                    if (controller.needsRestore) restoreVolumes()
                }
            }
        }

    /** At once, as the player can be at full volume (see [EffectController.restoreVolumes]), and so again when one starts. */
    private suspend fun giveUpWhatIsLost() {
        val starts = input.map { it?.playback?.activePlayers ?: 0 }.distinctUntilChanged().filter { it > 0 }
        merge(controller.controlLosses, starts).collectLatest {
            withContext(worker) { restoreVolumes() }
        }
    }

    private suspend fun restoreVolumes() =
        RESTORE_AFTER.forEachIndexed { index, wait ->
            delay(wait)
            controller.restoreVolumes(isLast = index == RESTORE_AFTER.lastIndex)
            controller.giveUpLost()
        }

    /**
     * Looks whether an app that holds a session has let go, as nothing tells. Only while something plays, and always with the
     * same time between two looks, so that an app that replaces its effect has long finished by the second.
     */
    private suspend fun waitForOtherApps() =
        combine(controller.state, input) { effects, input ->
            input != null && input.playback.activePlayers > 0 &&
                effects.sessions.values.any { it is SessionState.HeldByOther && it.goesOnByItself }
        }.distinctUntilChanged().collectLatest { isWaiting ->
            if (!isWaiting) return@collectLatest
            withContext(worker) { controller.lookAgain(isFirst = true) }
            while (true) {
                delay(LOOK_AGAIN_AFTER)
                withContext(worker) { controller.lookAgain() }
            }
        }

    private suspend fun follow() {
        val effectsAge = EffectsAge()
        combine(targets, profile.current, playback, output, ::ProcessingInput)
            .onEach { mutableInput.value = it }
            // Whatever is out of date by the time the controller is free is skipped.
            .conflate()
            .collect { input ->
                withContext(worker) {
                    // Also when only a player has started or stopped: it tries again where an effect was refused or lost.
                    controller.setSessions(input.targets.sessionIds)
                    controller.apply(input.active.settings)
                    // While bypassed too, as the controller keeps the output's rate for when it goes on.
                    if (effectsAge.areOutdatedBy(input)) controller.outputChanged()
                }
            }
    }
}

private val LOOK_AGAIN_AFTER = 2.seconds

/** The other app is told that it has control before it sets the effect up, and how long that takes is up to it. */
private val RESTORE_AFTER = listOf(0.seconds, 300.milliseconds, 1.seconds)

/**
 * Knows when the effects may be set up for another output than their sound has, and have to be created again: after a
 * change of output, when Android Auto starts or ends, which may show nowhere else, and when a player starts for the first time after an effect was created. An effect that is on its
 * session before the player has a track is set up for no real output (docs/dsp-reference.md).
 *
 * As nothing says which session a new player has, the first few count for every session. Not all: some games have a new
 * player for each sound, and each time the processing of all other sound would have a gap.
 */
private class EffectsAge {
    private var last: ProcessingInput? = null

    /** For each session with an effect, how many new players may still be its own. */
    private val awaited = HashMap<Int, Int>()

    fun areOutdatedBy(input: ProcessingInput): Boolean {
        val before = last
        last = input
        val hasMoved =
            before != null &&
                (
                    before.playback.outputChanges != input.playback.outputChanges ||
                        before.output.differsByCar(input.output)
                )
        val hasNewPlayer = before != null && before.playback.newPlayers != input.playback.newPlayers
        val hasAllNew = hasMoved || input.active.isBypassed
        if (hasAllNew) awaited.clear()
        awaited.keys.retainAll(input.targets.sessionIds)

        val isAwaited = hasNewPlayer && awaited.values.any { it > 0 }
        if (hasNewPlayer) awaited.replaceAll { _, left -> maxOf(left - 1, 0) }
        input.targets.sessionIds.forEach { awaited.putIfAbsent(it, AWAITED_PLAYERS) }
        return hasMoved || isAwaited
    }

    private fun DetectedOutput?.differsByCar(other: DetectedOutput?) =
        this != null && other != null && isCar != other.isCar

    private companion object {
        const val AWAITED_PLAYERS = 3
    }
}
