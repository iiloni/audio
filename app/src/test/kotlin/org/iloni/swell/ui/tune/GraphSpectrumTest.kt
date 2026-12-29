package org.iloni.swell.ui.tune

import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.ui.MotionDurationScale
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.iloni.swell.dsp.BandDynamicsSettings
import org.iloni.swell.dsp.DynamicsPreset
import org.iloni.swell.dsp.DynamicsRange
import org.iloni.swell.dsp.ProcessingSettings
import org.iloni.swell.visualizer.BinPowers
import org.iloni.swell.visualizer.SmoothSpectrum
import org.iloni.swell.visualizer.SpectrumFrame
import org.iloni.swell.visualizer.SpectrumPoints
import org.iloni.swell.visualizer.SpectrumScaling
import org.iloni.swell.visualizer.SpectrumSmoother
import org.iloni.swell.visualizer.SpectrumTap
import org.iloni.swell.visualizer.powersOf
import org.iloni.swell.visualizer.silence
import org.iloni.swell.visualizer.tone
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext

@OptIn(ExperimentalCoroutinesApi::class)
class GraphSpectrumTest {
    private val quiet = powersOf(tone(1_000.0, -40.0))
    private val loud = powersOf(tone(1_000.0, -10.0))
    private val nothing = powersOf(silence)
    private val point = SpectrumPoints.nearest(1_000.0)
    private val curves = curvesOf(800f, 1_250f)

    private fun curvesOf(
        lowHz: Float,
        highHz: Float,
        preGainDb: Float = 0f,
    ): GraphCurves {
        val range = DynamicsRange(lowHz, highHz, DynamicsPreset.SOFT_LIMITER.dynamics.copy(preGainDb = preGainDb))
        return GraphCurves(ProcessingSettings(bandDynamics = BandDynamicsSettings(true, listOf(range))), null)
    }

    /** Loud for 200 ms, one loud capture at 600 ms, and otherwise silence. */
    private fun soundAt(tick: Int) = if (tick < 24 || tick == 72) loud else nothing

    /**
     * In ticks of 1/120 s: 33 ms apart, and every fifth 100 ms. Each comes right after a picture that all rates have, as a
     * slower screen otherwise shows it up to a picture later, whatever the pace is.
     */
    private val captureTicks =
        generateSequence(0 to 0) { (index, tick) -> index + 1 to tick + if (index % 5 == 4) 12 else 4 }
            .map { it.second }
            .takeWhile { it < 144 }
            .toList()

    private class Moment(
        val levelDb: Float,
        val peakDb: Float,
        val rangeDb: Float,
    )

    /** What is shown at each picture, and the highest level that was captured. */
    private fun play(
        picturesPerS: Int,
        isAnimated: Boolean = true,
    ): Pair<List<Moment>, Float> {
        val smoother = SpectrumSmoother()
        val shown = GraphSpectrum()
        val captures = captureTicks.toMutableList()
        var lastTick = 0
        var highestDb = Float.NEGATIVE_INFINITY
        val moments =
            List(picturesPerS * 6 / 5) { index ->
                val now = (index + 1) * 120 / picturesPerS
                while (captures.isNotEmpty() && captures.first() < now) {
                    val tick = captures.removeAt(0)
                    val next = smoother.add(soundAt(tick), (tick - lastTick).coerceAtLeast(1) * 1_000 / 120.0)
                    lastTick = tick
                    shown.show(frameOf(next), isAnimated)
                    highestDb = maxOf(highestDb, curves.rangeLevelsDb(next.bins).single())
                }
                if (shown.isMoving) shown.advance(1_000.0 / picturesPerS)
                Moment(shown.levelsDb[point], shown.peaksDb[point], shown.rangeLevelsDb(curves).single())
            }
        return moments to highestDb
    }

    private fun frameOf(
        spectrum: SmoothSpectrum,
        tap: SpectrumTap = SpectrumTap.Player,
        picture: Int = 0,
    ) = SpectrumFrame(spectrum, tap, SpectrumScaling.AsPlayed, picture)

    private fun still(
        powers: BinPowers,
        tap: SpectrumTap = SpectrumTap.Player,
        picture: Int = 0,
    ) = frameOf(SpectrumSmoother().add(powers, 500.0), tap, picture)

    @Test
    fun `it is the same at 30, 60 and 120 pictures a second`() {
        val (slow) = play(30)
        listOf(60, 120).forEach { rate ->
            val fast = play(rate).first
            slow.forEachIndexed { index, moment ->
                val other = fast[(index + 1) * rate / 30 - 1]
                assertEquals("level $index at $rate", moment.levelDb, other.levelDb, 0.5f)
                assertEquals("peak $index at $rate", moment.peakDb, other.peakDb, 0.5f)
                assertEquals("range $index at $rate", moment.rangeDb, other.rangeDb, 0.5f)
            }
        }
    }

