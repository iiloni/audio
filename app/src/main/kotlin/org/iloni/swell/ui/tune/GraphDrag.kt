package org.iloni.swell.ui.tune

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.gestures.drag
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import org.iloni.swell.dsp.BandDynamicsSettings
import org.iloni.swell.dsp.GraphicEqSettings
import org.iloni.swell.dsp.ProcessingSettings
import org.iloni.swell.dsp.equalizerGainDb
import kotlin.math.abs

/** The graph in its canvas: [scale] is that of the plot, whose top left is at [origin]. */
internal data class GraphLayout(
    val origin: Offset,
    val scale: GraphScale,
)

/** What a finger that goes down at [at], in the plot, and moves [isVertical] or not takes hold of. Null leaves it to the page. */
internal fun GraphLayout.handleAt(
    at: Offset,
    isVertical: Boolean,
    settings: ProcessingSettings,
    mode: GraphMode,
    reach: Float,
    canGrabAnywhere: Boolean,
): GraphHandle? {
    fun isNear(y: Float) = canGrabAnywhere || abs(y - at.y) <= reach
    return when (mode) {
        GraphMode.Equalizer -> {
            if (!settings.graphicEq.isOn || !isVertical) return null
            val band = scale.eqBandAt(at.x)
            val centerHz = GraphicEqSettings.CENTERS_HZ[band.index].toDouble()
            // Where its point is drawn, which stays inside.
            val y = scale.gainY(settings.equalizerGainDb(centerHz).toFloat()).coerceIn(0f, scale.height)
            band.takeIf { isNear(y) }
        }

        GraphMode.Dynamics -> {
            if (!settings.bandDynamics.isOn) return null
            when (val handle = scale.rangeHandleAt(at.x, isVertical, settings.bandDynamics, reach)) {
                is GraphHandle.Threshold -> {
                    val range = settings.bandDynamics.range(handle.range)
                    handle.takeIf { range != null && isNear(scale.levelY(range.dynamics.thresholdDb)) }
                }

                else -> {
                    handle
                }
            }
        }

        GraphMode.Soundstage -> {
            null
        }
    }
}

/**
 * What a drag of [handle] by [by] in all does, to settings that were [start] when it began. It goes by where it began and not
 * by the step before, so that rounding does not add up.
 *
 * If [start] is only where the drag went on from, as after the graph has moved, [began] is where it really began.
 */
internal fun dragged(
    start: ProcessingSettings,
    handle: GraphHandle,
    by: Offset,
    scale: GraphScale,
    began: ProcessingSettings = start,
): (ProcessingSettings) -> ProcessingSettings =
    when (handle) {
        is GraphHandle.EqBand -> draggedBand(start, handle, by, scale, began)
        is GraphHandle.OfRange -> draggedRange(start, handle, by, scale)
    }

private fun draggedBand(
    start: ProcessingSettings,
    handle: GraphHandle.EqBand,
    by: Offset,
    scale: GraphScale,
    began: ProcessingSettings,
): (ProcessingSettings) -> ProcessingSettings {
    val startDb = start.graphicEq.gainsDb[handle.index]
    val gainDb = ValueSpec.EqBand.roundInDrag(startDb + scale.gainsOver(by.y), startDb)
    return { it.copy(graphicEq = it.graphicEq.withBand(handle.index, gainDb, began.graphicEq)) }
}

private fun draggedRange(
    start: ProcessingSettings,
    handle: GraphHandle.OfRange,
    by: Offset,
    scale: GraphScale,
): (ProcessingSettings) -> ProcessingSettings =
    {
        // Which side of a neighbor the range is on also depends on where it is now.
        val ranges = start.bandDynamics.dragged(handle, by, scale, now = it.bandDynamics).ranges
        it.copy(bandDynamics = it.bandDynamics.copy(ranges = ranges))
    }

private fun BandDynamicsSettings.dragged(
    handle: GraphHandle.OfRange,
    by: Offset,
    scale: GraphScale,
    now: BandDynamicsSettings,
): BandDynamicsSettings {
    val range = range(handle.range) ?: return this
    return when (handle) {
        is GraphHandle.LowEdge -> {
            withLow(handle.range, ValueSpec.Edge.round(range.lowHz * scale.factorOver(by.x)))
        }

        is GraphHandle.HighEdge -> {
            withHigh(handle.range, ValueSpec.Edge.round(range.highHz * scale.factorOver(by.x)))
        }

        is GraphHandle.WholeRange -> {
            movedBy(handle.range, scale.factorOver(by.x), now)
        }

        is GraphHandle.Threshold -> {
            withDynamics(handle.range) {
                it.copy(thresholdDb = ValueSpec.Threshold.round(it.thresholdDb + scale.levelsOver(by.y)))
            }
        }
    }
}

/** What a drag needs to know, as it is when the finger goes down. */
internal class GraphDrags(
    val settings: ProcessingSettings?,
    val mode: GraphMode,
    val layout: (Size) -> GraphLayout,
    val canGrabAnywhere: Boolean,
    val actions: TuneActions,
    val onHold: (GraphHandle?) -> Unit,
)

internal suspend fun PointerInputScope.detectGraphDrags(current: () -> GraphDrags) =
    awaitEachGesture {
        // Also on what lies over the graph, which only takes taps.
        val down = awaitFirstDown(requireUnconsumed = false)
        val drags = current()
        val start = drags.settings ?: return@awaitEachGesture
        val layout = drags.layout(size.toSize())
        var handle: GraphHandle? = null
        val first =
            awaitTouchSlopOrCancellation(down.id) { change, _ ->
                val moved = change.position - down.position
                handle =
                    layout.handleAt(
                        at = down.position - layout.origin,
                        isVertical = abs(moved.y) > abs(moved.x),
                        settings = start,
                        mode = drags.mode,
                        reach = REACH.toPx(),
                        canGrabAnywhere = drags.canGrabAnywhere,
                    )
                if (handle != null) change.consume()
            }
        val held = handle
        if (first == null || held == null) return@awaitEachGesture
        drags.onHold(held)
        try {
            // From here and not from where the finger went down, so that nothing jumps.
            var from = start
            var origin = first.position
            var scale = layout.scale
            var measured = size
            drag(first.id) { change ->
                change.consume()
                if (size != measured) {
                    // The graph has moved under the finger: it goes on from the value of now, by the new scale.
                    val now = current()
                    from = now.settings?.takeIf { it.hasRangesLike(start) } ?: from
                    origin = change.previousPosition
                    scale = now.layout(size.toSize()).scale
                    measured = size
                }
                drags.actions.onChange(dragged(from, held, change.position - origin, scale, began = start))
            }
        } finally {
            drags.onHold(null)
            drags.actions.onDone()
        }
    }

private fun ProcessingSettings.hasRangesLike(other: ProcessingSettings) =
    bandDynamics.ranges.map { it.number }.toSet() ==
        other.bandDynamics.ranges
            .map { it.number }
            .toSet()

/** Half a touch target. */
private val REACH = 24.dp
