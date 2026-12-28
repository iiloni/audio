package org.iloni.audio.routing

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlaybackTest {
    private val speaker = MediaOutput(MediaOutput.Kind.SPEAKER, deviceIds = setOf(2))
    private val headphones = MediaOutput(MediaOutput.Kind.BLUETOOTH, "Momentum 4", setOf(30))

    private val changes = MutableSharedFlow<Unit>(replay = 1).apply { tryEmit(Unit) }
    private var output: MediaOutput? = speaker
    private var players = setOf<Any>()
    private val seen = mutableListOf<Playback>()

    private fun TestScope.follow() {
        backgroundScope.launch { playback(changes, { output }, { players }).collect { seen += it } }
        runCurrent()
    }

    /** Long enough for every check. `advanceUntilIdle` would not wait for them, as they run in the background scope. */
    private fun TestScope.settle() = advanceTimeBy(10_000)

    private suspend fun TestScope.change(change: () -> Unit) {
        change()
        changes.emit(Unit)
        runCurrent()
    }

    @Test
    fun `it starts with what is there, and nothing has to be created again for it`() =
        runTest {
            players = setOf("music")
            follow()
            settle()

            assertEquals(listOf(Playback(speaker, activePlayers = 1, revision = 0)), seen)
        }

    @Test
    fun `another output is told at once, and the effects follow when the move is over`() =
        runTest {
            follow()
            settle()

            change { output = headphones }
            assertEquals(Playback(headphones, 0, revision = 0), seen.last())
            advanceTimeBy(1_100)
            assertEquals(Playback(headphones, 0, revision = 1), seen.last())
            settle()
            assertEquals(1, seen.last().revision)
        }

    @Test
    fun `media that moves only after the device was announced is noticed`() =
        runTest {
            follow()
            settle()

            change { }
            output = headphones
            settle()

            assertEquals(Playback(headphones, 0, revision = 1), seen.last())
        }

    @Test
    fun `the same headphones connected again are another output`() =
        runTest {
            output = headphones
            follow()
            settle()

            change { output = headphones.copy(deviceIds = setOf(41)) }
            settle()

            assertEquals(1, seen.last().revision)
        }

    @Test
    fun `a connection that comes and goes within a moment changes nothing`() =
        runTest {
            follow()
            settle()

            change { output = headphones }
            advanceTimeBy(500)
            change { output = speaker }
            settle()

            assertEquals(Playback(speaker, 0, revision = 0), seen.last())
        }

    @Test
    fun `a player's first start counts, and pausing and resuming do not`() =
        runTest {
            follow()

            change { players = setOf("music") }
            assertEquals(Playback(speaker, 1, revision = 1), seen.last())
            change { players = emptySet() }
            assertEquals(Playback(speaker, 0, revision = 1), seen.last())
            change { players = setOf("music") }
            assertEquals(Playback(speaker, 1, revision = 1), seen.last())
            change { players = setOf("music", "video") }
            assertEquals(Playback(speaker, 2, revision = 2), seen.last())
        }
}
