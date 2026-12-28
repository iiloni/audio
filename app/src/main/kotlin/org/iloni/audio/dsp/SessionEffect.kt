package org.iloni.audio.dsp

/** Creates effects on audio sessions. The tests have one without Android. */
interface SessionEffects {
    /**
     * An effect with the values of [spec], not enabled yet.
     *
     * Release an earlier one on the same session first: both would share one engine, and the new one could not set it up.
     *
     * @param onControlLost another app has taken the effect over, or set its own up while this one was being created. Either can
     * leave the player without its volume. It can come from any thread, so it must not block.
     * @throws NoControlException if another app has an effect on the session. Its sound is not touched.
     * @throws EffectException if the device refuses it
     */
    fun create(
        sessionId: Int,
        spec: EffectSpec,
        onControlLost: () -> Unit = {},
    ): SessionEffect

    /** Whether [isHeldByOther] works on this device. */
    val canLook: Boolean

    /**
     * Whether another app has an effect on this session, on or off, without changing anything about it. An effect of our own
     * there counts too, so ask only about a session without one. Null if this device lets nobody look.
     *
     * @param onReplaced the other app let go during the look, which has kept its engine in place. If that app has set a new
     * effect up meanwhile, the player is without its volume. It can come later and from any thread, so it must not block.
     * @throws EffectException if that failed
     */
    fun isHeldByOther(
        sessionId: Int,
        onReplaced: () -> Unit = {},
    ): Boolean?

    /**
     * Brings players back to their volume that forgot it when another app set up our effect. It blocks for a tenth of a second
     * and changes nothing about those that are in order.
     */
    fun restoreVolume(sessionIds: Set<Int>)

    /** A new session of our own that nothing plays on, to try something without touching any sound. */
    fun newSilentSession(): Int

    /** The sample rate that the system reports for the output media plays on, or null. Not certain: see [OutputRate]. */
    fun reportedRateHz(): Int?
}

/** One effect on one session. All but [release] and [hasControl] throw an [EffectException] if the device refuses. */
interface SessionEffect {
    /**
     * False once another app has taken the effect over, for good: both share one engine, so when that app gives it back, it
     * still has that app's values. Also false if the audio server has restarted. Only a new effect helps then.
     */
    val hasControl: Boolean

    fun enable()

    fun write(parameter: EffectParameter)

    /** What the effect says it has in the place of [parameter]. */
    fun read(parameter: EffectParameter): EffectParameter

    fun release()
}

open class EffectException(
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause)

/** Another app controls the effect on this session, so Android takes nothing from us. */
class NoControlException(
    message: String,
    cause: Throwable? = null,
) : EffectException(message, cause)
