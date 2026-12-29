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
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.core.graphics.ColorUtils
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
import kotlin.math.abs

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
    fun `without the wallpaper's colors it has its own`() {
        show(Appearance(ThemeMode.Light, useDynamicColor = false))
        assertEquals(SwellLightColors.primary, colors.primary)

        change(Appearance(ThemeMode.Dark, useDynamicColor = false))
        assertEquals(SwellDarkColors.primary, colors.primary)
    }

    @Test
    fun `text on Swell's colors has enough contrast`() {
        listOf(SwellLightColors, SwellDarkColors).forEach { scheme ->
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
                    tertiary to surface,
                    error to surface,
                    onError to error,
                    onErrorContainer to errorContainer,
                    inverseOnSurface to inverseSurface,
                ).forEach { (text, background) ->
                    assertTrue("$text on $background", contrast(text, background) >= 4.5)
                }
            }
        }
    }

    /** The graph draws its curve in primary and its ranges in tertiary, above the spectrum in secondary (GraphDrawing.kt). */
    @Test
    fun `what the colors stand for can be told apart in Swell's`() {
        listOf(SwellLightColors, SwellDarkColors).forEach { scheme ->
            with(scheme) {
                val spectrum = secondary.copy(alpha = 0.35f).compositeOver(surfaceContainerLow)
                listOf(primary, tertiary).forEach { assertTrue("$it on $spectrum", contrast(it, spectrum) >= 3) }
                listOf(primary to tertiary, primary to error, tertiary to error).forEach { (a, b) ->
                    assertTrue("$a and $b", hueBetween(a, b) >= 60)
                }
                listOf(primaryContainer to errorContainer, tertiaryContainer to errorContainer).forEach { (a, b) ->
                    assertTrue("$a and $b", hueBetween(a, b) >= 60)
                }
            }
        }
    }

    /** In degrees. */
    private fun hueBetween(
        a: Color,
        b: Color,
    ): Float {
        val (first, second) = listOf(a, b).map { hueOf(it) }
        return abs(first - second).let { minOf(it, 360 - it) }
    }

    private fun hueOf(color: Color) = FloatArray(3).also { ColorUtils.colorToHSL(color.toArgb(), it) }.first()

    private fun contrast(
        a: Color,
        b: Color,
    ): Double {
        val (dark, light) = listOf(a.luminance(), b.luminance()).sorted()
        return (light + 0.05) / (dark + 0.05)
    }
}
