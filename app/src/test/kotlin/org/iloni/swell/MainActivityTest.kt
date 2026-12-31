package org.iloni.swell

import android.Manifest
import android.app.Application
import android.content.ComponentName
import android.content.pm.ActivityInfo
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Looper
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsMatcher.Companion.expectValue
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isOff
import androidx.compose.ui.test.isOn
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.core.view.WindowCompat
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.collect.ImmutableList
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.iloni.swell.data.ProfileId
import org.iloni.swell.data.ThemeMode
import org.iloni.swell.dsp.GraphicEqPreset
import org.iloni.swell.routing.Connection
import org.iloni.swell.ui.tune.isOpenCard
import org.iloni.swell.ui.tune.openCard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.AudioDeviceInfoBuilder

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w360dp-h840dp")
class MainActivityTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val container get() = (compose.activity.application as SwellApplication).container

    private fun item(label: String) = compose.onNode(hasText(label) and hasClickAction())

    private val profileButton get() =
        compose.onNodeWithContentDescription("Active profile: My profile. Output: No output.")

    /** The app shows nothing before its settings are read, on a thread that Compose's tests do not wait for. */
    @Before
    fun awaitSettings() =
        compose.waitUntil(timeoutMillis = 10_000) {
            compose.onAllNodesWithText("Tune").fetchSemanticsNodes().isNotEmpty()
        }

    private fun awaitTune() =
        compose.waitUntil(timeoutMillis = 10_000) {
            compose.onAllNodesWithText("Limiter").fetchSemanticsNodes().isNotEmpty()
        }

    @Test
    fun `a stored theme is used`() {
        val settings = container.settings
        val window = compose.activity.window
        val bars = WindowCompat.getInsetsController(window, window.decorView)
        assertTrue(bars.isAppearanceLightStatusBars)

        runBlocking { settings.setThemeMode(ThemeMode.Dark) }

        compose.waitUntil(timeoutMillis = 10_000) { !bars.isAppearanceLightStatusBars }
    }

    @Test
    fun `it opens on Tune, with the first profile and no output`() {
        item("Tune").assertIsSelected()
        profileButton.assertIsDisplayed()
    }

    @Test
    fun `a new installation says that the processing is off, and turns it on`() {
        val settings = (compose.activity.application as SwellApplication).container.settings
        shadowOf(compose.activity.application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        compose.waitUntil(timeoutMillis = 10_000) {
            compose.onAllNodesWithText("Sound processing is off").fetchSemanticsNodes().isNotEmpty()
        }

        item("Turn on").performClick()

        compose.waitUntil(timeoutMillis = 10_000) { runBlocking { settings.settings.first() }.isProcessingOn }
    }

    @Test
    fun `Settings and Diagnostics open with what the app knows`() {
        item("Settings").performClick()
        compose.waitUntil(timeoutMillis = 10_000) {
            compose.onAllNodesWithText("Sound processing").fetchSemanticsNodes().isNotEmpty()
        }
        compose
            .onNode(
                hasText("See what Swell detects", substring = true),
            ).performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        compose.waitUntil(timeoutMillis = 10_000) {
            compose.onAllNodesWithText("Now").fetchSemanticsNodes().isNotEmpty()
        }

        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        item("Sound processing").assertExists()
        item("Settings").assertIsSelected()
    }

    @Test
    fun `a profile picked in the switcher is active, also for the next start`() {
        profileButton.performClick()
        item("Bypass / Off").performClick()

        awaitButton("Active profile: Bypass / Off. Output: No output.")
        assertEquals(ProfileId.BYPASS, runBlocking { container.profiles.library.first() }.activeId)
    }

    @Test
    fun `the power button leads to Bypass and back, and turns the processing on first`() {
        shadowOf(compose.activity.application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val power = compose.onNode(hasContentDescription("Sound processing") and isToggleable())
        power.assertIsOff().performClick()
        power.assertIsOn()
        compose.waitUntil(timeoutMillis = 10_000) {
            runBlocking { container.settings.settings.first() }.isProcessingOn
        }

        power.performClick()
        awaitButton("Active profile: Bypass / Off. Output: No output.")
        // Tune and the power button read the profiles on their own, so they can be later than the profile button.
        compose.waitUntil(timeoutMillis = 10_000) {
            compose.onAllNodesWithText("Bypass is on").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("Bypass is on").assertIsDisplayed()
        awaitPower(isOff())
        power.assertIsOff().performClick()

        awaitButton("Active profile: My profile. Output: No output.")
        awaitPower(isOn())
        power.assertIsOn()
    }

    private fun awaitPower(state: SemanticsMatcher) =
        compose.waitUntil(timeoutMillis = 10_000) {
            compose
                .onAllNodes(hasContentDescription("Sound processing") and isToggleable() and state)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }

    private fun awaitButton(description: String) =
        compose.waitUntil(timeoutMillis = 10_000) {
            shadowOf(Looper.getMainLooper()).idle()
            compose.onAllNodesWithContentDescription(description).fetchSemanticsNodes().isNotEmpty()
        }

    private fun play(type: Int) {
        val media = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build()
        val audio = shadowOf(compose.activity.getSystemService(AudioManager::class.java))
        val device = AudioDeviceInfoBuilder.newBuilder().setType(type).build()
        audio.setAudioDevicesForAttributes(media, ImmutableList.of(device))
        audio.addOutputDevice(device, true)
    }

    @Test
    fun `a new output can be given a profile of its own, which is active at once`() {
        play(AudioDeviceInfo.TYPE_WIRED_HEADPHONES)
        awaitButton("Active profile: My profile. Output: Wired audio, no profile assigned.")

        compose.onNodeWithContentDescription("Active profile", substring = true).performClick()
        item("Create profile").performClick()

        awaitButton("Active profile: Wired audio. Output: Wired audio.")
        val library = runBlocking { container.profiles.library.first() }
        assertEquals(library.activeId, library.boundTo(Connection.Wired))
    }

    @Test
    fun `the switcher keeps its step and moves along when the phone is unfolded`() {
        play(AudioDeviceInfo.TYPE_WIRED_HEADPHONES)
        awaitButton("Active profile: My profile. Output: Wired audio, no profile assigned.")
        compose.onNodeWithContentDescription("Active profile", substring = true).performClick()
        item("Assign to profile").performClick()

        RuntimeEnvironment.setQualifiers("w750dp-h830dp")
        compose.waitForIdle()

        compose.onNodeWithText("Assign Wired audio to").assertIsDisplayed()
        item("My profile").performClick()
        awaitButton("Active profile: My profile. Output: Wired audio.")
    }

    @Test
    fun `automatic switching can be turned off, and the choice is stored`() {
        profileButton.performClick()
        compose.onNodeWithText("Switch automatically").performClick()

        compose.waitUntil(timeoutMillis = 10_000) {
            runBlocking {
                !container.settings.settings
                    .first()
                    .isAutoSwitchOn
            }
        }
    }

    @Test
    fun `it stays where it was when the activity is created again from its saved state`() {
        item("Profiles").performClick()
        profileButton.performClick()
        compose.onNode(expectValue(SemanticsProperties.PaneTitle, "Switch profile")).assertIsDisplayed()

        compose.activityRule.scenario.recreate()
        awaitSettings()

        compose.onNode(expectValue(SemanticsProperties.PaneTitle, "Switch profile")).assertIsDisplayed()
        item("Profiles").assertIsSelected()
    }

    @Test
    fun `unfolding keeps the activity and the place in it`() {
        item("Settings").performClick()
        val activity = compose.activity

        RuntimeEnvironment.setQualifiers("w750dp-h830dp")
        compose.waitForIdle()

        item("Settings").assertIsSelected()
        assertSame(activity, compose.activity)
    }

    @Test
    fun `what is open on Tune outlasts unfolding and a new activity`() {
        awaitTune()
        compose.openCard("Limiter")
        item("Dynamics").performClick()

        RuntimeEnvironment.setQualifiers("w750dp-h830dp")
        compose.waitForIdle()
        assertPlaceOnTune()

        compose.activityRule.scenario.recreate()
        awaitTune()
        assertPlaceOnTune()
    }

    private fun assertPlaceOnTune() {
        item("Dynamics").assertIsOn()
        item("Limiter").assertIsDisplayed().assert(isOpenCard)
        item("Bass Tuner").assertIsNotDisplayed()
    }

    @Test
    fun `Tune changes the active profile, and what is stored`() {
        awaitTune()
        compose.openCard("Graphic EQ")
        item("Bass boost").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)

        val profiles = (compose.activity.application as SwellApplication).container.profiles
        compose.waitUntil(timeoutMillis = 10_000) {
            val active = runBlocking { profiles.library.first() }.run { profile(activeId) }
            active?.settings?.graphicEq?.preset == GraphicEqPreset.BASS_BOOST
        }
    }

    @Test
    fun `the orientation is never locked`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val component = ComponentName(app, MainActivity::class.java)
        val info = app.packageManager.getActivityInfo(component, 0)
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED, info.screenOrientation)
    }
}
