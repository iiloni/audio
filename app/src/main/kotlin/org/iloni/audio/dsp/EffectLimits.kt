package org.iloni.audio.dsp

/** The most bands that each stage takes on this device. */
data class EffectLimits(
    val preEqBands: Int,
    val mbcBands: Int,
    val postEqBands: Int,
) {
    companion object {
        /**
         * The most that were measured to process sound, on both target devices (docs/hardware-probes.md). A device can accept
         * more bands than it processes, which only a measurement shows, so this is never exceeded.
         */
        val MEASURED = EffectLimits(preEqBands = 127, mbcBands = 32, postEqBands = 127)
    }
}

/**
 * How many bands this device takes, up to [EffectLimits.MEASURED], or null if it takes no effect at all just now, which says
 * nothing about bands.
 *
 * It tries this on silent sessions of its own and never on a player's: when the platform's constructor fails, it has already
 * attached an effect that nobody can release. That would stay on the player's sound until it is garbage collected.
 */
internal fun findEffectLimits(effects: SessionEffects): EffectLimits? {
    val measured = EffectLimits.MEASURED
    if (effects.takes(measured)) return measured
    val none = EffectLimits(0, 0, 0)
    if (!effects.takes(none)) return null
    return EffectLimits(
        preEqBands = highest(measured.preEqBands) { effects.takes(none.copy(preEqBands = it)) },
        mbcBands = highest(measured.mbcBands) { effects.takes(none.copy(mbcBands = it)) },
        postEqBands = highest(measured.postEqBands) { effects.takes(none.copy(postEqBands = it)) },
    )
}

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
private fun trialSpec(bands: EffectLimits): EffectSpec {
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
