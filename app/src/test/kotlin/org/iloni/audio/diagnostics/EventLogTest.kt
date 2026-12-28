package org.iloni.audio.diagnostics

import org.iloni.audio.routing.BluetoothAddress
import org.iloni.audio.routing.BluetoothReading
import org.iloni.audio.routing.CarLink
import org.iloni.audio.routing.ConnectedDevice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.time.Instant
import kotlin.time.Duration

class EventLogTest {
    private var now = Instant.parse("2026-12-28T10:00:00Z")
    private val log = EventLog { now }

    @Test
    fun `events have their time, the oldest first`() {
        log.add(LogEvent.CarLinkSeen(CarLink.PROJECTION))
        now = now.plusSeconds(5)
        log.add(LogEvent.SessionRemoved(7))

        assertEquals(listOf(now.minusSeconds(5), now), log.entries.value.map { it.at })
        assertEquals(
            LogEvent.SessionRemoved(7),
            log.entries.value
                .last()
                .event,
        )
    }

    @Test
    fun `many sessions do not push out what happened to the output`() {
        log.add(LogEvent.AutoSwitchChanged(true))
        repeat(500) { log.add(LogEvent.SessionRemoved(it)) }
        repeat(60) { log.add(LogEvent.AutoSwitchChanged(false)) }

        val events = log.entries.value.map { it.event }
        assertEquals((450..499).toList(), events.filterIsInstance<LogEvent.SessionRemoved>().map { it.id })
        assertEquals(List(50) { LogEvent.AutoSwitchChanged(false) }, events.filterIsInstance<LogEvent.Routing>())
    }

    @Test
    fun `an address does not get out by printing an event`() {
        val device = ConnectedDevice(BluetoothAddress.parse("AA:BB:CC:00:00:01")!!, null, null, true, false)
        val event = LogEvent.CarCandidatesSeen(BluetoothReading.Devices(listOf(device)), emptyList(), Duration.ZERO)

        assertFalse("AA:BB" in event.toString())
    }
}
