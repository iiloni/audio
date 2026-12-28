package org.iloni.audio.dsp

import kotlin.math.abs
import kotlin.math.max

/**
 * Every value of one effect, as it is to be on the device. The same for both channels but for the input gain, so that
 * nothing moves between left and right.
 *
 * Bands are always enabled: a disabled one is not silent (docs/dsp-reference.md). One that should do nothing has neutral
 * values instead.
 */
data class EffectSpec(
    /** The rate the output is believed to have. */
    val rateHz: Int,
    val inputGain: EffectParameter.InputGain,
    val preEq: List<EqBandSpec>,
    val mbc: List<MbcBandSpec>,
    val postEq: List<EqBandSpec>,
    val limiter: LimiterSpec,
) {
    /** Everything there is to set, always in the same order for the same numbers of bands. */
    val parameters: List<EffectParameter>
        get() =
            buildList {
                add(inputGain)
                preEq.mapIndexedTo(this, EffectParameter::PreEqBand)
                mbc.mapIndexedTo(this, EffectParameter::MbcBand)
                postEq.mapIndexedTo(this, EffectParameter::PostEqBand)
                add(EffectParameter.Limiter(limiter))
            }

    /**
     * Whether a running effect with these values cannot become [next]: the number of bands is fixed when it is created,
     * and so is the sample rate that its bins and times are computed for.
     */
    fun needsNewEffectFor(next: EffectSpec): Boolean =
        rateHz != next.rateHz ||
            preEq.size != next.preEq.size ||
            mbc.size != next.mbc.size ||
            postEq.size != next.postEq.size

    /**
     * What to set, in order, to turn a running effect with these values into [next]. Each value works at once, so the
     * input is turned down before a band is raised, and up only after others are lowered: that way nothing clips between.
     */
    fun changesTo(next: EffectSpec): List<EffectParameter> {
        check(!needsNewEffectFor(next)) { "A running effect cannot change its bands or sample rate" }
        val changes = parameters.zip(next.parameters).mapNotNull { (from, to) -> to.takeIf { it != from } }
        val isTurnedUp = next.inputGain.leftDb >= inputGain.leftDb && next.inputGain.rightDb >= inputGain.rightDb
        return if (isTurnedUp) changes.sortedBy { it is EffectParameter.InputGain } else changes
    }
}

/** A band from the end of the one before it through [cutoffHz]. */
data class EqBandSpec(
    val cutoffHz: Float,
    val gainDb: Float,
)

/** A band from the end of the one before it through [cutoffHz]. */
data class MbcBandSpec(
    val cutoffHz: Float,
    val attackMs: Float,
    val releaseMs: Float,
    val ratio: Float,
    val thresholdDb: Float,
    val kneeDb: Float,
    val noiseGateDb: Float,
    val expanderRatio: Float,
    val preGainDb: Float,
    val postGainDb: Float,
) {
    companion object {
        private const val NO_GATE_DB = -200f

        /** Passes sound unchanged at any level: only the two ratios and the post-gain decide that, the rest is to be safe. */
        fun neutral(cutoffHz: Float) =
            MbcBandSpec(
                cutoffHz = cutoffHz,
                attackMs = 10f,
                releaseMs = 100f,
                ratio = 1f,
                thresholdDb = 0f,
                kneeDb = 0f,
                noiseGateDb = NO_GATE_DB,
                expanderRatio = 1f,
                preGainDb = 0f,
                postGainDb = 0f,
            )

        fun of(
            cutoffHz: Float,
            dynamics: RangeDynamics,
        ) = neutral(cutoffHz).copy(
            attackMs = dynamics.attackMs,
            releaseMs = dynamics.releaseMs,
            ratio = dynamics.ratio,
            thresholdDb = dynamics.thresholdDb,
            kneeDb = dynamics.kneeDb,
            preGainDb = dynamics.preGainDb,
            postGainDb = dynamics.postGainDb,
        )
    }
}

data class LimiterSpec(
    val isEnabled: Boolean,
    val attackMs: Float,
    val releaseMs: Float,
    val ratio: Float,
    val thresholdDb: Float,
    val postGainDb: Float,
)

/** One value or band of a running effect: what to set, and at the same time where. */
sealed interface EffectParameter {
    /** The numbers in it, to compare what was asked for with what the effect says it has. */
    val values: List<Float>

    data class InputGain(
        val leftDb: Float,
        val rightDb: Float,
    ) : EffectParameter {
        override val values get() = listOf(leftDb, rightDb)

        /** For one of [channelCount] channels. Any but left and right have no side, and get the louder of the two. */
        fun forChannel(
            index: Int,
            channelCount: Int,
        ): Float =
            when {
                channelCount == 1 || index > 1 -> max(leftDb, rightDb)
                index == 0 -> leftDb
                else -> rightDb
            }
    }

    data class PreEqBand(
        val index: Int,
        val band: EqBandSpec,
    ) : EffectParameter {
        override val values get() = listOf(band.cutoffHz, band.gainDb)
    }

    data class MbcBand(
        val index: Int,
        val band: MbcBandSpec,
    ) : EffectParameter {
        override val values
            get() =
                with(band) {
                    listOf(
                        cutoffHz,
                        attackMs,
                        releaseMs,
                        ratio,
                        thresholdDb,
                        kneeDb,
                        noiseGateDb,
                        expanderRatio,
                        preGainDb,
                        postGainDb,
                    )
                }
    }

    data class PostEqBand(
        val index: Int,
        val band: EqBandSpec,
    ) : EffectParameter {
        override val values get() = listOf(band.cutoffHz, band.gainDb)
    }

    data class Limiter(
        val limiter: LimiterSpec,
    ) : EffectParameter {
        override val values
            get() =
                with(limiter) {
                    listOf(if (isEnabled) 1f else 0f, attackMs, releaseMs, ratio, thresholdDb, postGainDb)
                }
    }

    /** Whether [readBack] is this, but for rounding on its way through the effect. */
    fun isMetBy(readBack: EffectParameter): Boolean =
        values.size == readBack.values.size &&
            values.zip(readBack.values).all { (asked, got) ->
                abs(asked - got) <= max(ABSOLUTE_TOLERANCE, abs(asked) * RELATIVE_TOLERANCE)
            }

    private companion object {
        const val ABSOLUTE_TOLERANCE = 0.01f
        const val RELATIVE_TOLERANCE = 0.001f
    }
}
