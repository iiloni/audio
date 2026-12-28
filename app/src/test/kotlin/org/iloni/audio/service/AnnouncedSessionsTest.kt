package org.iloni.audio.service

import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.iloni.audio.data.AudioSession
import org.iloni.audio.data.SessionRepository
import org.iloni.audio.service.AnnouncedSessions.Companion.MAX_SESSIONS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.IOException

private const val PLAYER = "com.example.player"
private const val OTHER = "com.example.other"

/** With Robolectric only for Android's log. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class AnnouncedSessionsTest {
    private val repository = FakeSessionRepository()

    private fun opened(
        id: Int,
        player: String? = PLAYER,
    ) = SessionAnnouncement.Opened(AudioSession(id, player))

    private fun after(vararg announcements: SessionAnnouncement) =
        announcements.fold(emptyList<AudioSession>()) { sessions, next -> sessions.after(next) }

    @Test
    fun `a session is open until it is closed`() {
        assertEquals(listOf(AudioSession(1, PLAYER)), after(opened(1)))
        assertEquals(emptyList<AudioSession>(), after(opened(1), SessionAnnouncement.Closed(1)))
    }

    @Test
    fun `a player can move to a new session and have several`() {
        assertEquals(listOf(AudioSession(2, PLAYER)), after(opened(1), SessionAnnouncement.Closed(1), opened(2)))
        assertEquals(listOf(1, 2), after(opened(1), opened(2)).map { it.id })
    }

    @Test
    fun `closing an unknown session changes nothing`() {
        assertEquals(listOf(1), after(opened(1), SessionAnnouncement.Closed(2)).map { it.id })
    }

    @Test
    fun `a session announced twice is there once, and counts as the latest`() {
        assertEquals(listOf(AudioSession(1, PLAYER)), after(opened(1), opened(1)))
        assertEquals(listOf(2, 1), after(opened(1), opened(2), opened(1)).map { it.id })
    }

    @Test
    fun `a repeated session takes a new name but does not lose its name`() {
        assertEquals(listOf(AudioSession(1, OTHER)), after(opened(1), opened(1, OTHER)))
        assertEquals(listOf(AudioSession(1, PLAYER)), after(opened(1), opened(1, null)))
        assertEquals(listOf(AudioSession(1, PLAYER)), after(opened(1, null), opened(1)))
    }

    @Test
    fun `a player that never closes its sessions pushes out only its own`() {
        val leaks = (100..200).map { opened(it, OTHER) }

        val open = after(opened(1), *leaks.toTypedArray())

        assertEquals(MAX_SESSIONS, open.size)
        assertEquals(1, open.first().id)
        assertEquals(200, open.last().id)
    }

    @Test
    fun `among many players the oldest session goes first`() {
        val open = after(*(1..MAX_SESSIONS + 1).map { opened(it, "com.example.p$it") }.toTypedArray())

        assertEquals((2..MAX_SESSIONS + 1).toList(), open.map { it.id })
    }

    @Test
    fun `sessions saved by an earlier process are open again, without an announcement`() =
        runTest {
            repository.saved = listOf(AudioSession(1, PLAYER))

            val sessions = AnnouncedSessions(repository, backgroundScope)
            runCurrent()

            assertEquals(listOf(1), sessions.open.value.map { it.id })
        }

    @Test
    fun `announcements wait for what was saved, and keep their order`() =
        runTest {
            repository.saved = listOf(AudioSession(1, PLAYER))
            val gate = CompletableDeferred<Unit>()
            repository.beforeLoad = { gate.await() }
            val sessions = AnnouncedSessions(repository, backgroundScope)

            val jobs =
                listOf(SessionAnnouncement.Closed(1), opened(2), SessionAnnouncement.Closed(2), opened(3))
                    .map(sessions::announce)
            runCurrent()
            assertEquals(emptyList<AudioSession>(), sessions.open.value)
            gate.complete(Unit)
            runCurrent()

            assertTrue(jobs.all { it.isCompleted })
            assertEquals(listOf(3), sessions.open.value.map { it.id })
            assertEquals(sessions.open.value, repository.saved)
        }

    @Test
    fun `an announcement that changes nothing is not saved`() =
        runTest {
            val sessions = AnnouncedSessions(repository, backgroundScope)

            sessions.announce(opened(1)).join()
            sessions.announce(opened(1)).join()
            sessions.announce(SessionAnnouncement.Closed(5)).join()

            assertEquals(1, repository.saves)
        }

    @Test
    fun `sessions are followed even when storage fails`() =
        runTest {
            repository.beforeLoad = { throw IOException("load") }
            repository.beforeSave = { throw IOException("save") }
            val sessions = AnnouncedSessions(repository, backgroundScope)

            sessions.announce(opened(1)).join()
            sessions.announce(opened(2)).join()

            assertEquals(listOf(1, 2), sessions.open.value.map { it.id })
        }

    @Test
    fun `saved sessions that could not be read at first are neither lost nor overwritten`() =
        runTest {
            repository.saved = listOf(AudioSession(1, PLAYER), AudioSession(2, PLAYER))
            repository.beforeLoad = { throw IOException("load") }
            val sessions = AnnouncedSessions(repository, backgroundScope)

            sessions.announce(SessionAnnouncement.Closed(1)).join()
            sessions.announce(opened(3)).join()
            assertEquals(listOf(3), sessions.open.value.map { it.id })
            assertEquals(listOf(1, 2), repository.saved.map { it.id })

            repository.beforeLoad = {}
            sessions.announce(opened(4)).join()
            assertEquals(listOf(2, 3, 4), sessions.open.value.map { it.id })
            assertEquals(sessions.open.value, repository.saved)
        }

    @Test
    fun `what could not be saved is saved with the next announcement, even a repeated one`() =
        runTest {
            repository.beforeSave = { throw IOException("save") }
            val sessions = AnnouncedSessions(repository, backgroundScope)
            sessions.announce(opened(1)).join()

            repository.beforeSave = {}
            sessions.announce(opened(1)).join()

            assertEquals(listOf(1), repository.saved.map { it.id })
        }

    private class FakeSessionRepository : SessionRepository {
        var saved = emptyList<AudioSession>()
        var saves = 0
        var beforeLoad: suspend () -> Unit = {}
        var beforeSave: suspend () -> Unit = {}

        override suspend fun load(): List<AudioSession> {
            beforeLoad()
            return saved
        }

        override suspend fun save(sessions: List<AudioSession>) {
            beforeSave()
            saves++
            saved = sessions
        }
    }
}
