package org.iloni.audio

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
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import org.iloni.audio.autoeq.AutoEqCatalog
import org.iloni.audio.autoeq.AutoEqDatabase
import org.iloni.audio.autoeq.GraphicEqImporter
import org.iloni.audio.autoeq.RoomAutoEqCatalog
import org.iloni.audio.data.BackupFiles
import org.iloni.audio.data.DataStoreSessionRepository
import org.iloni.audio.data.DataStoreSettingsRepository
import org.iloni.audio.data.ProfileRepository
import org.iloni.audio.data.RoomProfileRepository
import org.iloni.audio.data.SettingsRepository
import org.iloni.audio.data.UserDatabase
import org.iloni.audio.diagnostics.AppInfo
import org.iloni.audio.dsp.DynamicsProcessingEffects
import org.iloni.audio.dsp.EffectController
import org.iloni.audio.routing.AndroidPairedDevices
import org.iloni.audio.routing.PairedDevices
import org.iloni.audio.service.AnnouncedSessions
import org.iloni.audio.service.EffectTargets
import org.iloni.audio.service.effectTargets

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
    private val scope by lazy { CoroutineScope(SupervisorJob() + Dispatchers.Default) }

    val appInfo: AppInfo by lazy { AppInfo.of(appContext) }

    val autoEqCatalog: AutoEqCatalog by lazy { RoomAutoEqCatalog { AutoEqDatabase.open(appContext) } }

    val graphicEqImporter: GraphicEqImporter by lazy { GraphicEqImporter(appContext.contentResolver) }

    val settings: SettingsRepository by lazy { DataStoreSettingsRepository(preferences("settings")) }

    val profiles: ProfileRepository by lazy {
        RoomProfileRepository(settings) { UserDatabase.open(appContext, appContext.getString(R.string.first_profile)) }
    }

    val backupFiles: BackupFiles by lazy { BackupFiles(appContext.contentResolver) }

    val pairedDevices: PairedDevices by lazy { AndroidPairedDevices(appContext) }

    val announcedSessions: AnnouncedSessions by lazy {
        AnnouncedSessions(DataStoreSessionRepository(preferences("sessions"), ::bootCount), scope)
    }

    /** What the effects follow. Another way of finding sessions joins the announced ones here. */
    val effectTargets: StateFlow<EffectTargets> by lazy {
        effectTargets(announcedSessions.open, settings.settings.map { it.legacyMode })
            .stateIn(scope, SharingStarted.Eagerly, EffectTargets.NONE)
    }

    val effectController: EffectController by lazy {
        EffectController(DynamicsProcessingEffects(appContext.getSystemService(AudioManager::class.java)))
    }

    /** One file of preferences. DataStore allows a single instance for each, so only the members above call this. */
    private fun preferences(name: String): DataStore<Preferences> =
        PreferenceDataStoreFactory.create(ReplaceFileCorruptionHandler { emptyPreferences() }) {
            appContext.preferencesDataStoreFile(name)
        }

    private fun bootCount(): Int? =
        Settings.Global.getInt(appContext.contentResolver, Settings.Global.BOOT_COUNT, -1).takeIf { it >= 0 }
}
