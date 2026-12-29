package org.iloni.audio.ui

import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.view.inspector.WindowInspector
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsMatcher.Companion.expectValue
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.iloni.audio.ui.power.PowerState
import org.iloni.audio.ui.power.PowerStatus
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
import org.robolectric.annotation.GraphicsMode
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
    private var power by mutableStateOf(PowerState(PowerStatus.On))
    private val powered = mutableListOf<Boolean>()
    private val selected = mutableListOf<String>()
    private var mayInterrupt = false
    private var isInFront by mutableStateOf(true)
    private var viewUpdate = {}
    private var onCardOpenChange: (Boolean) -> Unit = {}

    private val button get() = compose.onNodeWithContentDescription("Active profile", substring = true)

    private val powerButton get() = compose.onNodeWithContentDescription("Sound processing")

    /** With large text the toolbar has only icons. */
    private fun item(label: String): SemanticsNodeInteraction =
        compose.onNode((hasText(label) or hasContentDescription(label)) and hasClickAction())

    private fun show(fontScale: Float = 1f) =
        compose.setContent {
            val window = LocalWindowInfo.current
            CompositionLocalProvider(
                LocalDensity provides Density(LocalDensity.current.density, fontScale),
                LocalWindowInfo provides
                    object : WindowInfo by window {
                        override val isWindowFocused get() = isInFront && window.isWindowFocused
                    },
            ) {
                AudioTheme {
                    AudioApp(
                        power = power,
                        onPowerChange = { powered += it },
                        switcher = state,
                        switcherActions = ProfileSwitcherActions({ selected += it }, {}, { _, _ -> }, {}, {}),
                        profiles = {
                            DestinationScaffold(Destination.Profiles) { insets ->
                                ScrollingColumn(insets, Modifier.fillMaxSize()) {
                                    repeat(40) { Text("Row ${it + 1}", Modifier.heightIn(min = 48.dp)) }
                                }
                            }
                        },
                        settings = { isAskedForUpdates, onShowUpdates ->
                            DestinationScaffold(Destination.Settings) { insets ->
                                TextButton(onShowUpdates, Modifier.padding(insets)) {
                                    Text(if (isAskedForUpdates) "Updates" else "All settings")
                                }
                            }
                        },
                        announcement = { canInterrupt, onView ->
                            mayInterrupt = canInterrupt
                            viewUpdate = onView
                        },
                    ) { surroundings ->
                        onCardOpenChange = surroundings.onCardOpenChange
                        DestinationScaffold(Destination.Tune) { insets ->
                            TextButton(
                                surroundings.onOpenSwitcher,
                                Modifier.padding(insets),
                            ) { Text("The screen Tune") }
                        }
                    }
                }
            }
        }

    @Test
    @Config(qualifiers = COVER)
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `a compact window has a labelled toolbar that ends in the power button, with the profile button beside it`() {
        show()

        val window = compose.onRoot().getBoundsInRoot()
        val first = item("Tune").assertIsDisplayed().getBoundsInRoot()
        val last = item("Settings").assertIsDisplayed().getBoundsInRoot()
        val power = powerButton.assertIsDisplayed().getBoundsInRoot()
        val bounds = button.assertIsDisplayed().getBoundsInRoot()
        assertEquals(first.top, last.top)
        assertTrue("$last, $power", power.left > last.right && power.left - last.right < 24.dp)
        assertTrue("$power, $bounds", bounds.left > power.right && bounds.left - power.right < 24.dp)
        assertTrue("$first", first.left >= 16.dp && window.right - bounds.right >= 16.dp)
        Destination.entries.forEach { compose.onNodeWithText(it.name).assertIsDisplayed() }
        assertTrue("$first", window.bottom - first.bottom < 32.dp && window.height - first.top < 96.dp)
    }

    @Test
    @Config(qualifiers = COVER)
    fun `the content scrolls behind the toolbar, and ends clear of it`() {
        show()
        item("Profiles").performClick()

        val list = compose.onNode(hasScrollAction() and hasAnyDescendant(hasText("Row 1")))
        assertEquals(compose.onRoot().getBoundsInRoot().bottom, list.getBoundsInRoot().bottom)
        repeat(5) { list.performTouchInput { swipeUp() } }
        assertTrue(compose.onNodeWithText("Row 40").getBoundsInRoot().bottom <= item("Tune").getBoundsInRoot().top)
        item("Tune").performClick().assertIsSelected()
    }

    @Test
    fun `a destination has no title, and says where it is to screen readers`() {
        show()

        Destination.entries.forEach {
            item(it.name).performClick()
            compose.onNode(hasText(it.name) and isHeading()).assertDoesNotExist()
            compose.onNode(expectValue(SemanticsProperties.PaneTitle, it.name)).assertIsDisplayed()
        }
    }

    @Test
    @Config(qualifiers = UNFOLDED)
    fun `an unfolded phone has the profile button at the foot of a rail`() = assertRail()

    @Test
    @Config(qualifiers = TABLET)
    fun `a tablet has the profile button at the foot of a rail`() = assertRail()

    @Test
    @Config(qualifiers = COVER_ON_ITS_SIDE)
    fun `a phone on its side fits the whole rail`() = assertRail()

    private fun assertRail() {
        show()

        val window = compose.onRoot().getBoundsInRoot()
        val bounds = button.assertIsDisplayed().getBoundsInRoot()
        val last = item("Settings").assertIsDisplayed().getBoundsInRoot()
        val power = powerButton.assertIsDisplayed().getBoundsInRoot()
        assertTrue("$last above $power, $bounds", last.bottom <= power.top && last.bottom <= bounds.top)
        assertTrue("$power, $bounds", power.bottom <= bounds.top || power.right <= bounds.left)
        assertTrue("$bounds", bounds.right <= 124.dp && window.bottom - bounds.bottom < 24.dp)
        val first = item("Tune").getBoundsInRoot()
        assertEquals(first.left, last.left)
        assertEquals("In the middle", window.height.value / 2, (first.top + last.bottom).value / 2, 1f)
    }

    @Test
    @Config(qualifiers = COVER)
    fun `touch targets are large enough in the toolbar`() = assertTouchTargets()

    @Test
    @Config(qualifiers = COVER_ON_ITS_SIDE)
    fun `touch targets are large enough in the rail`() = assertTouchTargets()

    private fun assertTouchTargets() {
        show()

        (Destination.entries.map { item(it.name) } + powerButton + button).forEach {
            it.assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
        }
    }

    @Test
    @Config(qualifiers = COVER)
    fun `the largest text leaves everything in the toolbar`() = assertAllShownInLargestText()

    @Test
    @Config(qualifiers = UNFOLDED)
    fun `the largest text leaves everything in the rail`() = assertAllShownInLargestText()

    private fun assertAllShownInLargestText() {
        show(fontScale = 2f)

        Destination.entries.forEach { item(it.name).assertIsDisplayed() }
        powerButton.assertIsDisplayed()
        button.assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = COVER_ON_ITS_SIDE)
    fun `the largest text on a phone on its side leaves the profile button in the window`() {
        show(fontScale = 2f)

        val bounds = button.assertIsDisplayed().getBoundsInRoot()
        assertTrue("$bounds", bounds.bottom <= compose.onRoot().getBoundsInRoot().bottom && bounds.height > 48.dp)
        powerButton.assertIsDisplayed()
        item("Tune").assertIsDisplayed()
    }

    @Test
    fun `the power button is a switch that says its state`() {
        show()
        powerButton.assertIsOn().assert(expectValue(SemanticsProperties.Role, Role.Switch)).performClick()

        power = PowerState(PowerStatus.Bypassed)
        powerButton.assertIsOff().assert(expectValue(SemanticsProperties.StateDescription, "Bypassed")).performClick()

        assertEquals(listOf(false, true), powered)
        switcher.assertDoesNotExist()
    }

    @Test
    fun `the power button opens the switcher if there is nothing to resume`() {
        power = PowerState(PowerStatus.Bypassed, hasProfile = false)
        show()

        powerButton.performClick()

        switcher.assertIsDisplayed()
    }

    @Test
    fun `the profile button says in words what it shows and does`() {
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
            .onNodeWithContentDescription("Active profile: Commute. Output: WF-1000XM4, no profile assigned.")
            .assertIsDisplayed()
    }

    @Test
    fun `without profiles or an output it says so`() {
        state = ProfileSwitcherState()
        show()

        compose.onNodeWithContentDescription("Active profile: No profile. Output: No output.").performClick()
        compose.onNodeWithText("No profiles yet.").assertIsDisplayed()
    }

    @Test
    fun `picking a profile closes the window`() {
        show()

        button.performClick()
        item("Car").performClick()
        compose.waitForIdle()

        assertEquals(listOf("2"), selected)
        switcher.assertDoesNotExist()
    }

    @Test
    fun `Tune can open the switcher`() {
        show()

        compose.onNodeWithText("The screen Tune").performClick()
        switcher.assertIsDisplayed()
    }

    private val switcher get() = compose.onNode(expectValue(SemanticsProperties.PaneTitle, "Switch profile"))

    private fun back() = compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }

    /** Where the switcher is in the app's window, as it has a root of its own. */
    private fun switcherBounds(): DpRect {
        compose.waitForIdle()
        val view = checkNotNull(OtherWindows.popup())
        val at = view.layoutParams as WindowManager.LayoutParams
        return with(compose.density) {
            DpRect(at.x.toDp(), at.y.toDp(), (at.x + view.width).toDp(), (at.y + view.height).toDp())
        }
    }

    @Test
    @Config(qualifiers = COVER)
    fun `on a compact window the switcher floats above its button`() {
        show()
        button.performClick()

        val bounds = switcherBounds()
        val from = button.getBoundsInRoot()
        assertTrue("$bounds, $from", bounds.bottom <= from.top && from.top - bounds.bottom < 16.dp)
        assertTrue("$bounds", bounds.left >= 16.dp && bounds.right <= 344.dp && bounds.height < 500.dp)
    }

    @Test
    @Config(qualifiers = UNFOLDED)
    fun `on an unfolded phone the switcher floats beside its button`() {
        show()
        button.performClick()

        val bounds = switcherBounds()
        val from = button.getBoundsInRoot()
        assertTrue("$bounds, $from", bounds.left > from.right && bounds.width < 400.dp)
        assertEquals(from.bottom.value, bounds.bottom.value, 1f)
    }

    @Test
    @Config(qualifiers = COVER)
    fun `many profiles with long names in large text stay in the window`() = assertSwitcherFits()

    @Test
    @Config(qualifiers = COVER_ON_ITS_SIDE)
    fun `they do on a phone on its side`() = assertSwitcherFits()

    private fun assertSwitcherFits() {
        val names = List(30) { "Profile $it with a name that goes on for quite a while" }
        state = ProfileSwitcherState(names.map { ProfileItem(it, it) }, names[0], headphones.copy(isRecognized = false))
        show(fontScale = 2f)
        button.performClick()

        val bounds = switcherBounds()
        val window = compose.onAllNodes(isRoot()).onFirst().getBoundsInRoot()
        assertTrue("$bounds", bounds.top >= 0.dp && bounds.left >= 0.dp)
        assertTrue("$bounds in $window", bounds.bottom <= window.bottom && bounds.right <= window.right)
        item(names.last()).performScrollTo().assertIsDisplayed().performClick()
        assertEquals(listOf(names.last()), selected)
    }

    @Test
    fun `back closes the switcher and not the screen below it`() {
        show()
        item("Settings").performClick()
        button.performClick()
        compose.waitForIdle()
        checkNotNull(OtherWindows.popup()).let { view ->
            compose.runOnUiThread {
                view.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK))
                view.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK))
            }
        }

        switcher.assertDoesNotExist()
        item("Settings").assertIsSelected()
    }

    @Test
    fun `back leads to Tune first`() {
        show()

        item("Settings").performClick()
        item("Settings").assertIsSelected()
        compose.onNodeWithText("All settings").assertIsDisplayed()

        back()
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

    @Test
    fun `an announcement waits while a dialog, sheet or window over the app has the focus`() {
        show()
        waitFor(3.seconds)
        assertTrue(mayInterrupt)

        isInFront = false
        waitFor(3.seconds)
        assertFalse("while it is open", mayInterrupt)

        isInFront = true
        waitFor(1.seconds)
        assertFalse("right after", mayInterrupt)
        waitFor(2.seconds)
        assertTrue(mayInterrupt)
    }

    @Test
    fun `an announcement waits while the switcher is open, and for a moment after`() {
        show()
        waitFor(3.seconds)
        assertTrue(mayInterrupt)

        button.performClick()
        waitFor(3.seconds)
        switcher.assertIsDisplayed()
        assertFalse("while it is open", mayInterrupt)

        item("Car").performClick()
        waitFor(1.seconds)
        switcher.assertDoesNotExist()
        assertFalse("right after", mayInterrupt)
        waitFor(2.seconds)
        assertTrue(mayInterrupt)
    }

    @Test
    fun `an announcement waits while a card is open in Tune, and for a moment after`() {
        show()
        compose.runOnIdle { onCardOpenChange(true) }
        waitFor(3.seconds)
        assertFalse("while it is open", mayInterrupt)

        compose.runOnIdle { onCardOpenChange(false) }
        waitFor(1.seconds)
        assertFalse("right after", mayInterrupt)
        waitFor(2.seconds)
        assertTrue(mayInterrupt)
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
}

/** The windows that the app has besides its activity's. */
private object OtherWindows {
    fun popup(): View? =
        WindowInspector.getGlobalWindowViews().lastOrNull {
            (it.layoutParams as WindowManager.LayoutParams).type != WindowManager.LayoutParams.TYPE_BASE_APPLICATION
        }
}
