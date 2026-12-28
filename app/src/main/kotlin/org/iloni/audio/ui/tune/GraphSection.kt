package org.iloni.audio.ui.tune

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.iloni.audio.R
import org.iloni.audio.visualizer.SpectrumFrame
import org.iloni.audio.visualizer.SpectrumScaling
import org.iloni.audio.visualizer.SpectrumTap

/**
 * The graph, what a finger changes in it, and in words what it shows.
 *
 * @param graphHeight null for all the height that the rest leaves
 */
@Composable
internal fun GraphSection(
    state: TuneState,
    actions: TuneActions,
    mode: GraphMode,
    onModeChange: (GraphMode) -> Unit,
    isSpectrumOn: Boolean,
    onTurnSpectrumOn: () -> Unit,
    frame: () -> SpectrumFrame?,
    canGrabAnywhere: Boolean,
    graphHeight: Dp?,
    modifier: Modifier = Modifier,
) = Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
    val editable = state as? TuneState.Editable
    FrequencyGraph(
        settings = editable?.settings,
        plan = editable?.plan,
        mode = mode,
        frame = frame,
        actions = actions,
        modifier = (if (graphHeight == null) Modifier.weight(1f) else Modifier.height(graphHeight)).fillMaxWidth(),
        canGrabAnywhere = canGrabAnywhere,
    )
    if (editable != null) {
        ModeSwitch(mode, onModeChange)
        DragHint(editable, mode, actions)
    }
    if (isSpectrumOn) {
        SpectrumNote(frame)
    } else {
        TextButton(onClick = onTurnSpectrumOn) { Text(stringResource(R.string.spectrum_offer)) }
    }
}

@Composable
private fun ModeSwitch(
    mode: GraphMode,
    onChange: (GraphMode) -> Unit,
) {
    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
        GraphMode.entries.forEachIndexed { index, option ->
            SegmentedButton(
                selected = option == mode,
                onClick = { onChange(option) },
                shape = SegmentedButtonDefaults.itemShape(index, GraphMode.entries.size),
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(
                    stringResource(
                        when (option) {
                            GraphMode.Equalizer -> R.string.graph_equalizer
                            GraphMode.Dynamics -> R.string.graph_dynamics
                        },
                    ),
                )
            }
        }
    }
}

/** How to drag, or why there is nothing to drag and what helps. */
@Composable
private fun DragHint(
    state: TuneState.Editable,
    mode: GraphMode,
    actions: TuneActions,
) {
    val dynamics = state.settings.bandDynamics
    when {
        mode == GraphMode.Equalizer && !state.settings.graphicEq.isOn -> {
            Hint(R.string.graph_equalizer_off, R.string.turn_on) {
                actions.set { it.copy(graphicEq = it.graphicEq.copy(isOn = true)) }
            }
        }

        mode == GraphMode.Equalizer -> {
            Hint(R.string.graph_drag_equalizer)
        }

        !dynamics.isOn -> {
            Hint(R.string.graph_dynamics_off, R.string.turn_on) {
                actions.set { it.copy(bandDynamics = it.bandDynamics.copy(isOn = true)) }
            }
        }

        dynamics.ranges.isEmpty() -> {
            Hint(R.string.graph_no_ranges, R.string.range_add.takeIf { state.limits.mbcBands > 0 }) {
                actions.set { it.copy(bandDynamics = it.bandDynamics.withNewRange(state.limits) ?: it.bandDynamics) }
            }
        }

        else -> {
            Hint(R.string.graph_drag_dynamics)
        }
    }
}

@Composable
private fun Hint(
    text: Int,
    action: Int? = null,
    onAction: () -> Unit = {},
) = Row(
    modifier = Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.spacedBy(8.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    SmallText(stringResource(text), Modifier.weight(1f))
    if (action != null) TextButton(onClick = onAction) { Text(stringResource(action)) }
}

/** Which sound the spectrum is of. Its level can mean different things, and is easily misread. */
@Composable
private fun SpectrumNote(frame: () -> SpectrumFrame?) {
    // Changes far less often than the frames do.
    val note by remember(frame) {
        derivedStateOf {
            frame()?.let {
                when {
                    it.scaling == SpectrumScaling.Normalized -> R.string.spectrum_normalized
                    it.tap == SpectrumTap.Player -> R.string.spectrum_player
                    it.tap == SpectrumTap.MixBeforeEffect -> R.string.spectrum_mix
                    else -> R.string.spectrum_output
                }
            }
        }
    }
    note?.let { SmallText(stringResource(it)) }
}

@Composable
private fun SmallText(
    text: String,
    modifier: Modifier = Modifier,
) = Text(
    text = text,
    modifier = modifier,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    style = MaterialTheme.typography.bodySmall,
)
