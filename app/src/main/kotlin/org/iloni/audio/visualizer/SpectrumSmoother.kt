package org.iloni.audio.visualizer

import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

/** The frequencies a spectrum is drawn at: evenly spaced by ear, [PER_OCTAVE] in each octave from 20 Hz to 20 kHz. */
object SpectrumPoints {
    private const val PER_OCTAVE = 12
    private const val LOW_HZ = 20.0
    private const val HIGH_HZ = 20_000.0
    private val octaves = ln(HIGH_HZ / LOW_HZ) / ln(2.0)

    val count = (octaves * PER_OCTAVE).toInt() + 2

    val frequenciesHz = DoubleArray(count) { LOW_HZ * (HIGH_HZ / LOW_HZ).pow(it / (count - 1.0)) }

    /** The index of the point next to [frequencyHz]. */
    fun nearest(frequencyHz: Double): Int =
        (ln(frequencyHz / LOW_HZ) / ln(HIGH_HZ / LOW_HZ) * (count - 1)).roundToInt().coerceIn(0, count - 1)

    /** Half a sixth of an octave: neighbors overlap, which makes one smooth hill of a tone. */
    private val halfWidth = 2.0.pow(1 / 12.0)

    internal fun levelsDb(bins: BinPowers) =
        FloatArray(count) { bins.levelDb(frequenciesHz[it] / halfWidth, frequenciesHz[it] * halfWidth) }
}

/**
 * Makes a calm picture of single captures: levels rise almost at once and fall gently, and a peak is held for a moment and
 * then falls slowly.
 */
class SpectrumSmoother {
    private var powers: DoubleArray? = null
    private val peaksDb = FloatArray(SpectrumPoints.count) { SILENCE_DB }
    private val heldForMs = DoubleArray(SpectrumPoints.count)

    /** Nothing is left to see, not even of the peaks. */
    var isAtRest = true
        private set

    /** Takes in [next], which came [elapsedMs] after the one before. */
    fun add(
        next: BinPowers,
        elapsedMs: Double,
    ): SmoothSpectrum {
        // Another capture size or rate has other bins, and starts over.
        val before = powers?.takeIf { it.size == next.powers.size }
        val rise = 1 - exp(-elapsedMs / RISE_MS)
        val fall = 1 - exp(-elapsedMs / FALL_MS)
        val smooth =
            DoubleArray(next.powers.size) { bin ->
                val old = before?.get(bin) ?: 0.0
                val new = next.powers[bin]
                old + (new - old) * if (new > old) rise else fall
            }
        powers = smooth
        val bins = BinPowers(next.widthHz, smooth)
        val levelsDb = SpectrumPoints.levelsDb(bins)
        movePeaks(levelsDb, elapsedMs)
        isAtRest = peaksDb.all { it <= REST_DB }
        return SmoothSpectrum(bins, levelsDb, peaksDb.copyOf())
    }

    private fun movePeaks(
        levelsDb: FloatArray,
        elapsedMs: Double,
    ) {
        for (i in levelsDb.indices) {
            if (levelsDb[i] >= peaksDb[i]) {
                peaksDb[i] = levelsDb[i]
                heldForMs[i] = 0.0
            } else {
                val falling = (heldForMs[i] + elapsedMs - HOLD_MS).coerceIn(0.0, elapsedMs)
                heldForMs[i] += elapsedMs
                peaksDb[i] = maxOf(levelsDb[i], peaksDb[i] - (PEAK_FALL_DB_PER_S * falling / 1_000).toFloat())
            }
        }
    }

    private companion object {
        const val RISE_MS = 25.0

        /** For power, so the level falls at an even 29 dB a second. */
        const val FALL_MS = 150.0
        const val HOLD_MS = 1_000.0
        const val PEAK_FALL_DB_PER_S = 14.0

        /** Below everything a graph shows. */
        const val REST_DB = -90f
    }
}

/** A moment of the picture. [levelsDb] and [peaksDb] are at [SpectrumPoints.frequenciesHz]. */
class SmoothSpectrum(
    val bins: BinPowers,
    val levelsDb: FloatArray,
    val peaksDb: FloatArray,
)
