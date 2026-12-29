package org.iloni.swell.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Stored by name, so renaming one forgets it for whoever has chosen it. Backups have the serial names. */
@Serializable
enum class ThemeMode {
    @SerialName("system")
    System,

    @SerialName("light")
    Light,

    @SerialName("dark")
    Dark,
}

/** How the app looks, by the user's choice. */
data class Appearance(
    val themeMode: ThemeMode = ThemeMode.System,
    /** The wallpaper's colors, rather than the neutral ones. */
    val useDynamicColor: Boolean = true,
)
