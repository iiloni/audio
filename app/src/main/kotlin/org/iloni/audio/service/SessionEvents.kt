package org.iloni.audio.service

import kotlinx.coroutines.flow.Flow
import org.iloni.audio.diagnostics.EventLog
import org.iloni.audio.diagnostics.LogEvent

/** Writes down what becomes of the service and of each session, for as long as it is collected. */
internal suspend fun Flow<ProcessingState>.logTo(log: EventLog) {
    var last = ProcessingState()
    collect { state ->
        if (state.status != last.status) log.add(LogEvent.ServiceChanged(state.status))
        // Without the service there are no sessions to follow. That says nothing about the players.
        if (state.isFollowing) logSessions(last.sessions, state.sessions, log)
        last = state
    }
}

private val ProcessingState.isFollowing
    get() = status == ProcessingStatus.Running || status == ProcessingStatus.Bypassed

private fun logSessions(
    before: List<ProcessedSession>,
    now: List<ProcessedSession>,
    log: EventLog,
) {
    val known = before.associateBy { it.id }
    val ids = now.mapTo(HashSet()) { it.id }
    before.filterNot { it.id in ids }.forEach { log.add(LogEvent.SessionRemoved(it.id)) }
    for (session in now) {
        val old = known[session.id]
        if (old == null) log.add(LogEvent.SessionAdded(session.id, session.packageName))
        // By kind: what a running effect did not take as asked changes with every move of a slider.
        if (old?.effect?.javaClass != session.effect.javaClass) {
            log.add(LogEvent.EffectChanged(session.id, session.effect))
        }
    }
}
