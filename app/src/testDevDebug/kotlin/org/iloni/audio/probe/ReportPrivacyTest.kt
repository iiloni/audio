package org.iloni.audio.probe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** What a report may show of the owner's devices and settings. */
class ReportPrivacyTest {
    private val redaction = Redaction(ByteArray(32) { 1 })
    private val otherInstall = Redaction(ByteArray(32) { 2 })

    @Test
    fun `a label is stable on one install and unrelated on another`() {
        val address = "00:11:22:AA:BB:CC"
        val label = redaction.label("address", address)

        assertEquals(label, redaction.label("address", address.lowercase()))
        assertNotEquals(label, otherInstall.label("address", address))
        assertNotEquals(label, redaction.label("address", "00:11:22:AA:BB:CD"))
        assertFalse(label.orEmpty().contains("BB", ignoreCase = false))
    }

    @Test
    fun `nothing to hide has no label`() {
        assertNull(redaction.label("name", null))
        assertNull(redaction.label("name", " "))
    }

    @Test
    fun `only small numbers and switches show their value`() {
        assertEquals("1", safeSetting("1", redaction))
        assertEquals("-3.5", safeSetting("-3.5", redaction))
        assertEquals("true", safeSetting("true", redaction))
        assertEquals("null", safeSetting(null, redaction))
        for (private in listOf("Somebody's phone", "0123456789", "00:11:22:AA:BB:CC", "a;b=1")) {
            assertFalse(safeSetting(private, redaction).contains(private))
        }
    }

    @Test
    fun `snapshots differ by what was added, removed and changed`() {
        val changes = differences(mapOf("a" to "1", "b" to "1", "c" to "1"), mapOf("a" to "1", "b" to "0", "d" to "2"))

        assertEquals(mapOf("b" to "1 -> 0", "c" to "1 -> absent", "d" to "absent -> 2"), changes)
    }
}
