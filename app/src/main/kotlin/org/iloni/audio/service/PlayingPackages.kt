package org.iloni.audio.service

import android.content.ComponentName
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow

/**
 * Which apps play media on this device, by their media sessions: now, and whenever one starts or stops, or a media session
 * comes or goes. The same set can come twice in a row.
 *
 * Reads the package and whether it plays, and nothing about what. To be collected on the main thread. Fails with a
 * [SecurityException] if [listener] has no notification access.
 */
fun MediaSessionManager.playingPackages(listener: ComponentName): Flow<Set<String>> =
    callbackFlow {
        val handler = Handler(Looper.getMainLooper())
        var players = emptyList<Player>()

        fun report() {
            trySend(players.filter { it.playing }.mapTo(HashSet()) { it.controller.packageName })
        }

        fun follow(controllers: List<MediaController>) {
            players.forEach { it.controller.unregisterCallback(it) }
            players = controllers.map { Player(it, ::report) }
            players.forEach { it.controller.registerCallback(it, handler) }
            report()
        }

        val onSessionsChanged = MediaSessionManager.OnActiveSessionsChangedListener { follow(it.orEmpty()) }
        addOnActiveSessionsChangedListener(onSessionsChanged, listener, handler)
        try {
            follow(getActiveSessions(listener))
            awaitClose()
        } finally {
            removeOnActiveSessionsChangedListener(onSessionsChanged)
            players.forEach { it.controller.unregisterCallback(it) }
        }
    }.buffer(Channel.CONFLATED)

private class Player(
    val controller: MediaController,
    private val onChanged: () -> Unit,
) : MediaController.Callback() {
    var playing = plays(controller.playbackState)
        private set

    /** Comes for every seek and every change of position too. */
    override fun onPlaybackStateChanged(state: PlaybackState?) {
        val now = plays(state)
        if (now == playing) return
        playing = now
        onChanged()
    }

    /** What is cast to another device has no sound here. */
    private fun plays(state: PlaybackState?): Boolean {
        // Android 14 has none for a session that just ended, though the SDK says there always is one.
        val info: MediaController.PlaybackInfo? = controller.playbackInfo
        return state?.state == PlaybackState.STATE_PLAYING &&
            info?.playbackType != MediaController.PlaybackInfo.PLAYBACK_TYPE_REMOTE
    }
}
