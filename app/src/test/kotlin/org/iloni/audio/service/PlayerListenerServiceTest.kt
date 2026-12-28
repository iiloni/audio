package org.iloni.audio.service

import android.app.Application
import android.app.NotificationManager
import android.content.ComponentName
import android.content.pm.PackageManager
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.iloni.audio.AudioApplication
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf

@RunWith(AndroidJUnit4::class)
class PlayerListenerServiceTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val component = ComponentName(app, PlayerListenerService::class.java)
    private val manager = app.getSystemService(MediaSessionManager::class.java)

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun player(
        packageName: String,
        state: Int,
    ): MediaController {
        val controller = MediaController(app, MediaSession(app, packageName).sessionToken)
        shadowOf(controller).setPackageName(packageName)
        shadowOf(controller).setPlaybackState(playback(state))
        return controller
    }

    private fun playback(state: Int) = PlaybackState.Builder().setState(state, 0, 1f).build()

    @Test
    fun `it tells who plays, whenever that changes`() {
        val spotify = player(SPOTIFY, PlaybackState.STATE_PLAYING)
        val other = player("com.example.player", PlaybackState.STATE_PAUSED)
        shadowOf(manager).addController(spotify)
        val seen = mutableListOf<Set<String>>()
        val scope = MainScope()
        scope.launch { manager.playingPackages(component).collect { seen += it } }
        idle()
        assertEquals(listOf(setOf(SPOTIFY)), seen)

        shadowOf(manager).addController(other)
        idle()
        assertEquals(setOf(SPOTIFY), seen.last())
        assertEquals(2, seen.size)

        shadowOf(other).executeOnPlaybackStateChanged(playback(PlaybackState.STATE_PLAYING))
        idle()
        assertEquals(setOf(SPOTIFY, "com.example.player"), seen.last())

        // A new position is no change.
        shadowOf(other).executeOnPlaybackStateChanged(playback(PlaybackState.STATE_PLAYING))
        idle()
        assertEquals(3, seen.size)

        shadowOf(spotify).executeOnPlaybackStateChanged(playback(PlaybackState.STATE_PAUSED))
        idle()
        assertEquals(setOf("com.example.player"), seen.last())

        scope.cancel()
        idle()
        assertEquals(emptyList<MediaController.Callback>(), shadowOf(other).callbacks)
    }

    @Test
    fun `Android is told to send it no notifications`() {
        val service = app.packageManager.getServiceInfo(component, PackageManager.GET_META_DATA)

        assertEquals(
            setOf("ongoing", "conversations", "alerting", "silent"),
            service.metaData
                .getString("android.service.notification.disabled_filter_types")
                ?.split("|")
                ?.toSet(),
        )
        assertEquals("android.permission.BIND_NOTIFICATION_LISTENER_SERVICE", service.permission)
    }

    @Test
    fun `the state follows the access and the listener`() {
        val notifications = app.getSystemService(NotificationManager::class.java)
        val enhanced = (app as AudioApplication).container.enhancedSessions
        shadowOf(app).grantPermissions(android.Manifest.permission.DUMP)
        assertEquals(
            EnhancedDetection.Unavailable(EnhancedAccess.entries.toSet()),
            enhanced.state.value,
        )

        shadowOf(notifications).setNotificationListenerAccessGranted(component, true)
        val service = Robolectric.buildService(PlayerListenerService::class.java).create()
        service.get().onListenerConnected()
        idle()
        service.get().onListenerDisconnected()
        idle()
        assertEquals(EnhancedDetection.Waiting, enhanced.state.value)

        service.get().onListenerConnected()
        idle()
        shadowOf(notifications).setNotificationListenerAccessGranted(component, false)
        service.destroy()
        idle()
        assertEquals(
            EnhancedDetection.Unavailable(setOf(EnhancedAccess.NOTIFICATION_ACCESS)),
            enhanced.state.value,
        )
    }
}
