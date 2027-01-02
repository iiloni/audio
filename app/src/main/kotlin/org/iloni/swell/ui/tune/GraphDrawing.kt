package org.iloni.swell.ui.tune

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.iloni.swell.R
import org.iloni.swell.dsp.BandDynamicsSettings
import org.iloni.swell.dsp.DynamicsRange
import org.iloni.swell.dsp.GraphicEqSettings
import org.iloni.swell.dsp.RangeDynamics
import org.iloni.swell.dsp.kneeEndDb
import org.iloni.swell.dsp.kneeStartDb
import org.iloni.swell.visualizer.SpectrumPoints
import kotlin.math.sqrt

/** Colors, text and measures of the graph. What it shows differs in shape as well as in color. */
internal class GraphStyle(
    val shape: Shape,
    val background: Color,
    val grid: Color,
    val text: Color,
    val spectrum: Color,
    val curve: Color,
    val range: Color,
    val limiter: Color,
    val labelBackground: Color,
    val labelText: Color,
    val small: TextStyle,
    val strong: TextStyle,
    val limiterLabel: String,
    val levelUnit: String,
    val gainUnit: String,
    val gainLabel: (Float) -> String,
    val measurer: TextMeasurer,
    private val density: Density,
) {
    private val margin = with(density) { 10.dp.toPx() }
    private val widest = measurer.measure("+12", small).size

    /** Room for the numbers beside the plot, where no curve or point can hide them. The same in both modes. */
    private val gutter = widest.width + with(density) { LABEL_GAP.toPx() } + margin
    private val header = maxOf(margin, widest.height / 2f + margin / 4)
    private val footer = widest.height + with(density) { 6.dp.toPx() }

    /** From the foot of the graph to that of the plot. */
    val belowPlot: Dp get() = with(density) { footer.toDp() }

    /** From the plot to either side of the graph. */
    val besidePlot: Dp get() = with(density) { gutter.toDp() }

    fun layout(
        size: Size,
        gainSpanDb: Float,
    ) = GraphLayout(
        origin = Offset(gutter, header),
        scale =
            GraphScale(
                width = (size.width - 2 * gutter).coerceAtLeast(1f),
                height = (size.height - header - footer).coerceAtLeast(1f),
                gainSpanDb = gainSpanDb,
            ),
    )
}

@Composable
internal fun rememberGraphStyle(): GraphStyle {
    val colors = MaterialTheme.colorScheme
    val locale = LocalConfiguration.current.locales[0]
    return GraphStyle(
        shape = MaterialTheme.shapes.extraLarge,
        background = colors.surfaceContainerLow,
        grid = colors.outlineVariant,
        text = colors.onSurfaceVariant,
        spectrum = colors.secondary,
        curve = colors.primary,
        range = colors.tertiary,
        limiter = colors.onSurface,
        labelBackground = colors.inverseSurface,
        labelText = colors.inverseOnSurface,
        small = MaterialTheme.typography.labelSmall,
        strong = MaterialTheme.typography.labelLarge,
        limiterLabel = stringResource(R.string.limiter_title),
        levelUnit = stringResource(R.string.graph_level_unit),
        gainUnit = stringResource(R.string.graph_gain_unit),
        gainLabel = { gainDb -> String.format(locale, if (gainDb == 0f) "%.0f" else "%+.0f", gainDb) },
        // All labels at once: they are drawn again with every frame of the spectrum.
        measurer = rememberTextMeasurer(cacheSize = 80),
        density = LocalDensity.current,
    )
}

/** Used again for every picture, of which there can be 120 a second. */
internal class GraphPaths {
    val levels = Path()
    val peaks = Path()
    val curve = Path()
}

