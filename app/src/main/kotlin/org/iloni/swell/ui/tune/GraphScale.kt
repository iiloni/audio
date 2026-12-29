package org.iloni.swell.ui.tune

import org.iloni.swell.dsp.BandDynamicsSettings
import org.iloni.swell.dsp.GraphicEqSettings
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.pow

/**
 * Where frequencies and levels are in a graph of this size, in pixels from its top left.
 *
 * Levels in dBFS go from 0 at the top to [LOWEST_LEVEL_DB]. Gains have their 0 in the middle and [gainSpanDb] on either side.
 * Both are quarters of the height at the same lines.
 */
data class GraphScale(
    val width: Float,
    val height: Float,
    val gainSpanDb: Float = GAIN_SPANS_DB.first(),
) {
    fun x(frequencyHz: Double): Float = (width * ln(frequencyHz / LOW_HZ) / ln(HIGH_HZ / LOW_HZ)).toFloat()

    fun frequencyHz(x: Float): Double = LOW_HZ * (HIGH_HZ / LOW_HZ).pow(x / width.toDouble())

    /** By how much a frequency grows on the way over [dx]. */
    fun factorOver(dx: Float): Float = (HIGH_HZ / LOW_HZ).pow(dx / width.toDouble()).toFloat()

    fun levelY(levelDb: Float): Float = height * levelDb / LOWEST_LEVEL_DB

    fun levelsOver(dy: Float): Float = LOWEST_LEVEL_DB * dy / height

    fun gainY(gainDb: Float): Float = lineY(gainDb / gainSpanDb)

    /** Where a gain is that is this [part] of [gainSpanDb]. */
    fun lineY(part: Float): Float = height / 2 * (1 - part)

    fun gainsOver(dy: Float): Float = -2 * gainSpanDb * dy / height

    companion object {
        const val LOW_HZ = 20.0
        const val HIGH_HZ = 20_000.0
        const val LOWEST_LEVEL_DB = -72f
        private val GAIN_SPANS_DB = listOf(12f, 18f, 24f, 36f, 48f, 60f, 84f)

        /** The narrowest span that has all of [gainsDb]. */
        fun gainSpanFor(gainsDb: FloatArray): Float {
            val highest = gainsDb.maxOfOrNull { abs(it) } ?: 0f
            return GAIN_SPANS_DB.find { it >= highest } ?: GAIN_SPANS_DB.last()
        }
    }
}

/** What a finger in the graph changes. */
enum class GraphMode { Equalizer, Dynamics }

/** Something in the graph that a finger can hold. */
sealed interface GraphHandle {
    data class EqBand(
        val index: Int,
    ) : GraphHandle

    data class LowEdge(
        val range: Int,
    ) : GraphHandle

    data class HighEdge(
        val range: Int,
    ) : GraphHandle

    data class WholeRange(
        val range: Int,
    ) : GraphHandle

    data class Threshold(
        val range: Int,
    ) : GraphHandle
}

/** The band of the graphic equalizer whose column [x] is in. */
fun GraphScale.eqBandAt(x: Float): GraphHandle.EqBand =
    GraphHandle.EqBand(
        GraphicEqSettings.CENTERS_HZ.indices.minBy { abs(x(GraphicEqSettings.CENTERS_HZ[it].toDouble()) - x) },
    )

/**
 * What a finger that goes down at [x] holds once it moves: the threshold if that is up or down, and otherwise the edge it is
 * near, or the whole range. Null if it is further than [reach] from every range.
 */
fun GraphScale.rangeHandleAt(
    x: Float,
    isVertical: Boolean,
    settings: BandDynamicsSettings,
    reach: Float,
): GraphHandle? {
    val spans = settings.ranges.map { x(it.lowHz.toDouble())..x(it.highHz.toDouble()) }
    val range = spans.indices.minByOrNull { spans[it].distanceTo(x) } ?: return null
    val span = spans[range]
    if (span.distanceTo(x) > reach) return null
    if (isVertical) return GraphHandle.Threshold(range)
    // At least the middle half of a narrow range is left for moving all of it.
    val within = minOf(reach, (span.endInclusive - span.start) / 4)
    return when {
        x < span.start + within -> GraphHandle.LowEdge(range)
        x > span.endInclusive - within -> GraphHandle.HighEdge(range)
        else -> GraphHandle.WholeRange(range)
    }
}

private fun ClosedFloatingPointRange<Float>.distanceTo(x: Float) = maxOf(start - x, x - endInclusive, 0f)
