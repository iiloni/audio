package org.iloni.audio.visualizer

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The clock is the test's own, in milliseconds. */
@OptIn(ExperimentalCoroutinesApi::class)
class HeldFramesTest {
    private val delayMs = MutableStateFlow(0)
    private val captures = Channel<SpectrumFrame?>(Channel.UNLIMITED)

    /** When each frame was shown, and when it was captured. */
    private val shown = mutableListOf<Pair<Long, Long?>>()
    private val spectrum = SpectrumSmoother().add(powersOf(silence), 33.0)

    private fun TestScope.watch(now: () -> Long = { currentTime }) =
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            captures.receiveAsFlow().heldBack(delayMs, now).collect { shown += currentTime to it?.capturedAtMs }
        }

    private fun capture(
        atMs: Long,
        picture: Int = 0,
    ) = captures.trySend(SpectrumFrame(spectrum, SpectrumTap.Player, SpectrumScaling.AsPlayed, picture, atMs))

    /** Captures at [timesMs], each of which arrives [lateMs] later. */
    private fun TestScope.play(
        vararg timesMs: Long,
        lateMs: Long = 0,
    ) = timesMs.forEach {
        advanceTimeBy(it + lateMs - currentTime)
        runCurrent()
        capture(it)
        runCurrent()
    }

    @Test
    fun `without a delay each frame is shown as it comes`() =
        runTest {
            watch()
            play(0, 33, 66)
            assertEquals(listOf(0L to 0L, 33L to 33L, 66L to 66L), shown)
        }

    @Test
    fun `uneven captures are shown as unevenly, each at its own time`() =
        runTest {
            delayMs.value = 200
            watch()
            play(0, 33, 133, 140, 240)
            advanceTimeBy(1_000)
            assertEquals(listOf<Long>(0, 33, 133, 140, 240).map { it + 200 to it }, shown)
        }

    @Test
    fun `the time that a capture took to arrive is not added`() =
        runTest {
            delayMs.value = 100
            watch()
            play(0, 33, lateMs = 15)
            advanceTimeBy(1_000)
            assertEquals(listOf(100L to 0L, 133L to 33L), shown)
        }

    @Test
    fun `what was held is still shown once nothing is captured any more, and then nothing runs`() =
        runTest {
            delayMs.value = 300
            var looks = 0
            watch {
                looks++
                currentTime
            }
            play(0, 33, 66)
            advanceTimeBy(10)
            captures.trySend(null)
            advanceTimeBy(1_000)
            assertEquals(listOf(300L to 0L, 333L to 33L, 366L to 66L, 376L to null), shown)

            val before = looks
            advanceTimeBy(60_000)
            assertEquals(before, looks)
        }

    @Test
    fun `a shorter delay goes on with the latest frame that is due`() =
        runTest {
            delayMs.value = 200
            watch()
            play(0, 33, 66, 99, 132)
            delayMs.value = 60
            advanceTimeBy(1_000)
            assertEquals(listOf(132L to 66L, 159L to 99L, 192L to 132L), shown)
        }

    @Test
    fun `a longer delay keeps the picture until the next frame is due, and shows none twice`() =
        runTest {
            watch()
            play(0, 33)
            delayMs.value = 100
            play(66, 99)
            advanceTimeBy(1_000)
            assertEquals(listOf(0L to 0L, 33L to 33L, 166L to 66L, 199L to 99L), shown)
        }

    @Test
    fun `another picture waits as long as the sound does`() =
        runTest {
            delayMs.value = 100
            val pictures = mutableListOf<SpectrumFrame?>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                captures.receiveAsFlow().heldBack(delayMs) { currentTime }.collect { pictures += it }
            }
            capture(0, picture = 1)
            advanceTimeBy(33)
            capture(33, picture = 2)
            advanceTimeBy(80)
            assertEquals(1, pictures.size)
            advanceTimeBy(40)
            assertEquals(2, pictures.size)
            assertTrue(!pictures[1]!!.isSamePicture(pictures[0]!!))
        }

    @Test
    fun `frames of the visualizer say when they were captured`() =
        runTest {
            val music = tone(1_000.0, -10.0)
            val player =
                object : Capture {
                    override val size = CAPTURE_SIZE
                    override val rateHz = RATE_HZ

                    override fun read(into: ByteArray) = true.also { music.copyInto(into) }

                    override fun release() = Unit
                }
            val source =
                VisualizerSpectrum(
                    captures = { _, _ -> player },
                    targets = MutableStateFlow(SpectrumTargets()),
                    worker = UnconfinedTestDispatcher(testScheduler),
                    nowMs = { currentTime },
                )
            delayMs.value = 250
            val lateBy = mutableSetOf<Long>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                source.frames.heldBack(delayMs) { currentTime }.collect { lateBy += currentTime - it!!.capturedAtMs }
            }
            advanceTimeBy(1_000)
            assertEquals(setOf(250L), lateBy)
        }
}
