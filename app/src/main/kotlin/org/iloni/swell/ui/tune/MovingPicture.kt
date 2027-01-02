package org.iloni.swell.ui.tune

import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.MotionDurationScale
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest

/**
 * Something that is drawn on its way to the latest [T]. It moves with every picture of the screen, and only while there is a
 * way to go.
 */
internal abstract class MovingPicture<T> {
    /** Changes with every new picture. Drawing reads it, so that each draws and does not recompose. */
    private val pictures = mutableIntStateOf(0)

    abstract val isMoving: Boolean

    /** Sets out for [next], or is there at once unless this [isAnimated]. */
    abstract fun show(
        next: T,
        isAnimated: Boolean,
    )

    abstract fun advance(elapsedMs: Double)

    /** Call while drawing, to draw again with the next picture. */
    fun observe() {
        pictures.intValue
    }

    /** Shows [goals] until it is cancelled. Asks the screen for pictures only while something moves. */
    suspend fun follow(goals: Flow<T>) {
        // Of the picture before, unless it stood still since.
        var lastNanos: Long? = null
        goals.collectLatest { next ->
            // This is where Compose has Android's setting that removes animations.
            val isAnimated = currentCoroutineContext()[MotionDurationScale]?.scaleFactor != 0f
            show(next, isAnimated)
            if (!isMoving) pictures.intValue++
            while (isMoving) {
                withFrameNanos { now ->
                    advance(lastNanos?.let { (now - it) / NANOS_PER_MS } ?: FIRST_STEP_MS)
                    lastNanos = now
                }
                pictures.intValue++
            }
            lastNanos = null
        }
    }

    private companion object {
        const val NANOS_PER_MS = 1_000_000.0

        /** The first picture moves already, by what it would at 120 a second. */
        const val FIRST_STEP_MS = 1_000 / 120.0
    }
}
