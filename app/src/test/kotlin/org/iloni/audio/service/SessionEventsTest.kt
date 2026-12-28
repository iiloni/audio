package org.iloni.audio.service

import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.iloni.audio.diagnostics.EventLog
import org.iloni.audio.diagnostics.LogEvent
import org.iloni.audio.dsp.SessionState
import org.junit.Assert.assertEquals
import org.junit.Test

class SessionEventsTest {
    private val log = EventLog()
    private val player = ProcessedSession(7, "com.example.player", SessionState.Bypassed)

    private fun running(vararg sessions: ProcessedSession) =
        ProcessingState(ProcessingStatus.Running, sessions = sessions.toList())

    private suspend fun eventsOf(vararg states: ProcessingState): List<LogEvent> {
        flowOf(*states).logTo(log)
        return log.entries.value.map { it.event }
    }

    @Test
    fun `it tells what became of each session, once`() =
        runTest {
            val working = SessionState.Processing()
            val failed = SessionState.Failed("refused")
            val events =
                eventsOf(
                    ProcessingState(),
                    running(),
                    running(player),
                    running(player.copy(effect = working)),
                    running(player.copy(effect = working), ProcessedSession(9, null, failed)),
                    running(ProcessedSession(9, null, failed)),
                )

            assertEquals(
                listOf(
                    LogEvent.ServiceChanged(ProcessingStatus.Running),
                    LogEvent.SessionAdded(7, "com.example.player"),
                    LogEvent.EffectChanged(7, SessionState.Bypassed),
                    LogEvent.EffectChanged(7, working),
                    LogEvent.SessionAdded(9, null),
                    LogEvent.EffectChanged(9, failed),
                    LogEvent.SessionRemoved(7),
                ),
                events,
            )
        }

    @Test
    fun `the end of the service is one event, and says nothing about the players`() =
        runTest {
            val failure = ProcessingStatus.Failed(ServiceFailure.ERROR, "why")
            val events = eventsOf(running(player), ProcessingState(failure))

            assertEquals(LogEvent.ServiceChanged(failure), events.last())
            assertEquals(0, events.count { it is LogEvent.SessionRemoved })
        }
}
