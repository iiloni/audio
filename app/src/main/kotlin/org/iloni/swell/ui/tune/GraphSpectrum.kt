package org.iloni.swell.ui.tune

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.MotionDurationScale
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import org.iloni.swell.visualizer.GlidingLevels
import org.iloni.swell.visualizer.SpectrumFrame

/**
 * The spectrum as the graph shows it now, on its way to the latest capture. It moves with every picture of the screen, and
 * only while there is a way to go.
 */
internal class GraphSpectrum {
    private val levels = GlidingLevels()
    private val peaks = GlidingLevels()
    private val ranges = GlidingLevels()
    private var curves: GraphCurves? = null

    /** Changes with every new picture. Drawing reads it, so that each draws and does not recompose. */
    private val pictures = mutableIntStateOf(0)

    /** The latest capture, which says what kind of sound this is. */
    var frame: SpectrumFrame? = null
        private set
    var isMoving = false
        private set

    val levelsDb: FloatArray get() = levels.shownDb
    val peaksDb: FloatArray get() = peaks.shownDb

    /** The level of each range in [now]. */
    fun rangeLevelsDb(now: GraphCurves): FloatArray {
        val before = curves
        if (now !== before) {
            curves = now
            val goalsDb = goalsOf(frame, now)
            // An edge that moves follows the finger, and takes in other sound.
            if (before != null && before.hasSameEdges(now)) ranges.shiftTo(goalsDb) else ranges.jumpTo(goalsDb)
        }
        return ranges.shownDb
    }

    private fun goalsOf(
        frame: SpectrumFrame?,
        curves: GraphCurves?,
    ) = if (frame?.isComparable == true && curves != null) curves.rangeLevelsDb(frame.spectrum.bins) else NONE

    fun show(
        next: SpectrumFrame?,
        isAnimated: Boolean,
    ) {
        val goesOn = isAnimated && next != null && frame?.isSamePicture(next) == true
        frame = next
        isMoving = goesOn
        if (next == null) return
        val rangesDb = goalsOf(next, curves)
        if (goesOn) {
            levels.aimAt(next.spectrum.levelsDb)
            peaks.aimAt(next.spectrum.peaksDb)
            ranges.aimAt(rangesDb)
        } else {
            levels.jumpTo(next.spectrum.levelsDb)
            peaks.jumpTo(next.spectrum.peaksDb)
            ranges.jumpTo(rangesDb)
        }
    }

    fun advance(elapsedMs: Double) {
        val areLevelsMoving = levels.advance(elapsedMs)
        val arePeaksMoving = peaks.advance(elapsedMs)
        val areRangesMoving = ranges.advance(elapsedMs)
        isMoving = areLevelsMoving || arePeaksMoving || areRangesMoving
    }

    /** Call while drawing, to draw again with the next picture. */
    fun observe() {
        pictures.intValue
    }

    /** Shows [frames] until it is cancelled. Asks the screen for pictures only while something moves. */
    suspend fun follow(frames: Flow<SpectrumFrame?>) {
        // Of the picture before, unless it stood still since.
        var lastNanos: Long? = null
        frames.collectLatest { next ->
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
        val NONE = FloatArray(0)
        const val NANOS_PER_MS = 1_000_000.0

        /** The first picture moves already, by what it would at 120 a second. */
        const val FIRST_STEP_MS = 1_000 / 120.0
    }
}

@Composable
internal fun rememberGraphSpectrum(frame: () -> SpectrumFrame?): GraphSpectrum {
    val latest by rememberUpdatedState(frame)
    val spectrum = remember { GraphSpectrum() }
    LaunchedEffect(spectrum) { spectrum.follow(snapshotFlow { latest() }) }
    return spectrum
}
