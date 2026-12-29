package org.iloni.swell.ui.theme

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.core.view.WindowCompat
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.iloni.swell.data.Appearance
import org.iloni.swell.data.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
class SwellThemeTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private var appearance by mutableStateOf(Appearance())
    private lateinit var colors: ColorScheme

    private fun show(first: Appearance = Appearance()) {
        appearance = first
        compose.setContent { SwellAppTheme(appearance) { colors = MaterialTheme.colorScheme } }
        compose.waitForIdle()
    }

    private fun change(next: Appearance) {
        appearance = next
        compose.waitForIdle()
    }

    private fun hasDarkStatusBarIcons() =
        compose.activity.window.let { WindowCompat.getInsetsController(it, it.decorView).isAppearanceLightStatusBars }

    @Test
    fun `by default it has the wallpaper's colors and follows a light device`() {
        show()

        assertEquals(dynamicLightColorScheme(context).primary, colors.primary)
        assertTrue(hasDarkStatusBarIcons())
    }

    @Test
    @Config(qualifiers = "night")
    fun `by default it has the wallpaper's colors and follows a dark device`() {
        show()

        assertEquals(dynamicDarkColorScheme(context).surface, colors.surface)
        assertTrue(!hasDarkStatusBarIcons())
    }

    @Test
    fun `dark can be chosen on a light device, the system bars included`() {
        show(Appearance(ThemeMode.Dark))
        assertEquals(dynamicDarkColorScheme(context).surface, colors.surface)
        assertTrue(!hasDarkStatusBarIcons())

        change(Appearance(ThemeMode.Light))
        assertEquals(dynamicLightColorScheme(context).surface, colors.surface)
        assertTrue(hasDarkStatusBarIcons())
    }

    @Test
    @Config(qualifiers = "night")
    fun `light can be chosen on a dark device`() {
        show(Appearance(ThemeMode.Light))

        assertEquals(dynamicLightColorScheme(context).surface, colors.surface)
        assertTrue(hasDarkStatusBarIcons())
    }

    @Test
    fun `without the wallpaper's colors it is neutral`() {
        show(Appearance(ThemeMode.Light, useDynamicColor = false))
        assertEquals(NeutralLightColors.primary, colors.primary)

        change(Appearance(ThemeMode.Dark, useDynamicColor = false))
        assertEquals(NeutralDarkColors.primary, colors.primary)
    }

    @Test
    fun `text on the neutral colors has enough contrast`() {
        listOf(NeutralLightColors, NeutralDarkColors).forEach { scheme ->
            with(scheme) {
                listOf(
                    onPrimary to primary,
                    onPrimaryContainer to primaryContainer,
                    onSecondary to secondary,
                    onSecondaryContainer to secondaryContainer,
                    onTertiary to tertiary,
                    onTertiaryContainer to tertiaryContainer,
                    onSurface to surfaceContainerHighest,
                    onSurfaceVariant to surfaceContainerHighest,
                    primary to surface,
                    inverseOnSurface to inverseSurface,
                ).forEach { (text, background) ->
                    assertTrue("$text on $background", contrast(text, background) >= 4.5)
                }
            }
        }
    }

    private fun contrast(
        a: Color,
        b: Color,
    ): Double {
        val (dark, light) = listOf(a.luminance(), b.luminance()).sorted()
        return (light + 0.05) / (dark + 0.05)
    }
}
