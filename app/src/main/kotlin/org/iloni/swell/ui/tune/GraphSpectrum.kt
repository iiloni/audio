package org.iloni.swell.ui.tune

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import org.iloni.swell.visualizer.GlidingLevels
import org.iloni.swell.visualizer.SpectrumFrame

/** The spectrum as the graph shows it now, on its way to the latest capture. */
internal class GraphSpectrum : MovingPicture<SpectrumFrame?>() {
    private val levels = GlidingLevels()
    private val peaks = GlidingLevels()
    private val ranges = GlidingLevels()
    private var curves: GraphCurves? = null

    /** The latest capture, which says what kind of sound this is. */
    var frame: SpectrumFrame? = null
        private set
    override var isMoving = false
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

    override fun show(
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

    override fun advance(elapsedMs: Double) {
        val areLevelsMoving = levels.advance(elapsedMs)
        val arePeaksMoving = peaks.advance(elapsedMs)
        val areRangesMoving = ranges.advance(elapsedMs)
        isMoving = areLevelsMoving || arePeaksMoving || areRangesMoving
    }

    private companion object {
        val NONE = FloatArray(0)
    }
}

@Composable
internal fun rememberGraphSpectrum(frame: () -> SpectrumFrame?): GraphSpectrum {
    val latest by rememberUpdatedState(frame)
    val spectrum = remember { GraphSpectrum() }
    LaunchedEffect(spectrum) { spectrum.follow(snapshotFlow { latest() }) }
    return spectrum
}
