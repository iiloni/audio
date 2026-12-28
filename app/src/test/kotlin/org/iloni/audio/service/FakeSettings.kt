package org.iloni.audio.service

import kotlinx.coroutines.flow.MutableStateFlow
import org.iloni.audio.data.AppSettings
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

    override suspend fun setBypassed(on: Boolean) = change { it.copy(isBypassed = on) }

    override suspend fun setLegacyMode(on: Boolean) = change { it.copy(legacyMode = on) }

    override suspend fun setThemeMode(mode: ThemeMode) =
        change { it.copy(appearance = it.appearance.copy(themeMode = mode)) }

    override suspend fun setUseDynamicColor(on: Boolean) =
        change { it.copy(appearance = it.appearance.copy(useDynamicColor = on)) }
}
