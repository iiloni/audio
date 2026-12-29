package org.iloni.swell.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

/*
 * The app's own colors, for who does not want the wallpaper's: Material's tones for every role, of the emerald in the
 * middle of the icon's gradient (#269E52). No role has a color of the brand itself. Computed once, with Material Color
 * Utilities 0.3.0, as Material derives a scheme only from a wallpaper.
 *
 * It is the "tonal spot" scheme that a wallpaper gives, with two exceptions from the "content" one. Primary keeps the
 * seed's chroma, or it would hardly be the icon's green, but its containers do not, as they would glare. Tertiary is
 * blue: the graph has ranges in it next to the curve in primary, and tonal spot's teal is too much like the green. All of
 * "content" would make its containers so strong that a notice looks more urgent than an error.
 */

/** Swell's colors in light mode. */
internal val SwellLightColors =
    lightColorScheme(
        primary = Color(0xFF006D33),
        onPrimary = Color(0xFFFFFFFF),
        primaryContainer = Color(0xFFB5F1BC),
        onPrimaryContainer = Color(0xFF19512A),
        inversePrimary = Color(0xFF6CDD89),
        secondary = Color(0xFF506352),
        onSecondary = Color(0xFFFFFFFF),
        secondaryContainer = Color(0xFFD3E8D2),
        onSecondaryContainer = Color(0xFF394B3B),
        tertiary = Color(0xFF2059BE),
        onTertiary = Color(0xFFFFFFFF),
        tertiaryContainer = Color(0xFFD9E2FF),
        onTertiaryContainer = Color(0xFF00429C),
        background = Color(0xFFF6FBF2),
        onBackground = Color(0xFF181D18),
        surface = Color(0xFFF6FBF2),
        onSurface = Color(0xFF181D18),
        surfaceVariant = Color(0xFFDDE5DA),
        onSurfaceVariant = Color(0xFF414941),
        surfaceTint = Color(0xFF006D33),
        inverseSurface = Color(0xFF2D322C),
        inverseOnSurface = Color(0xFFEEF2EA),
        error = Color(0xFFBA1A1A),
        onError = Color(0xFFFFFFFF),
        errorContainer = Color(0xFFFFDAD6),
        onErrorContainer = Color(0xFF93000A),
        outline = Color(0xFF717970),
        outlineVariant = Color(0xFFC1C9BE),
        scrim = Color(0xFF000000),
        surfaceBright = Color(0xFFF6FBF2),
        surfaceDim = Color(0xFFD7DBD3),
        surfaceContainerLowest = Color(0xFFFFFFFF),
        surfaceContainerLow = Color(0xFFF1F5ED),
        surfaceContainer = Color(0xFFEBEFE7),
        surfaceContainerHigh = Color(0xFFE5EAE1),
        surfaceContainerHighest = Color(0xFFDFE4DC),
        primaryFixed = Color(0xFFB5F1BC),
        primaryFixedDim = Color(0xFF9AD4A2),
        onPrimaryFixed = Color(0xFF00210B),
        onPrimaryFixedVariant = Color(0xFF19512A),
        secondaryFixed = Color(0xFFD3E8D2),
        secondaryFixedDim = Color(0xFFB7CCB7),
        onSecondaryFixed = Color(0xFF0E1F12),
        onSecondaryFixedVariant = Color(0xFF394B3B),
        tertiaryFixed = Color(0xFFD9E2FF),
        tertiaryFixedDim = Color(0xFFB0C6FF),
        onTertiaryFixed = Color(0xFF001945),
        onTertiaryFixedVariant = Color(0xFF00429C),
    )

/** Swell's colors in dark mode. */
internal val SwellDarkColors =
    darkColorScheme(
        primary = Color(0xFF6CDD89),
        onPrimary = Color(0xFF003917),
        primaryContainer = Color(0xFF19512A),
        onPrimaryContainer = Color(0xFFB5F1BC),
        inversePrimary = Color(0xFF006D33),
        secondary = Color(0xFFB7CCB7),
        onSecondary = Color(0xFF233425),
        secondaryContainer = Color(0xFF394B3B),
        onSecondaryContainer = Color(0xFFD3E8D2),
        tertiary = Color(0xFFB0C6FF),
        onTertiary = Color(0xFF002D6F),
        tertiaryContainer = Color(0xFF00429C),
        onTertiaryContainer = Color(0xFFD9E2FF),
        background = Color(0xFF101510),
        onBackground = Color(0xFFDFE4DC),
        surface = Color(0xFF101510),
        onSurface = Color(0xFFDFE4DC),
        surfaceVariant = Color(0xFF414941),
        onSurfaceVariant = Color(0xFFC1C9BE),
        surfaceTint = Color(0xFF6CDD89),
        inverseSurface = Color(0xFFDFE4DC),
        inverseOnSurface = Color(0xFF2D322C),
        error = Color(0xFFFFB4AB),
        onError = Color(0xFF690005),
        errorContainer = Color(0xFF93000A),
        onErrorContainer = Color(0xFFFFDAD6),
        outline = Color(0xFF8B9389),
        outlineVariant = Color(0xFF414941),
        scrim = Color(0xFF000000),
        surfaceBright = Color(0xFF363A35),
        surfaceDim = Color(0xFF101510),
        surfaceContainerLowest = Color(0xFF0B0F0B),
        surfaceContainerLow = Color(0xFF181D18),
        surfaceContainer = Color(0xFF1C211C),
        surfaceContainerHigh = Color(0xFF262B26),
        surfaceContainerHighest = Color(0xFF313631),
        primaryFixed = Color(0xFFB5F1BC),
        primaryFixedDim = Color(0xFF9AD4A2),
        onPrimaryFixed = Color(0xFF00210B),
        onPrimaryFixedVariant = Color(0xFF19512A),
        secondaryFixed = Color(0xFFD3E8D2),
        secondaryFixedDim = Color(0xFFB7CCB7),
        onSecondaryFixed = Color(0xFF0E1F12),
        onSecondaryFixedVariant = Color(0xFF394B3B),
        tertiaryFixed = Color(0xFFD9E2FF),
        tertiaryFixedDim = Color(0xFFB0C6FF),
        onTertiaryFixed = Color(0xFF001945),
        onTertiaryFixedVariant = Color(0xFF00429C),
    )
