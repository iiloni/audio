package org.iloni.swell.dsp

import kotlin.math.ln

/** A gain at one frequency. */
data class EqPoint(
    val frequencyHz: Float,
    val gainDb: Float,
) {
    init {
        require(frequencyHz > 0 && frequencyHz.isFinite()) { "Invalid frequency: $frequencyHz Hz" }
        require(gainDb in GAIN_RANGE_DB) { "Gain out of range: $gainDb dB" }
    }

    companion object {
        /** Wide enough for any headphone correction, and well within what the effect takes. */
        val GAIN_RANGE_DB = -60f..60f
    }
}

/**
 * Gain over frequency, such as an AutoEq correction: [points] of rising frequency, joined by straight lines in dB over a
 * logarithmic frequency axis, and level beyond both ends.
 */
data class EqCurve(
    val points: List<EqPoint>,
) {
    init {
        require(points.isNotEmpty()) { "Curve must have at least one point" }
        require(points.zipWithNext().all { (a, b) -> a.frequencyHz < b.frequencyHz }) {
            "Frequencies must be in ascending order"
        }
    }

    fun gainAtDb(frequencyHz: Double): Double {
        val found = points.binarySearch { it.frequencyHz.toDouble().compareTo(frequencyHz) }
        if (found >= 0) return points[found].gainDb.toDouble()
        val next = -found - 1
        if (next == 0) return points.first().gainDb.toDouble()
        if (next == points.size) return points.last().gainDb.toDouble()
        val (lowHz, lowDb) = points[next - 1]
        val (highHz, highDb) = points[next]
        val part = ln(frequencyHz / lowHz) / ln(highHz.toDouble() / lowHz)
        return lowDb + part * (highDb - lowDb)
    }
}
