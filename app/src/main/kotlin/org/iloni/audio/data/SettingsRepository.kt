package org.iloni.audio.data

import androidx.datastore.core.DataStore
import androidx.datastore.core.IOException
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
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
)

interface SettingsRepository {
    /** The current settings and every change. It never fails: settings that stay unreadable are the defaults. */
    val settings: Flow<AppSettings>

    /** Throws an [IOException] when the setting could not be stored, and then nothing has changed. */
    suspend fun setLegacyMode(on: Boolean)

    /** Throws like [setLegacyMode]. */
    suspend fun setThemeMode(mode: ThemeMode)

    /** Throws like [setLegacyMode]. */
    suspend fun setUseDynamicColor(on: Boolean)

    /** Takes the place of all settings at once. Throws like [setLegacyMode]. */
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
                    .onEach { known = true }
                    .retryWhen { cause, attempt ->
                        if (cause !is IOException) return@retryWhen false
                        // A default can switch what gets an effect, so it is the last resort and never replaces a known value.
                        if (attempt == QUICK_RETRIES && !known) emit(emptyPreferences())
                        // Go on trying: whoever collects this does so for as long as the process lives.
                        delay(if (attempt < QUICK_RETRIES) QUICK_RETRY_AFTER else RETRY_AFTER)
                        true
                    },
            )
        }.map(::toSettings)
            .distinctUntilChanged()

    override suspend fun setLegacyMode(on: Boolean) {
        store.edit { it[LEGACY_MODE] = on }
    }

    override suspend fun setThemeMode(mode: ThemeMode) {
        store.edit { it[THEME_MODE] = mode.name }
    }

    override suspend fun setUseDynamicColor(on: Boolean) {
        store.edit { it[DYNAMIC_COLOR] = on }
    }

    override suspend fun replaceAll(settings: AppSettings) {
        store.edit {
            it[LEGACY_MODE] = settings.legacyMode
            it[THEME_MODE] = settings.appearance.themeMode.name
            it[DYNAMIC_COLOR] = settings.appearance.useDynamicColor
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
        )
    }

    private companion object {
        val LEGACY_MODE = booleanPreferencesKey("legacy_mode")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")
        const val QUICK_RETRIES = 3L
        val QUICK_RETRY_AFTER = 200.milliseconds
        val RETRY_AFTER = 5.seconds
    }
}
