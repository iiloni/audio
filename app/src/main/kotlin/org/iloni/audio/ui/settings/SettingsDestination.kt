package org.iloni.audio.ui.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import org.iloni.audio.R
import org.iloni.audio.data.AppSettings
import org.iloni.audio.diagnostics.AppInfo
import org.iloni.audio.diagnostics.DeviceFacts
import org.iloni.audio.diagnostics.DiagnosticsReport
import org.iloni.audio.diagnostics.EventLog
import org.iloni.audio.diagnostics.RealNames
import org.iloni.audio.dsp.ControllerState
import org.iloni.audio.dsp.DeviceEffects
import org.iloni.audio.routing.DetectedOutput
import org.iloni.audio.service.DumpPermission
import org.iloni.audio.service.EnhancedAccess
import org.iloni.audio.service.EnhancedSessions
import org.iloni.audio.service.ProcessingState
import org.iloni.audio.service.ProcessingStatus
import org.iloni.audio.ui.Destination
import org.iloni.audio.ui.DestinationScaffold
import org.iloni.audio.ui.SystemScreens
import org.iloni.audio.ui.backup.BackupSources
import org.iloni.audio.ui.backup.rememberBackupActions
import org.iloni.audio.ui.banners.NoticeSources
import org.iloni.audio.ui.banners.mainSwitchOf
import org.iloni.audio.ui.banners.rememberSetProcessing
import org.iloni.audio.ui.banners.showsNotifications
import org.iloni.audio.ui.banners.visibleConflicts
import org.iloni.audio.ui.rememberOnResume
import org.iloni.audio.ui.rememberStoring
import org.iloni.audio.ui.updates.UpdatesPage
import org.iloni.audio.updates.AppUpdater
import kotlin.time.Duration.Companion.seconds

/** What Settings and its pages work with. */
@Immutable
class SettingsSources(
    val appInfo: AppInfo,
    val notices: NoticeSources,
    val backups: BackupSources,
    val dumpPermission: DumpPermission,
    val enhancedSessions: EnhancedSessions,
    val missingAccess: () -> Set<EnhancedAccess>,
    val controller: StateFlow<ControllerState>,
    /** What the effects of this device are. It can take a moment. */
    val describeDevice: suspend () -> DeviceEffects,
    val output: StateFlow<DetectedOutput?>,
    val eventLog: EventLog,
    val updater: AppUpdater,
)

private enum class Page { Settings, Detection, Updates, Diagnostics }

/** Android tells no app that a permission was granted over ADB, so the page that waits for it asks this often. */
private val LOOK_AGAIN_AFTER = 2.seconds

/** On the screen. The debug bundle has all that the log has. */
private const val EVENTS_SHOWN = 30

/**
 * Settings, or the page inside it that is open. [onAllowBluetooth] asks Android, like in the switcher. While it [isAskedForUpdates]
 * it opens that page, and says so with [onShowUpdates].
 */
@Composable
fun SettingsDestination(
    sources: SettingsSources,
    canReadBluetooth: Boolean,
    onAllowBluetooth: () -> Unit,
    modifier: Modifier = Modifier,
    isAskedForUpdates: Boolean = false,
    onShowUpdates: () -> Unit = {},
) {
    var page by rememberSaveable { mutableStateOf(Page.Settings) }
    val pages = rememberSaveableStateHolder()
    val latestOnShowUpdates by rememberUpdatedState(onShowUpdates)
    LaunchedEffect(isAskedForUpdates) {
        if (isAskedForUpdates) {
            page = Page.Updates
            latestOnShowUpdates()
        }
    }
    val settings by sources.notices.settings.settings
        .collectAsStateWithLifecycle(initialValue = null)
    val processing by sources.notices.processing.state
        .collectAsStateWithLifecycle()
    val now = settings ?: return
    if (!now.isRead) {
        // The defaults stand in for them, and would look like the user's own.
        DestinationScaffold(Destination.Settings, sources.appInfo.isDev, modifier) { insets ->
            Text(stringResource(R.string.settings_unreadable), Modifier.padding(insets).padding(16.dp))
        }
        return
    }
    LookForSessions(sources)
    BackHandler(enabled = page != Page.Settings) { page = Page.Settings }
    pages.SaveableStateProvider(page) {
        when (page) {
            Page.Settings -> {
                MainPage(sources, now, processing, canReadBluetooth, onAllowBluetooth, onOpen = { page = it }, modifier)
            }

            Page.Detection -> {
                DetectionPage(sources, now, onBack = { page = Page.Settings }, modifier)
            }

            Page.Updates -> {
                UpdatesPage(sources.updater, sources.appInfo, onBack = { page = Page.Settings }, modifier)
            }

            Page.Diagnostics -> {
                DiagnosticsPage(sources, now, processing, canReadBluetooth, onBack = { page = Page.Settings }, modifier)
            }
        }
    }
}

/** Looks when the user comes here, or back from Android's settings, whether enhanced detection has what it needs. */
@Composable
private fun LookForSessions(sources: SettingsSources) {
    rememberOnResume(sources) { sources.enhancedSessions.refresh() }
}

