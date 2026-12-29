package org.iloni.audio.dsp

import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Where the bands of another equalizer are, for a list of gains that does not say so: from the [lowestHz] to the [highestHz],
 * evenly spaced in octaves.
 */
data class BandSpread(
    val lowestHz: Float,
    val highestHz: Float,
) {
    init {
        require(lowestHz > 0 && lowestHz < highestHz) { "Invalid bands: $lowestHz to $highestHz Hz" }
    }

    fun curve(gainsDb: List<Float>): EqCurve {
        require(gainsDb.size >= 2) { "${gainsDb.size} gains have no spacing" }
        val step = ln(highestHz.toDouble() / lowestHz) / gainsDb.lastIndex
        return EqCurve(
            gainsDb.mapIndexed { i, gainDb -> EqPoint((lowestHz * Math.E.pow(step * i)).toFloat(), gainDb) },
        )
    }

    companion object {
        /**
         * The layout that a list of [count] gains most likely has. The first are series of ISO 266's preferred frequencies,
         * whose rounded numbers are within 1 % of even spacing.
         */
        fun assumedFor(count: Int): BandSpread =
            when (count) {
                // Two octaves apart, with 1 kHz in the middle.
                5 -> {
                    BandSpread(63f, 16_000f)
                }

                // An octave apart, like our ten without the lowest.
                9 -> {
                    BandSpread(63f, 16_000f)
                }

                // Two thirds of an octave apart.
                15 -> {
                    BandSpread(25f, 16_000f)
                }

                // A third of an octave apart.
                30 -> {
                    BandSpread(25f, 20_000f)
                }

                31 -> {
                    BandSpread(20f, 20_000f)
                }

                // Each band has an equal share of what can be heard and is in its middle, as the 15 are.
                else -> {
                    val half = (HIGHEST_HEARD_HZ / LOWEST_HEARD_HZ).pow(0.5 / count)
                    BandSpread(twoDigits(LOWEST_HEARD_HZ * half), twoDigits(HIGHEST_HEARD_HZ / half))
                }
            }

        private fun twoDigits(hz: Double): Float {
            val digit = 10.0.pow(floor(log10(hz)) - 1)
            return ((hz / digit).roundToInt() * digit).toFloat()
        }
    }
}

/** Gains for the graphic equalizer's ten bands. */
data class TenBands(
    /** What was asked for, which can be beyond [GraphicEqSettings.GAIN_RANGE_DB]. */
    val wantedDb: List<Float>,
) {
    init {
        require(wantedDb.size == GraphicEqSettings.CENTERS_HZ.size) { "${wantedDb.size} gains for ten bands" }
    }

    /** [wantedDb] within the range. */
    val gainsDb: List<Float> = wantedDb.map { it.coerceIn(GraphicEqSettings.GAIN_RANGE_DB) }

    /** The bands that do not get what was asked for. */
    val limited: List<Int> get() = wantedDb.indices.filter { wantedDb[it] != gainsDb[it] }
}

/**
 * The ten bands whose curve comes closest to this one over what can be heard, each octave counting the same: a least-squares
 * fit, rounded to 0.1 dB. The gains at the ten centers would miss a peak between two of them, and averages around the centers
 * flatten every peak.
 */
fun EqCurve.toTenBands(): TenBands {
    val centers = GraphicEqSettings.CENTERS_HZ.map { ln(it.toDouble()) }
    // The normal equations. A band only overlaps with its neighbors, so they have three diagonals, two of them the same.
    val diagonal = DoubleArray(centers.size)
    val beside = DoubleArray(centers.size)
    val sums = DoubleArray(centers.size)
    for (i in 0..FIT_STEPS) {
        val hz = LOWEST_HEARD_HZ * (HIGHEST_HEARD_HZ / LOWEST_HEARD_HZ).pow(i.toDouble() / FIT_STEPS)
        val gainDb = gainAtDb(hz)
        // How much of the curve at this frequency is each band's: between two centers it goes from one to the other.
        val low = centers.indexOfLast { it <= ln(hz) }.coerceIn(0, centers.size - 2)
        val high = ((ln(hz) - centers[low]) / (centers[low + 1] - centers[low])).coerceIn(0.0, 1.0)
        diagonal[low] += (1 - high) * (1 - high)
        diagonal[low + 1] += high * high
        beside[low] += (1 - high) * high
        sums[low] += (1 - high) * gainDb
        sums[low + 1] += high * gainDb
    }
    for (band in 1..centers.lastIndex) {
        val factor = beside[band - 1] / diagonal[band - 1]
        diagonal[band] -= factor * beside[band - 1]
        sums[band] -= factor * sums[band - 1]
    }
    val gains = DoubleArray(centers.size)
    for (band in centers.indices.reversed()) {
        val next = if (band < centers.lastIndex) beside[band] * gains[band + 1] else 0.0
        gains[band] = (sums[band] - next) / diagonal[band]
    }
    return TenBands(gains.map { (it * 10).roundToInt() / 10f })
}

private const val LOWEST_HEARD_HZ = 20.0
private const val HIGHEST_HEARD_HZ = 20_000.0

/** About a hundredth of an octave each. */
private const val FIT_STEPS = 1_000
