package org.iloni.swell.service

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.iloni.swell.data.AudioSession
import org.iloni.swell.service.Dumps.CLIENTS
import org.iloni.swell.service.Dumps.outputThread
import org.iloni.swell.service.Dumps.spotify
import org.iloni.swell.service.Dumps.track
import org.iloni.swell.service.EnhancedAccess.DUMP_PERMISSION
import org.iloni.swell.service.EnhancedAccess.NOTIFICATION_ACCESS
import org.iloni.swell.service.EnhancedDetection.Failing
import org.iloni.swell.service.EnhancedDetection.Problem
import org.iloni.swell.service.EnhancedDetection.Unavailable
import org.iloni.swell.service.EnhancedDetection.Waiting
import org.iloni.swell.service.EnhancedDetection.Working
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class EnhancedSessionsTest {
    private val missing = mutableSetOf<EnhancedAccess>()
    private var dump: suspend () -> String? = { Dumps.PHONE_SPEAKER }
    private var looks = 0
    private val announced = MutableStateFlow(emptyList<AudioSession>())
    private val players = MutableSharedFlow<Set<String>>()

    private fun TestScope.enhanced() =
        EnhancedSessions(
            missingAccess = { missing.toSet() },
            readDump = {
                looks++
                dump()
            },
            announced,
            backgroundScope,
        )

    private suspend fun TestScope.connect(
        sessions: EnhancedSessions,
        playing: Set<String> = setOf(SPOTIFY),
    ): Job {
        val job = backgroundScope.launch { sessions.follow(players) }
        runCurrent()
        players.emit(playing)
        advanceTimeBy(10_000)
        return job
    }

    private fun EnhancedSessions.ids() =
        state.value.sessions
            .map { it.session.id }

    @Test
    fun `it finds the session of a player that announced none`() =
        runTest {
            val sessions = enhanced()
            connect(sessions)

            assertEquals(Working(parseAudioFlingerDump(Dumps.PHONE_SPEAKER)!!), sessions.state.value)
            assertEquals(listOf(1201), sessions.ids())
        }

    @Test
    fun `it looks when something changed, and never otherwise`() =
        runTest {
            val sessions = enhanced()
            connect(sessions)
            assertEquals(1, looks)

            advanceTimeBy(24 * 60 * 60 * 1000L)
            assertEquals(1, looks)

            // A burst of changes is one look.
            repeat(5) { players.emit(setOf(SPOTIFY)) }
            advanceTimeBy(10_000)
            assertEquals(2, looks)

            dump = { Dumps.PHONE_BLUETOOTH }
            announced.value = listOf(AudioSession(1209, SPOTIFY))
            advanceTimeBy(10_000)
            assertEquals(3, looks)
            assertEquals(listOf(1209), sessions.ids())
        }

    @Test
    fun `it looks again, but not for ever, for a player that does not sound yet`() =
        runTest {
            dump = { Dumps.TABLET_IDLE }
            val sessions = enhanced()
            backgroundScope.launch { sessions.follow(players) }
            runCurrent()
            players.emit(setOf(SPOTIFY))
            advanceTimeBy(600)
            assertEquals(emptyList<Int>(), sessions.ids())

            dump = { Dumps.PHONE_SPEAKER }
            advanceTimeBy(1_000)
            assertEquals(listOf(1201), sessions.ids())
            assertEquals(2, looks)

            players.emit(setOf(SPOTIFY, "com.example.silent"))
            advanceTimeBy(60 * 60 * 1000L)
            assertEquals(5, looks)
        }

    @Test
    fun `a player that starts while another one stays silent is not kept waiting`() =
        runTest {
            dump = { Dumps.TABLET_IDLE }
            val sessions = enhanced()
            backgroundScope.launch { sessions.follow(players) }
            runCurrent()
            players.emit(setOf("com.example.silent"))
            // Now it waits 3 seconds for its last attempt.
            advanceTimeBy(1_600)
            assertEquals(2, looks)

            dump = { Dumps.PHONE_SPEAKER }
            players.emit(setOf("com.example.silent", SPOTIFY))
            advanceTimeBy(600)
            assertEquals(listOf(1201), sessions.ids())
        }

    @Test
    fun `without access nothing is read, and the state says what is missing`() =
        runTest {
            missing += listOf(DUMP_PERMISSION, NOTIFICATION_ACCESS)
            val sessions = enhanced()
            assertEquals(Unavailable(setOf(DUMP_PERMISSION, NOTIFICATION_ACCESS)), sessions.state.value)

            announced.value = listOf(AudioSession(5))
            sessions.refresh()
            advanceTimeBy(10_000)
            missing -= NOTIFICATION_ACCESS
            connect(sessions)

            // A denied attempt would be remembered by the audio server.
            assertEquals(0, looks)
            assertEquals(Unavailable(setOf(DUMP_PERMISSION)), sessions.state.value)
        }

    @Test
    fun `it begins once the permission is granted`() =
        runTest {
            missing += DUMP_PERMISSION
            val sessions = enhanced()
            connect(sessions)

            missing -= DUMP_PERMISSION
            sessions.refresh()
            advanceTimeBy(10_000)

            assertEquals(listOf(1201), sessions.ids())
        }

    @Test
    fun `it waits for Android to start the listener`() =
        runTest {
            val sessions = enhanced()
            advanceTimeBy(10_000)

            assertEquals(Waiting, sessions.state.value)
            assertEquals(0, looks)
        }

    @Test
    fun `a permission taken away ends it at the next change`() =
        runTest {
            val sessions = enhanced()
            connect(sessions)

            missing += DUMP_PERMISSION
            players.emit(setOf(SPOTIFY))
            advanceTimeBy(10_000)

            assertEquals(Unavailable(setOf(DUMP_PERMISSION)), sessions.state.value)
            assertEquals(1, looks)
        }

    @Test
    fun `notification access taken away ends it at once, and given back resumes it`() =
        runTest {
            val sessions = enhanced()
            val listener = connect(sessions)

            missing += NOTIFICATION_ACCESS
            listener.cancelAndJoin()
            assertEquals(Unavailable(setOf(NOTIFICATION_ACCESS)), sessions.state.value)

            missing -= NOTIFICATION_ACCESS
            connect(sessions)
            assertEquals(listOf(1201), sessions.ids())
        }

    @Test
    fun `a listener that Android stopped leaves nothing behind`() =
        runTest {
            val sessions = enhanced()
            connect(sessions).cancelAndJoin()

            assertEquals(Waiting, sessions.state.value)
        }

    @Test
    fun `access that goes during a look makes it count for nothing`() =
        runTest {
            val gate = CompletableDeferred<Unit>()
            dump = {
                gate.await()
                Dumps.PHONE_SPEAKER
            }
            val sessions = enhanced()
            val listener = connect(sessions)
            assertEquals(1, looks)

            listener.cancelAndJoin()
            gate.complete(Unit)
            advanceTimeBy(10_000)

            assertEquals(Waiting, sessions.state.value)
        }

    @Test
    fun `a dump that cannot be had keeps what was found, and is tried again a few times`() =
        runTest {
            val sessions = enhanced()
            connect(sessions)

            dump = { null }
            sessions.refresh()
            advanceTimeBy(60 * 60 * 1000L)
            assertEquals(4, looks)
            assertEquals(Problem.NOT_READ, (sessions.state.value as Failing).problem)
            assertEquals(listOf(1201), sessions.ids())

            dump = { Dumps.PHONE_BLUETOOTH }
            sessions.refresh()
            advanceTimeBy(10_000)
            assertEquals(listOf(1209), sessions.ids())
        }

    @Test
    fun `an unknown format is reported, and not tried again until something changes`() =
        runTest {
            dump = { "Something new\n" }
            val sessions = enhanced()
            connect(sessions)

            assertEquals(Failing(Problem.NOT_UNDERSTOOD, emptyList()), sessions.state.value)
            assertEquals(1, looks)
        }

    @Test
    fun `of too many sessions the one that sounds stays`() =
        runTest {
            val idle = (1..40).map { track(session = it, uid = 10_202) }
            dump = { CLIENTS + outputThread(spotify(), *idle.toTypedArray()) }
            val sessions = enhanced()
            connect(sessions)

            assertEquals(AnnouncedSessions.MAX_SESSIONS, sessions.ids().size)
            assertTrue(1201 in sessions.ids())
        }
}
