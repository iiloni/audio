package org.iloni.swell.ui.tune

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import org.iloni.swell.R
import kotlin.math.roundToInt

/** How much later than its capture the spectrum is shown on the present output. */
@Immutable
class SpectrumDelay(
    /** Another one is another output. */
    val outputKey: Any?,
    /** Null while the output is unknown, which then has no delay to set. */
    val outputName: String?,
    val delayMs: Int,
    /** Called all through a drag, and [onDone] at its end. */
    val onChange: (delayMs: Int) -> Unit,
    val onDone: () -> Unit,
)

@Composable
internal fun SpectrumDelayButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) = IconButton(onClick = onClick, modifier = modifier.size(48.dp)) {
    Icon(
        painter = painterResource(R.drawable.ic_delay),
        contentDescription = stringResource(R.string.spectrum_delay),
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/**
 * Sets [delay] with the graph in sight, as only eye and ear together can tell what it should be. It lies over the cards: below
 * the row that this is called in, or with [isBeside] next to it.
 */
@Composable
internal fun SpectrumDelayWindow(
    isOpen: Boolean,
    delay: SpectrumDelay,
    isBeside: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // It begins open where the layout or the profile changes meanwhile.
    val visibility = remember { MutableTransitionState(isOpen) }
    visibility.targetState = isOpen
    if (!visibility.currentState && !visibility.targetState) return
    val density = LocalDensity.current
    val place = remember(isBeside, density) { ClearOfGraph(isBeside, density) }
    // Beside the graph it would cover that if it grew with the text.
    val growth = if (isBeside) 1f else density.fontScale.coerceIn(1f, 1.5f)
    val width = (WIDTH * growth).coerceAtMost(LocalWindowInfo.current.containerDpSize.width - MARGIN * 2)
    Popup(
        popupPositionProvider = place,
        onDismissRequest = onDismissRequest,
        // Takes the focus, so that Back closes it.
        properties = PopupProperties(focusable = true),
    ) {
        AnimatedVisibility(
            visibleState = visibility,
            enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()),
            exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()),
        ) {
            val name = stringResource(R.string.spectrum_delay)
            Surface(
                modifier =
                    modifier
                        .width(width)
                        .semantics { paneTitle = name },
                shape = MaterialTheme.shapes.extraLarge,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shadowElevation = 6.dp,
            ) {
                // A finger that is still down must not set the next output's.
                key(delay.outputKey) { SpectrumDelaySetting(delay) }
            }
        }
    }
}

/** The window's content. */
@Composable
internal fun SpectrumDelaySetting(
    delay: SpectrumDelay,
    modifier: Modifier = Modifier,
) = Column(
    modifier = modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
    verticalArrangement = Arrangement.spacedBy(4.dp),
) {
    ValueSlider(
        label = stringResource(R.string.spectrum_delay),
        value = delay.delayMs.toFloat(),
        spec = ValueSpec.SpectrumDelay,
        onChange = { delay.onChange(it.roundToInt()) },
        onDone = delay.onDone,
        supportingText =
            delay.outputName?.let { stringResource(R.string.spectrum_delay_output, it) }
                ?: stringResource(R.string.no_output),
        enabled = delay.outputName != null,
    )
    Text(
        text = stringResource(R.string.spectrum_delay_text),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodyMedium,
    )
}

/** Below the row under the graph, or beside it and from its foot up. Where neither fits, it stays inside of the window. */
internal class ClearOfGraph(
    private val isBeside: Boolean,
    density: Density,
) : PopupPositionProvider {
    private val gap = with(density) { GAP.roundToPx() }
    private val margin = with(density) { MARGIN.roundToPx() }

    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val (width, height) = popupContentSize
        val isLtr = layoutDirection == LayoutDirection.Ltr
        val x =
            when {
                isBeside -> if (isLtr) anchorBounds.right + margin else anchorBounds.left - margin - width
                else -> if (isLtr) anchorBounds.right - width else anchorBounds.left
            }
        val y = if (isBeside) anchorBounds.bottom - height else anchorBounds.bottom + gap
        return IntOffset(
            x = x.coerceIn(margin, (windowSize.width - margin - width).coerceAtLeast(margin)),
            y = y.coerceIn(margin, (windowSize.height - margin - height).coerceAtLeast(margin)),
        )
    }
}

private val WIDTH = 336.dp
private val MARGIN = 16.dp
private val GAP = 4.dp
