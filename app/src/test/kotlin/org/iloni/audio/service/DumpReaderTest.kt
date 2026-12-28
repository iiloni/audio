package org.iloni.audio.service

import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/** With this computer's own commands in place of `dumpsys`, and Robolectric only for Android's log. */
@RunWith(AndroidJUnit4::class)
class DumpReaderTest {
    private fun reader(
        script: String,
        timeout: Duration = 30.seconds,
        maxBytes: Int = 1_000,
    ) = DumpReader(listOf("/bin/sh", "-c", script), timeout, maxBytes)

    @Test
    fun `it returns what the command prints, without its errors`() =
        runBlocking {
            assertEquals("one\ntwo\n", reader("echo one; echo wrong >&2; echo two").read())
        }

    @Test
    fun `a dump that is too long counts for nothing, and is not read to its end`() =
        runBlocking {
            assertEquals("12345", reader("printf 12345", maxBytes = 5).read())
            assertNull(reader("printf 123456", maxBytes = 5).read())
            assertNull(reader("yes").read())
        }

    @Test
    fun `a command that hangs is given up`() =
        runBlocking {
            assertNull(reader("echo begun; exec sleep 600", timeout = 300.milliseconds).read())
        }

    @Test
    fun `cancelling ends the command too`() =
        runBlocking {
            val reading = launch { reader("exec sleep 600").read() }
            delay(300)
            reading.cancelAndJoin()
        }

    @Test
    fun `a missing command is no failure`() =
        runBlocking {
            assertNull(DumpReader(listOf("/no/such/command")).read())
        }
}
