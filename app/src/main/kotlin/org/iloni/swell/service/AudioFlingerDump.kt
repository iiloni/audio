package org.iloni.swell.service

import org.iloni.swell.data.AudioSession

/** A session in which an app has media playback, whether it sounds now or is paused. */
data class DetectedSession(
    val session: AudioSession,
    val active: Boolean,
    val output: AudioOutput,
)

/** What a session plays on, as far as the dump says. */
data class AudioOutput(
    val ioHandle: Int,
    val sampleRateHz: Int?,
    /** Android's names, such as `AUDIO_DEVICE_OUT_SPEAKER`. Empty for an output that is connected to nothing. */
    val devices: Set<String>,
)

/**
 * The sessions with media playback in what `dumpsys media.audio_flinger` printed, or null if this is no format it knows.
 *
 * The format is no interface: it differs between Android versions, and apps can put text of their own into it. So a line
 * counts only where it is expected and when it matches as a whole, and everything else is skipped.
 *
 * Written from the dumps of the two target devices (Android 16 and 17) and, for Android 14, from `Threads.cpp`,
 * `Tracks.cpp` and `AudioFlinger.cpp` in AOSP's `services/audioflinger` (Apache-2.0).
 */
fun parseAudioFlingerDump(dump: String): List<DetectedSession>? {
    val parser = AudioFlingerParser()
    dump.lineSequence().filter { it.length <= MAX_LINE }.forEach(parser::take)
    return parser.result()
}

private class AudioFlingerParser {
    private data class Thread(
        val ioHandle: Int? = null,
        val sampleRateHz: Int? = null,
        val devices: Set<String> = emptySet(),
    )

    private class Track(
        val sessionId: Int,
        val uid: Int,
        val active: Boolean,
        val output: AudioOutput,
    )

    private var inClients = false
    private val uids = mutableMapOf<Int, Int>()
    private val names = mutableMapOf<Int, String>()

    private var thread: Thread? = null
    private var headerDue = false
    private var rowsLeft = 0
    private val tracks = mutableListOf<Track>()

    private var tablesRead = 0

    /** Tables and rows. */
    private var unknown = 0

    fun take(line: String) {
        val wasInClients = inClients
        inClients = false
        when {
            THREAD.containsMatchIn(line) -> {
                endTable()
                // MMAP playback has a table of its own, and takes no effects.
                thread = if (line.startsWith("Output") && "(MMAP" !in line) Thread() else null
            }

            headerDue -> {
                headerDue = false
                if (TRACK_HEADER.containsMatchIn(line)) tablesRead++ else skipTable()
            }

            rowsLeft > 0 -> {
                rowsLeft--
                val row = TRACK.find(line)
                if (row == null) unknown++ else track(row)?.let(tracks::add)
            }

            thread != null -> {
                thread = thread?.let { takeInThread(it, line) }
            }

            line == "Notification Clients:" || (wasInClients && CLIENT_HEADER.matches(line)) -> {
                inClients = true
            }

            wasInClients -> {
                inClients = takeClient(line)
            }
        }
    }

    fun result(): List<DetectedSession>? {
        endTable()
        // What was not understood may be the very track with the music, so "nothing plays" would be a guess.
        if (tablesRead == 0 || (tracks.isEmpty() && unknown > 0)) return null
        return tracks
            .groupBy { it.sessionId }
            .map { (id, tracks) ->
                val track = tracks.find { it.active } ?: tracks.last()
                DetectedSession(AudioSession(id, names[track.uid]), track.active, track.output)
            }
    }

    /** The thread with what [line] says about it. */
    private fun takeInThread(
        thread: Thread,
        line: String,
    ): Thread {
        IO_HANDLE.matchEntire(line)?.let { return thread.copy(ioHandle = it.groupValues[1].toIntOrNull()) }
        SAMPLE_RATE.matchEntire(line)?.let { return thread.copy(sampleRateHz = it.groupValues[1].toIntOrNull()) }
        DEVICES.matchEntire(line)?.let { match ->
            return thread.copy(devices = DEVICE.findAll(match.groupValues[1]).mapTo(LinkedHashSet()) { it.value })
        }
        TRACKS.matchEntire(line)?.let {
            rowsLeft = it.groupValues[1].toIntOrNull() ?: 0
            if (rowsLeft == 0) tablesRead++ else headerDue = true
        }
        return thread
    }

