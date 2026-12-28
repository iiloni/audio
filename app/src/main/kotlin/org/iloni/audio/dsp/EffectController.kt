package org.iloni.audio.dsp

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import java.util.concurrent.ConcurrentHashMap

/** What the [EffectController] is doing, for the screens and Diagnostics. */
data class ControllerState(
    /** How the settings were fitted to the device. Null while bypassed. */
    val plan: ProcessingPlan? = null,
    val rate: OutputRate = OutputRate.ASSUMED,
    /** What the device was found to take. Null until the first effect is needed, or if that could not be found out. */
    val limits: EffectLimits? = null,
    val sessions: Map<Int, SessionState> = emptyMap(),
)

sealed interface SessionState {
    /** Known, but without an effect. */
    data object Bypassed : SessionState

    /** With an effect that is on. [adjustments] is what it did not take as asked, and empty if all is well. */
    data class Processing(
        val adjustments: List<Adjustment> = emptyList(),
    ) : SessionState

    /** Another app controls the sound of this session. Ours leaves it alone until that app has let go. */
    data class HeldByOther(
        /** What Android said, for Diagnostics. */
        val reason: String,
        /** Whether ours goes on by itself after that. If not, it does when a player starts. */
        val goesOnByItself: Boolean = true,
    ) : SessionState

    /** The device refused the effect. The sound passes unprocessed. */
    data class Failed(
        val reason: String,
    ) : SessionState
}

/** A value that the device changed without an error. [got] is null if it would not say. */
data class Adjustment(
    val asked: EffectParameter,
    val got: EffectParameter?,
)

/**
 * Keeps the one effect of the app on every session it is told about, with the settings it is told to apply. Nothing else in
 * the app creates or changes a `DynamicsProcessing`.
 *
 * Settings are applied as differences to the running effect. A new one, which leaves a short gap in the processing, is
 * created only when
 * - the number of bands changes, so when a range is added or removed,
 * - the output or its sample rate changes,
 * - the running one was lost to another app or a restart of the audio server.
 *
 * It can be called from any thread, one call at a time gets in, and each may talk to the audio server a few hundred times. So
 * keep it off the main thread, and skip settings that are out of date by the time it is free.
 */
