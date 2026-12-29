package org.iloni.audio.ui.tune

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SliderState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import org.iloni.audio.R

/**
 * One value: its name and number, which can be tapped to type another, above a slider.
 *
 * [onChange] is called all through a drag and [onDone] at its end. [description] names the value on its own, where [label] is
 * only clear from what is around it. [supportingText] is for something current, such as the output that the value is for. What
 * explains the value belongs in the [HelpDialog] of its card.
 */
@Composable
fun ValueSlider(
    label: String,
    value: Float,
    spec: ValueSpec,
    onChange: (Float) -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
    description: String = label,
    supportingText: String? = null,
    enabled: Boolean = true,
) {
    var isTyping by rememberSaveable { mutableStateOf(false) }
    val text = spec.unit.format(value)
    val spoken = listOfNotNull(description, supportingText).joinToString(". ")
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.small)
                    .clickable(
                        enabled = enabled,
                        onClickLabel = stringResource(R.string.value_enter),
                        role = Role.Button,
                    ) { isTyping = true }
                    .semantics {
                        // It takes the place of the texts in this row.
                        contentDescription = spoken
                        stateDescription = text
                    }.heightIn(min = 48.dp)
                    .alpha(if (enabled) 1f else DISABLED_ALPHA),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.bodyLarge)
                if (supportingText != null) {
                    Text(
                        text = supportingText,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            Text(text, style = MaterialTheme.typography.titleMedium)
        }
        BareSlider(description, value, spec, enabled, onChange, onDone)
    }
    if (isTyping) {
        ValueDialog(description, value, spec, onDismiss = { isTyping = false }) {
            isTyping = false
            onChange(it)
            onDone()
        }
    }
}

/** [ValueSlider] in a single row, for a list of short names. */
@Composable
fun ValueSliderRow(
    label: String,
    value: Float,
    spec: ValueSpec,
    onChange: (Float) -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    var isTyping by rememberSaveable { mutableStateOf(false) }
    val text = spec.unit.format(value)
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val alpha = if (enabled) 1f else DISABLED_ALPHA
        Text(
            text = label,
            // The slider has the name too.
            modifier = Modifier.widthIn(min = 52.dp).alpha(alpha).clearAndSetSemantics {},
            style = MaterialTheme.typography.bodyMedium,
        )
        BareSlider(label, value, spec, enabled, onChange, onDone, Modifier.weight(1f))
        Text(
            text = text,
            modifier =
                Modifier
                    .clip(MaterialTheme.shapes.small)
                    .clickable(
                        enabled = enabled,
                        onClickLabel = stringResource(R.string.value_enter),
                        role = Role.Button,
                    ) { isTyping = true }
                    .semantics {
                        contentDescription = label
                        stateDescription = text
                    }.heightIn(min = 48.dp)
                    .widthIn(min = 72.dp)
                    .padding(vertical = 14.dp)
                    .alpha(alpha),
            textAlign = TextAlign.End,
            style = MaterialTheme.typography.labelLarge,
        )
    }
    if (isTyping) {
        ValueDialog(label, value, spec, onDismiss = { isTyping = false }) {
            isTyping = false
            onChange(it)
            onDone()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BareSlider(
    description: String,
    value: Float,
    spec: ValueSpec,
    enabled: Boolean,
    onChange: (Float) -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val fraction = spec.fractionOf(value)
    val text = spec.unit.format(value)
    val state = remember { SliderState(fraction) }
    state.value = fraction
    var heldFrom by remember { mutableStateOf<Float?>(null) }

    fun moveTo(target: Float) {
        if (target != value) onChange(target)
    }
    Slider(
        state = state,
        onValueChange = {
            val start = heldFrom ?: value.also { now -> heldFrom = now }
            moveTo(spec.roundInDrag(spec.valueAt(it), start))
        },
        onValueChangeFinished = {
            heldFrom = null
            onDone()
        },
        enabled = enabled,
        // Material's own would say a percentage, and move in steps that do not fit the value.
        modifier =
            modifier.clearAndSetSemantics {
                contentDescription = description
                stateDescription = text
                progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f, spec.stepCount - 1)
                if (enabled) {
                    setProgress { target ->
                        val direct = spec.valueAt(target)
                        moveTo(if (direct == value) spec.next(value, isUp = target > fraction) else direct)
                        onDone()
                        true
                    }
                } else {
                    disabled()
                }
            },
        track = {
            // A value with a middle fills the track from there.
            if (spec.range.start == -spec.range.endInclusive) {
                SliderDefaults.CenteredTrack(it, enabled = enabled)
            } else {
                SliderDefaults.Track(it, enabled = enabled)
            }
        },
    )
}

/** Material's for content that is off. */
internal const val DISABLED_ALPHA = 0.38f
