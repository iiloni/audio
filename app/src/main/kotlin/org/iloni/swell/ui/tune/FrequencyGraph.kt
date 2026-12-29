package org.iloni.swell.ui.tune

import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import org.iloni.swell.R
import org.iloni.swell.data.GraphSpan
import org.iloni.swell.dsp.GraphicEqSettings
import org.iloni.swell.dsp.ProcessingPlan
import org.iloni.swell.dsp.ProcessingSettings
import org.iloni.swell.dsp.equalizerGainDb
import org.iloni.swell.dsp.gainBeforeDynamicsDb
import org.iloni.swell.visualizer.BinPowers
import org.iloni.swell.visualizer.SpectrumFrame
import org.iloni.swell.visualizer.SpectrumPoints
import org.iloni.swell.visualizer.SpectrumScaling
import org.iloni.swell.visualizer.SpectrumTap

/** What the graph draws beside the spectrum, worked out once for each change and not for each frame. */
internal class GraphCurves(
    val settings: ProcessingSettings?,
    plan: ProcessingPlan?,
) {
    /** The equalizers together, at [SpectrumPoints.frequenciesHz]. */
    val gainsDb =
        FloatArray(SpectrumPoints.count) {
            settings?.equalizerGainDb(SpectrumPoints.frequenciesHz[it])?.toFloat() ?: 0f
        }

    /** [gainsDb] as parts of the [spanDb] that the graph has room for, up or down. */
    fun heights(spanDb: Int) = FloatArray(gainsDb.size) { gainsDb[it] / spanDb }

    /** What brings a level from before the effect to where Band Dynamics compares it with its thresholds. */
    val gainBeforeDynamicsDb: (Double) -> Float = { hz -> plan?.gainBeforeDynamicsDb(hz) ?: 0f }

    val gainsBeforeDynamicsDb =
        FloatArray(SpectrumPoints.count) { gainBeforeDynamicsDb(SpectrumPoints.frequenciesHz[it]) }

    private val ranges =
        settings
            ?.bandDynamics
            ?.takeIf { it.isOn }
            ?.ranges
            .orEmpty()

    /** The level of all sound in each range that is on, as it is compared with the range's threshold. */
    fun rangeLevelsDb(bins: BinPowers) =
        FloatArray(ranges.size) {
            val range = ranges[it]
            bins.levelDb(range.lowHz.toDouble(), range.highHz.toDouble(), gainBeforeDynamicsDb) +
                range.dynamics.preGainDb
        }

    fun hasSameEdges(other: GraphCurves) =
        ranges.size == other.ranges.size &&
            ranges.indices.all {
                ranges[it].lowHz == other.ranges[it].lowHz && ranges[it].highHz == other.ranges[it].highHz
            }
}

/**
 * The spectrum of what plays, behind the curve of all equalizers and the ranges of Band Dynamics, from 20 Hz to 20 kHz.
 *
 * In [mode] a finger drags the bands of the graphic equalizer up and down, or the ranges and their thresholds. All of that is
 * also in the cards, with every value, so for assistive technology this is a picture with a description.
 *
 * @param settings null while nothing is processed
 * @param line where the curve is drawn, on its way to that of [settings]
 * @param spanDb how many dB there is room for, up and down. A curve that goes further runs along the edge.
 * @param frame the latest capture. The graph moves towards it by itself, and a new one draws and does not recompose.
 * @param canGrabAnywhere whether a finger may go down anywhere above or below what it drags. Not if the graph scrolls with the
 * page, which could then not be scrolled there.
 * @param onTurnSpectrumOn offers the spectrum inside the graph. Null once it is there.
 */
@Composable
internal fun FrequencyGraph(
    settings: ProcessingSettings?,
    plan: ProcessingPlan?,
    profileKey: Any?,
    line: CurveLine,
    mode: GraphMode,
    spanDb: Int,
    onSpanChange: (spanDb: Int) -> Unit,
    frame: () -> SpectrumFrame?,
    actions: TuneActions,
    modifier: Modifier = Modifier,
    canGrabAnywhere: Boolean = true,
    onTurnSpectrumOn: (() -> Unit)? = null,
) {
    val curves = remember(settings, plan) { GraphCurves(settings, plan) }
    var held by remember { mutableStateOf<GraphHandle?>(null) }
    val heights = remember(curves, spanDb) { curves.heights(spanDb) }
    // Before this is drawn, so that the new curve is not seen for a moment first.
    SideEffect { line.aimAt(heights, profileKey) }
    val style = rememberGraphStyle()
    val spectrum = rememberGraphSpectrum(frame)
    val paths = remember { GraphPaths() }
    val label = held?.let { heldLabel(it, settings) }
    val sound = soundOf(frame)
    // Where the spectrum can't be compared with the thresholds, which its place in the graph would suggest.
    val caution = sound?.caution?.let { stringResource(it) }
    val description =
        listOfNotNull(
            graphDescription(settings, curves),
            sound?.let {
                stringResource(it.text)
            },
        ).joinToString(" ")
    val drags by rememberUpdatedState(
        GraphDrags(
            settings = settings,
            mode = mode,
            layout = { size -> style.layout(size, spanDb.toFloat()) },
            canGrabAnywhere = canGrabAnywhere,
            actions = actions,
            onHold = { held = it },
        ),
    )

    Box(
        modifier =
            modifier
                .clip(style.shape)
                .background(style.background)
                .semantics { contentDescription = description }
                .pointerInput(Unit) { detectGraphDrags { drags } },
        contentAlignment = Alignment.BottomCenter,
    ) {
        // Only with the numbers that it is about. A drag that is under way goes by the scale it began with.
        if (mode == GraphMode.Equalizer && settings != null) {
            SpanButton(spanDb, onSpanChange, style, isEnabled = held == null, Modifier.matchParentSize())
        }
        Canvas(Modifier.matchParentSize()) {
            spectrum.observe()
            val layout = style.layout(size, spanDb.toFloat())
            drawGraph(style, layout, paths, curves, line, mode, spectrum, held, label, caution)
        }
        if (onTurnSpectrumOn != null) SpectrumOffer(onTurnSpectrumOn, Modifier.padding(bottom = style.belowPlot))
    }
}