    @Test
    fun `a range is never shown louder than it was, nor below the spectrum in it`() {
        val (moments, highestDb) = play(120)

        assertTrue(moments.all { it.rangeDb <= highestDb + 0.01f })
        assertTrue(moments.all { it.rangeDb >= it.levelDb - 0.1f && it.peakDb >= it.levelDb - 0.1f })
    }

    @Test
    fun `short peaks are as high as they are without animations`() {
        val drawnBefore = play(120, isAnimated = false).first
        val moving = play(120).first
        // From 600 ms on, when there is one loud capture.
        val from = 120 * 6 / 10

        assertEquals(drawnBefore.drop(from).maxOf { it.levelDb }, moving.drop(from).maxOf { it.levelDb }, 0.5f)
        assertEquals(drawnBefore.drop(from).maxOf { it.rangeDb }, moving.drop(from).maxOf { it.rangeDb }, 0.5f)
        assertEquals(drawnBefore.maxOf { it.peakDb }, moving.maxOf { it.peakDb }, 0.1f)
    }

    @Test
    fun `a peak is held while the level falls`() {
        val moments = play(120).first
        val top = moments.maxOf { it.peakDb }
        val later = moments[120 / 2]

        assertEquals(top, later.peakDb, 0.1f)
        assertTrue(later.levelDb < top - 5)
    }

    @Test
    fun `a late capture neither stops a fall nor makes it jump`() {
        val moments = play(120).first
        // Between the captures at 367 and 467 ms two are missing.
        val falling = moments.subList(120 * 3 / 10, 120 * 5 / 10).map { it.levelDb }
        val steps = falling.zipWithNext { before, after -> before - after }

        assertTrue("$steps", steps.all { it > 0f && it < 1.5f })
    }

    @Test
    fun `another sound, tap or no sound at all starts over`() {
        val shown = GraphSpectrum()
        listOf(still(quiet, picture = 1), still(quiet, SpectrumTap.MixBeforeEffect), null).forEach { other ->
            shown.show(still(loud), isAnimated = true)
            shown.show(other, isAnimated = true)

            assertFalse(shown.isMoving)
            if (other != null) assertArrayEquals(other.spectrum.levelsDb, shown.levelsDb, 0f)
        }
        shown.show(still(loud), isAnimated = true)
        assertFalse(shown.isMoving)
        assertArrayEquals(still(loud).spectrum.levelsDb, shown.levelsDb, 0f)
    }

    @Test
    fun `the level of a range follows its controls at once`() {
        val shown = GraphSpectrum()
        shown.rangeLevelsDb(curves)
        shown.show(still(quiet), isAnimated = true)
        shown.show(still(loud), isAnimated = true)
        shown.advance(8.0)
        val before = shown.rangeLevelsDb(curves).single()
        assertEquals(before + 6, shown.rangeLevelsDb(curvesOf(800f, 1_250f, preGainDb = 6f)).single(), 0.01f)

        val elsewhere = curvesOf(5_000f, 8_000f)
        val expected = elsewhere.rangeLevelsDb(loud).single()
        assertEquals(expected, shown.rangeLevelsDb(elsewhere).single(), 0.5f)
    }

    private val frames = MutableStateFlow<SpectrumFrame?>(null)
    private val clock = BroadcastFrameClock()
    private var nanos = 0L

    private fun TestScope.follow(context: CoroutineContext = EmptyCoroutineContext) =
        GraphSpectrum().also {
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler) + clock + context) { it.follow(frames) }
        }

    private fun picture() {
        nanos += 1_000_000_000 / 120
        clock.sendFrame(nanos)
    }

    @Test
    fun `it asks for pictures only while something moves`() =
        runTest {
            val shown = follow()
            assertFalse(clock.hasAwaiters)
            frames.value = still(quiet)
            assertFalse(clock.hasAwaiters)

            frames.value = still(loud)
            assertTrue(clock.hasAwaiters)
            val before = shown.levelsDb[point]
            picture()
            assertTrue(shown.levelsDb[point] > before + 10)
            var pictures = 1
            while (clock.hasAwaiters && pictures < 100) {
                picture()
                pictures++
            }
            assertTrue("$pictures", pictures < 60)
            assertEquals(still(loud).spectrum.levelsDb[point], shown.levelsDb[point], 0f)

            frames.value = still(quiet)
            assertTrue(clock.hasAwaiters)
            // As when Tune is left.
            frames.value = null
            assertFalse(clock.hasAwaiters)
        }

    @Test
    fun `with animations removed each capture is there at once`() =
        runTest {
            val removed =
                object : MotionDurationScale {
                    override val scaleFactor = 0f
                }
            val shown = follow(removed)
            listOf(still(quiet), still(loud), still(nothing)).forEach {
                frames.value = it
                assertFalse(clock.hasAwaiters)
                assertArrayEquals(it.spectrum.levelsDb, shown.levelsDb, 0f)
            }
        }
}
