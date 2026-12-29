package org.iloni.swell.ui.tune

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.iloni.swell.R

/**
 * The number of a value, which a tap types, between two buttons that take it a step down or up. A held button repeats, faster
 * and faster, as one change: [onDone] is called at its end.
 *
 * It is as wide for every value, so that no button moves away under the finger that holds it. Assistive technology has the
 * slider in its place.
 *
 * @param hasUnit false where the unit is clear from what is around it
 */
@Composable
internal fun ValueStepper(
    value: Float,
    spec: ValueSpec,
    onChange: (Float) -> Unit,
    onDone: () -> Unit,
    onType: () -> Unit,
    enabled: Boolean,
    hasUnit: Boolean,
    modifier: Modifier = Modifier,
) = Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
    @Composable
    fun button(isUp: Boolean) = StepButton(value, spec, isUp, onChange, onDone, enabled)
    val base = if (hasUnit) MaterialTheme.typography.titleMedium else MaterialTheme.typography.labelLarge
    val style = base.copy(fontFeatureSettings = "tnum")
    button(isUp = false)
    Box(
        modifier =
            Modifier
                .clip(MaterialTheme.shapes.small)
                .clickable(enabled = enabled, onClick = onType)
                .semantics { hideFromAccessibility() }
                .heightIn(min = 48.dp)
                .widthIn(min = maxOf(48.dp, widestOf(spec, style, hasUnit))),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = spec.textOf(value, hasUnit),
            modifier = Modifier.semantics { hideFromAccessibility() },
            textAlign = TextAlign.Center,
            maxLines = 1,
            style = style,
        )
    }
    button(isUp = true)
}

@Composable
private fun ValueSpec.textOf(
    value: Float,
    hasUnit: Boolean,
): String = if (hasUnit) unit.format(value) else unit.number(value, LocalConfiguration.current.locales[0])

/** The width of the longest number that [spec] can have. */
@Composable
private fun widestOf(
    spec: ValueSpec,
    style: TextStyle,
    hasUnit: Boolean,
): Dp {
    // The ends have the most digits, except for frequencies.
    val longest = listOf(spec.range.start, spec.range.endInclusive) + LONG_FREQUENCIES.filter { spec.isFrequency(it) }
    val texts = longest.map { spec.textOf(it, hasUnit) }
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    return remember(texts, style, density, measurer) {
        with(density) { texts.maxOf { measurer.measure(it, style, maxLines = 1).size.width }.toDp() }
    }
}

private fun ValueSpec.isFrequency(hz: Float) = unit == ValueUnit.Frequency && hz in range

private val LONG_FREQUENCIES = listOf(888f, 8_880f, 18_880f)

@Composable
private fun StepButton(
    value: Float,
    spec: ValueSpec,
    isUp: Boolean,
    onChange: (Float) -> Unit,
    onDone: () -> Unit,
    enabled: Boolean,
) {
    val steps by rememberUpdatedState(Steps(value, spec, isUp, onChange, onDone))
    val interactions = remember { MutableInteractionSource() }
    val name = stringResource(if (isUp) R.string.value_higher else R.string.value_lower)
    Box(
        modifier =
            Modifier
                .size(48.dp)
                .semantics {
                    contentDescription = name
                    hideFromAccessibility()
                }.indication(interactions, ripple(bounded = false, radius = 20.dp))
                .then(if (enabled) Modifier.pointerInput(Unit) { detectSteps(interactions) { steps } } else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(if (isUp) R.drawable.ic_add else R.drawable.ic_remove),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
        )
    }
}

/** What a button does, as it is when the finger goes down. */
private class Steps(
    private val value: Float,
    private val spec: ValueSpec,
    private val isUp: Boolean,
    private val onChange: (Float) -> Unit,
    private val onDone: () -> Unit,
) {
    /** Goes on from the last step, as the next can come before the screen has that. */
    private var at = value
    private var hasChanged = false

    fun step() {
        val next = spec.next(at, isUp)
        if (next == at) return
        at = next
        hasChanged = true
        onChange(next)
    }

    fun end() {
        if (hasChanged) onDone()
    }
}

/** A tap is one step, as soon as the finger is up. Until it holds, the page can still be scrolled from here. */
private suspend fun PointerInputScope.detectSteps(
    interactions: MutableInteractionSource,
    current: () -> Steps,
) = awaitEachGesture {
    val down = awaitFirstDown()
    val steps = current()
    val press = PressInteraction.Press(down.position)
    interactions.tryEmit(press)
    try {
        val isTap =
            try {
                withTimeout(HOLD_AFTER_MS) { waitForUpOrCancellation() }?.let {
                    it.consume()
                    true
                } ?: return@awaitEachGesture
            } catch (_: PointerEventTimeoutCancellationException) {
                false
            }
        steps.step()
        if (isTap) return@awaitEachGesture
        var wait = FIRST_WAIT_MS
        while (withTimeoutOrNull(wait.toLong()) { awaitUp(down.id) } == null) {
            // An event that came right after the wait was over has not been waited for.
            if (currentEvent.changes.none { it.id == down.id && it.pressed }) break
            steps.step()
            wait = (wait * SHORTER).coerceAtLeast(SHORTEST_WAIT_MS)
        }
    } finally {
        // Also when the button goes away, as with another profile.
        steps.end()
        interactions.tryEmit(PressInteraction.Release(press))
    }
}

/** Takes every move, or the page would scroll away with a finger that does not hold still. */
private suspend fun AwaitPointerEventScope.awaitUp(id: PointerId) {
    do {
        val changes = awaitPointerEvent().changes
        changes.forEach { it.consume() }
    } while (changes.any { it.id == id && it.pressed })
}

private const val HOLD_AFTER_MS = 400L

/** Between the first steps of a held button. Each wait is shorter than the one before, by [SHORTER], down to [SHORTEST_WAIT_MS]. */
private const val FIRST_WAIT_MS = 150f
private const val SHORTER = 0.92f
private const val SHORTEST_WAIT_MS = 33f
