package org.iloni.audio.service

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.iloni.audio.dsp.EffectController
import org.iloni.audio.routing.Playback

/** What the effects should be like at one moment. */
data class ProcessingInput(
    val targets: EffectTargets,
    val active: ActiveProcessing,
    val playback: Playback,
)

/** Keeps the effects on the sessions, the active profile and the output, for as long as the service runs. */
class Processor(
    private val controller: EffectController,
    private val targets: Flow<EffectTargets>,
    private val profile: ActiveProfile,
    private val playback: Flow<Playback>,
    /** The controller blocks, so this is never the main thread. */
    private val worker: CoroutineDispatcher = Dispatchers.Default,
) {
    private val running = Mutex()
    private val mutableInput = MutableStateFlow<ProcessingInput?>(null)

    /** What is followed now, or null while it does not run. The effects can be a moment behind. */
    val input: StateFlow<ProcessingInput?> = mutableInput.asStateFlow()

    /**
     * Processes until it is cancelled, and then releases every effect. One that is started meanwhile waits for that, so that
     * the end of the last run never takes the effects off the next one.
     */
    suspend fun run() =
        running.withLock {
            try {
                follow()
            } finally {
                mutableInput.value = null
                withContext(NonCancellable + worker) {
                    controller.setSessions(emptySet())
                    controller.apply(null)
                }
            }
        }

    private suspend fun follow() {
        var revision: Int? = null
        combine(targets, profile.current, playback, ::ProcessingInput)
            .onEach { mutableInput.value = it }
            // Whatever is out of date by the time the controller is free is skipped.
            .conflate()
            .collect { input ->
                withContext(worker) {
                    // Also when only a player has started or stopped: it tries again where an effect was refused or lost.
                    controller.setSessions(input.targets.sessionIds)
                    controller.apply(input.active.settings.takeUnless { input.active.isBypassed })
                    // While bypassed too, as the controller keeps the output's rate for when it goes on.
                    if (revision != null && revision != input.playback.revision) controller.outputChanged()
                    revision = input.playback.revision
                }
            }
    }
}
