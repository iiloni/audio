package org.iloni.audio.ui.banners

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.map
import org.iloni.audio.data.DismissedBanners
import org.iloni.audio.data.SettingsRepository
import org.iloni.audio.diagnostics.Conflict
import org.iloni.audio.diagnostics.Surroundings
import org.iloni.audio.service.Processing
import org.iloni.audio.service.ProcessingState
import org.iloni.audio.service.ProcessingStatus
import org.iloni.audio.ui.SystemScreens
import org.iloni.audio.ui.rememberOnResume
import org.iloni.audio.ui.rememberStoring

/** What the main switch and the banners go by. */
@Immutable
class NoticeSources(
    val settings: SettingsRepository,
    val processing: Processing,
    val dismissed: DismissedBanners,
    /** Reads what the banners are about. */
    val surroundings: () -> Surroundings,
)

fun mainSwitchOf(
    isOn: Boolean,
    state: ProcessingState,
) = MainSwitch(isOn, (state.status as? ProcessingStatus.Failed)?.failure.takeIf { isOn })

/** The conflicts to show, the most important first. Null, and so none, until it is known what was dismissed. */
fun visibleConflicts(
    surroundings: Surroundings,
    dismissed: Set<Conflict>?,
): List<Conflict> = if (dismissed == null) emptyList() else surroundings.conflicts - dismissed

/**
 * Turns the processing on and off. Turning it on is the moment to ask for the permission for notifications, as that is when
 * there is one to show. It goes on whatever the answer: without the permission only the notification is missing.
 */
@Composable
fun rememberSetProcessing(processing: Processing): (isOn: Boolean) -> Unit {
    val context = LocalContext.current
    val launcher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { processing.turnOn() }
    return remember(processing, context, launcher) {
        { isOn ->
            when {
                !isOn -> processing.turnOff()
                context.mayNotify() -> processing.turnOn()
                else -> launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
}

private fun Context.mayNotify() =
    checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

/** Also false if the user has turned them off in Android's settings. */
internal fun Context.showsNotifications() = getSystemService(NotificationManager::class.java).areNotificationsEnabled()

/**
 * The one thing to say on Tune, or nothing: that the processing is off, and otherwise the most important conflict. All others
 * are in Settings.
 */
@Composable
fun TuneNotice(
    sources: NoticeSources,
    modifier: Modifier = Modifier,
) {
    val isOn by remember(sources) { sources.settings.settings.map { it.isProcessingOn } }
        .collectAsStateWithLifecycle(initialValue = null)
    val state by sources.processing.state.collectAsStateWithLifecycle()
    val dismissed by sources.dismissed.dismissed.collectAsStateWithLifecycle(initialValue = null)
    val surroundings = rememberOnResume(sources, sources.surroundings)
    val setProcessing = rememberSetProcessing(sources.processing)
    val storing = rememberStoring()
    val context = LocalContext.current
    // Nothing until the setting is read, rather than claim for a moment that it is off.
    val switch = isOn?.let { mainSwitchOf(it, state) } ?: return
    val conflict = visibleConflicts(surroundings, dismissed).firstOrNull()
    if (!switch.isOn || switch.failure != null) {
        NotRunningNotice(switch, onTurnOn = { setProcessing(true) }, modifier)
    } else if (conflict != null) {
        ConflictBanner(
            conflict = conflict,
            battery = surroundings.battery,
            screens = remember(context) { SystemScreens(context) },
            onDismiss = { storing { sources.dismissed.dismiss(conflict) } },
            modifier = modifier,
        )
    }
}
