package org.iloni.swell.ui.tune

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.iloni.swell.R
import org.iloni.swell.visualizer.SpectrumFrame

/** The graph or the soundstage, and below it the switch between what they show and how wide they are. */
@Composable
internal fun GraphSection(
    state: TuneState,
    actions: TuneActions,
    line: CurveLine,
    stage: Soundstage,
    mode: GraphMode,
    onModeChange: (GraphMode) -> Unit,
    isSpectrumOn: Boolean,
    onTurnSpectrumOn: () -> Unit,
    frame: () -> SpectrumFrame?,
    spectrumDelay: SpectrumDelay?,
    isSettingDelay: Boolean,
    onSettingDelayChange: (isOpen: Boolean) -> Unit,
    arrangement: TuneArrangement,
    isGraphWide: Boolean,
    onGraphWideChange: (isWide: Boolean) -> Unit,
    spanDb: Int,
    onSpanChange: (spanDb: Int) -> Unit,
    modifier: Modifier = Modifier,
) = Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
    val editable = state as? TuneState.Editable
    val heard = editable?.takeUnless { it.isBypassed }
    val height = arrangement.graphHeight
    val place = (if (height == null) Modifier.weight(1f) else Modifier.height(height)).fillMaxWidth()
    val offer = onTurnSpectrumOn.takeUnless { isSpectrumOn }
    if (mode == GraphMode.Soundstage) {
        SoundstageView(heard?.settings.stageImage(), stage, frame, place, onTurnSpectrumOn = offer)
    } else {
        FrequencyGraph(
            settings = heard?.settings,
            plan = heard?.plan,
            profileKey = editable?.profileKey,
            line = line,
            mode = mode,
            spanDb = spanDb,
            onSpanChange = onSpanChange,
            frame = frame,
            actions = actions,
            modifier = place,
            canGrabAnywhere = arrangement.graphStays,
            onTurnSpectrumOn = offer,
        )
    }
    val hasToggle = canChooseLayout(LocalWindowInfo.current.containerDpSize.width)
    // Without a row there is no place for the delay either: it is not worth the height.
    if (arrangement.hasModeSwitch && (editable != null || hasToggle)) {
        Box {
            GraphControls(
                mode = mode.takeIf { editable != null },
                onModeChange = onModeChange,
                buttons = listOfNotNull(spectrumDelay, hasToggle.takeIf { it }).size,
            ) {
                if (spectrumDelay != null) SpectrumDelayButton(onClick = { onSettingDelayChange(true) })
                if (hasToggle) GraphWidthToggle(isGraphWide, onGraphWideChange)
            }
            if (spectrumDelay != null) {
                SpectrumDelayWindow(
                    isOpen = isSettingDelay,
                    delay = spectrumDelay,
                    isBeside = arrangement.isSideBySide,
                    onDismissRequest = { onSettingDelayChange(false) },
                )
            }
        }
    }
}

/**
 * The switch of the mode, and the [buttons] that [content] has at the end of its line. Where the names don't fit beside those,
 * the switch has a line of its own, and where they don't fit there either, as with large text, it has icons.
 *
 * @param mode null for no switch
 */
@Composable
private fun GraphControls(
    mode: GraphMode?,
    onModeChange: (GraphMode) -> Unit,
    buttons: Int,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) = BoxWithConstraints(modifier.fillMaxWidth()) {
    val labels = rememberSwitchLabels()
    val beside = maxWidth - (BUTTON + CONTROLS_GAP) * buttons
    val besideSize = labels.sizeFor(beside)
    val size = besideSize ?: labels.sizeFor(maxWidth)
    val isOneLine = mode == null || besideSize != null || (size == null && beside >= BUTTON * GraphMode.entries.size)
    val switch: @Composable (Modifier) -> Unit = {
        if (mode != null) ModeSwitch(mode, onModeChange, labels, size, it.widthIn(max = WIDEST_SWITCH).fillMaxWidth())
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (!isOneLine) switch(Modifier)
        Row(
            horizontalArrangement = Arrangement.spacedBy(CONTROLS_GAP),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f)) { if (isOneLine) switch(Modifier) }
            content()
        }
    }
}

