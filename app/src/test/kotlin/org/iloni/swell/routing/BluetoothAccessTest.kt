package org.iloni.swell.routing

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

class BluetoothAccessTest {
    @Test
    fun `only a refusal without a question leads to the settings`() {
        assertTrue(
            "A slow device",
            isRefusedUnasked(couldExplain = false, canExplain = false, after = 900.milliseconds),
        )

        val quick = 300.milliseconds
        assertFalse("The first refusal", isRefusedUnasked(couldExplain = false, canExplain = true, after = quick))
        assertFalse("The second", isRefusedUnasked(couldExplain = true, canExplain = false, after = quick))
        assertFalse("Closed", isRefusedUnasked(couldExplain = false, canExplain = false, after = 3.seconds))
    }
}
