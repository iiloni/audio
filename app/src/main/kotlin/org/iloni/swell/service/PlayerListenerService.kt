package org.iloni.swell.service

import android.content.ComponentName
import android.media.session.MediaSessionManager
import android.service.notification.NotificationListenerService
import android.util.Log
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import org.iloni.swell.SwellApplication

/**
 * Tells [EnhancedSessions] when a player starts or stops, once the user gave the app notification access.
 *
 * Android ties the media sessions of other apps to that access. **Notifications themselves are neither needed nor received:**
 * the manifest turns every type of them off, and nothing here overrides what would handle one. Being bound also keeps the
 * process there, so that a player is noticed while no other part of the app runs.
 */
class PlayerListenerService : NotificationListenerService() {
    private val scope = MainScope()
    private var following: Job? = null

    override fun onListenerConnected() {
        val previous = following
        following =
            scope.launch {
                // Its end marks the listener as gone, which must not come after this one's beginning.
                previous?.cancelAndJoin()
                val sessions = (application as SwellApplication).container.enhancedSessions
                val manager = getSystemService(MediaSessionManager::class.java)
                try {
                    sessions.follow(
                        manager.playingPackages(ComponentName(application, PlayerListenerService::class.java)),
                    )
                } catch (e: SecurityException) {
                    Log.w(TAG, "Notification access is gone", e)
                }
            }
    }

    override fun onListenerDisconnected() {
        following?.cancel()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private companion object {
        const val TAG = "PlayerListenerService"
    }
}
