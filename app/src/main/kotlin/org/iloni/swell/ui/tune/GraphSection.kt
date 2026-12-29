package org.iloni.swell.ui.tune

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.iloni.swell.R
import org.iloni.swell.visualizer.SpectrumFrame

/** The graph, and below it what a finger changes in it and how wide it is. */
@Composable
internal fun GraphSection(
    state: TuneState,
    actions: TuneActions,
    line: CurveLine,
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
        modifier = (if (height == null) Modifier.weight(1f) else Modifier.height(height)).fillMaxWidth(),
        canGrabAnywhere = arrangement.graphStays,
        onTurnSpectrumOn = onTurnSpectrumOn.takeUnless { isSpectrumOn },
    )
    val hasToggle = canChooseLayout(LocalWindowInfo.current.containerDpSize.width)
    // Without a row there is no place for the delay either: it is not worth the height.
    if (arrangement.hasModeSwitch && (editable != null || hasToggle)) {
        Box {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    if (editable != null) {
                        ModeSwitch(mode, onModeChange, Modifier.widthIn(max = WIDEST_SWITCH).fillMaxWidth())
                    }
                }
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

/** A connected button group, in which one is always chosen. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ModeSwitch(
    mode: GraphMode,
    onChange: (GraphMode) -> Unit,
    modifier: Modifier = Modifier,
) = Row(
    modifier = modifier.selectableGroup(),
    horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
) {
    GraphMode.entries.forEach { option ->
        ToggleButton(
            checked = option == mode,
            onCheckedChange = { onChange(option) },
            modifier = Modifier.weight(1f).semantics { role = Role.RadioButton },
            shapes =
                when (option) {
                    GraphMode.Equalizer -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    GraphMode.Dynamics -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                },
            colors =
                ToggleButtonDefaults.colors(
                    checkedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                    checkedContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                ),
            contentPadding = PaddingValues(horizontal = 8.dp),
        ) {
            val style = LocalTextStyle.current
            Text(
                text =
                    stringResource(
                        when (option) {
                            GraphMode.Equalizer -> R.string.graph_equalizer
                            GraphMode.Dynamics -> R.string.graph_dynamics
                        },
                    ),
                // Beside the cards there is little room, and less with large text.
                autoSize = TextAutoSize.StepBased(minFontSize = SMALLEST_LABEL, maxFontSize = style.fontSize),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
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
        modifier = modifier.size(48.dp),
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
private val SMALLEST_LABEL = 11.sp