class EffectController(
    private val effects: SessionEffects,
) {
    private val lock = Any()
    private val sessions = LinkedHashMap<Int, Session>()
    private var settings: ProcessingSettings? = null
    private var rate = OutputRate.ASSUMED
    private var limits: EffectLimits? = null

    private val mutableState = MutableStateFlow(ControllerState())
    val state: StateFlow<ControllerState> = mutableState.asStateFlow()

    private val losses = Channel<Unit>(Channel.CONFLATED)

    /** Another app may have made a player forget its volume. Call [restoreVolumes] and [giveUpLost] at once. For one collector. */
    val controlLosses: Flow<Unit> = losses.receiveAsFlow()

    /**
     * Sessions on which another app has set up an engine that ran, as ours or a look of ours had kept it, and whether they have
     * had their volume back since. Also those that are not followed any more, until that is done.
     */
    private val taken = ConcurrentHashMap<Int, Boolean>()

    /** Whether a player may be without its volume now. */
    val needsRestore get() = synchronized(lock) { taken.containsValue(false) || sessions.values.any { it.isLost } }

    /**
     * Processes exactly these sessions from now on. Those that are no longer among them are released first, so that a
     * player and the global mix it is part of never have an effect at the same time.
     *
     * Sessions that are attached and in order are left alone, so it costs little to call this again. One that failed, or
     * whose effect was lost, is tried again, but one that another app holds only by [lookAgain].
     */
    fun setSessions(sessionIds: Set<Int>) =
        synchronized(lock) {
            (sessions.keys - sessionIds).forEach { sessions.remove(it)?.release() }
            val waiting =
                sessionIds
                    .map { id -> sessions.getOrPut(id) { Session(id) } }
                    .filter { it.effect?.hasControl != true && !it.isWaiting }
            waiting.forEach { it.release() }
            if (waiting.isNotEmpty() && !rate.isCertain) rate = reportedRate()
            update()
        }

    /** Takes our effects off where another app has taken them over, so that they keep nothing in place after it has gone. */
    fun giveUpLost() = renew { it.isLost }

    /**
     * Goes on where another app has let go. Nothing tells that it has, so call this every few seconds while a session is
     * [SessionState.HeldByOther], with [isFirst] at the start of such a series.
     *
     * A session has to be free [FREE_LOOKS] times in a row: an app that only replaces its effect is gone for a moment, and would
     * then set up ours, which makes the player forget its volume (docs/dsp-reference.md).
     */
    fun lookAgain(isFirst: Boolean = false) = renew { it.isFreeAgain(isFirst) }

    private fun renew(isDue: (Session) -> Boolean) =
        synchronized(lock) {
            val due = sessions.values.filter(isDue)
            due.forEach { it.release() }
            if (due.isNotEmpty()) update()
        }

    /**
     * For players whose effect another app has taken over. That app sets up the engine that ours left running, which then
     * forgets the volume: the player is as loud as it can be, until the engine is told again (docs/dsp-reference.md). Call it
     * at once, and once more when that app has had time to finish, which is then the last one ([isLast]). Also when a player
     * starts, as one that is paused hears of nothing.
     */
    fun restoreVolumes(isLast: Boolean = false) =
        synchronized(lock) {
            sessions.filterValues { it.isLost }.keys.forEach { taken[it] = false }
            val ids = taken.keys.toSet()
            if (ids.isNotEmpty()) effects.restoreVolume(ids)
            if (isLast) ids.forEach { if (it in sessions) taken[it] = true else taken -= it }
        }

    private fun noteTaken(sessionId: Int) {
        taken[sessionId] = false
        losses.trySend(Unit)
    }

    /** Applies [settings] to all sessions, or takes the effects off them if it is null, which is Bypass. */
    fun apply(settings: ProcessingSettings?) =
        synchronized(lock) {
            this.settings = settings
            update()
        }

    /**
     * Creates every effect again, for an output that the sound has moved to. Call it on **every** change of output, whether or
     * not the rate is known to change: a running effect keeps the rate of the output it was created on, and its edges and
     * times are off by the ratio of the two.
     *
     * Call it once the sound has moved: an effect created before has the old rate. One created before the player has a track
     * is set up for 48 kHz, whatever the output has (AOSP: `AudioFlinger::createOrphanEffect_l`), so it needs this call too
     * once the player has one. When in doubt, call it again.
     *
     * @param rateHz the output's rate if it was measured. Without it, or with one that is impossible, the system's own report
     * is used, as a guess.
     */
    fun outputChanged(rateHz: Int? = null) =
        synchronized(lock) {
            rate = measuredRate(rateHz) ?: reportedRate()
            sessions.values.filter { !it.isWaiting }.forEach { it.release() }
            update()
        }

    /**
     * Takes note of the measured rate of the output the sound is on already. If it is the one that was guessed, band edges move
     * by a few Hz at most; if not, the effects are created again. A rate that is impossible is ignored.
     */
    fun confirmRate(rateHz: Int) =
        synchronized(lock) {
            val measured = measuredRate(rateHz)
            if (measured != null) {
                rate = measured
                update()
            }
        }

    /**
     * What this device's effects are, for Diagnostics. It tries that out on silent sessions of its own, also while no player has
     * an effect, and changes nothing about those that run. Unlike all else here it keeps no other call waiting, as a player
     * that starts meanwhile needs its effect at once.
     */
    fun describeDevice(): DeviceEffects {
        val known = synchronized(lock) { limits }
        return DeviceEffects(known ?: findEffectLimits(effects), findEffectSystem(effects))
    }

    private fun reportedRate(): OutputRate =
        effects
            .reportedRateHz()
            ?.takeIf { it in OutputRate.RANGE_HZ }
            ?.let { OutputRate(it, isCertain = false) }
            ?: OutputRate.ASSUMED

    private fun measuredRate(rateHz: Int?): OutputRate? =
        rateHz?.takeIf { it in OutputRate.RANGE_HZ }?.let { OutputRate(it, isCertain = true) }

    /**
     * Uses all bands if the limits could not be found out. Then even an effect without any was refused, which says nothing
     * about bands: a player's session may still take one. If it does not, this leaves nothing behind, as the platform
     * refuses it before it attaches anything.
     */
    private fun plan(): ProcessingPlan? = settings?.plan(rate, limits ?: EffectLimits.FULL)

    /** Brings every session to the present settings, rate and limits, and publishes the result. */
    private fun update() {
        val limitsBefore = limits
        val expected = plan()
        val needsNewEffect = expected != null && sessions.values.any { it.needsNewEffectFor(expected.spec) }
        if (needsNewEffect && limits == null) limits = findEffectLimits(effects)
        val plan = if (limits == limitsBefore) expected else plan()
        sessions.values.forEach { it.follow(plan?.spec) }
        mutableState.value = ControllerState(plan, rate, limits, sessions.mapValues { (_, session) -> session.state })
    }

    private inner class Session(
        private val id: Int,
    ) {
        var effect: SessionEffect? = null
            private set

        var state: SessionState = SessionState.Bypassed
            private set

        /** What the effect was last told, or what it was refused with. */
        private var spec: EffectSpec? = null

        private var freeLooks = 0

        val isLost get() = effect?.hasControl == false

        /** For another app to let go, which only [lookAgain] finds out. */
        val isWaiting get() = (state as? SessionState.HeldByOther)?.goesOnByItself == true

        /** Looks once, if another app holds the session. */
        fun isFreeAgain(isFirst: Boolean): Boolean {
            if (!isWaiting) return false
            if (isFirst) freeLooks = 0
            val isFree =
                try {
                    effects.isHeldByOther(id) { noteTaken(id) } == false
                } catch (_: EffectException) {
                    false
                }
            freeLooks = if (isFree) freeLooks + 1 else 0
            return freeLooks >= FREE_LOOKS
        }

        fun needsNewEffectFor(next: EffectSpec): Boolean = spec?.needsNewEffectFor(next) ?: true

        fun follow(next: EffectSpec?) {
            val running = effect
            val current = spec
            when {
                next == null -> release()

                isWaiting -> Unit

                current == null || current.needsNewEffectFor(next) -> create(next)

                // Whatever it was told is not what it has now.
                running?.hasControl == false -> create(next)

                // One that was refused is not tried again for every small change, only for another layout or by setSessions.
                running != null && current != next -> change(running, current, next)
            }
        }

        fun release() {
            val released = effect
            if (isLost) taken[id] = false
            effect = null
            spec = null
            freeLooks = 0
            state = SessionState.Bypassed
            released?.release()
        }

        private fun create(next: EffectSpec) {
            release()
            spec = next
            state =
                try {
                    val created = effects.create(id, next) { noteTaken(id) }
                    try {
                        created.enable()
                    } catch (e: EffectException) {
                        // Another app has come in between.
                        if (e is NoControlException) noteTaken(id)
                        created.release()
                        throw e
                    }
                    effect = created
                    taken -= id
                    SessionState.Processing(created.adjustmentsOf(next.parameters))
                } catch (e: NoControlException) {
                    SessionState.HeldByOther(e.message ?: e.toString(), effects.canLook)
                } catch (e: EffectException) {
                    SessionState.Failed(e.message ?: e.toString())
                }
        }

        private fun change(
            running: SessionEffect,
            current: EffectSpec,
            next: EffectSpec,
        ) {
            val changes = current.changesTo(next)
            try {
                changes.forEach(running::write)
            } catch (_: EffectException) {
                create(next)
                return
            }
            spec = next
            val wanted = next.parameters.toSet()
            val earlier = (state as? SessionState.Processing)?.adjustments.orEmpty().filter { it.asked in wanted }
            // Without an input gain that was only there in between.
            state = SessionState.Processing(earlier + running.adjustmentsOf(changes.filter { it in wanted }))
        }
    }
}

private const val FREE_LOOKS = 2

private fun SessionEffect.adjustmentsOf(asked: List<EffectParameter>): List<Adjustment> =
    asked.mapNotNull { parameter ->
        val got =
            try {
                read(parameter)
            } catch (_: EffectException) {
                null
            }
        if (got != null && parameter.isMetBy(got)) null else Adjustment(parameter, got)
    }
