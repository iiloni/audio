package org.iloni.swell.dsp

/**
 * The bins that AOSP's engine gives to bands with these cutoffs, by its own [sampleRateHz] (docs/dsp-reference.md, "Blocks
 * and bins"). A band without bins is an empty range.
 */
fun engineBins(
    cutoffsHz: List<Float>,
    sampleRateHz: Int,
): List<IntRange> {
    val blockSize = FftBins.blockSize(sampleRateHz)
    var start = 0
    return cutoffsHz.map { cutoffHz ->
        val stop = (0.5 + cutoffHz.toDouble() * blockSize / sampleRateHz).toInt()
        (start..stop).also { start = stop + 1 }
    }
}

val certain48 = OutputRate(48_000, isCertain = true)
val certain44 = OutputRate(44_100, isCertain = true)
val guessed48 = OutputRate(48_000, isCertain = false)
val guessed44 = OutputRate(44_100, isCertain = false)

fun range(
    lowHz: Int,
    highHz: Int,
    dynamics: RangeDynamics = DynamicsPreset.HARD_LIMITER.dynamics,
) = DynamicsRange(lowHz.toFloat(), highHz.toFloat(), dynamics)

/** With numbers from 1, in the order of the ranges. */
fun dynamicsOf(vararg ranges: DynamicsRange) =
    BandDynamicsSettings(ranges = ranges.mapIndexed { index, range -> range.copy(number = index + 1) })

/** As many points as an AutoEq curve has, at [gainDb]. */
fun autoEqCurve(gainDb: (Int) -> Float = { 0f }) =
    EqCurve(List(127) { EqPoint(20f * Math.pow(1.0563, it.toDouble()).toFloat(), gainDb(it)) })
