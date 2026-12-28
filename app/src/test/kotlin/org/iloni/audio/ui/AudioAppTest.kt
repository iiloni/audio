package org.iloni.audio.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.iloni.audio.ui.profiles.OutputItem
import org.iloni.audio.ui.profiles.OutputKind
import org.iloni.audio.ui.profiles.ProfileItem
import org.iloni.audio.ui.profiles.ProfileSwitcherActions
import org.iloni.audio.ui.profiles.ProfileSwitcherState
import org.iloni.audio.ui.theme.AudioTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

private const val COVER = "w360dp-h840dp"
private const val COVER_ON_ITS_SIDE = "w840dp-h360dp-land"
private const val UNFOLDED = "w750dp-h830dp"
private const val TABLET = "w1280dp-h800dp-land"

@RunWith(AndroidJUnit4::class)
class AudioAppTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val headphones = OutputItem("a", "WF-1000XM4", OutputKind.Bluetooth, isRecognized = true)
    private var state by mutableStateOf(
        ProfileSwitcherState(listOf(ProfileItem("1", "Commute"), ProfileItem("2", "Car")), "1", headphones),
    )
    private val selected = mutableListOf<String>()
    private var mayInterrupt = false
    private var viewUpdate = {}

    private val pill get() = compose.onNodeWithContentDescription("Active profile", substring = true)

    private fun item(label: String): SemanticsNodeInteraction = compose.onNode(hasText(label) and hasClickAction())

    private fun show(
        isDev: Boolean = true,
        fontScale: Float = 1f,
    ) = compose.setContent {
        CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
            AudioTheme {
                AudioApp(
                    switcher = state,
                    switcherActions = ProfileSwitcherActions({ selected += it }, {}, { _, _ -> }, {}, {}),
                    profiles = { DestinationScaffold(Destination.Profiles, isDev) { Text("All profiles") } },
                    settings = { isAskedForUpdates, onShowUpdates ->
                        DestinationScaffold(Destination.Settings, isDev) { insets ->
                            TextButton(onShowUpdates, Modifier.padding(insets)) {
                                Text(if (isAskedForUpdates) "Updates" else "All settings")
                            }
                        }
                    },
                    announcement = { canInterrupt, onView ->
                        mayInterrupt = canInterrupt
                        viewUpdate = onView
                    },
                ) { onOpenSwitcher ->
                    DestinationScaffold(Destination.Tune, isDev) { insets ->
                        TextButton(onOpenSwitcher, Modifier.padding(insets)) { Text("The screen Tune") }
                    }
                }
            }
        }
    }

    @Test
    @Config(qualifiers = COVER)
    fun `a compact window has the pill right above a bottom bar`() {
        show()

        val window = compose.onRoot().getBoundsInRoot()
        val bar = item("Tune").getBoundsInRoot()
        val bounds = pill.assertIsDisplayed().getBoundsInRoot()
        assertTrue("$bounds, $bar", bounds.bottom <= bar.top && bar.top - bounds.bottom < 24.dp)
        assertTrue("$bounds", bounds.width > window.width * 0.9f)
        assertTrue("$bar", window.bottom - bar.bottom < 24.dp)
        assertEquals(bar.top, item("Settings").getBoundsInRoot().top)
    }

    @Test
    @Config(qualifiers = UNFOLDED)
    fun `an unfolded phone has the pill at the foot of a rail`() = assertRail()

    @Test
    @Config(qualifiers = TABLET)
    fun `a tablet has the pill at the foot of a rail`() = assertRail()

    @Test
    @Config(qualifiers = COVER_ON_ITS_SIDE)
    fun `a phone on its side fits the whole rail`() = assertRail()

    private fun assertRail() {
        show()

        val window = compose.onRoot().getBoundsInRoot()
        val bounds = pill.assertIsDisplayed().getBoundsInRoot()
        val last = item("Settings").assertIsDisplayed().getBoundsInRoot()
        assertTrue("$last above $bounds", last.bottom <= bounds.top)
        assertTrue("$bounds", bounds.right <= 96.dp && window.bottom - bounds.bottom < 24.dp)
        assertEquals(item("Tune").getBoundsInRoot().left, last.left)
    }

    @Test
    @Config(qualifiers = COVER)
    fun `touch targets are large enough in the bar`() = assertTouchTargets()

    @Test
    @Config(qualifiers = COVER_ON_ITS_SIDE)
    fun `touch targets are large enough in the rail`() = assertTouchTargets()

    private fun assertTouchTargets() {
        show()

        (Destination.entries.map { item(it.name) } + pill).forEach {
            it.assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
        }
    }

    @Test
    @Config(qualifiers = COVER)
    fun `the largest text leaves everything in the bar`() = assertAllShownInLargestText()

    @Test
    @Config(qualifiers = UNFOLDED)
    fun `the largest text leaves everything in the rail`() = assertAllShownInLargestText()

    private fun assertAllShownInLargestText() {
        show(fontScale = 2f)

        Destination.entries.forEach { item(it.name).assertIsDisplayed() }
        pill.assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = COVER_ON_ITS_SIDE)
    fun `the largest text on a phone on its side leaves the pill in the window`() {
        show(fontScale = 2f)

        val bounds = pill.assertIsDisplayed().getBoundsInRoot()
        assertTrue("$bounds", bounds.bottom <= compose.onRoot().getBoundsInRoot().bottom && bounds.height > 48.dp)
        item("Tune").assertIsDisplayed()
    }

    @Test
    fun `the pill says in words what it shows and does`() {
        show()

        compose
            .onNodeWithContentDescription("Active profile: Commute. Output: WF-1000XM4.")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
            .assert(
                SemanticsMatcher("switches the profile") {
                    it.config[SemanticsActions.OnClick].label == "switch profile"
                },
            )

        state = state.copy(output = headphones.copy(isRecognized = false))
        compose
            .onNodeWithContentDescription("Active profile: Commute. Output: WF-1000XM4, not recognized.")
            .assertIsDisplayed()
    }

    @Test
    fun `without profiles or an output it says so`() {
        state = ProfileSwitcherState()
        show()

        compose.onNodeWithContentDescription("Active profile: No profile. Output: No output detected.").performClick()
        compose.onNodeWithText("There are no profiles yet.").assertIsDisplayed()
    }

    @Test
    fun `picking a profile closes the sheet`() {
        show()

        pill.performClick()
        item("Car").performClick()
        compose.waitForIdle()

        assertEquals(listOf("2"), selected)
        compose.onNodeWithText("Switch profile").assertDoesNotExist()
    }

    @Test
    fun `Tune can open the switcher`() {
        show()

        compose.onNodeWithText("The screen Tune").performClick()
        compose.onNodeWithText("Switch profile").assertIsDisplayed()
    }

    @Test
    fun `back leads to Tune first`() {
        show()

        item("Settings").performClick()
        item("Settings").assertIsSelected()
        compose.onNodeWithText("All settings").assertIsDisplayed()

        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        item("Tune").assertIsSelected()
        assertTrue(!compose.activity.isFinishing)
    }

    @Test
    fun `an announcement waits until the user has left the screen alone for a moment`() {
        show()
        assertFalse(mayInterrupt)
        waitFor(3.seconds)
        assertTrue(mayInterrupt)

        val screen = compose.onNodeWithText("The screen Tune")
        screen.performTouchInput { down(center) }
        waitFor(3.seconds)
        assertFalse("while it is touched", mayInterrupt)
        screen.performTouchInput {
            moveBy(Offset(500f, 500f))
            up()
        }
        waitFor(1.seconds)
        assertFalse("right after", mayInterrupt)
        waitFor(2.seconds)
        assertTrue(mayInterrupt)

        item("Settings").performClick()
        waitFor(3.seconds)
        assertFalse("in Settings", mayInterrupt)
    }

    private fun waitFor(time: Duration) {
        compose.mainClock.advanceTimeBy(time.inWholeMilliseconds)
        compose.waitForIdle()
    }

    @Test
    fun `an announcement leads to the updates, and only once`() {
        show()

        compose.runOnIdle { viewUpdate() }
        item("Settings").assertIsSelected()
        item("Updates").performClick()
        item("All settings").assertIsDisplayed()

        item("Tune").performClick()
        item("Settings").performClick()
        item("All settings").assertIsDisplayed()
    }

    @Test
    fun `stable has no badge`() {
        show(isDev = false)

        compose.onNodeWithText("DEV").assertDoesNotExist()
    }
}
