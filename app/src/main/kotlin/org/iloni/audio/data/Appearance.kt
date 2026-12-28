package org.iloni.audio.data

/** Stored by name, so renaming one forgets it for whoever has chosen it. */
enum class ThemeMode { System, Light, Dark }

/** How the app looks, by the user's choice. */
data class Appearance(
    val themeMode: ThemeMode = ThemeMode.System,
    /** The wallpaper's colors, rather than the neutral ones. */
    val useDynamicColor: Boolean = true,
)
