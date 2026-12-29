package org.iloni.swell.service

import android.app.Application
import android.app.NotificationManager
import android.content.ComponentName
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaController.PlaybackInfo
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.iloni.swell.SwellApplication
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.PlaybackInfoBuilder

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

    private fun MediaController.change(state: Int) {
        shadowOf(this).setPlaybackState(playback(state))
        shadowOf(this).executeOnPlaybackStateChanged(playback(state))
        idle()
    }

    private fun MediaController.cast(on: Boolean) {
        val type = if (on) PlaybackInfo.PLAYBACK_TYPE_REMOTE else PlaybackInfo.PLAYBACK_TYPE_LOCAL
        val info =
            PlaybackInfoBuilder
                .newBuilder()
                .setVolumeType(type)
                .setAudioAttributes(AudioAttributes.Builder().build())
                .build()
        shadowOf(this).setPlaybackInfo(info)
        shadowOf(this).callbacks.forEach { it.onAudioInfoChanged(info) }
        idle()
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

        other.change(PlaybackState.STATE_PLAYING)
        assertEquals(setOf(SPOTIFY, "com.example.player"), seen.last())

        // A new position is no change, but a new title can have a new session.
        other.change(PlaybackState.STATE_PLAYING)
        assertEquals(3, seen.size)
        shadowOf(other).executeOnMetadataChanged(MediaMetadata.Builder().build())
        idle()
        assertEquals(4, seen.size)

        spotify.change(PlaybackState.STATE_PAUSED)
        assertEquals(setOf("com.example.player"), seen.last())
        shadowOf(spotify).executeOnMetadataChanged(MediaMetadata.Builder().build())
        idle()
        assertEquals(5, seen.size)

        // Casting moves the sound to another device, and back.
        other.cast(true)
        assertEquals(emptySet<String>(), seen.last())
        other.cast(false)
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
        val enhanced = (app as SwellApplication).container.enhancedSessions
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
