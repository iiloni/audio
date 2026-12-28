package org.iloni.audio.dsp

/** Creates effects on audio sessions. The tests have one without Android. */
interface SessionEffects {
    /**
     * An effect with the values of [spec], not enabled yet.
     *
     * Release an earlier one on the same session first: both would share one engine, and the new one could not set it up.
     *
     * @throws EffectException if the device refuses it
     */
    fun create(
        sessionId: Int,
        spec: EffectSpec,
    ): SessionEffect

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

class EffectException(
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause)
