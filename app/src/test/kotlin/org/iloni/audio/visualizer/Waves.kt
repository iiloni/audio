package org.iloni.audio.visualizer

import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

const val CAPTURE_SIZE = 1024
const val RATE_HZ = 48_000.0
val BIN_HZ = RATE_HZ / CAPTURE_SIZE

/** A sine as the Visualizer would give it, whose peaks are at [peakDbfs]. */
fun tone(
    hz: Double,
    peakDbfs: Double,
    phase: Double = 0.3,
) = wave { sin(2 * PI * hz * it / RATE_HZ + phase) * 10.0.pow(peakDbfs / 20) }

val silence = wave { 0.0 }

fun wave(sample: (Int) -> Double) =
    ByteArray(CAPTURE_SIZE) { (128 + sample(it) * 127.5).roundToInt().coerceIn(0, 255).toByte() }

fun powersOf(waveform: ByteArray) = CaptureAnalyzer(CAPTURE_SIZE).analyze(waveform, RATE_HZ)
