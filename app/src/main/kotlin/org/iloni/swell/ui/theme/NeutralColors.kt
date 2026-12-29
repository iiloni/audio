package org.iloni.swell.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

/*
 * The colors without the wallpaper's: Material's tones for each role, of a slate seed (#23272F, the placeholder
 * launcher icon's background) with little color in it. Computed once, as Material derives a scheme only from a
 * wallpaper. They go when Audio has a brand.
 */

/** The neutral fallback in light mode. */
internal val NeutralLightColors =
    lightColorScheme(
        primary = Color(0xFF555F6B),
        onPrimary = Color(0xFFFFFFFF),
        primaryContainer = Color(0xFFD8E4F1),
        onPrimaryContainer = Color(0xFF131C26),
        inversePrimary = Color(0xFFBDC8D5),
        secondary = Color(0xFF595F66),
        onSecondary = Color(0xFFFFFFFF),
        secondaryContainer = Color(0xFFDCE3EC),
        onSecondaryContainer = Color(0xFF171C22),
        tertiary = Color(0xFF625C68),
        onTertiary = Color(0xFFFFFFFF),
        tertiaryContainer = Color(0xFFE7E0EE),
        onTertiaryContainer = Color(0xFF1F1924),
        background = Color(0xFFF7F9FC),
        onBackground = Color(0xFF1A1C1D),
        surface = Color(0xFFF7F9FC),
        onSurface = Color(0xFF1A1C1D),
        surfaceVariant = Color(0xFFDEE3E9),
        onSurfaceVariant = Color(0xFF43474C),
        surfaceTint = Color(0xFF555F6B),
        inverseSurface = Color(0xFF2F3032),
        inverseOnSurface = Color(0xFFEFF1F3),
        outline = Color(0xFF73777D),
        outlineVariant = Color(0xFFC2C7CD),
        surfaceBright = Color(0xFFF7F9FC),
        surfaceDim = Color(0xFFD8DADD),
        surfaceContainerLowest = Color(0xFFFFFFFF),
        surfaceContainerLow = Color(0xFFF2F4F6),
        surfaceContainer = Color(0xFFECEEF1),
        surfaceContainerHigh = Color(0xFFE6E8EB),
        surfaceContainerHighest = Color(0xFFE1E3E5),
        primaryFixed = Color(0xFFD8E4F1),
        primaryFixedDim = Color(0xFFBDC8D5),
        onPrimaryFixed = Color(0xFF131C26),
        onPrimaryFixedVariant = Color(0xFF3E4853),
        secondaryFixed = Color(0xFFDCE3EC),
        secondaryFixedDim = Color(0xFFC0C7CF),
        onSecondaryFixed = Color(0xFF171C22),
        onSecondaryFixedVariant = Color(0xFF41474E),
        tertiaryFixed = Color(0xFFE7E0EE),
        tertiaryFixedDim = Color(0xFFCBC4D2),
        onTertiaryFixed = Color(0xFF1F1924),
        onTertiaryFixedVariant = Color(0xFF4A4450),
    )

/** The neutral fallback in dark mode. */
internal val NeutralDarkColors =
    darkColorScheme(
        primary = Color(0xFFBDC8D5),
        onPrimary = Color(0xFF28313C),
        primaryContainer = Color(0xFF3E4853),
        onPrimaryContainer = Color(0xFFD8E4F1),
        inversePrimary = Color(0xFF555F6B),
        secondary = Color(0xFFC0C7CF),
        onSecondary = Color(0xFF2B3137),
        secondaryContainer = Color(0xFF41474E),
        onSecondaryContainer = Color(0xFFDCE3EC),
        tertiary = Color(0xFFCBC4D2),
        onTertiary = Color(0xFF342E39),
        tertiaryContainer = Color(0xFF4A4450),
        onTertiaryContainer = Color(0xFFE7E0EE),
        background = Color(0xFF121315),
        onBackground = Color(0xFFE1E3E5),
        surface = Color(0xFF121315),
        onSurface = Color(0xFFE1E3E5),
        surfaceVariant = Color(0xFF43474C),
        onSurfaceVariant = Color(0xFFC2C7CD),
        surfaceTint = Color(0xFFBDC8D5),
        inverseSurface = Color(0xFFE1E3E5),
        inverseOnSurface = Color(0xFF2F3032),
        outline = Color(0xFF8D9197),
        outlineVariant = Color(0xFF43474C),
        surfaceBright = Color(0xFF38393B),
        surfaceDim = Color(0xFF121315),
        surfaceContainerLowest = Color(0xFF0C0E11),
        surfaceContainerLow = Color(0xFF1A1C1D),
        surfaceContainer = Color(0xFF1E2022),
        surfaceContainerHigh = Color(0xFF292A2C),
        surfaceContainerHighest = Color(0xFF333537),
        primaryFixed = Color(0xFFD8E4F1),
        primaryFixedDim = Color(0xFFBDC8D5),
        onPrimaryFixed = Color(0xFF131C26),
        onPrimaryFixedVariant = Color(0xFF3E4853),
        secondaryFixed = Color(0xFFDCE3EC),
        secondaryFixedDim = Color(0xFFC0C7CF),
        onSecondaryFixed = Color(0xFF171C22),
        onSecondaryFixedVariant = Color(0xFF41474E),
        tertiaryFixed = Color(0xFFE7E0EE),
        tertiaryFixedDim = Color(0xFFCBC4D2),
        onTertiaryFixed = Color(0xFF1F1924),
        onTertiaryFixedVariant = Color(0xFF4A4450),
    )
