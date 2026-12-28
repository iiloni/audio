package org.iloni.audio.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import org.iloni.audio.AudioApplication

/** Hears players announce their sessions, also when the app is not running, and starts the service if it should be. */
class SessionReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        val announcement = intent.toSessionAnnouncement() ?: return
        val container = (context.applicationContext as AudioApplication).container
        // Keeps the process until the change is saved and the service was asked for. The system also holds back the next
        // broadcast until then, so a flood of them cannot pile up here.
        val pending = goAsync()
        val saved = container.announcedSessions.announce(announcement)
        if (announcement is SessionAnnouncement.Opened) {
            container.processing.startIfOn().invokeOnCompletion { saved.invokeOnCompletion { pending.finish() } }
        } else {
            saved.invokeOnCompletion { pending.finish() }
        }
    }
}
