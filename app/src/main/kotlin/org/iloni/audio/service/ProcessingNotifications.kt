package org.iloni.audio.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import org.iloni.audio.MainActivity
import org.iloni.audio.R
import org.iloni.audio.routing.MediaOutput

/** The service's notification, and the one that says it could not run. Without the permission, Android shows neither. */
class ProcessingNotifications(
    private val context: Context,
) {
    private val manager = context.getSystemService(NotificationManager::class.java)

    fun running(state: ProcessingState): Notification {
        val isBypassed = state.status == ProcessingStatus.Bypassed
        // The app's name only for the moment before the profile is read.
        val title = state.profileName ?: context.getString(if (isBypassed) R.string.bypass else R.string.app_name)
        val builder =
            builder()
                .setContentTitle(title)
                .setContentText(state.output?.label(context) ?: context.getString(R.string.no_output))
                .setOngoing(true)
                // Android would otherwise hold it back for ten seconds.
                .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        if (!isBypassed) {
            builder.addAction(action(R.string.bypass_action, ProcessingService.ACTION_BYPASS))
        } else if (state.canResume) {
            builder.addAction(action(R.string.resume, ProcessingService.ACTION_RESUME))
        }
        return builder.build()
    }

    fun updateRunning(state: ProcessingState) = manager.notify(RUNNING_ID, running(state))

    fun hideRunning() = manager.cancel(RUNNING_ID)

    /** Opening the app starts the service, so a tap is all it needs. */
    fun showFailure(failure: ServiceFailure) {
        val text =
            when (failure) {
                ServiceFailure.START_REFUSED -> R.string.failure_start_refused
                ServiceFailure.ERROR -> R.string.failure_error
            }
        val notification =
            builder()
                .setContentTitle(context.getString(R.string.failure_title))
                .setContentText(context.getString(text))
                .setAutoCancel(true)
                .build()
        manager.notify(FAILURE_ID, notification)
    }

    fun hideFailure() = manager.cancel(FAILURE_ID)

    private fun builder(): Notification.Builder {
        // Does nothing if it is there already.
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL,
                context.getString(R.string.processing_channel),
                NotificationManager.IMPORTANCE_LOW,
            ),
        )
        return Notification
            .Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_tune)
            .setContentIntent(openApp())
            .setCategory(Notification.CATEGORY_SERVICE)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setShowWhen(false)
            .setOnlyAlertOnce(true)
    }

    /** The same intent as the launcher's, so that it brings the app back as it was. */
    private fun openApp(): PendingIntent {
        val intent =
            Intent(context, MainActivity::class.java)
                .setAction(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_IMMUTABLE)
    }

    private fun action(
        label: Int,
        action: String,
    ): Notification.Action {
        val intent = Intent(context, ProcessingService::class.java).setAction(action)
        val pending = PendingIntent.getForegroundService(context, 0, intent, PendingIntent.FLAG_IMMUTABLE)
        return Notification.Action
            .Builder(Icon.createWithResource(context, R.drawable.ic_tune), context.getString(label), pending)
            .build()
    }

    companion object {
        /** Not 1, which the hardware test app in devDebug uses. */
        const val RUNNING_ID = 10
        const val FAILURE_ID = 11
        const val CHANNEL = "processing"
    }
}

/** What the user calls it: the name of the headphones, or the kind of output. */
internal fun MediaOutput.label(context: Context): String =
    name ?: context.getString(
        when (kind) {
            MediaOutput.Kind.SPEAKER -> R.string.output_speaker
            MediaOutput.Kind.WIRED -> R.string.output_wired
            MediaOutput.Kind.BLUETOOTH -> R.string.output_bluetooth
            MediaOutput.Kind.OTHER -> R.string.output_other
        },
    )
