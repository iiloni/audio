package org.iloni.swell.routing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class ConnectionTest {
    private val address = BluetoothAddress.parse("AA:BB:CC:00:11:22")!!

    @Test
    fun `an address is the same in either case`() {
        assertEquals(address, BluetoothAddress.parse("aa:bb:cc:00:11:22"))
    }

    @Test
    fun `what does not tell devices apart is no address`() {
        val texts =
            listOf("", "AA:BB:CC:00:11", "AA:BB:CC:00:11:22:33", "AA-BB-CC-00-11-22", "GG:BB:CC:00:11:22") +
                listOf("02:00:00:00:00:00", "00:00:00:00:00:00", " AA:BB:CC:00:11:22", "AA:BB:CC:00:11:22\n")
        texts.forEach { assertNull(it, BluetoothAddress.parse(it)) }
    }

    @Test
    fun `an address never gets into a log by printing what has it`() {
        val printed = "$address ${Connection.Bluetooth(address, "Buds")} ${Connection.AndroidAuto(address, "Car")}"

        assertFalse(printed, "AA:BB" in printed)
    }

    @Test
    fun `a device stays the same under another name`() {
        assertEquals(Connection.Bluetooth(address, "Buds").key, Connection.Bluetooth(address, "Mine").key)
        assertEquals(Connection.AndroidAuto(address, "Car").key, Connection.AndroidAuto(address).key)
    }

    @Test
    fun `everything else is a connection of its own`() {
        val all =
            listOf(
                Connection.AndroidAuto(address, "Car"),
                Connection.Bluetooth(address, "Car"),
                Connection.Bluetooth(null, "Car"),
                Connection.Bluetooth(null, "wired"),
                Connection.Wired,
                Connection.Speaker,
            )
        assertEquals(all.size, all.distinctBy { it.key }.size)
        assertNotEquals(Connection.Bluetooth(null, "Car").key, Connection.Bluetooth(null, "car").key)
    }

    @Test
    fun `a device needs an address or a name, and no endless one`() {
        val broken =
            listOf(
                { Connection.Bluetooth(null, null) },
                { Connection.Bluetooth(null, " ") },
                { Connection.Bluetooth(address, "a".repeat(249)) },
                { Connection.AndroidAuto(address, "") },
            )
        broken.forEach { assertThrows(IllegalArgumentException::class.java) { it() } }
    }
}
