package org.iloni.swell.dsp

import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/** Blocks of 2048 samples at 44.1 and 48 kHz. Android's default of 10 ms would make bins of about 90 Hz. */
const val FRAME_DURATION_MS = 40f

/**
 * The sample rate of the output, as far as it is known.
 *
 * Without the microphone permission nothing tells it for certain: [SessionEffects.reportedRateHz] is a good guess, and
 * `AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE` a bad one, as that is always the primary output's.
 */
data class OutputRate(
    val hz: Int,
    /** Measured on this very output, for example with `Visualizer.getSamplingRate()` on session 0, which is in mHz. */
    val isCertain: Boolean,
) {
    init {
        require(hz in RANGE_HZ) { "No sample rate: $hz Hz" }
    }

    companion object {
        val RANGE_HZ = 4_000..768_000
        val ASSUMED = OutputRate(48_000, isCertain = false)
    }
}

/**
 * The frequency bins that band edges snap to. The effect turns a cutoff into the nearest bin, which is the last one of its
 * band, and starts the next band one bin higher (`DPFrequency::computeBinStartStop` in AOSP, docs/dsp-reference.md). So
 * bands never leave a gap or overlap, but one without a bin of its own does nothing.
 *
 * The effect does this with its own sample rate. If ours is wrong, an edge is still at its frequency, only rounded once
 * more. Two things could go wrong, and [of] avoids both while the rate is uncertain:
 * - Bins that are narrower than the effect's would let a narrow band vanish. The widest there are, those of 48 kHz, leave
 *   every band at least one bin at 44.1 kHz too.
 * - A cutoff above half the real rate runs over the end of the spectrum in the MBC of Android 16. So the last one stays
 *   below 22.05 kHz. What is above at 48 kHz passes unprocessed, and cannot be heard.
 */
data class FftBins(
    val widthHz: Double,
    /** The highest bin to use: that at half the sample rate if this is known, but none above 24 kHz. */
    val last: Int,
) {
    fun centerHz(bin: Int): Double = bin * widthHz

    /** The cutoff that makes [bin] the last one of a band, in the middle of what the effect rounds to it. */
    fun cutoffHz(bin: Int): Float = centerHz(bin).toFloat()

    /** The last bin whose center is not above [hz]: where a band ends that has its upper edge there. */
    fun lastUpTo(hz: Double): Int = floor(hz / widthHz).toInt().coerceIn(0, last)

    fun nearest(hz: Double): Int = (hz / widthHz).roundToInt().coerceIn(0, last)

    /** These bins without those above [hz]. */
    fun upTo(hz: Double): FftBins = copy(last = lastUpTo(hz))

    /**
     * The last bins of [count] bands that cover the whole spectrum, evenly spaced by ear where bins are narrow enough for
     * that, and one bin each below. Fewer if there are not that many bins. The first band has bin 0 as well, which is no
     * sound but a constant offset.
     */
    fun spread(count: Int): List<Int> {
        val bands = count.coerceAtMost(last)
        var previous = 0
        return List(bands) { index ->
            val from = max(previous, 1)
            val even = from * (last.toDouble() / from).pow(1.0 / (bands - index))
            val bandsAbove = bands - index - 1
            even.roundToInt().coerceIn(previous + 1, last - bandsAbove).also { previous = it }
        }
    }

    companion object {
        private const val SMALLEST_BLOCK = 8
        private const val LARGEST_BLOCK = 16_384
        private const val WIDEST_WIDTH_HZ = 48_000.0 / 2_048
        private const val LOWEST_COMMON_HALF_RATE_HZ = 22_050.0

        /**
         * Android 17 refuses a higher cutoff on an output of 48 kHz or less, and for one that runs at 96 kHz an effect can still
         * be set up for 48, if the player has no track yet.
         */
        private const val HIGHEST_CUTOFF_HZ = 24_000.0

        fun of(rate: OutputRate): FftBins {
            if (!rate.isCertain) {
                return FftBins(WIDEST_WIDTH_HZ, floor(LOWEST_COMMON_HALF_RATE_HZ / WIDEST_WIDTH_HZ).toInt())
            }
            val blockSize = blockSize(rate.hz)
            val widthHz = rate.hz.toDouble() / blockSize
            return FftBins(widthHz, floor(min(rate.hz / 2.0, HIGHEST_CUTOFF_HZ) / widthHz).toInt())
        }

        /** How many samples the effect takes at once: [FRAME_DURATION_MS], raised to a power of two. */
        fun blockSize(sampleRateHz: Int): Int {
            val samples = (FRAME_DURATION_MS * sampleRateHz / 1_000).toInt()
            val powerOfTwo = Integer.highestOneBit(samples)
            val raised = if (powerOfTwo == samples) samples else powerOfTwo * 2
            return raised.coerceIn(SMALLEST_BLOCK, LARGEST_BLOCK)
        }
    }
}
