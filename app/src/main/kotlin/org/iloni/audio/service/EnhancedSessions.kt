package org.iloni.audio.service

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/** What enhanced detection needs from the user. */
enum class EnhancedAccess {
    /** `android.permission.DUMP`, see [DumpPermission]. */
    DUMP_PERMISSION,

    /** Notification access for [PlayerListenerService], in Android's settings. */
    NOTIFICATION_ACCESS,
}

/** Whether sessions are found that no player announced, and why not. Only [Failing] is a fault. */
sealed interface EnhancedDetection {
    /** Those found, at most [AnnouncedSessions.MAX_SESSIONS]. */
    val sessions: List<DetectedSession> get() = emptyList()

    /** Not set up, or taken away again. */
    data class Unavailable(
        val missing: Set<EnhancedAccess>,
    ) : EnhancedDetection

    /** All access is there. Android has not started the listener yet, or the first look is under way. */
    data object Waiting : EnhancedDetection

    data class Working(
        override val sessions: List<DetectedSession>,
    ) : EnhancedDetection

    /** Keeps what was found before, as a session's number is never used again until the device restarts. */
    data class Failing(
        val problem: Problem,
        override val sessions: List<DetectedSession>,
    ) : EnhancedDetection

    enum class Problem {
        /** `dumpsys` did not run, took too long or said too much. */
        NOT_READ,

        /** It has a format that [parseAudioFlingerDump] does not know, probably of a newer Android. */
        NOT_UNDERSTOOD,
    }
}

/**
 * Finds the sessions of playing apps in the audio server's dump, also of those that announce none.
 *
 * It looks only when something changed: a player started, stopped or went on to something else ([follow]), a session was announced or closed, or
 * someone asked ([refresh]). Android tells no app that a permission was granted or revoked over ADB, so that is noticed
 * at the next of these. Without access nothing is read at all.
 */
class EnhancedSessions(
    private val missingAccess: () -> Set<EnhancedAccess>,
    /** See [DumpReader.read]. */
    private val readDump: suspend () -> String?,
    announced: Flow<*>,
    scope: CoroutineScope,
) {
    private val lock = Any()

    /** The packages that play now, or null while the listener is not connected. Changes only under [lock]. */
    private var playing: Set<String>? = null
    private val changes = Channel<Unit>(Channel.CONFLATED)
    private val mutableState = MutableStateFlow(withoutLooking(missingAccess()))

    val state: StateFlow<EnhancedDetection> = mutableState.asStateFlow()

    init {
        scope.launch { announced.collect { refresh() } }
        scope.launch { lookAfterChanges() }
    }

    /** Follows what [players] says is playing, for as long as the listener is connected: ends only when cancelled. */
    suspend fun follow(players: Flow<Set<String>>) {
        try {
            players.collect { packages ->
                synchronized(lock) { playing = packages }
                refresh()
            }
        } finally {
            val missing = missingAccess()
            synchronized(lock) {
                playing = null
                mutableState.value = withoutLooking(missing)
            }
        }
    }

    /** Looks again soon: after access was granted, when a screen shows [state], or when the output changed. */
    fun refresh() {
        changes.trySend(Unit)
    }

    private suspend fun lookAfterChanges() {
        var attempt = 0
        while (true) {
            val changed =
                if (attempt ==
                    0
                ) {
                    changes.receive()
                } else {
                    withTimeoutOrNull(RETRY_AFTER[attempt - 1]) { changes.receive() }
                }
            if (changed != null) {
                attempt = 0
                delay(SETTLE)
                // The rest of the same burst.
                changes.tryReceive()
            }
            attempt = if (look() || attempt == RETRY_AFTER.size) 0 else attempt + 1
        }
    }

    /** False if another look soon could find more. */
    private suspend fun look(): Boolean {
        val dump = if (canLook()) readDump() else null
        val found = dump?.let(::parseAudioFlingerDump)
        // Access can have gone meanwhile, and then what was read no longer counts.
        val missing = missingAccess()
        synchronized(lock) {
            val players = playing
            if (players == null || missing.isNotEmpty()) {
                mutableState.value = withoutLooking(missing)
                return true
            }
            if (found == null) {
                val problem =
                    if (dump == null) EnhancedDetection.Problem.NOT_READ else EnhancedDetection.Problem.NOT_UNDERSTOOD
                mutableState.value = EnhancedDetection.Failing(problem, mutableState.value.sessions)
                return dump != null
            }
            // Those that sound come last, like the latest announced, and are the last to go.
            mutableState.value =
                EnhancedDetection.Working(found.sortedBy { it.active }.takeLast(AnnouncedSessions.MAX_SESSIONS))
            // A player says that it plays before its sound has begun.
            val sounding = found.filter { it.active }.mapTo(HashSet()) { it.session.packageName }
            return sounding.containsAll(players)
        }
    }

    private fun canLook() = synchronized(lock) { playing != null } && missingAccess().isEmpty()

    private companion object {
        /** Changes come in bursts, and a player says that it plays a little before its sound begins. */
        val SETTLE = 500.milliseconds

        /** For a player whose sound was not there yet, and a dump that could not be read. */
        val RETRY_AFTER = listOf(1.seconds, 3.seconds)

        fun withoutLooking(missing: Set<EnhancedAccess>): EnhancedDetection =
            if (missing.isEmpty()) EnhancedDetection.Waiting else EnhancedDetection.Unavailable(missing)
    }
}