@Composable
private fun MainPage(
    sources: SettingsSources,
    settings: AppSettings,
    processing: ProcessingState,
    canReadBluetooth: Boolean,
    onAllowBluetooth: () -> Unit,
    onOpen: (Page) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val storing = rememberStoring()
    val screens = remember(context) { SystemScreens(context) }
    val setProcessing = rememberSetProcessing(sources.notices.processing)
    val backups = rememberBackupActions(sources.backups)
    val dismissed by sources.notices.dismissed.dismissed
        .collectAsStateWithLifecycle(initialValue = null)
    val surroundings = rememberOnResume(sources, sources.notices.surroundings)
    val showsNotifications = rememberOnResume(context) { context.showsNotifications() }
    val detection by sources.enhancedSessions.state.collectAsStateWithLifecycle()
    val update by sources.updater.state.collectAsStateWithLifecycle()
    val stored = sources.notices.settings
    SettingsScreen(
        state =
            SettingsState(
                main = mainSwitchOf(settings.isProcessingOn, processing),
                isBypassed = processing.status == ProcessingStatus.Bypassed,
                conflicts = visibleConflicts(surroundings, dismissed),
                battery = surroundings.battery,
                showsNotifications = showsNotifications,
                appearance = settings.appearance,
                legacyMode = settings.legacyMode,
                detection = detection,
                isSpectrumNormalized = settings.isSpectrumNormalized,
                canReadBluetooth = canReadBluetooth,
                update = update,
            ),
        actions =
            SettingsActions(
                onMain = setProcessing,
                onDismiss = { storing { sources.notices.dismissed.dismiss(it) } },
                onThemeMode = { storing { stored.setThemeMode(it) } },
                onDynamicColor = { storing { stored.setUseDynamicColor(it) } },
                onLegacyMode = { storing { stored.setLegacyMode(it) } },
                onSpectrumNormalized = { storing { stored.setSpectrumNormalized(it) } },
                onAllowBluetooth = onAllowBluetooth,
                onSaveBackup = backups.saveAll,
                onImport = backups.import,
                onOpenDetection = { onOpen(Page.Detection) },
                onOpenUpdates = { onOpen(Page.Updates) },
                onOpenDiagnostics = { onOpen(Page.Diagnostics) },
            ),
        screens = screens,
        appInfo = sources.appInfo,
        modifier = modifier,
    )
}

/** What is missing now. While something is, it looks again every few seconds, for as long as the page is on the screen. */
@Composable
private fun missingAccess(sources: SettingsSources): Set<EnhancedAccess> {
    var missing by remember(sources) { mutableStateOf(sources.missingAccess()) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(sources, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                val found = sources.missingAccess()
                if (found != missing) sources.enhancedSessions.refresh()
                missing = found
                delay(LOOK_AGAIN_AFTER)
            }
        }
    }
    return missing
}

@Composable
private fun DetectionPage(
    sources: SettingsSources,
    settings: AppSettings,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val storing = rememberStoring()
    val permission = sources.dumpPermission
    val detection by sources.enhancedSessions.state.collectAsStateWithLifecycle()
    val shizuku by permission.shizuku.state.collectAsStateWithLifecycle(permission.shizuku.currentState())
    var isGranting by remember { mutableStateOf(false) }
    var lastResult by rememberSaveable { mutableStateOf<DumpPermission.Result?>(null) }
    DetectionScreen(
        setup =
            DetectionSetup(
                detection = detection,
                missing = missingAccess(sources),
                shizuku = shizuku,
                adbCommand = permission.adbCommand,
                isGranting = isGranting,
                lastResult = lastResult,
                legacyMode = settings.legacyMode,
            ),
        onGrantThroughShizuku = {
            storing {
                isGranting = true
                lastResult = null
                try {
                    lastResult = permission.grantThroughShizuku()
                } finally {
                    isGranting = false
                }
            }
        },
        onCopyCommand = { context.copy(permission.adbCommand) },
        screens = remember(context) { SystemScreens(context) },
        onBack = onBack,
        isDev = sources.appInfo.isDev,
        modifier = modifier,
    )
}

@Composable
private fun DiagnosticsPage(
    sources: SettingsSources,
    settings: AppSettings,
    processing: ProcessingState,
    canReadBluetooth: Boolean,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val shizuku = sources.dumpPermission.shizuku
    val detection by sources.enhancedSessions.state.collectAsStateWithLifecycle()
    val shizukuState by shizuku.state.collectAsStateWithLifecycle(shizuku.currentState())
    val output by sources.output.collectAsStateWithLifecycle()
    val events by sources.eventLog.entries.collectAsStateWithLifecycle()
    val controller by sources.controller.collectAsStateWithLifecycle()
    val surroundings = rememberOnResume(sources, sources.notices.surroundings)
    val showsNotifications = rememberOnResume(context) { context.showsNotifications() }
    // Both talk to the audio server, which can take a moment.
    val effects by produceState<DeviceEffects?>(null, sources) { value = sources.describeDevice() }
    val device by produceState<DeviceFacts?>(null, context) {
        value = withContext(Dispatchers.Default) { DeviceFacts.of(context) }
    }
    val missing = missingAccess(sources)
    val report =
        device?.let {
            DiagnosticsReport(
                app = sources.appInfo,
                device = it,
                effects = effects,
                isProcessingOn = settings.isProcessingOn,
                processing = processing,
                output = output,
                isAutoSwitchOn = settings.isAutoSwitchOn,
                controller = controller,
                legacyMode = settings.legacyMode,
                detection = detection,
                missingAccess = missing,
                shizuku = shizukuState,
                surroundings = surroundings,
                showsNotifications = showsNotifications,
                canReadBluetooth = canReadBluetooth,
                events = events,
            )
        }
    DiagnosticsScreen(
        sections = report?.let { DiagnosticsText(resources, RealNames).sections(it, EVENTS_SHOWN) }.orEmpty(),
        onCopy = { report?.let { context.copy(it.debugBundle(resources)) } },
        onBack = onBack,
        isDev = sources.appInfo.isDev,
        modifier = modifier,
    )
}

/** Android itself says that something was copied. */
private fun Context.copy(text: String) =
    getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(null, text))
