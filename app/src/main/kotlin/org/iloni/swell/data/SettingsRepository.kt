package org.iloni.swell.data

import androidx.datastore.core.DataStore
import androidx.datastore.core.IOException
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.retryWhen
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/** What the user has set for the whole app, rather than in a profile. A new setting is a field with its default here, and in backups. */
data class AppSettings(
    /** One effect on the global mix, for players that announce no session (docs/spec.md, 3.5). */
    val legacyMode: Boolean = false,
    val appearance: Appearance = Appearance(),
    /** Whether the output chooses the profile. */
    val isAutoSwitchOn: Boolean = true,
    /** Whether the spectrum is scaled to fill its graph, and so shows only the shape of the sound (docs/spec.md, 3.6). */
    val isSpectrumNormalized: Boolean = false,
    /** Whether the service should run. Off until the user turns it on. This is not in backups, like all below. */
    val isProcessingOn: Boolean = false,
    /** The last active profile that was not Bypass, which Resume goes back to. */
    val lastProfile: ProfileId? = null,
    /** False for the defaults that stand in for settings that cannot be read, which say nothing about what the user wants. */
    val isRead: Boolean = true,
)

interface SettingsRepository {
    /** The current settings and every change. It never fails: settings that stay unreadable are the defaults. */
    val settings: Flow<AppSettings>

    /** Throws an [IOException] when the setting could not be stored, and then nothing has changed. */
    suspend fun setProcessingOn(on: Boolean)

    /** Throws like [setProcessingOn]. */
    suspend fun setLastProfile(id: ProfileId)

    /** Throws like [setProcessingOn]. */
    suspend fun setLegacyMode(on: Boolean)

    /** Throws like [setProcessingOn]. */
    suspend fun setAutoSwitchOn(on: Boolean)

    /** Throws like [setProcessingOn]. */
    suspend fun setThemeMode(mode: ThemeMode)

    /** Throws like [setProcessingOn]. */
    suspend fun setUseDynamicColor(on: Boolean)

    /** Throws like [setProcessingOn]. */
    suspend fun setSpectrumNormalized(on: Boolean)

    /** Takes the place of all settings that backups have, at once. Throws like [setProcessingOn]. */
    suspend fun replaceAll(settings: AppSettings)
}

class DataStoreSettingsRepository(
    private val store: DataStore<Preferences>,
) : SettingsRepository {
    override val settings: Flow<AppSettings> =
        flow {
            var known = false
            emitAll(
                store.data
                    .map(::toSettings)
                    .onEach { known = true }
                    .retryWhen { cause, attempt ->
                        if (cause !is IOException) return@retryWhen false
                        // A default can switch what gets an effect, so it is the last resort and never replaces a known value.
                        if (attempt == QUICK_RETRIES && !known) emit(AppSettings(isRead = false))
                        // Go on trying: whoever collects this does so for as long as the process lives.
                        delay(if (attempt < QUICK_RETRIES) QUICK_RETRY_AFTER else RETRY_AFTER)
                        true
                    },
            )
        }.distinctUntilChanged()

    override suspend fun setProcessingOn(on: Boolean) {
        store.edit { it[PROCESSING_ON] = on }
    }

    override suspend fun setLastProfile(id: ProfileId) {
        store.edit { it[LAST_PROFILE] = id.value }
    }

    override suspend fun setLegacyMode(on: Boolean) {
        store.edit { it[LEGACY_MODE] = on }
    }

    override suspend fun setAutoSwitchOn(on: Boolean) {
        store.edit { it[AUTO_SWITCH] = on }
    }

    override suspend fun setThemeMode(mode: ThemeMode) {
        store.edit { it[THEME_MODE] = mode.name }
    }

    override suspend fun setUseDynamicColor(on: Boolean) {
        store.edit { it[DYNAMIC_COLOR] = on }
    }

    override suspend fun setSpectrumNormalized(on: Boolean) {
        store.edit { it[SPECTRUM_NORMALIZED] = on }
    }

    override suspend fun replaceAll(settings: AppSettings) {
        store.edit {
            it[LEGACY_MODE] = settings.legacyMode
            it[THEME_MODE] = settings.appearance.themeMode.name
            it[DYNAMIC_COLOR] = settings.appearance.useDynamicColor
            it[AUTO_SWITCH] = settings.isAutoSwitchOn
            it[SPECTRUM_NORMALIZED] = settings.isSpectrumNormalized
        }
    }

    private fun toSettings(stored: Preferences): AppSettings {
        val defaults = Appearance()
        return AppSettings(
            legacyMode = stored[LEGACY_MODE] ?: false,
            appearance =
                Appearance(
                    themeMode = ThemeMode.entries.find { it.name == stored[THEME_MODE] } ?: defaults.themeMode,
                    useDynamicColor = stored[DYNAMIC_COLOR] ?: defaults.useDynamicColor,
                ),
            isAutoSwitchOn = stored[AUTO_SWITCH] ?: true,
            isSpectrumNormalized = stored[SPECTRUM_NORMALIZED] ?: false,
            isProcessingOn = stored[PROCESSING_ON] ?: false,
            lastProfile = stored[LAST_PROFILE]?.let(::ProfileId),
        )
    }

    private companion object {
        val PROCESSING_ON = booleanPreferencesKey("processing_on")
        val LAST_PROFILE = longPreferencesKey("last_profile")
        val LEGACY_MODE = booleanPreferencesKey("legacy_mode")
        val AUTO_SWITCH = booleanPreferencesKey("auto_switch")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")
        val SPECTRUM_NORMALIZED = booleanPreferencesKey("spectrum_normalized")
        const val QUICK_RETRIES = 3L
        val QUICK_RETRY_AFTER = 200.milliseconds
        val RETRY_AFTER = 5.seconds
    }
}
