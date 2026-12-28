package org.iloni.audio.visualizer

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class VisualizerSpectrumTest {
    private val music = tone(1_000.0, -10.0)

    /** What each session plays now. Those that are missing refuse a capture. */
    private val playing = mutableMapOf(MIX to silence)
    private val open = mutableListOf<Int>()
    private val log = mutableListOf<String>()
    private var isBroken = false
    private val targets = MutableStateFlow(SpectrumTargets())
    private val scaling = MutableStateFlow(SpectrumScaling.AsPlayed)
    private val frames = mutableListOf<SpectrumFrame>()
    private var isCleared = false

    private val captures =
        Captures { session, scaling ->
            if (session !in playing) return@Captures null
            open += session
            log += "open $session $scaling"
            object : Capture {
                override val size = CAPTURE_SIZE
                override val rateHz = RATE_HZ

                override fun read(into: ByteArray): Boolean {
                    assertTrue("read after release", session in open)
                    playing.getValue(session).copyInto(into)
                    return !isBroken
                }

                override fun release() {
                    open -= session
                    log += "release $session"
                }
            }
        }

    private fun TestScope.listen() =
        backgroundScope.launch {
            VisualizerSpectrum(captures, targets, scaling, StandardTestDispatcher(testScheduler)) { currentTime }
                .frames
                .onEach { isCleared = it == null }
                .filterNotNull()
                .toList(frames)
        }

    private fun taps() = frames.map { it.tap }.distinct()

    @Test
    fun `it opens nothing until somebody watches, and releases all once nobody does`() =
        runTest {
            playing[7] = music
            targets.value = SpectrumTargets(listOf(7))
            advanceTimeBy(1_000)
            assertEquals(emptyList<Int>(), open)

            val watching = listen()
            advanceTimeBy(500)
            assertEquals(listOf(7, MIX), open)

            watching.cancel()
            testScheduler.runCurrent()
            assertEquals(emptyList<Int>(), open)
        }

    @Test
    fun `it shows the player rather than the mix, which has its sound too`() =
        runTest {
            playing[7] = music
            playing[MIX] = music
            targets.value = SpectrumTargets(listOf(7))
            listen()
            advanceTimeBy(500)

            assertEquals(listOf(SpectrumTap.Player), taps())
            assertTrue(frames.last().isComparable)
            assertTrue(frames.size in 12..16)
        }

    @Test
    fun `a session that nobody plays in any more is passed over`() =
        runTest {
            playing += mapOf(9 to silence, 7 to music, MIX to music)
            targets.value = SpectrumTargets(listOf(9, 7))
            listen()
            advanceTimeBy(500)

            assertEquals(listOf(SpectrumTap.Player), taps())
        }

    @Test
    fun `without a player that announced itself it shows what is played, and that this is no measure for thresholds`() =
        runTest {
            playing[MIX] = music
            listen()
            advanceTimeBy(500)

            assertEquals(listOf(SpectrumTap.Output), taps())
            assertFalse(frames.last().isComparable)
        }

    @Test
    fun `a player that starts takes over from the mix`() =
        runTest {
            playing += mapOf(7 to silence, MIX to music)
            targets.value = SpectrumTargets(listOf(7))
            listen()
            advanceTimeBy(500)
            playing[7] = music
            advanceTimeBy(500)

            assertEquals(listOf(SpectrumTap.Output, SpectrumTap.Player), taps())
        }

    @Test
    fun `another player starts another picture, and the same one goes on with its own`() =
        runTest {
            playing += mapOf(8 to silence, 7 to music)
            targets.value = SpectrumTargets(listOf(8, 7))
            listen()
            advanceTimeBy(500)
            val first = frames.last()
            assertTrue(first.isSamePicture(frames.first()))

            playing[8] = music
            advanceTimeBy(500)
            assertEquals(listOf(SpectrumTap.Player), taps())
            assertFalse(frames.last().isSamePicture(first))
        }

    @Test
    fun `a short pause of the player does not bring in the mix`() =
        runTest {
            playing += mapOf(7 to music, MIX to music)
            targets.value = SpectrumTargets(listOf(7))
            listen()
            advanceTimeBy(500)
            playing[7] = silence
            advanceTimeBy(800)
            assertEquals(listOf(SpectrumTap.Player), taps())

            advanceTimeBy(500)
            assertEquals(listOf(SpectrumTap.Player, SpectrumTap.Output), taps())
        }

    @Test
    fun `in Legacy Mode it leaves players alone, and the mix is before the effect`() =
        runTest {
            playing += mapOf(7 to music, MIX to music)
            targets.value = SpectrumTargets(listOf(7), isEffectOnMix = true)
            listen()
            advanceTimeBy(500)

            assertEquals(listOf("open 0 AsPlayed"), log)
            assertEquals(listOf(SpectrumTap.MixBeforeEffect), taps())
            assertTrue(frames.last().isComparable)
        }

    @Test
    fun `another session or scaling releases the old captures before it opens new ones`() =
        runTest {
            playing += mapOf(7 to music, 8 to music)
            targets.value = SpectrumTargets(listOf(7))
            listen()
            advanceTimeBy(500)
            log.clear()
            targets.value = SpectrumTargets(listOf(8))
            advanceTimeBy(500)
            assertEquals(listOf("release 7", "release 0", "open 8 AsPlayed", "open 0 AsPlayed"), log)

            scaling.value = SpectrumScaling.Normalized
            advanceTimeBy(500)
            assertEquals(listOf(8, MIX), open)
            assertFalse(frames.last().isComparable)
        }

    @Test
    fun `it says nothing while nothing plays, and lets the last picture fade`() =
        runTest {
            listen()
            advanceTimeBy(5_000)
            assertEquals(0, frames.size)

            playing[MIX] = music
            advanceTimeBy(500)
            playing[MIX] = silence
            advanceTimeBy(20_000)
            val faded = frames.size
            assertTrue(
                frames
                    .last()
                    .spectrum.peaksDb
                    .all { it < -72 },
            )
            advanceTimeBy(20_000)
            assertEquals(faded, frames.size)
        }

    @Test
    fun `the picture fades too when the player closes its session`() =
        runTest {
            playing[7] = music
            targets.value = SpectrumTargets(listOf(7))
            listen()
            advanceTimeBy(500)
            targets.value = SpectrumTargets()
            advanceTimeBy(200)
            // It is still the player's, also while it fades.
            assertEquals(listOf(SpectrumTap.Player), taps())

            advanceTimeBy(20_000)
            assertTrue(
                frames
                    .last()
                    .spectrum.peaksDb
                    .all { it < -72 },
            )
        }

    @Test
    fun `a session that opens beside the one that plays does not disturb the picture`() =
        runTest {
            playing += mapOf(7 to music, 8 to silence)
            targets.value = SpectrumTargets(listOf(7))
            listen()
            advanceTimeBy(500)
            val peakDb =
                frames
                    .last()
                    .spectrum.peaksDb
                    .max()
            targets.value = SpectrumTargets(listOf(8, 7))
            advanceTimeBy(100)

            assertTrue(frames.takeLast(3).all { it.spectrum.peaksDb.max() > peakDb - 0.5f })
        }

    @Test
    fun `it opens again after everything broke`() =
        runTest {
            playing[MIX] = music
            listen()
            advanceTimeBy(500)
            isBroken = true
            advanceTimeBy(100)
            assertEquals(emptyList<Int>(), open)
            assertTrue(isCleared)

            isBroken = false
            val before = frames.size
            advanceTimeBy(2_000)
            assertEquals(listOf(MIX), open)
            assertTrue(frames.size > before)
        }

    @Test
    fun `it goes on trying while the device refuses`() =
        runTest {
            playing.clear()
            listen()
            advanceTimeBy(3_000)
            playing[MIX] = music
            advanceTimeBy(2_000)

            assertTrue(frames.isNotEmpty())
        }

    private companion object {
        const val MIX = 0
    }
}
