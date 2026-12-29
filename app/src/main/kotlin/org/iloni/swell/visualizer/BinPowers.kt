package org.iloni.swell.visualizer

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sqrt

/** What counts as no sound. Lower than anything an 8-bit capture can tell. */
const val SILENCE_DB = -120f

/**
 * The power of the sound in each bin of a spectrum. The bins are [widthHz] wide, and the first is centered on 0 Hz.
 *
 * Power is relative to full scale and goes by RMS, as the thresholds of Band Dynamics and the limiter do: a sine that just
 * reaches full scale has 0.5, which is -3 dB.
 */
class BinPowers(
    val widthHz: Double,
    val powers: DoubleArray,
) {
    /**
     * The level of all sound between two frequencies, with [gainDb] applied to each bin first.
     *
     * Between frequencies that are closer than bins there is nothing to add up. It is then the level at the middle of the two,
     * read from a smooth line through the bins around it. Where both are possible the higher one counts, and for even noise
     * they are the same at the width where one takes over from the other.
     */
    fun levelDb(
        lowHz: Double,
        highHz: Double,
        gainDb: (Double) -> Float = { 0f },
    ): Float = maxOf(sumDb(lowHz, highHz, gainDb), lineDb(sqrt(lowHz * highHz), gainDb))

    private fun sumDb(
        lowHz: Double,
        highHz: Double,
        gainDb: (Double) -> Float,
    ): Float {
        // Bin k has everything from half a bin below its center to half a bin above.
        val from = lowHz / widthHz + 0.5
        val to = (highHz / widthHz + 0.5).coerceAtMost(powers.size.toDouble())
        var sum = 0.0
        var bin = floor(from).toInt()
        while (bin < to) {
            val part = minOf(to, bin + 1.0) - maxOf(from, bin.toDouble())
            sum += part * powers[bin] * 10.0.pow(gainDb(bin * widthHz) / 10.0)
            bin++
        }
        return toDb(sum / HANN_WIDTH_BINS)
    }

    private fun lineDb(
        frequencyHz: Double,
        gainDb: (Double) -> Float,
    ): Float {
        // The first bin is a constant offset and no sound, so what is below the second one is drawn level.
        val last = powers.size - 1
        val position = (frequencyHz / widthHz).coerceIn(1.0, last.toDouble())
        val low = floor(position).toInt().coerceAtMost(last - 1)
        val part = ln(position / low) / ln((low + 1.0) / low)
        // Eased, so that a tone is a hill and not a tent.
        val eased = (1 - cos(PI * part)) / 2
        val lowDb = toDb(powers[low])
        val db = lowDb + eased.toFloat() * (toDb(powers[low + 1]) - lowDb)
        return (db + gainDb(frequencyHz)).coerceAtLeast(SILENCE_DB)
    }

    companion object {
        /** By how many bins' worth a Hann window spreads the power of any sound. */
        internal const val HANN_WIDTH_BINS = 1.5

        internal fun toDb(power: Double): Float =
            if (power <= 0) SILENCE_DB else (10 * log10(power)).toFloat().coerceAtLeast(SILENCE_DB)
    }
}
