package org.iloni.swell.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext

/** Material 3 Expressive in the colors of the user's wallpaper, or neutral ones without [useDynamicColor]. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SwellTheme(
    isDark: Boolean = isSystemInDarkTheme(),
    useDynamicColor: Boolean = true,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val colorScheme =
        when {
            useDynamicColor && isDark -> dynamicDarkColorScheme(context)
            useDynamicColor -> dynamicLightColorScheme(context)
            isDark -> NeutralDarkColors
            else -> NeutralLightColors
        }
    MaterialExpressiveTheme(
        colorScheme = colorScheme,
        motionScheme = MotionScheme.expressive(),
        content = content,
    )
}
