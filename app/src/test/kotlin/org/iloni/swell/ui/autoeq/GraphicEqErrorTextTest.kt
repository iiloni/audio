package org.iloni.swell.ui.autoeq

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.iloni.swell.autoeq.GraphicEqError
import org.iloni.swell.autoeq.GraphicEqParser
import org.iloni.swell.autoeq.GraphicEqResult
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class GraphicEqErrorTextTest {
    private val resources = ApplicationProvider.getApplicationContext<Application>().resources

    private fun messageFor(text: String) =
        (GraphicEqParser.parse(text) as GraphicEqResult.Failure).error.message(resources)

    @Test
    fun `a message says which point is wrong and what it has to be`() {
        assertEquals("Point 2 must be a frequency and gain pair: \"21\"", messageFor("GraphicEQ: 20 1; 21"))
        assertEquals("Point 2 gain must be -120 to 40 dB: \"21 99\"", messageFor("GraphicEQ: 20 1; 21 99"))
        assertEquals(
            "Point 1 frequency must be 1 to 100000 Hz: \"0 1\"",
            messageFor("GraphicEQ: 0 1; 21 1"),
        )
        assertEquals("Unsupported line 2: \"Channel: L\"", messageFor("GraphicEQ: 20 1; 21 1\nChannel: L"))
    }

    @Test
    fun `a file that is too large is told the limit`() {
        assertEquals(
            "File exceeds the 256 KB limit.",
            GraphicEqError.TooLarge(256 * 1024).message(resources),
        )
    }
}
