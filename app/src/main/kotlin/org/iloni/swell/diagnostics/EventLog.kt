package org.iloni.swell.diagnostics

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.time.Instant
import java.time.InstantSource

/**
 * The last things that happened to the output, the profile and the sessions, to find out afterwards why the sound was as it
 * was. It is kept in memory only, and ends with the process.
 *
 * It has what logcat must not have: names of devices and profiles, Bluetooth addresses, and which apps play. [LogEvent] says
 * where. Take those out before anything of it leaves the device.
 */
class EventLog(
    private val clock: InstantSource = InstantSource.system(),
) {
    private val mutableEntries = MutableStateFlow(emptyList<LogEntry>())

    /** The oldest first, and at most [LIMIT] of each kind. */
    val entries: StateFlow<List<LogEntry>> = mutableEntries.asStateFlow()

    /** From any thread. */
    fun add(event: LogEvent) =
        mutableEntries.update { entries ->
            val isRouting = event is LogEvent.Routing
            val isFull = entries.count { it.event is LogEvent.Routing == isRouting } >= LIMIT
            val kept = if (isFull) entries - entries.first { it.event is LogEvent.Routing == isRouting } else entries
            kept + LogEntry(clock.instant(), event)
        }

    companion object {
        /** For routing and for sessions each, so that a player with many sessions does not push out how the car was found. */
        const val LIMIT = 50
    }
}

/** Not a data class: two of them are never the same, even at the same time. */
class LogEntry(
    val at: Instant,
    val event: LogEvent,
)