/**
 * What is behind the numbers for gains: a tap on them gives the graph another span. It can be touched a little beyond them, and
 * a drag that begins on it is the graph's.
 */
@Composable
private fun SpanButton(
    spanDb: Int,
    onChange: (spanDb: Int) -> Unit,
    style: GraphStyle,
    isEnabled: Boolean,
    modifier: Modifier = Modifier,
) {
    val interactions = remember { MutableInteractionSource() }
    val next = GraphSpan.after(spanDb)
    val name = stringResource(R.string.graph_span)
    val state = stringResource(R.string.graph_span_value, spanDb)
    Box(modifier, contentAlignment = Alignment.CenterEnd) {
        Box(
            Modifier
                .fillMaxHeight()
                .width(48.dp)
                .clickable(
                    interactionSource = interactions,
                    indication = null,
                    enabled = isEnabled,
                    onClickLabel = stringResource(R.string.graph_span_change, next),
                    role = Role.Button,
                ) { onChange(next) }
                .semantics {
                    contentDescription = name
                    stateDescription = state
                },
        )
        Box(
            Modifier
                .fillMaxHeight()
                .width(style.besidePlot)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .indication(interactions, ripple()),
        )
    }
}

/** Where the spectrum would be. A drag that begins on it is the graph's. */
@Composable
private fun SpectrumOffer(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) = AssistChip(
    onClick = onClick,
    label = { Text(stringResource(R.string.spectrum_offer)) },
    modifier = modifier,
    colors =
        AssistChipDefaults.assistChipColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            labelColor = MaterialTheme.colorScheme.onSurface,
        ),
    border = null,
)

/** Which sound the spectrum is of. Its level can mean different things, and is easily misread. */
private enum class SpectrumSound(
    @param:StringRes val text: Int,
    /** For the graph itself, if the levels can't be compared with the thresholds. */
    @param:StringRes val caution: Int? = null,
) {
    Player(R.string.spectrum_player),
    Mix(R.string.spectrum_mix),
    Output(R.string.spectrum_output, R.string.spectrum_output_caution),
    ShapeOnly(R.string.spectrum_normalized, R.string.spectrum_normalized_caution),
}

@Composable
private fun soundOf(frame: () -> SpectrumFrame?): SpectrumSound? {
    // Changes far less often than the frames do.
    val sound by remember(frame) {
        derivedStateOf {
            frame()?.let {
                when {
                    it.scaling == SpectrumScaling.Normalized -> SpectrumSound.ShapeOnly
                    it.tap == SpectrumTap.Player -> SpectrumSound.Player
                    it.tap == SpectrumTap.MixBeforeEffect -> SpectrumSound.Mix
                    else -> SpectrumSound.Output
                }
            }
        }
    }
    return sound
}

/** The numbers of what is held, as the finger hides it. */
@Composable
private fun heldLabel(
    handle: GraphHandle,
    settings: ProcessingSettings?,
): String? {
    val ranges = settings?.bandDynamics?.ranges ?: return null

    @Composable
    fun edges(index: Int) =
        ranges.getOrNull(index)?.let {
            stringResource(
                R.string.graph_range_value,
                ValueUnit.Frequency.format(it.lowHz),
                ValueUnit.Frequency.format(it.highHz),
            )
        }
    return when (handle) {
        is GraphHandle.EqBand -> {
            stringResource(
                R.string.graph_band_value,
                ValueUnit.Frequency.format(GraphicEqSettings.CENTERS_HZ[handle.index]),
                ValueUnit.Gain.format(settings.graphicEq.gainsDb[handle.index]),
            )
        }

        is GraphHandle.LowEdge -> {
            edges(handle.range)
        }

        is GraphHandle.HighEdge -> {
            edges(handle.range)
        }

        is GraphHandle.WholeRange -> {
            edges(handle.range)
        }

        is GraphHandle.Threshold -> {
            ranges.getOrNull(handle.range)?.let { ValueUnit.Level.format(it.dynamics.thresholdDb) }
        }
    }
}

@Composable
private fun graphDescription(
    settings: ProcessingSettings?,
    curves: GraphCurves,
): String {
    if (settings == null) return stringResource(R.string.graph_description_flat)
    val curve =
        stringResource(
            R.string.graph_description,
            ValueUnit.Gain.format(curves.gainsDb.min()),
            ValueUnit.Gain.format(curves.gainsDb.max()),
        )
    val ranges =
        settings.bandDynamics
            .takeIf { it.isOn }
            ?.ranges
            .orEmpty()
    if (ranges.isEmpty()) return curve
    val list =
        ranges.map {
            stringResource(
                R.string.graph_description_range,
                ValueUnit.Frequency.format(it.lowHz),
                ValueUnit.Frequency.format(it.highHz),
                ValueUnit.Level.format(it.dynamics.thresholdDb),
            )
        }
    return stringResource(R.string.graph_description_ranges, curve, list.joinToString())
}
