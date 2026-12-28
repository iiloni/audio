package org.iloni.audio.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

enum class ThemeMode { System, Light, Dark }

/** How the app looks, by the user's choice. */
data class Appearance(
    val themeMode: ThemeMode = ThemeMode.System,
    /** The wallpaper's colors, rather than the neutral ones. */
    val useDynamicColor: Boolean = true,
)

interface AppearanceRepository {
    /** The current choice and every change. */
    val appearance: Flow<Appearance>

    suspend fun setThemeMode(mode: ThemeMode)

    suspend fun setUseDynamicColor(on: Boolean)
}

/** Forgets the choice with the process, until the settings are stored. Nothing in the app changes it yet. */
class InMemoryAppearanceRepository : AppearanceRepository {
    override val appearance = MutableStateFlow(Appearance())

    override suspend fun setThemeMode(mode: ThemeMode) = appearance.update { it.copy(themeMode = mode) }

    override suspend fun setUseDynamicColor(on: Boolean) = appearance.update { it.copy(useDynamicColor = on) }
}
