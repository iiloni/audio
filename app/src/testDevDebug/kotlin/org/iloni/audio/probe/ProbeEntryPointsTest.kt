package org.iloni.audio.probe

import android.Manifest
import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.media.audiofx.AudioEffect
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Who can make the tool do something, and what it keeps of what other apps send. */
@RunWith(AndroidJUnit4::class)
class ProbeEntryPointsTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val packages = app.packageManager
    private val store = ProbeStore(app)

    private fun name(type: Class<*>) = ComponentName(app, type)

    private fun announce(
        action: String,
        session: Int,
        player: String = SPOTIFY,
    ) = SessionReceiver().onReceive(
        app,
        Intent(action)
            .putExtra(AudioEffect.EXTRA_AUDIO_SESSION, session)
            .putExtra(AudioEffect.EXTRA_PACKAGE_NAME, player),
    )

    private fun lastOpen(player: String?) = lastOpenSession(store.sessionEvents(), player, bootCount(app))

    private val open = AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION
    private val close = AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION

    @Test
    fun `only the adb shell can send commands`() {
        val activity = packages.getActivityInfo(name(ProbeCommandActivity::class.java), 0)
        val receiver = packages.getReceiverInfo(name(ProbeCommandReceiver::class.java), 0)

        assertEquals(Manifest.permission.DUMP, activity.permission)
        assertEquals(Manifest.permission.DUMP, receiver.permission)
    }

    @Test
    fun `other apps cannot reach the services`() {
        val found = packages.getPackageInfo(app.packageName, PackageManager.GET_SERVICES).services.orEmpty()
        val own = found.filter { it.name.startsWith("org.iloni.audio.probe") }

        assertEquals(3, own.size)
        for (service in own) assertFalse(service.name, service.exported)
    }

    @Test
    fun `the last open session is the player's newest that was not closed`() {
        announce(open, 11)
        announce(open, 22)
        announce(open, 33, player = "com.example.other")
        assertEquals(22, lastOpen(SPOTIFY))

        announce(close, 22)
        assertEquals(11, lastOpen(SPOTIFY))
        assertEquals(33, lastOpen(null))

        announce(close, 11)
        assertNull(lastOpen(SPOTIFY))
    }

    @Test
    fun `a session from before a restart is gone`() {
        announce(open, 11)

        assertNull(lastOpenSession(store.sessionEvents(), SPOTIFY, bootCount(app) + 1))
    }

    @Test
    fun `whatever takes a while needs the screen`() {
        assertTrue(ProbeRunner.measures("a", Args.of()))
        assertTrue(ProbeRunner.measures("d", Args.of("action" to "measure")))
        assertFalse(ProbeRunner.measures("d", Args.of("action" to "attach")))
        assertFalse(ProbeRunner.measures("g", Args.of()))
    }

    @Test
    fun `what cannot be a session is not kept`() {
        announce(open, 0)
        announce(open, -4)
        announce("com.example.SOMETHING", 5)
        announce(open, 7, player = "x".repeat(10_000))

        val events = store.sessionEvents()
        assertEquals(1, events.size)
        assertTrue(events.single().toString().length < 1000)
    }
}
