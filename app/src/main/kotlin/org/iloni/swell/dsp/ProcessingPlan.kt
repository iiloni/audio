package org.iloni.swell.dsp

import kotlin.math.max

/** How many bands an AutoEq curve has, and how many it is given. */
const val PRE_EQ_BANDS = 127

/** Fine enough for smooth slopes between the graphic equalizer's bands: one bin each up to about 200 Hz, then 8 an octave. */
const val POST_EQ_BANDS = 64

/** What becomes of [ProcessingSettings] on a device, with what the user should know about it. */
data class ProcessingPlan(
    val spec: EffectSpec,
    val headroom: HeadroomPlan,
    /** Null without a curve. */
    val autoEq: AutoEqPlan?,
    /** How many of the highest ranges the device has no bands for. They do nothing. */
    val omittedRanges: Int,
)

data class HeadroomPlan(
    /** The highest point, and at least 0, of all equalizers added together, as the device will apply them. */
    val maxPositiveGainDb: Float,
    /** The input gain before balance. */
    val gainDb: Float,
) {
    /** The gain set by hand leaves less than the equalizers need, so loud sound can clip. */
    val isTooLittle: Boolean
        get() = gainDb + maxPositiveGainDb > TOLERANCE_DB

    private companion object {
        const val TOLERANCE_DB = 0.05f
    }
}

data class AutoEqPlan(
    val bands: Int,
    /** The device takes fewer bands than the curve needs, so it is smoothed: "32-band mode". */
    val isCapped: Boolean,
)

/** Fits these settings to an output of [rate] on a device with [limits]. */
fun ProcessingSettings.plan(
    rate: OutputRate,
    limits: EffectLimits = EffectLimits.FULL,
): ProcessingPlan {
    val bins = FftBins.of(rate)
    val correction = autoEq.curve?.takeIf { autoEq.isOn }
    // In use without a curve too, so that a curve can be loaded and compared without a new effect.
    val preEq = bins.eqBands(limits.preEqBands) { correction?.gainAtDb(it) ?: 0.0 }

    val graphicCurve = graphicEq.curve.takeIf { graphicEq.isOn }
    val shelf = bassTuner.takeIf { it.isOn }
    val postEq =
        bins.eqBands(limits.postEqBands) {
            (graphicCurve?.gainAtDb(it) ?: 0.0) + (shelf?.gainAtDb(it) ?: 0.0)
        }

    // A low rate that is only a guess limits the MBC, where a cutoff above half the real one is unsafe (see FftBins), and not
    // the equalizers. They take any up to 24 kHz, and would lose the treble and its headroom if the guess was wrong.
    val mbc = bins.upTo(rate.hz / 2.0).mbcBands(bandDynamics, limits.mbcBands)

    val headroom = headroom.plan(maxPositiveGainDb(preEq, postEq))
    return ProcessingPlan(
        spec =
            EffectSpec(
                rateHz = rate.hz,
                inputGain =
                    EffectParameter.InputGain(
                        leftDb = headroom.gainDb + balance.leftDb,
                        rightDb = headroom.gainDb + balance.rightDb,
                    ),
                preEq = preEq,
                mbc = mbc.bands,
                postEq = postEq,
                limiter = limiter.toSpec(),
            ),
        headroom = headroom,
        autoEq =
            autoEq.curve?.let { curve ->
                AutoEqPlan(bands = preEq.size, isCapped = preEq.size < minOf(PRE_EQ_BANDS, curve.points.size))
            },
        omittedRanges = mbc.omittedRanges,
    )
}

private fun HeadroomSettings.plan(maxPositiveGainDb: Float) =
    HeadroomPlan(
        maxPositiveGainDb = maxPositiveGainDb,
        gainDb = if (isAutomatic) -(maxPositiveGainDb + safetyMarginDb) else manualGainDb,
    )

/** [count] bands over all of these bins, each with the mean of [gainAtDb] over the bins it has. */
internal fun FftBins.eqBands(
    count: Int,
    gainAtDb: (Double) -> Double,
): List<EqBandSpec> {
    var first = 1
    return spread(count).map { last ->
        val gainDb = (first..last).sumOf { gainAtDb(centerHz(it)) } / (last - first + 1)
        first = last + 1
        EqBandSpec(cutoffHz(last), gainDb.toFloat())
    }
}

/**
 * The highest sum of both equalizers at any frequency. Both are steps, so it is reached at the upper edge of one of their
 * bands.
 */
private fun maxPositiveGainDb(
    preEq: List<EqBandSpec>,
    postEq: List<EqBandSpec>,
): Float =
    (preEq + postEq).maxOfOrNull { preEq.gainAtDb(it.cutoffHz) + postEq.gainAtDb(it.cutoffHz) }.let {
        max(it ?: 0f, 0f)
    }

internal fun List<EqBandSpec>.gainAtDb(frequencyHz: Float): Float = find { frequencyHz <= it.cutoffHz }?.gainDb ?: 0f

/** Off is also neutral, in case a device does not go by the flag. */
private fun LimiterSettings.toSpec() =
    LimiterSpec(
        isEnabled = isOn,
        attackMs = attackMs,
        releaseMs = releaseMs,
        ratio = if (isOn) ratio else 1f,
        thresholdDb = thresholdDb,
        postGainDb = if (isOn) postGainDb else 0f,
    )
