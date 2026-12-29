package org.iloni.swell.ui.tune

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.animate
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.collectLatest

/**
 * Where the graph draws the curve of all equalizers. It glides to where a tap puts it, such as a switch, a preset or another
 * profile, and stays under a finger that drags.
 *
 * Heights are parts of the graph's span and not gains, so that the line glides too when the user chooses another span.
 */
internal class CurveLine {
    private var from = FloatArray(0)
    private var goal by mutableStateOf(from)
    private var progress by mutableFloatStateOf(1f)
    private var profileKey: Any? = null
    private var isDragging = false

    /** From -1 to 1, or beyond if the curve leaves the graph. Reading it while drawing draws again as it moves. */
    fun height(point: Int): Float = from[point] + (goal[point] - from[point]) * progress

    /** [actions], from which this learns what is a drag: a tap is done as soon as it has changed something. */
    fun listeningTo(actions: TuneActions) =
        actions.copy(
            onChange = {
                isDragging = true
                actions.onChange(it)
            },
            onDone = {
                isDragging = false
                actions.onDone()
            },
        )

    fun aimAt(
        heights: FloatArray,
        profileKey: Any?,
    ) {
        // A drag ends with its profile.
        if (profileKey != this.profileKey) isDragging = false
        this.profileKey = profileKey
        if (heights.contentEquals(goal)) return
        val glides = !isDragging && goal.size == heights.size
        from = if (glides) FloatArray(heights.size, ::height) else heights
        progress = if (glides) 0f else 1f
        goal = heights
    }

    /** Moves the line until it is cancelled. With animations removed in Android's settings it is there at once. */
    suspend fun follow(motion: AnimationSpec<Float>) =
        snapshotFlow { goal }.collectLatest { aim ->
            if (progress < 1f) {
                animate(0f, 1f, animationSpec = motion) { value, _ -> if (goal === aim) progress = value }
            }
        }
}
