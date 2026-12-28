package org.iloni.audio.service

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
import org.iloni.audio.data.AudioSession
import org.iloni.audio.data.SessionRepository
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
    private var restored = false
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
                val before = mutableOpen.value
                val after = before.after(announcement)
                if (after == before) return@withLock
                mutableOpen.value = after
                try {
                    repository.save(after)
                } catch (e: IOException) {
                    Log.w(TAG, "Open sessions not saved", e)
                }
            }
        }

    private suspend fun restore() {
        if (restored) return
        try {
            mutableOpen.value = repository.load().takeLast(MAX_SESSIONS)
        } catch (e: IOException) {
            Log.w(TAG, "Open sessions not restored", e)
        }
        restored = true
    }

    companion object {
        /** Far more than play at once. Each can become an effect, and any app can announce any number of them. */
        const val MAX_SESSIONS = 16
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

/** Drops the oldest session of the package that has the most, so that one that never closes any only loses its own. */
private fun List<AudioSession>.withinLimit(): List<AudioSession> {
    if (size <= AnnouncedSessions.MAX_SESSIONS) return this
    val counts = groupingBy { it.packageName }.eachCount()
    val most = counts.values.max()
    return this - first { counts[it.packageName] == most }
}
