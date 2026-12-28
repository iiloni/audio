package org.iloni.audio.probe

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.sqrt

/** The loudest peak the tool may ask for, any boost included. */
const val MAX_PEAK_DB = -12f

/** What a level reads as when there is no sound at all: the Visualizer's own floor. */
const val SILENCE_DB = -96.0

fun dbToAmplitude(db: Double): Double = 10.0.pow(db / 20)

fun amplitudeToDb(amplitude: Double): Double =
    if (amplitude <= 0) SILENCE_DB else max(SILENCE_DB, 20 * log10(amplitude))

/** The level to play at, so that the loudest boost on top of it stays below [MAX_PEAK_DB]. */
fun safeLevelDb(
    askedDb: Float,
    largestBoostDb: Float,
): Float = minOf(askedDb, MAX_PEAK_DB - max(0f, largestBoostDb))

fun round2(value: Double): Double = round(value * 100) / 100

/**
 * Upper edges of [count] bands up to [topHz], spaced evenly by ear where that leaves each at least [minWidthHz] wide,
 * and that far apart below. A band narrower than the effect's FFT bins could not be told from one that does nothing.
 */
fun bandCutoffsHz(
    count: Int,
    minWidthHz: Double = 75.0,
    topHz: Double = 20_000.0,
): List<Double> {
    require(count >= 1 && count * minWidthHz < topHz) { "$count bands of $minWidthHz Hz do not fit" }
    var edge = 20.0
    return List(count) { index ->
        val ratio = (topHz / edge).pow(1.0 / (count - index))
        edge = if (index == count - 1) topHz else max(edge + minWidthHz, edge * ratio)
        edge
    }
}

/** The middle of band [index], where a tone lies furthest from its neighbors' bins. */
fun bandCenterHz(
    cutoffsHz: List<Double>,
    index: Int,
): Double {
    val low = if (index == 0) 0.0 else cutoffsHz[index - 1]
    return (low + cutoffsHz[index]) / 2
}

fun bandIndexOf(
    cutoffsHz: List<Double>,
    hz: Double,
): Int = cutoffsHz.indexOfFirst { hz <= it }.let { if (it < 0) cutoffsHz.lastIndex else it }

/** How far a compressor above its threshold turns a steady [levelDb] down. */
fun compressionDb(
    levelDb: Double,
    thresholdDb: Double,
    ratio: Double,
): Double = max(0.0, levelDb - thresholdDb) * (1 - 1 / ratio)

/** The amplitude of a sine at [hz] in [samples], as dB below full scale (Goertzel, with a Hann window). */
fun toneLevelDb(
    samples: FloatArray,
    hz: Double,
    sampleRate: Int,
): Double {
    val coefficient = 2 * cos(2 * PI * hz / sampleRate)
    var previous = 0.0
    var beforeThat = 0.0
    for (index in samples.indices) {
        val window = 0.5 - 0.5 * cos(2 * PI * index / samples.size)
        val current = samples[index] * window + coefficient * previous - beforeThat
        beforeThat = previous
        previous = current
    }
    val power = previous * previous + beforeThat * beforeThat - coefficient * previous * beforeThat
    // A Hann window halves the sum, and a real sine has half its amplitude in each half of the spectrum.
    return amplitudeToDb(4 * sqrt(max(0.0, power)) / samples.size)
}

fun rmsDb(samples: FloatArray): Double =
    if (samples.isEmpty()) SILENCE_DB else amplitudeToDb(sqrt(samples.sumOf { (it * it).toDouble() } / samples.size))
