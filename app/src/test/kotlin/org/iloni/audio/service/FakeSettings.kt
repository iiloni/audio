package org.iloni.audio.service

import kotlinx.coroutines.flow.MutableStateFlow
import org.iloni.audio.data.AppSettings
import org.iloni.audio.data.ProfileId
import org.iloni.audio.data.SettingsRepository
import org.iloni.audio.data.ThemeMode
import java.io.IOException

/** Settings in memory. */
class FakeSettings(
    initial: AppSettings = AppSettings(),
) : SettingsRepository {
    override val settings = MutableStateFlow(initial)
    var isStorageBroken = false

    private fun change(change: (AppSettings) -> AppSettings) {
        if (isStorageBroken) throw IOException("full")
        settings.value = change(settings.value)
    }

    override suspend fun setProcessingOn(on: Boolean) = change { it.copy(isProcessingOn = on) }

    override suspend fun setLastProfile(id: ProfileId) = change { it.copy(lastProfile = id) }

    override suspend fun setLegacyMode(on: Boolean) = change { it.copy(legacyMode = on) }

    override suspend fun setAutoSwitchOn(on: Boolean) = change { it.copy(isAutoSwitchOn = on) }

    override suspend fun setThemeMode(mode: ThemeMode) =
        change { it.copy(appearance = it.appearance.copy(themeMode = mode)) }

    override suspend fun setUseDynamicColor(on: Boolean) =
        change { it.copy(appearance = it.appearance.copy(useDynamicColor = on)) }

    override suspend fun setSpectrumNormalized(on: Boolean) = change { it.copy(isSpectrumNormalized = on) }

    override suspend fun replaceAll(settings: AppSettings) =
        change {
            it.copy(
                legacyMode = settings.legacyMode,
                appearance = settings.appearance,
                isAutoSwitchOn = settings.isAutoSwitchOn,
                isSpectrumNormalized = settings.isSpectrumNormalized,
            )
        }
}
