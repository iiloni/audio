package org.iloni.swell.ui.theme

import android.graphics.Color
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.LocalActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.drawable.toDrawable
import org.iloni.swell.data.Appearance
import org.iloni.swell.data.ThemeMode

/** Whether this mode is dark, while the device's own is [isSystemDark]. */
internal fun ThemeMode.isDark(isSystemDark: Boolean): Boolean =
    when (this) {
        ThemeMode.System -> isSystemDark
        ThemeMode.Light -> false
        ThemeMode.Dark -> true
    }

/**
 * [SwellTheme] as the user chose it, for a whole activity: the system bars' icons and the window behind the app
 * follow the choice too, and not the device's dark mode.
 */
@Composable
fun SwellAppTheme(
    appearance: Appearance,
    content: @Composable () -> Unit,
) {
    val isDark = appearance.themeMode.isDark(isSystemInDarkTheme())
    SwellTheme(isDark = isDark, useDynamicColor = appearance.useDynamicColor) {
        val activity = LocalActivity.current as? ComponentActivity
        val background = MaterialTheme.colorScheme.background.toArgb()
        DisposableEffect(activity, isDark, background) {
            // Transparent: the system itself keeps three-button navigation legible.
            val style = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { isDark }
            activity?.enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            activity?.window?.setBackgroundDrawable(background.toDrawable())
            onDispose {}
        }
        content()
    }
}
