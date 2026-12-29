package org.iloni.swell.dsp

/** The most bands that each stage takes on this device. */
data class EffectLimits(
    val preEqBands: Int,
    val mbcBands: Int,
    val postEqBands: Int,
) {
    companion object {
        /**
         * The most that the app uses. Each of them was measured to process sound on both target devices
         * (docs/hardware-probes.md). A device can accept more bands than it processes, which only a measurement shows, so do
         * not raise one without that.
         */
        val FULL = EffectLimits(PRE_EQ_BANDS, mbcBands = 32, POST_EQ_BANDS)
    }
}

/**
 * How many bands this device takes, up to [EffectLimits.FULL], or null if it takes no effect at all just now, which says
 * nothing about bands.
 *
 * It tries this on silent sessions of its own and never on a player's: when the platform's constructor fails, it has already
 * attached an effect that nobody can release. That would stay on the player's sound until it is garbage collected.
 */
internal fun findEffectLimits(effects: SessionEffects): EffectLimits? {
    val full = EffectLimits.FULL
    if (effects.takes(full)) return full
    val none = EffectLimits(0, 0, 0)
    if (!effects.takes(none)) return null
    val ofEach =
        EffectLimits(
            preEqBands = highest(full.preEqBands) { effects.takes(none.copy(preEqBands = it)) },
            mbcBands = highest(full.mbcBands) { effects.takes(none.copy(mbcBands = it)) },
            postEqBands = highest(full.postEqBands) { effects.takes(none.copy(postEqBands = it)) },
        )
    // No device is known to limit all stages together, but one that did would refuse every player's effect.
    return generateSequence(ofEach) { if (it == none) null else it.halved() }.firstOrNull { effects.takes(it) }
}

private fun EffectLimits.halved() = EffectLimits(preEqBands / 2, mbcBands / 2, postEqBands / 2)

/** The highest number up to [max] that is [possible], given that every lower one is as well. 0 is not tried. */
private fun highest(
    max: Int,
    possible: (Int) -> Boolean,
): Int {
    var low = 0
    var high = max
    while (low < high) {
        val middle = (low + high + 1) / 2
        if (possible(middle)) low = middle else high = middle - 1
    }
    return low
}

/** Whether an effect with so many bands can be created and has the last one of each stage. */
private fun SessionEffects.takes(bands: EffectLimits): Boolean =
    try {
        val spec = trialSpec(bands)
        val effect = create(newSilentSession(), spec)
        try {
            val last =
                listOfNotNull(
                    spec.inputGain,
                    spec.preEq.lastOrNull()?.let { EffectParameter.PreEqBand(spec.preEq.lastIndex, it) },
                    spec.mbc.lastOrNull()?.let { EffectParameter.MbcBand(spec.mbc.lastIndex, it) },
                    spec.postEq.lastOrNull()?.let { EffectParameter.PostEqBand(spec.postEq.lastIndex, it) },
                )
            last.all { it.isMetBy(effect.read(it)) }
        } finally {
            effect.release()
        }
    } catch (_: EffectException) {
        false
    }

/** Flat, with cutoffs that no device should have a reason to change. */
internal fun trialSpec(bands: EffectLimits): EffectSpec {
    fun cutoffsHz(count: Int) = List(count) { TRIAL_TOP_HZ * (it + 1) / count }
    return EffectSpec(
        rateHz = OutputRate.ASSUMED.hz,
        inputGain = EffectParameter.InputGain(0f, 0f),
        preEq = cutoffsHz(bands.preEqBands).map { EqBandSpec(it, 0f) },
        mbc = cutoffsHz(bands.mbcBands).map(MbcBandSpec::neutral),
        postEq = cutoffsHz(bands.postEqBands).map { EqBandSpec(it, 0f) },
        limiter =
            LimiterSpec(
                isEnabled = false,
                attackMs = 1f,
                releaseMs = 60f,
                ratio = 1f,
                thresholdDb = 0f,
                postGainDb = 0f,
            ),
    )
}

private const val TRIAL_TOP_HZ = 16_000f
