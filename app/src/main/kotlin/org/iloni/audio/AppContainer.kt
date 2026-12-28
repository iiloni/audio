package org.iloni.audio

import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.media.AudioManager
import android.provider.Settings
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.preferencesDataStoreFile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.iloni.audio.autoeq.AutoEqCatalog
import org.iloni.audio.autoeq.AutoEqDatabase
import org.iloni.audio.autoeq.GraphicEqImporter
import org.iloni.audio.autoeq.RoomAutoEqCatalog
import org.iloni.audio.data.BackupFiles
import org.iloni.audio.data.DataStoreLastOutputRepository
import org.iloni.audio.data.DataStoreSessionRepository
import org.iloni.audio.data.DataStoreSettingsRepository
import org.iloni.audio.data.DismissedBanners
import org.iloni.audio.data.GraphWidth
import org.iloni.audio.data.ProfileEditor
import org.iloni.audio.data.ProfileRepository
import org.iloni.audio.data.RoomProfileRepository
import org.iloni.audio.data.SettingsRepository
import org.iloni.audio.data.SpectrumDelays
import org.iloni.audio.data.UserDatabase
import org.iloni.audio.diagnostics.AppInfo
import org.iloni.audio.diagnostics.EventLog
import org.iloni.audio.diagnostics.Surroundings
import org.iloni.audio.dsp.DynamicsProcessingEffects
import org.iloni.audio.dsp.EffectController
import org.iloni.audio.routing.AndroidPairedDevices
import org.iloni.audio.routing.BluetoothAccess
import org.iloni.audio.routing.CarSearch
import org.iloni.audio.routing.OutputDetector
import org.iloni.audio.routing.PairedDevices
import org.iloni.audio.routing.Router
import org.iloni.audio.routing.boundCars
import org.iloni.audio.routing.carLink
import org.iloni.audio.routing.connectedDevices
import org.iloni.audio.routing.playback
import org.iloni.audio.routing.sharedIn
import org.iloni.audio.service.ActiveProfile
import org.iloni.audio.service.AndroidServiceHost
import org.iloni.audio.service.AnnouncedSessions
import org.iloni.audio.service.DumpPermission
import org.iloni.audio.service.DumpReader
import org.iloni.audio.service.EffectTargets
import org.iloni.audio.service.EnhancedAccess
import org.iloni.audio.service.EnhancedSessions
import org.iloni.audio.service.PlayerListenerService
import org.iloni.audio.service.Processing
import org.iloni.audio.service.ProcessingNotifications
import org.iloni.audio.service.Processor
import org.iloni.audio.service.SelectedProfile
import org.iloni.audio.service.ShizukuApp
import org.iloni.audio.service.allSessions
import org.iloni.audio.service.effectTargets
import org.iloni.audio.service.logTo
import org.iloni.audio.service.toSpectrumTargets
import org.iloni.audio.ui.backup.BackupSources
import org.iloni.audio.ui.banners.NoticeSources
import org.iloni.audio.ui.power.PowerSources
import org.iloni.audio.ui.settings.SettingsSources
import org.iloni.audio.ui.tune.TuneSources
import org.iloni.audio.updates.AndroidPackageInspector
import org.iloni.audio.updates.AppUpdater
import org.iloni.audio.updates.HttpUpdateClient
import org.iloni.audio.updates.UpdateStore
import org.iloni.audio.visualizer.SpectrumScaling
import org.iloni.audio.visualizer.VisualizerCaptures
import org.iloni.audio.visualizer.VisualizerSpectrum
import java.io.File

/**
 * What lives as long as the process, wired by hand (docs/decisions/0001-architecture.md).
 *
 * Classes take what they need in their constructor and never look it up here. Only Android's entry points, which
 * the system creates, reach it through [AudioApplication.container].
 */
