package org.iloni.audio.autoeq

/** One point of a curve: the gain at a frequency. */
data class AutoEqPoint(
    val frequencyHz: Float,
    val gainDb: Float,
)

/** A correction curve as its file has it: two points or more, their frequencies ascending. */
data class AutoEqCurve(
    val points: List<AutoEqPoint>,
) {
    init {
        require(points.size >= 2) { "A curve needs two points or more" }
        require(points.zipWithNext().all { (a, b) -> a.frequencyHz < b.frequencyHz }) { "Frequencies must ascend" }
    }
}
