package org.iloni.audio.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import org.iloni.audio.AudioApplication

/** Hears players announce their sessions, also when the app is not running. */
class SessionReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        val announcement = intent.toSessionAnnouncement() ?: return
        val sessions = (context.applicationContext as AudioApplication).container.announcedSessions
        // Keeps the process until the change is saved. The system also holds back the next broadcast until then, so
        // a flood of them cannot pile up here.
        val pending = goAsync()
        sessions.announce(announcement).invokeOnCompletion { pending.finish() }
    }
}
