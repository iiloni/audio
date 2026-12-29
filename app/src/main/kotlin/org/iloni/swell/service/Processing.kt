package org.iloni.swell.service

import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.iloni.swell.data.SettingsRepository
import org.iloni.swell.dsp.ControllerState
import org.iloni.swell.dsp.SessionState
import java.io.IOException

/** The way to [ProcessingService] and to telling the user about it. The tests have one without Android. */
interface ServiceHost {
    /** Throws an [IllegalStateException] if Android does not allow it now, as it does with most starts from the background. */
    fun start()

    fun showFailure(failure: ServiceFailure)

    fun hideFailure()
}

/**
 * Turns the processing on and off, and says what it is doing.
 *
 * Whether it should run is a setting, which outlives the process. Everything that can start the service asks [startIfOn].
 */
class Processing(
    private val settings: SettingsRepository,
    private val profile: ActiveProfile,
    input: StateFlow<ProcessingInput?>,
    effects: StateFlow<ControllerState>,
    private val host: ServiceHost,
    private val scope: CoroutineScope,
) {
    private val mutex = Mutex()

    /** Never [ProcessingStatus.Bypassed], which depends on the profile. */
    private val service = MutableStateFlow<ProcessingStatus>(ProcessingStatus.Off)

    val state: StateFlow<ProcessingState> =
        combine(service, input, effects, ::stateOf).stateIn(scope, SharingStarted.Eagerly, ProcessingState())

    private val isRunning get() = service.value == ProcessingStatus.Running

    /** From a start that Android has accepted until the service runs, or cannot. */
    @Volatile
    private var isStarting = false

    /**
     * For a tap on the tile: off if it runs or is about to, and on in every other case, also after a failure. By the setting
     * too, as the service follows it a moment later, and a second tap can come before that.
     */
    fun toggle(): Job =
        inOrder {
            val isOn = settings.settings.first().isProcessingOn
            if (isOn && (isRunning || isStarting)) switchOff() else switchOn()
        }

    /** Calls [onNotStored], from any thread, if storage refuses it. Then nothing has changed. */
    fun turnOn(onNotStored: () -> Unit = {}): Job = inOrder(onNotStored) { switchOn() }

    /** The service sees the setting, stops and releases every effect. [onNotStored] is as in [turnOn]. */
    fun turnOff(onNotStored: () -> Unit = {}): Job = inOrder(onNotStored) { switchOff() }

    /** See [ActiveProfile.setBypassed]. [onNotStored] is as in [turnOn]. */
    fun setBypassed(
        isBypassed: Boolean,
        onNotStored: () -> Unit = {},
    ): Job = inOrder(onNotStored) { profile.setBypassed(isBypassed) }

    /**
     * Starts the service if the user has turned the processing on and it is not running. For every moment at which Android may
     * allow it: the app is opened, the device has started, the app was updated, or a player has opened a session.
     */
    fun startIfOn(): Job =
        inOrder {
            if (!isRunning && settings.settings.first().isProcessingOn) start(isAskedByUser = false)
        }

    internal fun onServiceRunning() {
        isStarting = false
        service.value = ProcessingStatus.Running
        host.hideFailure()
    }

    internal fun onServiceFailed(
        failure: ServiceFailure,
        cause: Exception,
    ) {
        Log.w(TAG, "The service is not running: $failure", cause)
        isStarting = false
        service.value = ProcessingStatus.Failed(failure, cause.message ?: cause.toString())
        host.showFailure(failure)
    }

    /** A failure stays: that the service has ended is part of it. */
    internal fun onServiceDestroyed() {
        service.compareAndSet(ProcessingStatus.Running, ProcessingStatus.Off)
    }

    private suspend fun switchOn() {
        settings.setProcessingOn(true)
        // Even if it seems to run: it can be about to stop, and a start then keeps it.
        start(isAskedByUser = true)
    }

    private suspend fun switchOff() {
        settings.setProcessingOn(false)
        isStarting = false
        if (!isRunning) service.value = ProcessingStatus.Off
        host.hideFailure()
    }

    private fun start(isAskedByUser: Boolean) {
        try {
            host.start()
            isStarting = true
        } catch (e: IllegalStateException) {
            // Players can cause any number of these. The user knows already, and the first failure says more.
            if (!isAskedByUser && service.value is ProcessingStatus.Failed) return
            onServiceFailed(ServiceFailure.START_REFUSED, e)
        }
    }

    /** One after the other, in the order of the calls: the mutex is fair, and each call gets in line at once. */
    private fun inOrder(
        onNotStored: () -> Unit = {},
        action: suspend () -> Unit,
    ): Job =
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            mutex.withLock {
                try {
                    action()
                } catch (e: IOException) {
                    Log.w(TAG, "Not stored, so nothing has changed", e)
                    onNotStored()
                }
            }
        }

    private companion object {
        const val TAG = "Processing"
    }
}

private fun stateOf(
    service: ProcessingStatus,
    input: ProcessingInput?,
    effects: ControllerState,
): ProcessingState {
    // The effects are released a moment after the service has ended.
    if (service != ProcessingStatus.Running || input == null) return ProcessingState(service)
    val packages = (input.targets as? EffectTargets.Players)?.sessions.orEmpty().associate { it.id to it.packageName }
    return ProcessingState(
        status = if (input.active.isBypassed) ProcessingStatus.Bypassed else ProcessingStatus.Running,
        profileName = input.active.profileName,
        canResume = input.active.canResume,
        output = input.output,
        sessions =
            input.targets.sessionIds.map { id ->
                ProcessedSession(id, packages[id], effects.sessions[id] ?: SessionState.Bypassed)
            },
        isPlaying = input.playback.activePlayers > 0,
    )
}
