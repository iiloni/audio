package org.iloni.swell.service

import android.Manifest
import android.app.Application
import android.os.Parcel
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.iloni.swell.service.DumpPermission.Result
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

@RunWith(AndroidJUnit4::class)
class DumpPermissionTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val shizuku = FakeShizuku()
    private var grants = 0
    private val permission = DumpPermission(app, shizuku) { grants++ }

    private fun setGranted(granted: Boolean) =
        shadowOf(app).run {
            if (granted) grantPermissions(Manifest.permission.DUMP) else denyPermissions(Manifest.permission.DUMP)
        }

    private fun grant() = runBlocking { permission.grantThroughShizuku() }

    @Test
    fun `the command names this very app`() {
        assertEquals("adb shell pm grant --user 0 ${app.packageName} android.permission.DUMP", permission.adbCommand)
    }

    @Test
    fun `granted over ADB, and revoked, is seen at once`() {
        assertFalse(permission.granted)
        setGranted(true)
        assertTrue(permission.granted)
        setGranted(false)
        assertFalse(permission.granted)
    }

    @Test
    fun `Shizuku grants it, and asks the user only if it has to`() {
        shizuku.onGrant = { setGranted(true) }
        assertEquals(Result.GRANTED, grant())
        assertEquals(0, shizuku.questions)
        assertEquals(1, grants)

        setGranted(false)
        shizuku.now = ShizukuState.NOT_ALLOWED
        assertEquals(Result.GRANTED, grant())
        assertEquals(1, shizuku.questions)
    }

    @Test
    fun `a permission that is there needs no Shizuku`() {
        shizuku.now = ShizukuState.NOT_RUNNING
        setGranted(true)

        assertEquals(Result.GRANTED, grant())
    }

    @Test
    fun `without Shizuku, or against the user's will, nothing is run`() {
        shizuku.onGrant = { error("Not to be run") }

        shizuku.now = ShizukuState.NOT_RUNNING
        assertEquals(Result.SHIZUKU_NOT_RUNNING, grant())
        shizuku.now = ShizukuState.REFUSED
        assertEquals(Result.REFUSED, grant())
        shizuku.now = ShizukuState.NOT_ALLOWED
        shizuku.answer = { false }
        assertEquals(Result.REFUSED, grant())
        shizuku.answer = {
            shizuku.now = ShizukuState.NOT_RUNNING
            false
        }
        assertEquals(Result.SHIZUKU_NOT_RUNNING, grant())
        assertEquals(0, grants)
    }

    @Test
    fun `a command that did nothing is a failure`() {
        assertEquals(Result.FAILED, grant())
        assertEquals(0, grants)
    }

    @Test
    fun `where Shizuku is not installed, its real client says so and does nothing`() =
        runBlocking {
            val absent = ShizukuApp(app)

            assertEquals(ShizukuState.NOT_RUNNING, absent.currentState())
            assertEquals(ShizukuState.NOT_RUNNING, absent.state.first())
            assertFalse(absent.ask())
            absent.grantDump()
            assertEquals(Result.SHIZUKU_NOT_RUNNING, DumpPermission(app, absent) { grants++ }.grantThroughShizuku())
        }

    @Test
    fun `the service for Shizuku has the constructor it needs, and knows no other command`() {
        val service = DumpGrantService::class.java.getConstructor().newInstance()
        val data = Parcel.obtain()
        val reply = Parcel.obtain()

        assertFalse(service.transact(DumpGrantService.GRANT + 1, data, reply, 0))

        reply.recycle()
        data.recycle()
    }

    private class FakeShizuku : Shizuku {
        var now = ShizukuState.READY
        var questions = 0
        var answer: () -> Boolean = { true }
        var onGrant: () -> Unit = {}

        override val state get() = flowOf(now)

        override fun currentState() = now

        override suspend fun ask(): Boolean {
            questions++
            return answer()
        }

        override suspend fun grantDump() = onGrant()
    }
}
