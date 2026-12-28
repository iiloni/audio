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
import org.iloni.audio.R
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
    val storing = rememberStoring()
    val sayNotStored = { storing.say(R.string.change_failed) }
    val launcher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
            processing.turnOn(sayNotStored)
        }
    return remember(processing, context, launcher, storing) {
        { isOn ->
            when {
                !isOn -> processing.turnOff(sayNotStored)
                context.mayNotify() -> processing.turnOn(sayNotStored)
                else -> launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
}

internal fun Context.mayNotify() =
    checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

/** Also false if the user has turned them off in Android's settings. */
internal fun Context.showsNotifications() = getSystemService(NotificationManager::class.java).areNotificationsEnabled()

/** Only what the player calls itself, or null for one that Android does not let the app see (the manifest's `queries`). */
private fun Context.labelOf(packageName: String): String? =
    try {
        packageManager
            .getApplicationInfo(packageName, 0)
            .loadLabel(packageManager)
            .toString()
            .ifBlank { null }
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }

/**
 * The one thing to say on Tune, or nothing: that the processing is off, that another app keeps it from a player, and otherwise the
 * most important conflict. All other conflicts are in Settings.
 */
@Composable
fun TuneNotice(
    sources: NoticeSources,
    modifier: Modifier = Modifier,
) {
    val isOn by remember(sources) { sources.settings.settings.map { now -> now.isProcessingOn.takeIf { now.isRead } } }
        .collectAsStateWithLifecycle(initialValue = null)
    val state by sources.processing.state.collectAsStateWithLifecycle()
    val dismissed by sources.dismissed.dismissed.collectAsStateWithLifecycle(initialValue = null)
    val surroundings = rememberOnResume(sources, sources.surroundings)
    val setProcessing = rememberSetProcessing(sources.processing)
    val storing = rememberStoring()
    val context = LocalContext.current
    // Nothing while the setting is not read, or cannot be, rather than claim that it is off.
    val switch = isOn?.let { mainSwitchOf(it, state) } ?: return
    val conflict = visibleConflicts(surroundings, dismissed).firstOrNull()
    val held = state.heldByOther
    if (!switch.isOn || switch.failure != null) {
        NotRunningNotice(switch, onTurnOn = { setProcessing(true) }, modifier)
    } else if (held != null) {
        val player = remember(context, held.packageName) { held.packageName?.let(context::labelOf) }
        HeldByOtherNotice(held, player, modifier)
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