class AppContainer(
    context: Context,
) {
    private val appContext = context.applicationContext
    private val audioManager by lazy { appContext.getSystemService(AudioManager::class.java) }
    private val scope by lazy { CoroutineScope(SupervisorJob() + Dispatchers.Default) }

    /** What happened to outputs, profiles and sessions, for Diagnostics. */
    val eventLog: EventLog by lazy { EventLog() }

    val appInfo: AppInfo by lazy { AppInfo.of(appContext) }

    val autoEqCatalog: AutoEqCatalog by lazy { RoomAutoEqCatalog { AutoEqDatabase.open(appContext) } }

    val graphicEqImporter: GraphicEqImporter by lazy { GraphicEqImporter(appContext.contentResolver) }

    val settings: SettingsRepository by lazy { DataStoreSettingsRepository(preferences("settings")) }

    val profiles: ProfileRepository by lazy {
        RoomProfileRepository(settings) { UserDatabase.open(appContext, appContext.getString(R.string.first_profile)) }
    }

    /** What the user is tuning, before it is stored. The effects follow its library rather than that of [profiles]. */
    val profileEditor: ProfileEditor by lazy { ProfileEditor(profiles, scope) }

    val tuneSources: TuneSources by lazy {
        val targets = effectTargets.map(EffectTargets::toSpectrumTargets)
        val scaling =
            settings.settings.map {
                if (it.isSpectrumNormalized) SpectrumScaling.Normalized else SpectrumScaling.AsPlayed
            }
        val aboutThisDevice = preferences("tune")
        TuneSources(
            editor = profileEditor,
            catalog = autoEqCatalog,
            importCurve = graphicEqImporter::import,
            spectrum = VisualizerSpectrum(VisualizerCaptures, targets, scaling),
            effects = effectController.state,
            graphWidth = GraphWidth(aboutThisDevice, scope),
            output = router.output,
            spectrumDelays = SpectrumDelays(aboutThisDevice, scope),
        )
    }

    val backupFiles: BackupFiles by lazy { BackupFiles(appContext.contentResolver) }

    val pairedDevices: PairedDevices by lazy { AndroidPairedDevices(appContext) }

    val bluetoothAccess: BluetoothAccess by lazy { BluetoothAccess(appContext) }

    private val playback by lazy { audioManager.playback(alsoAfter = bluetoothAccess.isGranted).sharedIn(scope) }

    /** Knows the output and selects its profile, while the service or the app on the screen follows it. */
    val router: Router by lazy {
        val devices = connectedDevices(appContext, bluetoothAccess.isGranted)
        val carSearch = CarSearch(devices, profiles.library.map { it.boundCars }, eventLog)
        val detector = OutputDetector(playback.map { it.output }, carLink(appContext), carSearch, eventLog)
        val lastOutput = DataStoreLastOutputRepository(preferences("routing"))
        Router(detector.detections, profiles, settings, lastOutput, eventLog, scope)
    }

    val announcedSessions: AnnouncedSessions by lazy {
        AnnouncedSessions(DataStoreSessionRepository(preferences("sessions"), ::bootCount), scope)
    }

    val activeProfile: ActiveProfile by lazy { SelectedProfile(profiles, settings, profileEditor.library) }

    val dumpPermission: DumpPermission by lazy {
        DumpPermission(appContext, ShizukuApp(appContext)) { enhancedSessions.refresh() }
    }

    val enhancedSessions: EnhancedSessions by lazy {
        EnhancedSessions(::missingAccess, DumpReader()::read, announcedSessions.open, scope)
    }

    /** What the effects follow. */
    val effectTargets: StateFlow<EffectTargets> by lazy {
        val players =
            combine(announcedSessions.open, enhancedSessions.state) { announced, enhanced ->
                allSessions(announced, enhanced.sessions)
            }
        effectTargets(players, settings.settings.map { it.legacyMode })
            .stateIn(scope, SharingStarted.Eagerly, EffectTargets.NONE)
    }

    val effectController: EffectController by lazy { EffectController(DynamicsProcessingEffects(audioManager)) }

    val processor: Processor by lazy {
        Processor(effectController, effectTargets, activeProfile, playback, router.output)
    }

    val notifications: ProcessingNotifications by lazy { ProcessingNotifications(appContext) }

    /** Turns the processing on and off. Its state is for the screens and Diagnostics. */
    val processing: Processing by lazy {
        val host = AndroidServiceHost(appContext, notifications)
        Processing(settings, activeProfile, processor.input, effectController.state, host, scope)
            .also { scope.launch { it.state.logTo(eventLog) } }
    }

    val backupSources: BackupSources by lazy { BackupSources(profiles, settings, pairedDevices, backupFiles) }

    val noticeSources: NoticeSources by lazy {
        NoticeSources(settings, processing, DismissedBanners(preferences("banners"))) { Surroundings.of(appContext) }
    }

    val updater: AppUpdater by lazy {
        AppUpdater(
            isSupported = !appInfo.isDev,
            directory = File(appContext.cacheDir, AppUpdater.DIRECTORY),
            client = HttpUpdateClient(),
            packages = AndroidPackageInspector(appContext),
            store = UpdateStore(preferences("updates")),
            scope = scope,
        )
    }

    val powerSources: PowerSources by lazy { PowerSources(settings, activeProfile, processing) }

    val settingsSources: SettingsSources by lazy {
        SettingsSources(
            appInfo = appInfo,
            notices = noticeSources,
            backups = backupSources,
            dumpPermission = dumpPermission,
            enhancedSessions = enhancedSessions,
            missingAccess = ::missingAccess,
            controller = effectController.state,
            describeDevice = processor::describeDevice,
            output = router.output,
            eventLog = eventLog,
            updater = updater,
        )
    }

    /** Ends all work, and waits for what is under way. Only for tests: on a device it ends with the process. */
    internal fun close() = runBlocking { scope.coroutineContext.job.cancelAndJoin() }

    private fun missingAccess(): Set<EnhancedAccess> =
        buildSet {
            if (!dumpPermission.granted) add(EnhancedAccess.DUMP_PERMISSION)
            val listener = ComponentName(appContext, PlayerListenerService::class.java)
            val notifications = appContext.getSystemService(NotificationManager::class.java)
            if (!notifications.isNotificationListenerAccessGranted(listener)) add(EnhancedAccess.NOTIFICATION_ACCESS)
        }

    /** One file of preferences. DataStore allows a single instance for each, so only the members above call this. */
    private fun preferences(name: String): DataStore<Preferences> =
        PreferenceDataStoreFactory.create(ReplaceFileCorruptionHandler { emptyPreferences() }) {
            appContext.preferencesDataStoreFile(name)
        }

    private fun bootCount(): Int? =
        Settings.Global.getInt(appContext.contentResolver, Settings.Global.BOOT_COUNT, -1).takeIf { it >= 0 }
}
