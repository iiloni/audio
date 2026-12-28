package org.iloni.audio.routing

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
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
        backgroundScope.launch {
            playback(changes, { output }, { players }, testScheduler.timeSource).collect {
                seen +=
                    it
            }
        }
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
    fun `it starts with what is there, which is no change`() =
        runTest {
            players = setOf("music")
            follow()
            settle()

            assertEquals(listOf(Playback(speaker, activePlayers = 1, outputChanges = 0, newPlayers = 0)), seen)
        }

    @Test
    fun `another output is told at once, and counts as a change when the move is over`() =
        runTest {
            follow()
            settle()

            change { output = headphones }
            assertEquals(Playback(headphones, 0, outputChanges = 0, newPlayers = 0), seen.last())
            advanceTimeBy(1_100)
            assertEquals(Playback(headphones, 0, outputChanges = 1, newPlayers = 0), seen.last())
            settle()
            assertEquals(1, seen.last().outputChanges)
        }

    @Test
    fun `media that moves only after the device was announced is noticed`() =
        runTest {
            follow()
            settle()

            change { }
            output = headphones
            settle()

            assertEquals(Playback(headphones, 0, outputChanges = 1, newPlayers = 0), seen.last())
        }

    @Test
    fun `players that start and stop all the time do not hold a change of output back`() =
        runTest {
            follow()
            settle()

            change { output = headphones }
            repeat(10) {
                advanceTimeBy(200)
                change { players = if (players.isEmpty()) setOf("game") else emptySet() }
            }

            assertEquals(1, seen.last().outputChanges)
        }

    @Test
    fun `the same headphones connected again are another output`() =
        runTest {
            output = headphones
            follow()
            settle()

            change { output = headphones.copy(deviceIds = setOf(41)) }
            settle()

            assertEquals(1, seen.last().outputChanges)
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

            assertEquals(Playback(speaker, 0, outputChanges = 0, newPlayers = 0), seen.last())
        }

    @Test
    fun `a player is new when it starts for the first time, and not when it resumes`() =
        runTest {
            follow()

            change { players = setOf("music") }
            assertEquals(Playback(speaker, 1, outputChanges = 0, newPlayers = 1), seen.last())
            change { players = emptySet() }
            assertEquals(Playback(speaker, 0, outputChanges = 0, newPlayers = 1), seen.last())
            change { players = setOf("music") }
            assertEquals(Playback(speaker, 1, outputChanges = 0, newPlayers = 1), seen.last())
            change { players = setOf("music", "video") }
            assertEquals(Playback(speaker, 2, outputChanges = 0, newPlayers = 2), seen.last())
        }

    @Test
    fun `a failure reaches all who share it, and whoever comes later starts anew`() =
        runTest {
            var isBroken = true
            val shared =
                playback(changes, { if (isBroken) error("broken") else output }, { players }, testScheduler.timeSource)
                    .sharedIn(backgroundScope)

            val failures = List(2) { async { runCatching { shared.first() }.exceptionOrNull()?.message } }.awaitAll()
            assertEquals(listOf("broken", "broken"), failures)

            isBroken = false
            runCurrent()
            assertEquals(speaker, shared.first().output)
        }
}
