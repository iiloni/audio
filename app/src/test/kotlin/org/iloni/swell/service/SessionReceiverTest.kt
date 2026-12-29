package org.iloni.swell.service

import android.app.Application
import android.content.Intent
import android.media.audiofx.AudioEffect
import android.os.BadParcelableException
import android.os.Looper
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.iloni.swell.SwellApplication
import org.iloni.swell.data.AudioSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

private const val OPEN = AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION
private const val CLOSE = AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION
private const val PLAYER = "com.example.player"

@RunWith(AndroidJUnit4::class)
class SessionReceiverTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val container = (app as SwellApplication).container

    private fun broadcast(
        action: String,
        session: Int?,
        player: String? = PLAYER,
    ) = Intent(action).apply {
        session?.let { putExtra(AudioEffect.EXTRA_AUDIO_SESSION, it) }
        player?.let { putExtra(AudioEffect.EXTRA_PACKAGE_NAME, it) }
    }

    private fun send(intent: Intent) {
        app.sendBroadcast(intent)
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun awaitTargets(ids: Set<Int>) =
        runBlocking { withTimeout(10_000) { container.effectTargets.first { it.sessionIds == ids } } }

    @Test
    fun `players' broadcasts reach the manifest's receiver and decide what gets an effect`() {
        Settings.Global.putInt(app.contentResolver, Settings.Global.BOOT_COUNT, 3)

        send(broadcast(OPEN, 41))
        assertEquals(EffectTargets.Players(listOf(AudioSession(41, PLAYER))), awaitTargets(setOf(41)))

        send(broadcast(CLOSE, 41))
        send(broadcast(OPEN, 49))
        awaitTargets(setOf(49))

        runBlocking { container.settings.setLegacyMode(true) }
        awaitTargets(setOf(0))
        runBlocking { container.settings.setLegacyMode(false) }
        awaitTargets(setOf(49))
    }

    @Test
    fun `a session needs a possible number`() {
        for (session in listOf(null, 0, -1, AudioEffect.ERROR_BAD_VALUE, Int.MIN_VALUE)) {
            assertNull("$session", broadcast(OPEN, session).toSessionAnnouncement())
            assertNull("$session", broadcast(CLOSE, session).toSessionAnnouncement())
        }
        assertNull(broadcast(OPEN, null).putExtra(AudioEffect.EXTRA_AUDIO_SESSION, "41").toSessionAnnouncement())
    }

    @Test
    fun `a session without a possible package is kept without one`() {
        for (player in listOf(
            null,
            "",
            "player",
            "com.example.",
            "com example",
            "<b>com.example</b>",
            "a." + "b".repeat(300),
        )) {
            assertEquals(
                "$player",
                SessionAnnouncement.Opened(AudioSession(41, null)),
                broadcast(OPEN, 41, player).toSessionAnnouncement(),
            )
        }
    }

    @Test
    fun `closing needs no package`() {
        assertEquals(SessionAnnouncement.Closed(41), broadcast(CLOSE, 41, null).toSessionAnnouncement())
    }

    @Test
    fun `other actions and malformed extras are ignored`() {
        val malformed =
            object : Intent(OPEN) {
                override fun getIntExtra(
                    name: String?,
                    defaultValue: Int,
                ): Int = throw BadParcelableException("malformed")
            }

        assertNull(malformed.toSessionAnnouncement())
        assertNull(broadcast("org.example.OTHER", 41).toSessionAnnouncement())
    }
}
