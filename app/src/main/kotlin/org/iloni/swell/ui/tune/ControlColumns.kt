package org.iloni.swell.ui.tune

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.ParentDataModifier
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.dp

/**
 * The controls of an open card, in as few columns as fit into the height that it is given at least, so that sliders are as long
 * as possible and nobody has to scroll. Without such a height, they are as many as the width allows. They are read one column
 * after the other. What is a [wholeLine] is above or below them.
 */
@Composable
internal fun ControlColumns(
    modifier: Modifier = Modifier,
    spacing: Dp = 8.dp,
    content: @Composable () -> Unit,
) = Layout(content = content, modifier = modifier.fillMaxWidth()) { parts, constraints ->
    val width = constraints.maxWidth
    val between = COLUMN_GAP.roundToPx()
    val gap = spacing.roundToPx()
    val groups = groupsOf(parts)
    val narrowest = (NARROWEST_COLUMN * (1 + (fontScale - 1).coerceAtLeast(0f) / 2)).roundToPx()
    val most = ((width + between) / (narrowest + between)).coerceIn(1, MOST_COLUMNS)

    fun widthIn(columns: Int) = (width - between * (columns - 1)) / columns

    fun heightIn(columns: Int): Int =
        groups.sumOf { group ->
            val used = group.columns(columns)
            val heights = group.parts.map { (it as IntrinsicMeasurable).maxIntrinsicHeight(widthIn(used)) }
            heights.chunked(group.perColumn(used)).maxOf { it.sum() + gap * (it.size - 1) }
        } + gap * (groups.size - 1)

    val room = constraints.minHeight
    val columns = if (room == 0) most else (1..most).firstOrNull { it == most || heightIn(it) <= room } ?: 1

    val placed = mutableListOf<Triple<Placeable, Int, Int>>()
    var top = 0
    groups.forEach { group ->
        val used = group.columns(columns)
        val columnWidth = widthIn(used)
        var bottom = top
        group.parts.chunked(group.perColumn(used)).forEachIndexed { column, inColumn ->
            var y = top
            inColumn.forEach { part ->
                val placeable = part.measure(Constraints.fixedWidth(columnWidth))
                placed += Triple(placeable, column * (columnWidth + between), y)
                y += placeable.height + gap
            }
            bottom = maxOf(bottom, y)
        }
        top = bottom
    }
    layout(width, constraints.constrainHeight((top - gap).coerceAtLeast(0))) {
        placed.forEach { (part, x, y) -> part.placeRelative(x, y) }
    }
}

/** Takes the whole width of [ControlColumns], whatever is beside each other in the rest. */
internal fun Modifier.wholeLine(): Modifier = then(WholeLine)

private object WholeLine : ParentDataModifier {
    override fun Density.modifyParentData(parentData: Any?) = this@WholeLine
}

/** Parts that share columns, or a single one that is a whole line. */
private class ControlGroup(
    val parts: List<Measurable>,
    private val isWholeLine: Boolean,
) {
    fun columns(of: Int) = if (isWholeLine) 1 else minOf(of, parts.size)

    fun perColumn(columns: Int) = (parts.size + columns - 1) / columns
}

private fun groupsOf(parts: List<Measurable>): List<ControlGroup> {
    val groups = mutableListOf<ControlGroup>()
    var together = mutableListOf<Measurable>()

    fun finish() {
        if (together.isNotEmpty()) groups += ControlGroup(together, isWholeLine = false)
        together = mutableListOf()
    }
    parts.forEach {
        if (it.parentData == WholeLine) {
            finish()
            groups += ControlGroup(listOf(it), isWholeLine = true)
        } else {
            together += it
        }
    }
    finish()
    return groups
}

private val NARROWEST_COLUMN = 280.dp
private val COLUMN_GAP = 16.dp
private const val MOST_COLUMNS = 3
