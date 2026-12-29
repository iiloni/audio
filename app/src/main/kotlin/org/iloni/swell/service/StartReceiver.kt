package org.iloni.swell.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import org.iloni.swell.SwellApplication

/** Starts the service again after a restart of the device and after an update, both of which end it. */
class StartReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val pending = goAsync()
        (context.applicationContext as SwellApplication)
            .container.processing
            .startIfOn()
            .invokeOnCompletion { pending.finish() }
    }
}
