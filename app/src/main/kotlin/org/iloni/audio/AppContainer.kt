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
import org.iloni.audio.data.DataStoreSessionRepository
import org.iloni.audio.data.DataStoreSettingsRepository
import org.iloni.audio.data.SettingsRepository
import org.iloni.audio.diagnostics.AppInfo
import org.iloni.audio.dsp.DynamicsProcessingEffects
import org.iloni.audio.dsp.EffectController
import org.iloni.audio.routing.playback
import org.iloni.audio.service.ActiveProfile
import org.iloni.audio.service.AndroidServiceHost
import org.iloni.audio.service.AnnouncedSessions
import org.iloni.audio.service.EffectTargets
import org.iloni.audio.service.NeutralProfile
import org.iloni.audio.service.Processing
import org.iloni.audio.service.ProcessingNotifications
import org.iloni.audio.service.Processor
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
    private val audioManager by lazy { appContext.getSystemService(AudioManager::class.java) }
    private val scope by lazy { CoroutineScope(SupervisorJob() + Dispatchers.Default) }

    val appInfo: AppInfo by lazy { AppInfo.of(appContext) }

    val settings: SettingsRepository by lazy { DataStoreSettingsRepository(preferences("settings")) }

    val announcedSessions: AnnouncedSessions by lazy {
        AnnouncedSessions(DataStoreSessionRepository(preferences("sessions"), ::bootCount), scope)
    }

    val activeProfile: ActiveProfile by lazy { NeutralProfile(settings) }

    /** What the effects follow. Another way of finding sessions joins the announced ones here. */
    val effectTargets: StateFlow<EffectTargets> by lazy {
        effectTargets(announcedSessions.open, settings.settings.map { it.legacyMode })
            .stateIn(scope, SharingStarted.Eagerly, EffectTargets.NONE)
    }

    val effectController: EffectController by lazy { EffectController(DynamicsProcessingEffects(audioManager)) }

    val processor: Processor by lazy {
        Processor(effectController, effectTargets, activeProfile, audioManager.playback())
    }

    val notifications: ProcessingNotifications by lazy { ProcessingNotifications(appContext) }

    /** Turns the processing on and off. Its state is for the screens and Diagnostics. */
    val processing: Processing by lazy {
        val host = AndroidServiceHost(appContext, notifications)
        Processing(settings, activeProfile, processor.input, effectController.state, host, scope)
    }

    /** One file of preferences. DataStore allows a single instance for each, so only the members above call this. */
    private fun preferences(name: String): DataStore<Preferences> =
        PreferenceDataStoreFactory.create(ReplaceFileCorruptionHandler { emptyPreferences() }) {
            appContext.preferencesDataStoreFile(name)
        }

    private fun bootCount(): Int? =
        Settings.Global.getInt(appContext.contentResolver, Settings.Global.BOOT_COUNT, -1).takeIf { it >= 0 }
}
