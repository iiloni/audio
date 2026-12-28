package org.iloni.audio.service

import android.content.ComponentName
import android.media.MediaMetadata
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
 * comes or goes. The same set comes again when a player that goes on playing begins something else, which can be in a new
 * audio session.
 *
 * Uses the package and whether it plays, and nothing about what. To be collected on the main thread. Fails with a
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
            // Registered before they are read, as nothing tells of a change in between.
            players.forEach { it.controller.registerCallback(it, handler) }
            players.forEach { it.update() }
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
    var playing = false
        private set

    fun update() {
        // Android 14 has no playback info for a session that just ended, though the SDK says there always is one.
        val info: MediaController.PlaybackInfo? = controller.playbackInfo
        // What is cast to another device has no sound here.
        playing =
            controller.playbackState?.state == PlaybackState.STATE_PLAYING &&
            info?.playbackType != MediaController.PlaybackInfo.PLAYBACK_TYPE_REMOTE
    }

    /** Comes for every seek and every change of position too. */
    override fun onPlaybackStateChanged(state: PlaybackState?) = reportIfChanged()

    /** Comes when casting starts or ends, and for every change of volume. */
    override fun onAudioInfoChanged(info: MediaController.PlaybackInfo) = reportIfChanged()

    /** Something else plays. What it is does not matter, and is not looked at. */
    override fun onMetadataChanged(metadata: MediaMetadata?) {
        if (playing) onChanged()
    }

    private fun reportIfChanged() {
        val before = playing
        update()
        if (playing != before) onChanged()
    }
}
