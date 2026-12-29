package org.iloni.swell.ui.power

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import org.iloni.swell.R
import org.iloni.swell.data.AppSettings
import org.iloni.swell.data.SettingsRepository
import org.iloni.swell.service.ActiveProcessing
import org.iloni.swell.service.ActiveProfile
import org.iloni.swell.service.Processing
import org.iloni.swell.service.ProcessingStatus
import org.iloni.swell.ui.banners.mayNotify
import org.iloni.swell.ui.banners.rememberSetProcessing
import org.iloni.swell.ui.rememberStoring
import kotlin.time.Duration.Companion.milliseconds

/** What the power button goes by, and what it changes. */
@Immutable
class PowerSources(
    settings: SettingsRepository,
    activeProfile: ActiveProfile,
    val processing: Processing,
) {
    /** Following the active profile is also what remembers the last one for Resume while the service is off. */
    val state: Flow<PowerState> =
        combine(settings.settings, processing.state, activeProfile.current) { settings, processing, active ->
            powerOf(settings, processing.status, active)
        }.distinctUntilChanged()
}

internal fun powerOf(
    settings: AppSettings,
    service: ProcessingStatus,
    active: ActiveProcessing,
): PowerState {
    val isRunning =
        if (settings.isRead) {
            // The service follows the setting a moment later.
            settings.isProcessingOn && service !is ProcessingStatus.Failed
        } else {
            service == ProcessingStatus.Running || service == ProcessingStatus.Bypassed
        }
    val status =
        when {
            !isRunning -> PowerStatus.Off
            active.isBypassed -> PowerStatus.Bypassed
            else -> PowerStatus.On
        }
    return PowerState(status, hasProfile = !active.isBypassed || active.canResume)
}

/** The state to show, and what a tap does. */
@Immutable
class Power(
    val state: PowerState,
    val onChange: (isOn: Boolean) -> Unit,
)

/** What the last tap asked for, until that is stored and has come back. */
private class Tap(
    val isOn: Boolean,
) {
    var storing: Job? = null

    /** Set from any thread. */
    @Volatile
    var isRefused = false
}

/**
 * The power button's state, which has a tap at once. Null until it is known.
 *
 * On and off are the notification's Resume and Bypass. If the processing is off, on also turns that on.
 */
@Composable
fun rememberPower(sources: PowerSources): Power? {
    val stored by sources.state.collectAsStateWithLifecycle(initialValue = null)
    var tap by remember(sources) { mutableStateOf<Tap?>(null) }
    val setProcessing = rememberSetProcessing(sources.processing)
    val storing = rememberStoring()
    val context = LocalContext.current
    LaunchedEffect(tap) {
        val last = tap ?: return@LaunchedEffect
        last.storing?.join()
        if (!last.isRefused) {
            // After quick taps, the states in between can still be on their way.
            delay(SETTLES_IN)
            withTimeoutOrNull(GIVES_UP_AFTER) { snapshotFlow { stored?.isOn }.first { it == last.isOn } }
        }
        tap = null
    }

    val now = stored ?: return null
    val shown =
        when (tap?.isOn) {
            null, now.isOn -> now
            true -> now.copy(status = PowerStatus.On)
            false -> now.copy(status = PowerStatus.Bypassed)
        }
    return Power(shown) { isOn ->
        val turnsOn = isOn && now.status == PowerStatus.Off
        // Android's question comes first, and the answer can take a while.
        val isAsked = turnsOn && !context.mayNotify()
        if (turnsOn) setProcessing(true)
        // With nothing to resume it stays off, and the user has to choose.
        if (!isOn || now.hasProfile) {
            val new = Tap(isOn)
            new.storing =
                sources.processing.setBypassed(!isOn) {
                    new.isRefused = true
                    storing.say(R.string.select_failed)
                }
            tap = new.takeUnless { isAsked }
        }
    }
}

private val SETTLES_IN = 300.milliseconds
private val GIVES_UP_AFTER = 1000.milliseconds
