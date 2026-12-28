package org.iloni.audio.diagnostics

import org.iloni.audio.routing.BluetoothAddress
import org.junit.Assert.assertEquals
import org.junit.Test

class NamesTest {
    @Test
    fun `the same thing has the same number, and kinds are counted apart`() {
        val names = NumberedNames()

        assertEquals("device 1", names.device("Buds"))
        assertEquals("device 2", names.device("Family car"))
        assertEquals("device 1", names.device("Buds"))
        assertEquals("profile 1", names.profile("Buds"))
        assertEquals("app 1", names.app("com.example.player"))
        assertEquals("address 1", names.address(BluetoothAddress.parse("AA:BB:CC:00:00:01")!!))
    }

    @Test
    fun `an address in any writing is taken out of a text, and other numbers stay`() {
        assertEquals("to [address]: refused", withoutAddresses("to aa:bb:cc:00:00:01: refused"))
        assertEquals("[address], [address]", withoutAddresses("AA-BB-CC-00-00-01, aa_bb_cc_00_00_01"))
        assertEquals("48000 Hz at 12:30:59.123456", withoutAddresses("48000 Hz at 12:30:59.123456"))
    }
}
