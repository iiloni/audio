package org.iloni.audio.ui.banners

import android.app.Application
import android.content.Intent
import android.os.Looper
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.iloni.audio.R
import org.iloni.audio.diagnostics.BatteryUse
import org.iloni.audio.diagnostics.Conflict
import org.iloni.audio.diagnostics.SOUND_ASSISTANT
import org.iloni.audio.diagnostics.Surroundings
import org.iloni.audio.dsp.SessionState
import org.iloni.audio.service.ProcessedSession
import org.iloni.audio.service.ProcessingState
import org.iloni.audio.service.ProcessingStatus
import org.iloni.audio.service.ServiceFailure
import org.iloni.audio.ui.SystemScreens
import org.iloni.audio.ui.theme.AudioTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowToast

@RunWith(AndroidJUnit4::class)
class NoticesTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val started: Intent? get() = shadowOf(app).nextStartedActivity
    private var conflict by mutableStateOf(Conflict.Battery)
    private var battery by mutableStateOf(BatteryUse.Optimized)

    private fun button(text: String) = compose.onNode(hasText(text) and hasClickAction())

    private fun showBanner() =
        compose.setContent {
            AudioTheme { ConflictBanner(conflict, battery, SystemScreens(compose.activity), onDismiss = {}) }
        }

    @Test
    fun `nothing is shown until it is known what was dismissed`() {
        val surroundings = Surroundings(BatteryUse.Optimized, hasSoundAssistant = true, isSamsung = true)

        assertEquals(emptyList<Conflict>(), visibleConflicts(surroundings, null))
        assertEquals(Conflict.entries, visibleConflicts(surroundings, emptySet()))
        val rest = visibleConflicts(surroundings, setOf(Conflict.Battery))
        assertEquals(listOf(Conflict.SoundAssistant, Conflict.SamsungEffects), rest)
    }

    @Test
    fun `a failure only counts while it should run`() {
        val failed = ProcessingState(ProcessingStatus.Failed(ServiceFailure.ERROR, null))

        assertEquals(MainSwitch(true, ServiceFailure.ERROR), mainSwitchOf(true, failed))
        assertEquals(MainSwitch(false), mainSwitchOf(false, failed))
        assertEquals(MainSwitch(true), mainSwitchOf(true, ProcessingState()))
    }

    @Test
    fun `the battery banner says why, and opens Android's question about it`() {
        showBanner()
        compose
            .onNodeWithText(
                "Set battery use to Unrestricted so it starts automatically.",
                substring = true,
            ).assertIsDisplayed()

        button("Change battery use").assertHeightIsAtLeast(40.dp).performClick()
        with(started!!) {
            assertEquals(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, action)
            assertEquals("package:${app.packageName}", dataString)
        }

        battery = BatteryUse.Restricted
        button("Change battery use").performClick()
        assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, started!!.action)
    }

    @Test
    fun `the others lead to where they can be turned off`() {
        conflict = Conflict.SamsungEffects
        showBanner()
        button("Open sound settings").performClick()
        assertEquals(Settings.ACTION_SOUND_SETTINGS, started!!.action)

        conflict = Conflict.SoundAssistant
        button("Open Sound Assistant").performClick()
        assertEquals("package:$SOUND_ASSISTANT", started!!.dataString)
    }

    @Test
    fun `a screen that the device does not have is said to be missing`() {
        shadowOf(app).checkActivities(true)
        SystemScreens(compose.activity).openNotificationAccess()
        shadowOf(Looper.getMainLooper()).idle()

        assertNull(started)
        assertEquals(app.getString(R.string.no_such_screen), ShadowToast.getTextOfLatestToast())
    }

    private val spotify = ProcessedSession(7, "com.example.player", SessionState.HeldByOther("no control"))

    @Test
    fun `a player that another app controls counts while something plays`() {
        val working = ProcessedSession(9, null, SessionState.Processing())
        val state = ProcessingState(ProcessingStatus.Running, sessions = listOf(spotify, working), isPlaying = true)

        assertEquals(spotify, state.heldByOther)
        assertNull(state.copy(isPlaying = false).heldByOther)
        assertNull(state.copy(sessions = listOf(working)).heldByOther)
    }

    @Test
    fun `Tune names the player that another app controls, if it can, and says what to do`() {
        var player by mutableStateOf<String?>("Spotify")
        var session by mutableStateOf(spotify)
        compose.setContent { AudioTheme { HeldByOtherNotice(session, player) } }

        compose.onNodeWithText("Another app controls the sound of Spotify").assertIsDisplayed()
        compose.onNodeWithText("force stop it", substring = true).assertIsDisplayed()
        compose.onNode(hasClickAction()).assertDoesNotExist()

        player = null
        compose.onNodeWithText("Another app controls the sound of a player").assertIsDisplayed()
        session = spotify.copy(effect = SessionState.HeldByOther("no control", goesOnByItself = false))
        compose.onNodeWithText("play again", substring = true).assertIsDisplayed()
        session = spotify.copy(id = 0, packageName = null)
        compose.onNodeWithText("Another app controls the sound of all players").assertIsDisplayed()
    }

    @Test
    fun `Tune says that nothing is processed, and why`() {
        var switch by mutableStateOf(MainSwitch(isOn = false))
        var taps = 0
        compose.setContent { AudioTheme { NotRunningNotice(switch, onTurnOn = { taps++ }) } }

        compose.onNodeWithText("Sound processing is off").assertIsDisplayed()
        button("Turn on").performClick()
        switch = MainSwitch(isOn = true, ServiceFailure.ERROR)
        compose.onNodeWithText("Stopped due to an error.").assertIsDisplayed()
        button("Try again").performClick()

        assertEquals(2, taps)
        compose.onNodeWithText("Don't show again").assertDoesNotExist()
    }
}
