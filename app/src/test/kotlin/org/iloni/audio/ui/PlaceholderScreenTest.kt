package org.iloni.audio.ui

import android.content.Context
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.iloni.audio.diagnostics.AppInfo
import org.iloni.audio.ui.theme.AudioTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PlaceholderScreenTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `stable has no badge`() {
        val stable = AppInfo("Audio", "org.iloni.audio", "1.2.3", 1_300_000_007, isDev = false)
        compose.setContent { AudioTheme { PlaceholderScreen(stable) } }

        compose.onNodeWithText("Version 1.2.3 (1300000007)").assertIsDisplayed()
        compose.onNodeWithText("DEV").assertDoesNotExist()
    }

    @Test
    fun `the wallpaper's colors are on by default`() {
        lateinit var light: ColorScheme
        lateinit var dark: ColorScheme
        compose.setContent {
            AudioTheme(isDark = false) { light = MaterialTheme.colorScheme }
            AudioTheme(isDark = true) { dark = MaterialTheme.colorScheme }
        }
        compose.waitForIdle()

        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals(dynamicLightColorScheme(context).primary, light.primary)
        assertEquals(dynamicDarkColorScheme(context).surface, dark.surface)
    }
}