internal fun DrawScope.drawGraph(
    style: GraphStyle,
    layout: GraphLayout,
    paths: GraphPaths,
    curves: GraphCurves,
    line: CurveLine,
    mode: GraphMode,
    spectrum: GraphSpectrum,
    held: GraphHandle?,
    heldLabel: String?,
    /** What to know about the spectrum's levels, or null. */
    caution: String?,
) {
    val scale = layout.scale
    val settings = curves.settings
    translate(layout.origin.x, layout.origin.y) {
        drawGrid(style, scale)
        clipRect(right = scale.width, bottom = scale.height) {
            spectrum.frame?.let { drawSpectrum(style, scale, paths, curves, spectrum, it.isComparable) }
        }
        val dynamics = settings?.bandDynamics?.takeIf { it.isOn }
        // Asked for also without ranges, so that new ones do not start from old levels.
        val rangeLevelsDb = spectrum.rangeLevelsDb(curves)
        if (dynamics != null) drawRanges(style, scale, dynamics, mode == GraphMode.Dynamics, rangeLevelsDb)
        settings?.limiter?.takeIf { it.isOn }?.let { drawLimiter(style, scale, it.thresholdDb) }
        drawCurve(style, scale, paths.curve, line, isFaint = settings == null || mode == GraphMode.Dynamics)
        drawLevelLabels(style, scale)
        if (mode == GraphMode.Equalizer && settings != null) {
            drawGainLabels(style, scale)
            if (settings.graphicEq.isOn) drawBands(style, scale, line, held)
        }
        if (caution != null) {
            val text = style.measurer.measure(caution, style.small)
            drawText(text, style.text, Offset(LABEL_GAP.toPx(), scale.height - text.size.height - 2.dp.toPx()))
        }
        if (heldLabel != null) drawHeldLabel(style, scale, held?.x(scale, settings?.bandDynamics) ?: 0f, heldLabel)
    }
}

private fun GraphHandle.x(
    scale: GraphScale,
    dynamics: BandDynamicsSettings?,
): Float {
    fun ofRange(
        number: Int,
        hz: (DynamicsRange) -> Float,
    ) = dynamics?.range(number)?.let { scale.x(hz(it).toDouble()) } ?: 0f
    return when (this) {
        is GraphHandle.EqBand -> scale.x(GraphicEqSettings.CENTERS_HZ[index].toDouble())
        is GraphHandle.LowEdge -> ofRange(range) { it.lowHz }
        is GraphHandle.HighEdge -> ofRange(range) { it.highHz }
        is GraphHandle.WholeRange -> ofRange(range, ::middleHz)
        is GraphHandle.Threshold -> ofRange(range, ::middleHz)
    }
}

private fun middleHz(range: DynamicsRange) = sqrt(range.lowHz * range.highHz)

private fun DrawScope.drawGrid(
    style: GraphStyle,
    scale: GraphScale,
) {
    val line = 1.dp.toPx()
    for (quarter in 0..QUARTERS) {
        val y = scale.height * quarter / QUARTERS
        // The one in the middle is where a gain changes nothing.
        val color = if (quarter == QUARTERS / 2) style.grid else style.grid.copy(alpha = 0.5f)
        drawLine(color, Offset(0f, y), Offset(scale.width, y), if (quarter == QUARTERS / 2) 1.5f * line else line)
    }
    var labelsEnd = Float.NEGATIVE_INFINITY
    FREQUENCY_LINES.forEach { (hz, label) ->
        val x = scale.x(hz.toDouble())
        drawLine(style.grid.copy(alpha = 0.5f), Offset(x, 0f), Offset(x, scale.height), line)
        val text = style.measurer.measure(label, style.small)
        val left = (x - text.size.width / 2).coerceIn(0f, (scale.width - text.size.width).coerceAtLeast(0f))
        // Large text leaves room for fewer.
        if (left > labelsEnd) {
            drawText(text, style.text, Offset(left, scale.height + 4.dp.toPx()))
            labelsEnd = left + text.size.width + 6.dp.toPx()
        }
    }
}

