package org.iloni.swell.ui.updates

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.iloni.swell.diagnostics.AppInfo
import org.iloni.swell.ui.LocalToolbarSpace
import org.iloni.swell.ui.theme.SwellTheme
import org.iloni.swell.updates.AvailableUpdate
import org.iloni.swell.updates.Release
import org.iloni.swell.updates.ReleaseNotes
import org.iloni.swell.updates.ReleaseVersion
import org.iloni.swell.updates.UpdateProblem
import org.iloni.swell.updates.UpdateState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w360dp-h840dp")
class UpdatesScreenTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val update =
        AvailableUpdate(
            Release(ReleaseVersion(0, 2, 0), "org.iloni.swell", 1_300_000_012, "", "", 5_000_000),
            ReleaseNotes.parse("### Features\n- **tune:** draw it" + "\n- more".repeat(11)),
        )
    private var page by mutableStateOf(UpdatesPageState(UpdateState.Idle, isDaily = true, lastChecked = "Yesterday"))
    private val log = mutableListOf<String>()

    private fun show(fontScale: Float = 1f) =
        compose.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(LocalDensity.current.density, fontScale),
                LocalToolbarSpace provides TOOLBAR,
            ) {
                SwellTheme {
                    UpdatesScreen(
                        page = page,
                        actions =
                            UpdatesActions(
                                onCheck = { log += "check" },
                                onDownload = { log += "download" },
                                onCancel = { log += "cancel" },
                                onAllowInstalling = { log += "allow" },
                                onInstall = { log += "install" },
                                onDaily = { log += "daily $it" },
                                onOpenPage = { log += it },
                            ),
                        appInfo = AppInfo("Swell Dev", "org.iloni.swell.dev", "0.1.0", 1_300_000_001, isDev = true),
                        onBack = {},
                    )
                }
            }
        }

    private fun item(text: String) = compose.onNode(hasText(text) and hasClickAction())

    private fun assertShown(text: String) = compose.onNodeWithText(text, substring = true).assertExists()

    @Test
    fun `each state leads to the next step`() {
        show()
        item("Check for updates").assertIsDisplayed().performClick()
        assertShown("Last checked: Yesterday")

        page = page.copy(state = UpdateState.Checking)
        item("Check for updates").assertIsNotEnabled()

        page = page.copy(state = UpdateState.Available(update))
        assertShown("Version 0.2.0 is available")
        assertShown("Android asks before installing.")
        item("Update to 0.2.0").performClick()

        page = page.copy(state = UpdateState.Downloading(update, 1_000_000))
        assertShown("1.0 MB of 5.0 MB")
        item("Cancel download").performClick()

        page = page.copy(state = UpdateState.Ready(update, File("")), canInstall = false)
        item("Allow installing").performClick()
        page = page.copy(canInstall = true)
        assertShown("Sound processing restarts automatically")
        item("Install update").performClick()

        page = page.copy(state = UpdateState.Failed(UpdateProblem.Damaged, update, isDownload = true))
        assertShown("and was deleted")
        item("Download again").performClick()

        page = page.copy(state = UpdateState.Failed(UpdateProblem.BadRelease, isDownload = true))
        assertShown("Couldn't get the update")
        page = page.copy(state = UpdateState.Failed(UpdateProblem.BadRelease))
        assertShown("Couldn't check for updates")

        page = page.copy(state = UpdateState.Failed(UpdateProblem.NoRelease))
        assertShown("No version published yet")
        item("Check for updates").performClick()
        assertEquals("check, download, cancel, allow, install, download, check".split(", "), log)
    }

    @Test
    fun `it says what goes online, and the daily check can be turned off`() {
        show()

        assertShown("It sends nothing about you or your device.")
        item("Check for updates daily").assertIsOn().performClick()
        item("All versions").performScrollTo().performClick()
        assertEquals(listOf("daily false", "https://github.com/iiloni/swell/releases"), log)
    }

    @Test
    fun `Swell Dev says that it never goes online`() {
        page = UpdatesPageState(UpdateState.Unsupported, isDaily = true)
        show()

        assertShown("It never checks for updates or connects to the internet.")
        item("Check for updates").assertDoesNotExist()
        item("Check for updates daily").assertDoesNotExist()
        compose.onNodeWithText("It checks GitHub", substring = true).assertDoesNotExist()
    }

    @Test
    fun `release notes are shown up to a point, with the way to all of them`() {
        page = page.copy(state = UpdateState.Available(update))
        show()

        assertShown("What's new in 0.2.0")
        assertShown("tune: Draw it")
        assertShown("And 2 more changes")
        item("View full release notes on GitHub").performScrollTo().performClick()
        assertEquals(listOf("https://github.com/iiloni/swell/releases/tag/v0.2.0"), log)

        page = page.copy(state = UpdateState.Available(update.copy(notes = null)))
        assertShown("The release notes are on GitHub.")
    }

    @Test
    fun `the next step comes before the notes, also with the largest text`() {
        page = page.copy(state = UpdateState.Ready(update, File("")))
        show(fontScale = 2f)

        val step = item("Install update").assertHeightIsAtLeast(48.dp).getUnclippedBoundsInRoot()
        assertTrue("$step", step.bottom <= compose.onNodeWithText("What's new in 0.2.0").getUnclippedBoundsInRoot().top)
        assertTrue("$step", step.bottom <= compose.onRoot().getBoundsInRoot().bottom - TOOLBAR)
    }

    @Test
    fun `the page scrolls behind the toolbar, and its end and the notes come clear of it`() {
        page = page.copy(state = UpdateState.Available(update))
        show()

        val list = compose.onNode(hasScrollAction())
        val bottom = compose.onRoot().getBoundsInRoot().bottom
        assertEquals(bottom, list.getBoundsInRoot().bottom)
        repeat(5) { list.performTouchInput { swipeUp() } }
        listOf("And 2 more changes", "View full release notes on GitHub", "Like any website").forEach {
            val end = compose.onNodeWithText(it, substring = true).getUnclippedBoundsInRoot().bottom
            assertTrue("$it: $end", end <= bottom - TOOLBAR)
        }
    }

    private companion object {
        val TOOLBAR = 96.dp
    }
}
