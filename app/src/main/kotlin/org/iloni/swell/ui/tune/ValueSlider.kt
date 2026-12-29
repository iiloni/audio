package org.iloni.swell.ui.tune

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import org.iloni.swell.R
import kotlin.math.abs

/**
 * One value: its name, and its number between two buttons that change it step by step, above a slider. The number can be tapped
 * to type another.
 *
 * [onChange] is called all through a drag and while a button is held, and [onDone] at its end. [description] names the value on
 * its own, where [label] is only clear from what is around it. [supportingText] is for something current, such as the output
 * that the value is for. What explains the value belongs in the [HelpDialog] of its card.
 *
 * Screen readers have all of it in the slider, so that they do not come across every value several times.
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
) = ValueControl(description, supportingText, value, spec, onChange, onDone, enabled, isRow = false, modifier) {
    Column {
        Text(label, Modifier.semantics { hideFromAccessibility() }, style = MaterialTheme.typography.bodyLarge)
        if (supportingText != null) {
            Text(
                text = supportingText,
                modifier = Modifier.semantics { hideFromAccessibility() },
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

/** [ValueSlider] in a single row, for a list of short names with the same unit. Where that is too narrow, it has two. */
@Composable
fun ValueSliderRow(
    label: String,
    value: Float,
    spec: ValueSpec,
    onChange: (Float) -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) = ValueControl(label, null, value, spec, onChange, onDone, enabled, isRow = true, modifier) {
    Text(label, Modifier.semantics { hideFromAccessibility() }, style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun ValueControl(
    description: String,
    supportingText: String?,
    value: Float,
    spec: ValueSpec,
    onChange: (Float) -> Unit,
    onDone: () -> Unit,
    enabled: Boolean,
    isRow: Boolean,
    modifier: Modifier = Modifier,
    label: @Composable () -> Unit,
) {
    var isTyping by rememberSaveable { mutableStateOf(false) }
    val alpha = Modifier.alpha(if (enabled) 1f else DISABLED_ALPHA)
    ControlLayout(
        isRow = isRow,
        label = { Column(alpha.padding(vertical = 4.dp)) { label() } },
        stepper = {
            ValueStepper(
                value = value,
                spec = spec,
                onChange = onChange,
                onDone = onDone,
                onType = { isTyping = true },
                enabled = enabled,
                hasUnit = !isRow,
                modifier = alpha,
            )
        },
        slider = {
            BareSlider(
                description = listOfNotNull(description, supportingText).joinToString(". "),
                value = value,
                spec = spec,
                enabled = enabled,
                onChange = onChange,
                onDone = onDone,
                onType = { isTyping = true },
            )
        },
        modifier = modifier.fillMaxWidth(),
    )
    if (isTyping) {
        ValueDialog(description, value, spec, onDismiss = { isTyping = false }) {
            isTyping = false
            onChange(it)
            onDone()
        }
    }
}

/** With [isRow] all in one row, if that leaves enough for the [slider]. Otherwise the slider is below the other two. */
@Composable
private fun ControlLayout(
    isRow: Boolean,
    label: @Composable () -> Unit,
    stepper: @Composable () -> Unit,
    slider: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) = Layout(contents = listOf(label, stepper, slider), modifier = modifier) { (labels, steppers, sliders), constraints ->
    val width = constraints.maxWidth
    val gap = 8.dp.roundToPx()
    val stepperPlaced = steppers.single().measure(Constraints(maxWidth = width))
    val beside = (width - stepperPlaced.width - gap).coerceAtLeast(0)
    val name = labels.single()
    // As wide in all rows, for their sliders to be below each other.
    val nameInRow = maxOf((NAME_WIDTH * fontScale).roundToPx(), name.maxIntrinsicWidth(Constraints.Infinity))
    val sliderInRow = beside - nameInRow - gap
    // With large text not all rows are in view at once anyway, so a longer slider is worth more there.
    if (isRow && sliderInRow >= (SHORTEST_SLIDER * fontScale.coerceAtLeast(1f)).roundToPx()) {
        val namePlaced = name.measure(Constraints(maxWidth = nameInRow))
        val sliderPlaced = sliders.single().measure(Constraints.fixedWidth(sliderInRow))
        val placed = listOf(namePlaced, sliderPlaced, stepperPlaced)
        val height = placed.maxOf { it.height }
        val starts = listOf(0, nameInRow + gap, width - stepperPlaced.width)
        layout(width, height) {
            placed.zip(starts) { part, x -> part.placeRelative(x, (height - part.height) / 2) }
        }
    } else {
        // Large text can leave too little beside the buttons for a word.
        val isBeside = name.minIntrinsicWidth(Constraints.Infinity) <= beside
        val namePlaced = name.measure(Constraints(maxWidth = if (isBeside) beside else width))
        val sliderPlaced = sliders.single().measure(Constraints.fixedWidth(width))
        val stepperTop = if (isBeside) 0 else namePlaced.height
        val head = if (isBeside) maxOf(namePlaced.height, stepperPlaced.height) else stepperTop + stepperPlaced.height
        layout(width, head + sliderPlaced.height) {
            namePlaced.placeRelative(0, if (isBeside) (head - namePlaced.height) / 2 else 0)
            val y = if (isBeside) (head - stepperPlaced.height) / 2 else stepperTop
            stepperPlaced.placeRelative(width - stepperPlaced.width, y)
            sliderPlaced.placeRelative(0, head)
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
    onType: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val fraction = spec.fractionOf(value)
    val text = spec.unit.format(value)
    val state = remember { SliderState(fraction) }
    state.value = fraction
    var heldFrom by remember { mutableStateOf<Float?>(null) }
    val enterValue = stringResource(R.string.value_enter)
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl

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
        // Material's own would say a percentage, and its keys and actions move in steps that do not fit the value.
        modifier =
            modifier
                .onPreviewKeyEvent { event ->
                    val isUp =
                        when (event.key) {
                            Key.DirectionUp -> true
                            Key.DirectionDown -> false
                            Key.DirectionRight -> !isRtl
                            Key.DirectionLeft -> isRtl
                            else -> return@onPreviewKeyEvent false
                        }
                    if (!enabled) return@onPreviewKeyEvent false
                    if (event.type == KeyEventType.KeyDown) moveTo(spec.next(value, isUp)) else onDone()
                    true
                }.clearAndSetSemantics {
                    contentDescription = description
                    stateDescription = text
                    progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f, spec.stepCount - 1)
                    if (enabled) {
                        setProgress { target ->
                            val direct = spec.valueAt(target)
                            val isStep = direct == value || abs(target - fraction) * spec.stepCount < ABOUT_ONE_STEP
                            moveTo(if (isStep) spec.next(value, isUp = target > fraction) else direct)
                            onDone()
                            true
                        }
                        onClick(enterValue) {
                            onType()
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

private const val ABOUT_ONE_STEP = 1.1f

/** Of what [ValueSliderRow] is for, such as "500 Hz", in text of the usual size. */
private val NAME_WIDTH = 52.dp

/** With less than this, a slider in a row has too little way to go. */
private val SHORTEST_SLIDER = 72.dp
