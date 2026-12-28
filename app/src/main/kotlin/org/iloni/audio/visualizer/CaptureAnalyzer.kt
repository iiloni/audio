package org.iloni.audio.visualizer

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Turns the Visualizer's waveform into the power of each frequency.
 *
 * The Visualizer has a spectrum of its own, `getFft()`, but in AOSP that is this same waveform after an FFT in 16-bit integers
 * whose results are halved until they fit 8 bits. A tone at full scale and one 12 dB below it then look the same, and those
 * are the levels that thresholds are set at (docs/dsp-reference.md, "Where a Visualizer taps").
 *
 * @param size how many samples a capture has, a power of two
 */
class CaptureAnalyzer(
    private val size: Int,
) {
    init {
        require(size >= 4 && size.countOneBits() == 1) { "Not a power of two: $size" }
    }

    /** Fades both ends out, so that a tone stays in the bins around it instead of leaking into all. */
    private val window = DoubleArray(size) { (1 - cos(2 * PI * it / size)) / 2 }
    private val real = DoubleArray(size)
    private val imaginary = DoubleArray(size)

    /** The spectrum of [waveform]: unsigned 8-bit samples, with silence at 128. */
    fun analyze(
        waveform: ByteArray,
        rateHz: Double,
    ): BinPowers {
        require(waveform.size >= size) { "${waveform.size} of $size samples" }
        var mean = 0.0
        for (i in 0 until size) mean += waveform.sample(i)
        mean /= size
        for (i in 0 until size) {
            real[i] = (waveform.sample(i) - mean) * window[i]
            imaginary[i] = 0.0
        }
        transform()
        // A sine of amplitude a has the power a² / 2, and reaches a * size / 4 in its bin: half of it is at the negative
        // frequency, and the window halves it again.
        val scale = 8.0 / size / size
        return BinPowers(
            widthHz = rateHz / size,
            powers = DoubleArray(size / 2) { scale * (real[it] * real[it] + imaginary[it] * imaginary[it]) },
        )
    }

    /** The fast Fourier transform of [real] and [imaginary], in place: Cooley and Tukey's, in base 2. */
    private fun transform() {
        var reversed = 0
        for (i in 1 until size) {
            var bit = size shr 1
            while (reversed and bit != 0) {
                reversed = reversed xor bit
                bit = bit shr 1
            }
            reversed = reversed or bit
            if (i < reversed) {
                real[i] = real[reversed].also { real[reversed] = real[i] }
            }
        }
        var half = 1
        while (half < size) {
            for (k in 0 until half) {
                val angle = -PI * k / half
                val turnReal = cos(angle)
                val turnImaginary = sin(angle)
                for (even in k until size step 2 * half) {
                    val odd = even + half
                    val oddReal = real[odd] * turnReal - imaginary[odd] * turnImaginary
                    val oddImaginary = real[odd] * turnImaginary + imaginary[odd] * turnReal
                    real[odd] = real[even] - oddReal
                    imaginary[odd] = imaginary[even] - oddImaginary
                    real[even] += oddReal
                    imaginary[even] += oddImaginary
                }
            }
            half *= 2
        }
    }
}

/** Whether nothing plays in [waveform], apart from the last of its 8 bits. */
internal fun isSilent(
    waveform: ByteArray,
    size: Int = waveform.size,
): Boolean = (0 until size).all { abs(waveform.sample(it)) <= SMALLEST_STEP }

/** From -1 to 1. */
private fun ByteArray.sample(index: Int): Double = ((this[index].toInt() and 0xFF) - 128) * SMALLEST_STEP

private const val SMALLEST_STEP = 1 / 128.0