/** Filled, and with a thin line for its peaks. Everything else in the graph is a line or a flat area. */
private fun DrawScope.drawSpectrum(
    style: GraphStyle,
    scale: GraphScale,
    paths: GraphPaths,
    curves: GraphCurves,
    spectrum: GraphSpectrum,
    isComparable: Boolean,
) {
    // Both are before the effect, so this is what reaches the ranges and can be compared with their thresholds.
    val gainsDb = curves.gainsBeforeDynamicsDb.takeIf { isComparable }
    val levelsDb = spectrum.levelsDb
    val peaksDb = spectrum.peaksDb
    val levels = paths.levels.apply { rewind() }
    val peaks = paths.peaks.apply { rewind() }
    for (i in 0 until SpectrumPoints.count) {
        val x = scale.x(SpectrumPoints.frequenciesHz[i])
        val gainDb = gainsDb?.get(i) ?: 0f
        val levelY = scale.levelY(levelsDb[i] + gainDb)
        val peakY = scale.levelY(peaksDb[i] + gainDb)
        if (i == 0) {
            levels.moveTo(x, scale.height)
            peaks.moveTo(x, peakY)
        }
        levels.lineTo(x, levelY)
        peaks.lineTo(x, peakY)
    }
    levels.lineTo(scale.width, scale.height)
    levels.close()
    drawPath(levels, style.spectrum.copy(alpha = 0.35f))
    drawPath(peaks, style.spectrum.copy(alpha = 0.7f), style = Stroke(1.dp.toPx(), join = StrokeJoin.Round))
}

