package org.iloni.audio.ui.tune

import android.animation.ValueAnimator
import android.view.KeyEvent
import android.view.View
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** The one card that takes over the settings area, on its way there and on its way back. */
@Stable
class OpenCard internal constructor(
    initial: Module?,
) {
    /** The card that is open or moves. Null while all of them are in the list. */
    var module by mutableStateOf(initial)
        private set

    private val way = Animatable(if (initial == null) 0f else 1f)

    /** From 0 in the list to 1. To be read while laying out and drawing only, as it changes with every frame. */
    val progress: Float get() = way.value.coerceIn(0f, 1f)

    /** What the card has when it is all open. Its controls are laid out for that from the start, and not anew in every frame. */
    internal var size = IntSize.Zero

    internal suspend fun moveTo(
        target: Module?,
        motion: AnimationSpec<Float>,
    ) {
        if (target != null && target != module) {
            way.snapTo(0f)
            module = target
        }
        way.animateTo(if (target == null) 0f else 1f, motion)
        if (target == null) module = null
    }

    /** Shows where a back gesture leads that has come as far as [part], from 0 to 1. */
    internal suspend fun peekBack(part: Float) = way.snapTo(1 - part * PEEK)

    private companion object {
        /** How far the card goes back with the finger. The rest follows when that lets go. */
        const val PEEK = 0.25f
    }
}

/** Moves to [open] whenever that changes. The back gesture and Escape call [onClose]. */
@Composable
internal fun rememberOpenCard(
    open: Module?,
    onClose: () -> Unit,
): OpenCard {
    val card = remember { OpenCard(open) }
    val motion = MaterialTheme.motionScheme.slowSpatialSpec<Float>()
    LaunchedEffect(open, motion) { card.moveTo(open, motion) }

    val scope = rememberCoroutineScope()
    PredictiveBackHandler(enabled = open != null) { gesture ->
        // Android's setting that removes animations is about this one too.
        val isShown = ValueAnimator.areAnimatorsEnabled()
        try {
            gesture.collect { if (isShown) card.peekBack(it.progress) }
            onClose()
        } catch (e: CancellationException) {
            scope.launch { card.moveTo(open, motion) }
            throw e
        }
    }
    EscapeHandler(isEnabled = open != null, onEscape = onClose)
    return card
}

/** Also while nothing has the keyboard's focus, as after a touch, when Compose would not get the key. */
@Composable
private fun EscapeHandler(
    isEnabled: Boolean,
    onEscape: () -> Unit,
) {
    val view = LocalView.current
    val currentOnEscape by rememberUpdatedState(onEscape)
    DisposableEffect(view, isEnabled) {
        val listener =
            View.OnUnhandledKeyEventListener { _, event ->
                val isEscape = event.keyCode == KeyEvent.KEYCODE_ESCAPE
                if (isEscape && event.action == KeyEvent.ACTION_UP && !event.isCanceled) currentOnEscape()
                isEscape
            }
        if (isEnabled) view.addOnUnhandledKeyEventListener(listener)
        onDispose { view.removeOnUnhandledKeyEventListener(listener) }
    }
}
