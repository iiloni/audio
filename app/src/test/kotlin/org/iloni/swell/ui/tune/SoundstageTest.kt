package org.iloni.swell.ui.tune

import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.ui.MotionDurationScale
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.iloni.swell.dsp.ChannelBalance
import org.iloni.swell.dsp.ProcessingSettings
import org.iloni.swell.visualizer.SpectrumFrame
import org.iloni.swell.visualizer.SpectrumScaling
import org.iloni.swell.visualizer.SpectrumSmoother
import org.iloni.swell.visualizer.SpectrumTap
import org.iloni.swell.visualizer.StageRange
import org.iloni.swell.visualizer.powersOf
import org.iloni.swell.visualizer.tone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext

@OptIn(ExperimentalCoroutinesApi::class)
class SoundstageTest {
    private val loud = frameOf(-6.0)
    private val right = StageImage(width = 1f, leftCut = 1f)

    private fun frameOf(peakDbfs: Double) =
        SpectrumFrame(
            SpectrumSmoother().add(powersOf(tone(1_000.0, peakDbfs)), 500.0),
            SpectrumTap.Player,
            SpectrumScaling.AsPlayed,
        )

    private val Soundstage.mid get() = energy(StageRange.Mid)

    /** How many pictures at 120 a second it takes until nothing moves. */
    private fun Soundstage.settle(): Int =
        generateSequence { advance(1_000 / 120.0) }.takeWhile { isMoving }.count() + 1

    @Test
    fun `balance fades the side that is turned down and turns to the other`() {
        fun shown(
            leftDb: Float,
            rightDb: Float,
        ) = Soundstage().also {
            val image = ProcessingSettings(balance = ChannelBalance(leftDb, rightDb)).stageImage()
            it.show(StageScene(image, null), isAnimated = true)
        }

        fun assertStage(
            expected: List<Float>,
            stage: Soundstage,
        ) = listOf(stage.balance, stage.leftGain, stage.rightGain).zip(expected).forEach { (shown, should) ->
            assertEquals(should, shown, 0.001f)
        }
        assertStage(listOf(0f, 1f, 1f), shown(0f, 0f))
        assertStage(listOf(1f, 0.18f, 1f), shown(-12f, 0f))
        assertStage(listOf(-1f, 1f, 0.18f), shown(0f, -12f))
        assertStage(listOf(0.25f, 0.385f, 0.59f), shown(-9f, -6f))
        assertStage(listOf(0f, 0.18f, 0.18f), shown(-12f, -12f))
        assertEquals(StageImage(), null.stageImage())
    }

    @Test
    fun `the first picture has the settings already, and a change glides`() {
        val stage = Soundstage()
        stage.show(StageScene(right, null), isAnimated = true)
        assertEquals(1f, stage.width, 0f)
        stage.settle()

        stage.show(StageScene(StageImage(), null), isAnimated = true)
        stage.advance(20.0)
        assertTrue("${stage.width}", stage.width in 0.7f..0.85f)
        val pictures = stage.settle()
        assertTrue("$pictures", pictures in 20..100)
        assertEquals(0f, stage.width, 0f)
        assertEquals(0f, stage.balance, 0f)
    }

    @Test
    fun `it rises faster than it falls`() {
        val stage = Soundstage()
        stage.show(StageScene(StageImage(), loud), isAnimated = true)
        stage.advance(16.0)
        val risen = stage.mid
        stage.settle()
        val top = stage.mid
        assertEquals(1f, top, 0f)
        stage.show(StageScene(StageImage(), null), isAnimated = true)
        stage.advance(16.0)

        assertTrue("$risen", risen > top - stage.mid + 0.2f)
        stage.settle()
        assertEquals(0f, stage.mid, 0f)
    }

    @Test
    fun `a slider that moves does not hurry the sound`() {
        val still = Soundstage()
        val dragged = Soundstage()
        listOf(still, dragged).forEach { it.show(StageScene(StageImage(), loud), isAnimated = true) }
        listOf(0.1f, 0.2f).forEach { width ->
            still.advance(4.0)
            dragged.show(StageScene(StageImage(width), loud), isAnimated = true)
            dragged.advance(4.0)
        }

        assertEquals(still.mid, dragged.mid, 0f)
    }

    private val scenes = MutableStateFlow(StageScene(StageImage(), null))
    private val clock = BroadcastFrameClock()
    private var nanos = 0L

    private fun TestScope.follow(context: CoroutineContext = EmptyCoroutineContext) =
        Soundstage().also {
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler) + clock + context) { it.follow(scenes) }
        }

    private fun picturesUntilAsleep(): Int =
        generateSequence { clock.hasAwaiters }
            .takeWhile { it }
            .take(1_000)
            .onEach {
                nanos += 1_000_000_000 / 120
                clock.sendFrame(nanos)
            }.count()

    @Test
    fun `it sleeps once it has arrived, and sound or a setting wakes it`() =
        runTest {
            val stage = follow()
            assertTrue(picturesUntilAsleep() < 5)

            scenes.value = StageScene(StageImage(), loud)
            assertTrue(clock.hasAwaiters)
            assertTrue(picturesUntilAsleep() < 60)
            assertEquals(1f, stage.mid, 0f)

            // As when the music stops.
            scenes.value = StageScene(StageImage(), null)
            assertTrue(picturesUntilAsleep() in 5..60)
            assertEquals(0f, stage.mid, 0f)

            scenes.value = StageScene(right, null)
            assertTrue(picturesUntilAsleep() in 20..100)
            assertEquals(1f, stage.width, 0f)
            assertEquals(1f, stage.balance, 0f)
        }

    @Test
    fun `with animations removed the music does not move it, and settings are there at once`() =
        runTest {
            val removed =
                object : MotionDurationScale {
                    override val scaleFactor = 0f
                }
            val stage = follow(removed)
            listOf(StageScene(StageImage(), loud), StageScene(right, loud), StageScene(right, frameOf(-20.0))).forEach {
                scenes.value = it
                assertFalse(clock.hasAwaiters)
                assertEquals(0f, stage.mid, 0f)
                assertEquals(it.image.width, stage.width, 0f)
                assertEquals(it.image.leftCut, stage.balance, 0f)
            }
        }
}
