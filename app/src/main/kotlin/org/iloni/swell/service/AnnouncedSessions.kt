package org.iloni.swell.service

import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.iloni.swell.data.AudioSession
import org.iloni.swell.data.SessionRepository
import java.io.IOException

/**
 * The sessions that players have announced and not closed.
 *
 * They are saved, and restored when the process starts again: a player announces a session once, and an effect can still be
 * attached to it later. Without that, music that is playing would stay unprocessed until the player opens another one.
 * A session whose player died without closing it stays until the device restarts or newer ones push it out. An effect on
 * it has nothing to process.
 */
class AnnouncedSessions(
    private val repository: SessionRepository,
    private val scope: CoroutineScope,
) {
    private val mutex = Mutex()

    /** What storage holds, or null while it could not be read. */
    private var stored: List<AudioSession>? = null

    /** Taken in while storage could not be read, to be applied to its content once it can. */
    private var early = emptyList<SessionAnnouncement>()
    private val mutableOpen = MutableStateFlow(emptyList<AudioSession>())

    /** The latest announced last. Empty until what was saved has been read. */
    val open: StateFlow<List<AudioSession>> = mutableOpen.asStateFlow()

    init {
        scope.launch { mutex.withLock { restore() } }
    }

    /**
     * Takes in one announcement, after all that came before it. The job ends when it is saved.
     *
     * It starts on the caller's thread, so that announcements queue for the mutex, which is fair, in the order of the calls.
     */
    fun announce(announcement: SessionAnnouncement): Job =
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            mutex.withLock {
                restore()
                mutableOpen.value = mutableOpen.value.after(announcement)
                if (stored == null) {
                    early = (early + announcement).takeLast(MAX_EARLY)
                } else {
                    save()
                }
            }
        }

    private suspend fun restore() {
        if (stored != null) return
        try {
            val saved = repository.load()
            stored = saved
            mutableOpen.value = early.fold(saved.takeLast(MAX_SESSIONS)) { sessions, next -> sessions.after(next) }
            early = emptyList()
        } catch (e: IOException) {
            // The next announcement tries again. Until then nothing is saved over what could not be read.
            Log.w(TAG, "Open sessions not restored", e)
        }
    }

    private suspend fun save() {
        val sessions = mutableOpen.value
        if (sessions == stored) return
        try {
            repository.save(sessions)
            stored = sessions
        } catch (e: IOException) {
            Log.w(TAG, "Open sessions not saved", e)
        }
    }

    companion object {
        /** Far more than play at once. Each can become an effect, and any app can announce any number of them. */
        const val MAX_SESSIONS = 16
        private const val MAX_EARLY = 64
        private const val TAG = "AnnouncedSessions"
    }
}

/** These sessions, the latest announced last, once [announcement] is taken in. */
internal fun List<AudioSession>.after(announcement: SessionAnnouncement): List<AudioSession> =
    when (announcement) {
        is SessionAnnouncement.Closed -> {
            filterNot { it.id == announcement.sessionId }
        }

        is SessionAnnouncement.Opened -> {
            val session = announcement.session
            val known = find { it.id == session.id }
            val named = session.copy(packageName = session.packageName ?: known?.packageName)
            (filterNot { it.id == session.id } + named).withinLimit()
        }
    }

/**
 * Drops the oldest session of the package that has the most, so that a player that forgets to close its own pushes out no
 * other's. This is no protection from a hostile app, which can use any package's name, or simply close the session.
 */
private fun List<AudioSession>.withinLimit(): List<AudioSession> {
    if (size <= AnnouncedSessions.MAX_SESSIONS) return this
    val counts = groupingBy { it.packageName }.eachCount()
    val most = counts.values.max()
    return this - first { counts[it.packageName] == most }
}