    /** A table cut off before its header was not read. */
    private fun endTable() {
        if (headerDue) skipTable()
        headerDue = false
        rowsLeft = 0
    }

    private fun skipTable() {
        unknown++
        rowsLeft = 0
    }

    private fun takeClient(line: String): Boolean {
        val (pid, uid, name) = CLIENT.matchEntire(line)?.destructured ?: return false
        val uidNumber = uid.toIntOrNull() ?: return true
        pid.toIntOrNull()?.let { uids[it] = uidNumber }
        if (canBePackageName(name)) names[uidNumber] = name
        return true
    }

    /** The track in [row] if it is media playback of an app. */
    private fun track(row: MatchResult): Track? {
        val (active, pid, uid, session, streamType, usage) = row.destructured
        // Android 14 has the process alone.
        val app = (if (uid.isEmpty()) uids[pid.toIntOrNull()] else uid.toIntOrNull()) ?: return null
        val id = session.toIntOrNull()?.takeIf { it > 0 } ?: return null
        if (!isApp(app) || !isMedia(streamType.toIntOrNull(), usage.toIntOrNull(radix = 16))) return null
        val on = thread ?: return null
        val output = AudioOutput(on.ioHandle ?: return null, on.sampleRateHz, on.devices)
        return Track(id, app, active == "yes", output)
    }

    private companion object {
        val CLIENT_HEADER = Regex("""\s*pid\s+uid\s+name\s*""")
        val CLIENT = Regex("""\s*(\d+)\s+(\d+)\s+(\S+)\s*""")

        /** Ends whatever came before it, also for a kind of thread that is not known. */
        val THREAD = Regex("""^-?\s?\w+ thread 0x[0-9a-f]+, name """)
        val IO_HANDLE = Regex("""\s+I/O handle: (\d+)""")
        val SAMPLE_RATE = Regex("""\s+Sample rate: (\d+) Hz""")
        val DEVICES = Regex("""\s+Output devices: (.*)""")
        val DEVICE = Regex("""AUDIO_DEVICE_OUT_[A-Z0-9_]+""")
        val TRACKS = Regex("""\s+(\d+) Tracks(?: of which \d+ are active)?""")

        /** The columns up to the last one that is read. What follows them differs more between versions. */
        val TRACK_HEADER =
            Regex(
                """^\s*Type\s+Id\s+Active\s+Client(?:\(pid/uid\))?\s+Session\s+Port Id\s+S\s+Flags\s+""" +
                    """Format\s+Chn mask\s+SRate\s+ST\s+Usg\s+CT\s""",
            )

        /** Active, pid, uid, session, stream type and usage. A row can begin with F and a number, and with a letter. */
        val TRACK =
            Regex(
                """^\s*(?:F\d+\s+)?(?:[A-Z?]\s+)?\d+\s+(yes|no)\s+(\d+)(?:/\s*(\d+))?\s+(\d+)\s+\d+\s+\S{1,2}\s+""" +
                    """0x[0-9A-F]+\s+[0-9A-F]{8}\s+[0-9A-F]{8}\s+\d+\s+(\d+)\s+([0-9a-f]+)\s+[0-9a-f]+\s""",
            )
    }
}

/** An installed app, of any user, and not a part of the system. The numbers are those of `android.os.Process`. */
private fun isApp(uid: Int) = uid % UIDS_PER_USER in FIRST_APP_UID..LAST_APP_UID

/** Media by its usage, or by the music stream if a player names no usage. Not calls, alarms, notifications or games. */
private fun isMedia(
    streamType: Int?,
    usage: Int?,
) = usage == USAGE_MEDIA || (usage == USAGE_UNKNOWN && streamType == STREAM_MUSIC)

internal const val UIDS_PER_USER = 100_000
private const val FIRST_APP_UID = 10_000
private const val LAST_APP_UID = 19_999

// As in android.media.AudioAttributes and AudioManager, which this file does without.
private const val USAGE_UNKNOWN = 0
private const val USAGE_MEDIA = 1
private const val STREAM_MUSIC = 3

/** Those that are read have some 330 characters. The histories of power use, which are not, have thousands. */
private const val MAX_LINE = 1_000
