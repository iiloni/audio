package org.iloni.swell.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalWindowInfo
import kotlinx.coroutines.delay
import kotlin.time.Duration.Companion.seconds

/** Knows the last touches of what has [noticeTouches]. */
@Stable
class Touches {
    /** How many there were, as a short tap can be over before anyone looks at [isTouched]. */
    internal var count by mutableIntStateOf(0)
    internal var isTouched by mutableStateOf(false)
}

/** Takes nothing away from what is below it. */
fun Modifier.noticeTouches(touches: Touches): Modifier =
    pointerInput(touches) {
        awaitPointerEventScope {
            while (true) {
                val changes = awaitPointerEvent(PointerEventPass.Initial).changes
                if (changes.any { it.changedToDownIgnoreConsumed() }) touches.count++
                touches.isTouched = changes.any { it.pressed }
            }
        }
    }

/**
 * Whether the user is not in the middle of something: they have let go of the screen for a moment, and nothing lies over the
 * window, as dialogs and Android's own questions do. [isBusy] is for what the app itself opens over it, where touches are not
 * noticed here, and for what the user goes on with after a pause, such as an open card in Tune.
 */
@Composable
fun isQuiet(
    touches: Touches,
    isBusy: Boolean = false,
): Boolean {
    val isInFront = LocalWindowInfo.current.isWindowFocused
    val isQuiet by produceState(false, isBusy, isInFront, touches.isTouched, touches.count) {
        value = false
        if (!isBusy && isInFront && !touches.isTouched) {
            delay(QUIET_AFTER)
            value = true
        }
    }
    return isQuiet && !isBusy
}

private val QUIET_AFTER = 2.seconds