private fun DrawScope.drawCurve(
    style: GraphStyle,
    scale: GraphScale,
    path: Path,
    line: CurveLine,
    isFaint: Boolean,
) {
    path.rewind()
    for (i in 0 until SpectrumPoints.count) {
        val x = scale.x(SpectrumPoints.frequenciesHz[i])
        val y = scale.lineY(line.height(i)).coerceIn(0f, scale.height)
        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    drawPath(
        path = path,
        color = if (isFaint) style.curve.copy(alpha = 0.45f) else style.curve,
        style = Stroke(3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
    )
}

/** The points on the curve that can be dragged. */
private fun DrawScope.drawBands(
    style: GraphStyle,
    scale: GraphScale,
    line: CurveLine,
    held: GraphHandle?,
) {
    GraphicEqSettings.CENTERS_HZ.forEachIndexed { band, hz ->
        val height = line.height(SpectrumPoints.nearest(hz.toDouble()))
        val center = Offset(scale.x(hz.toDouble()), scale.lineY(height).coerceIn(0f, scale.height))
        val radius = if ((held as? GraphHandle.EqBand)?.index == band) 10.dp else 7.dp
        drawCircle(style.background, radius.toPx() + 2.dp.toPx(), center)
        drawCircle(style.curve, radius.toPx(), center)
    }
}

/**
 * Each range as a column with its name or number, its threshold as a line with the knee around it, and its level now as a bar.
 * The stronger part of the bar is what the range holds back: it begins with the knee and has its full strength where that ends.
 * A range that is off is only outlined, and dashed.
 */
private fun DrawScope.drawRanges(
    style: GraphStyle,
    scale: GraphScale,
    dynamics: BandDynamicsSettings,
    isActive: Boolean,
    /** Of each range, or empty if they can't be compared with the thresholds. */
    levelsDb: FloatArray,
) = dynamics.ranges.forEachIndexed { index, range ->
    val left = scale.x(range.lowHz.toDouble())
    val width = scale.x(range.highHz.toDouble()) - left
    if (range.isOn) {
        drawRange(style, scale, range.dynamics, left, width, isActive, levelsDb.getOrNull(index))
    } else {
        drawRangeThatIsOff(style, scale, range.dynamics, left, width, isActive)
    }
    if (isActive) {
        val color = if (range.isOn) style.range else style.text
        val label = rangeLabel(style, range, width)
        drawText(label, color, Offset(left + (width - label.size.width) / 2, 2.dp.toPx()))
    }
}

/** The name, smaller if that makes it fit, or the number where there is no room for it. */
private fun DrawScope.rangeLabel(
    style: GraphStyle,
    range: DynamicsRange,
    width: Float,
): TextLayoutResult {
    val room = width - 2 * LABEL_GAP.toPx()
    return range.name?.let { name ->
        listOf(style.strong, style.small)
            .map { style.measurer.measure(name, it, softWrap = false) }
            .find { it.size.width <= room }
    } ?: style.measurer.measure(range.number.toString(), style.strong)
}

private fun DrawScope.drawRange(
    style: GraphStyle,
    scale: GraphScale,
    dynamics: RangeDynamics,
    left: Float,
    width: Float,
    isActive: Boolean,
    levelDb: Float?,
) {
    val thresholdY = scale.levelY(dynamics.thresholdDb)
    drawRect(style.range.copy(alpha = if (isActive) 0.16f else 0.08f), Offset(left, 0f), Size(width, scale.height))
    val kneeStartY = scale.levelY(dynamics.kneeStartDb)
    val kneeEndY = scale.levelY(dynamics.kneeEndDb)
    if (levelDb != null) {
        val levelY = scale.levelY(levelDb).coerceIn(0f, scale.height)
        drawRect(style.range.copy(alpha = 0.2f), Offset(left, levelY), Size(width, scale.height - levelY))
        if (levelY < kneeStartY) {
            val held = style.range.copy(alpha = 0.45f)
            val from = Offset(left, levelY)
            val size = Size(width, kneeStartY.coerceAtMost(scale.height) - levelY)
            if (dynamics.kneeDb == 0f) {
                drawRect(held, from, size)
            } else {
                drawRect(Brush.verticalGradient(listOf(held, held.copy(alpha = 0f)), kneeEndY, kneeStartY), from, size)
            }
        }
    }
    if (dynamics.kneeDb > 0) drawKnee(style, scale, left, width, kneeEndY, kneeStartY, isActive)
    val line = if (isActive) 3.dp.toPx() else 2.dp.toPx()
    drawLine(style.range, Offset(left, thresholdY), Offset(left + width, thresholdY), line)
    if (isActive) {
        listOf(left, left + width).forEach { x ->
            drawLine(style.range.copy(alpha = 0.6f), Offset(x, 0f), Offset(x, scale.height), 1.dp.toPx())
            drawGrip(style, Offset(x, scale.height / 2), Size(4.dp.toPx(), 28.dp.toPx()))
        }
        drawGrip(style, Offset(left + width / 2, thresholdY), Size(28.dp.toPx().coerceAtMost(width), 8.dp.toPx()))
    }
}

/** A band around the threshold, with a thin line where it begins and where it ends unless that is beyond the graph. */
private fun DrawScope.drawKnee(
    style: GraphStyle,
    scale: GraphScale,
    left: Float,
    width: Float,
    top: Float,
    bottom: Float,
    isActive: Boolean,
) {
    val shownTop = top.coerceAtLeast(0f)
    val shownBottom = bottom.coerceAtMost(scale.height)
    val fill = style.range.copy(alpha = if (isActive) 0.16f else 0.08f)
    drawRect(fill, Offset(left, shownTop), Size(width, shownBottom - shownTop))
    listOf(top, bottom).filter { it in 0f..scale.height }.forEach { y ->
        val color = style.range.copy(alpha = if (isActive) 0.8f else 0.5f)
        drawLine(color, Offset(left, y), Offset(left + width, y), 1.dp.toPx())
    }
}

private fun DrawScope.drawRangeThatIsOff(
    style: GraphStyle,
    scale: GraphScale,
    dynamics: RangeDynamics,
    left: Float,
    width: Float,
    isActive: Boolean,
) {
    val color = style.text.copy(alpha = if (isActive) 0.7f else 0.4f)
    val dash = 4.dp.toPx()
    val dashes = PathEffect.dashPathEffect(floatArrayOf(dash, dash))
    val thresholdY = scale.levelY(dynamics.thresholdDb)
    listOf(
        Offset(left, 0f) to Offset(left, scale.height),
        Offset(left + width, 0f) to Offset(left + width, scale.height),
        Offset(left, thresholdY) to Offset(left + width, thresholdY),
    ).forEach { (from, to) -> drawLine(color, from, to, 1.dp.toPx(), pathEffect = dashes) }
}

private fun DrawScope.drawGrip(
    style: GraphStyle,
    center: Offset,
    size: Size,
) = drawRoundRect(
    color = style.range,
    topLeft = Offset(center.x - size.width / 2, center.y - size.height / 2),
    size = size,
    cornerRadius = CornerRadius(size.minDimension / 2),
)

/** Dashed, as it is for all frequencies and no range of its own. */
private fun DrawScope.drawLimiter(
    style: GraphStyle,
    scale: GraphScale,
    thresholdDb: Float,
) {
    val y = scale.levelY(thresholdDb)
    val dash = 6.dp.toPx()
    drawLine(
        color = style.limiter.copy(alpha = 0.7f),
        start = Offset(0f, y),
        end = Offset(scale.width, y),
        strokeWidth = 1.5f.dp.toPx(),
        pathEffect = PathEffect.dashPathEffect(floatArrayOf(dash, dash)),
    )
    val label = style.measurer.measure(style.limiterLabel, style.small)
    val below = y + 2.dp.toPx()
    val top = if (below + label.size.height > scale.height) y - label.size.height else below
    drawText(label, style.text, Offset((scale.width - label.size.width) / 2, top))
}

/** On the left of the plot, each at its line. The unit is inside, where there is room for it. */
private fun DrawScope.drawLevelLabels(
    style: GraphStyle,
    scale: GraphScale,
) {
    for (quarter in 0..QUARTERS) {
        val label = (GraphScale.LOWEST_LEVEL_DB.toInt() * quarter / QUARTERS).toString()
        val text = style.measurer.measure(label, style.small)
        val y = scale.height * quarter / QUARTERS - text.size.height / 2
        drawText(text, style.text, Offset(-LABEL_GAP.toPx() - text.size.width, y))
    }
    drawText(style.measurer.measure(style.levelUnit, style.small), style.text, Offset(LABEL_GAP.toPx(), 0f))
}

/** The same on the right, in the color of the curve that they are for. */
private fun DrawScope.drawGainLabels(
    style: GraphStyle,
    scale: GraphScale,
) {
    for (quarter in 0..QUARTERS) {
        val label = style.gainLabel(scale.gainSpanDb * (1 - 2f * quarter / QUARTERS))
        val text = style.measurer.measure(label, style.small)
        val y = scale.height * quarter / QUARTERS - text.size.height / 2
        drawText(text, style.curve, Offset(scale.width + LABEL_GAP.toPx(), y))
    }
    val unit = style.measurer.measure(style.gainUnit, style.small)
    drawText(unit, style.curve, Offset(scale.width - LABEL_GAP.toPx() - unit.size.width, 0f))
}

private fun DrawScope.drawHeldLabel(
    style: GraphStyle,
    scale: GraphScale,
    x: Float,
    label: String,
) {
    val text = style.measurer.measure(label, style.strong)
    val padding = 8.dp.toPx()
    val size = Size(text.size.width + 2 * padding, text.size.height + padding)
    val left = (x - size.width / 2).coerceIn(0f, (scale.width - size.width).coerceAtLeast(0f))
    drawRoundRect(style.labelBackground, Offset(left, 0f), size, CornerRadius(size.height / 2))
    drawText(text, style.labelText, Offset(left + padding, padding / 2))
}

private const val QUARTERS = 4
private val LABEL_GAP = 4.dp

private val FREQUENCY_LINES =
    listOf(20 to "20", 50 to "50", 100 to "100", 200 to "200", 500 to "500") +
        listOf(1_000 to "1k", 2_000 to "2k", 5_000 to "5k", 10_000 to "10k", 20_000 to "20k")
