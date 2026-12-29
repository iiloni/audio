package org.iloni.swell.service

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.iloni.swell.AppContainer
import org.iloni.swell.SwellApplication

/**
 * Keeps the process alive and in the foreground while [Processor] works, and shows the notification.
 *
 * It runs as long as the setting is on, also while bypassed or without a player: starting it later, from the background, is
 * what Android refuses (docs/decisions/0002-foreground-service.md).
 */
class ProcessingService : Service() {
    private val container: AppContainer get() = (application as SwellApplication).container
    private val processing get() = container.processing
    private val scope = MainScope()
    private var lastStartId = 0
    private var work: Job? = null
    private var stopWhenOff: Job? = null
    private var notificationUpdates: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        // At every start, as Android ends an app that starts a service for the foreground and does not follow up on it.
        lastStartId = startId
        if (!enterForeground()) return START_NOT_STICKY
        processing.onServiceRunning()
        when (intent?.action) {
            ACTION_BYPASS -> processing.setBypassed(true)
            ACTION_RESUME -> processing.setBypassed(false)
        }
        if (work?.isActive != true) work = scope.launch { process() }
        stopWhenOff?.cancel()
        stopWhenOff =
            scope.launch {
                container.settings.settings.first { it.isRead && !it.isProcessingOn }
                stop()
            }
        return START_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        container.notifications.hideRunning()
        processing.onServiceDestroyed()
        super.onDestroy()
    }

    /** Not stopSelf(): a start that is on its way would be lost with it, and Android would end the app for that. */
    private fun stop() {
        // Android takes the notification away, and an update after that would bring it back for good.
        if (stopSelfResult(lastStartId)) notificationUpdates?.cancel()
    }

    private fun enterForeground(): Boolean =
        try {
            startForeground(
                ProcessingNotifications.RUNNING_ID,
                container.notifications.running(processing.state.value),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
            )
            true
        } catch (e: IllegalStateException) {
            refused(e)
        } catch (e: SecurityException) {
            refused(e)
        }

    private fun refused(cause: RuntimeException): Boolean {
        processing.onServiceFailed(ServiceFailure.START_REFUSED, cause)
        stop()
        return false
    }

    private suspend fun process() {
        notificationUpdates?.cancel()
        notificationUpdates =
            scope.launch {
                processing.state
                    // It does not show them, and an update brings back a notification that the user has swiped away.
                    .map { it.copy(sessions = emptyList(), isPlaying = false) }
                    .distinctUntilChanged()
                    .collect(container.notifications::updateRunning)
            }
        try {
            container.processor.run()
        } catch (e: CancellationException) {
            throw e
        } catch (
            // Whatever it is, the user should learn that their sound is no longer processed, and the app should go on.
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            processing.onServiceFailed(ServiceFailure.ERROR, e)
            stop()
        } finally {
            notificationUpdates?.cancel()
        }
    }

    companion object {
        const val ACTION_BYPASS = "org.iloni.swell.action.BYPASS"
        const val ACTION_RESUME = "org.iloni.swell.action.RESUME"
    }
}

/** The real [ServiceHost]. */
class AndroidServiceHost(
    private val context: Context,
    private val notifications: ProcessingNotifications,
) : ServiceHost {
    override fun start() {
        context.startForegroundService(Intent(context, ProcessingService::class.java))
    }

    override fun showFailure(failure: ServiceFailure) = notifications.showFailure(failure)

    override fun hideFailure() = notifications.hideFailure()
}