/** The names of the modes, which all have the same size. */
private class SwitchLabels(
    val texts: List<String>,
    private val style: TextStyle,
    private val measurer: TextMeasurer,
    private val density: Density,
) {
    /** The largest that fits a switch this [width], if any does. */
    fun sizeFor(width: Dp): TextUnit? {
        val between = ButtonGroupDefaults.ConnectedSpaceBetween * (texts.size - 1)
        val room = minOf(width, WIDEST_SWITCH) - between - LABEL_PADDING * 2 * texts.size
        return LABEL_SIZES.find { size -> texts.indices.map { widthOf(it, size) }.reduce(Dp::plus) <= room }
    }

    fun widthOf(
        index: Int,
        size: TextUnit,
    ): Dp =
        with(density) {
            measurer
                .measure(texts[index], style.copy(fontSize = size), maxLines = 1)
                .size.width
                .toDp()
        }
}

@Composable
private fun rememberSwitchLabels(): SwitchLabels {
    val texts = GraphMode.entries.map { stringResource(it.label) }
    val style = MaterialTheme.typography.labelLarge
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    return remember(texts, style, measurer, density) { SwitchLabels(texts, style, measurer, density) }
}

/** A connected button group, in which one is always chosen. It has icons without a [labelSize]. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ModeSwitch(
    mode: GraphMode,
    onChange: (GraphMode) -> Unit,
    labels: SwitchLabels,
    labelSize: TextUnit?,
    modifier: Modifier = Modifier,
) = Row(
    modifier = modifier.selectableGroup(),
    horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
) {
    GraphMode.entries.forEachIndexed { index, option ->
        // By the length of its name, or the longest would need smaller text for all.
        val share = if (labelSize == null) 1f else (labels.widthOf(index, labelSize) + LABEL_PADDING * 2).value
        ToggleButton(
            checked = option == mode,
            onCheckedChange = { onChange(option) },
            modifier = Modifier.weight(share).semantics { role = Role.RadioButton },
            shapes =
                when (index) {
                    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    GraphMode.entries.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                },
            colors =
                ToggleButtonDefaults.colors(
                    checkedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                    checkedContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                ),
            contentPadding = PaddingValues(horizontal = 0.dp),
        ) {
            if (labelSize == null) {
                Icon(painterResource(option.icon), contentDescription = labels.texts[index])
            } else {
                Text(labels.texts[index], fontSize = labelSize, maxLines = 1, softWrap = false)
            }
        }
    }
}

@get:StringRes
private val GraphMode.label
    get() =
        when (this) {
            GraphMode.Equalizer -> R.string.graph_equalizer
            GraphMode.Dynamics -> R.string.graph_dynamics
            GraphMode.Soundstage -> R.string.graph_soundstage
        }

@get:DrawableRes
private val GraphMode.icon
    get() =
        when (this) {
            GraphMode.Equalizer -> R.drawable.ic_graph_equalizer
            GraphMode.Dynamics -> R.drawable.ic_graph_dynamics
            GraphMode.Soundstage -> R.drawable.ic_graph_soundstage
        }

/** Lays out Tune in the other way, which its icon shows. For windows that have two. */
@Composable
private fun GraphWidthToggle(
    isWide: Boolean,
    onChange: (isWide: Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    IconToggleButton(
        checked = isWide,
        onCheckedChange = onChange,
        modifier = modifier.size(BUTTON),
        colors =
            IconButtonDefaults.iconToggleButtonColors(
                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                checkedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            ),
    ) {
        Icon(
            painter = painterResource(if (isWide) R.drawable.ic_graph_beside else R.drawable.ic_graph_wide),
            contentDescription = stringResource(R.string.graph_full_width),
        )
    }
}

private val WIDEST_SWITCH = 400.dp
private val BUTTON = 48.dp
private val CONTROLS_GAP = 8.dp

/** On either side of a name. */
private val LABEL_PADDING = 6.dp
private val LABEL_SIZES = listOf(14.sp, 13.sp, 12.sp, 11.sp)
