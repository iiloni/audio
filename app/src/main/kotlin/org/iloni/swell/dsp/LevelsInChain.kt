package org.iloni.swell.dsp

import kotlin.math.max

/** The equalizers of these settings added together, at one frequency: the curve a graph shows. Headroom is not in it. */
fun ProcessingSettings.equalizerGainDb(frequencyHz: Double): Double =
    autoEq.gainAtDb(frequencyHz, sharedEq) +
        graphicEq.gainAtDb(frequencyHz) +
        (bassTuner.takeIf { it.isOn }?.gainAtDb(frequencyHz) ?: 0.0)

/** What a sound has been raised or lowered by when it reaches Band Dynamics: the headroom, and AutoEq with the Shared EQ. */
fun ProcessingPlan.gainBeforeDynamicsDb(frequencyHz: Double): Float =
    headroom.gainDb + spec.preEq.gainAtDb(frequencyHz.toFloat())

/**
 * How far a tone that enters at full scale can leave this range above full scale, or 0 if it cannot. Automatic headroom does
 * not count what a range adds, and nothing after it is quick enough to prevent clipping: the limiter goes by RMS.
 *
 * A range that is off adds nothing. This is for one tone, at its loudest frequency in the range. Several at once can go a little higher.
 */
fun ProcessingPlan.overshootDb(range: DynamicsRange): Float {
    if (!range.isOn) return 0f
    val dynamics = range.dynamics
    val frequencies =
        (spec.preEq + spec.postEq).map { it.cutoffHz }.filter { it > range.lowHz && it < range.highHz } +
            range.lowHz + range.highHz
    return frequencies.maxOf { hz ->
        val peakDb = gainBeforeDynamicsDb(hz.toDouble())
        val levelDb = peakDb - SINE_PEAK_OVER_RMS_DB + dynamics.preGainDb
        // A slower attack lets the start of a sound through as it is.
        val changeDb = if (dynamics.attackMs <= INSTANT_ATTACK_MS) dynamics.changeAtDb(levelDb) else 0f
        max(0f, peakDb + changeDb + dynamics.postGainDb + spec.postEq.gainAtDb(hz))
    }
}

/** The level at which a range begins to turn sound down. The knee is centered on the threshold. */
val RangeDynamics.kneeStartDb: Float get() = thresholdDb - kneeDb / 2

/** The level from which a range turns sound down by its whole ratio. */
val RangeDynamics.kneeEndDb: Float get() = thresholdDb + kneeDb / 2

/** How much a steady sound at [levelDb] is turned down, by AOSP's rule (docs/dsp-reference.md, "MBC"), without post-gain. */
internal fun RangeDynamics.changeAtDb(levelDb: Float): Float {
    val over = levelDb - thresholdDb
    val slope = 1 / ratio - 1
    return when {
        levelDb >= kneeEndDb -> slope * over

        // From none at the start of the knee to the full slope at its end.
        levelDb > kneeStartDb -> slope * (levelDb - kneeStartDb) * (levelDb - kneeStartDb) / (2 * kneeDb)

        else -> 0f
    }
}

private const val SINE_PEAK_OVER_RMS_DB = 3.01f

/** A quarter of the time between two measurements, which are about 21 ms apart. */
private const val INSTANT_ATTACK_MS = 5.3f
