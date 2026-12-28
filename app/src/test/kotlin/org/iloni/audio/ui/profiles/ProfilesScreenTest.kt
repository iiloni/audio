package org.iloni.audio.ui.profiles

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.iloni.audio.data.ProfileId
import org.iloni.audio.data.buds
import org.iloni.audio.data.carScreen
import org.iloni.audio.data.tuned
import org.iloni.audio.dsp.ProcessingSettings
import org.iloni.audio.routing.Connection
import org.iloni.audio.ui.theme.AudioTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

private const val COVER = "w360dp-h840dp"
private const val UNFOLDED = "w750dp-h830dp"

@RunWith(AndroidJUnit4::class)
class ProfilesScreenTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val bypass = ProfileDetails(ProfileId.BYPASS, "Bypass / Off", null, emptyList(), false, false)
    private val car = ProfileDetails(ProfileId(1), "Car", tuned, listOf(carScreen, Connection.Wired), true, false)
    private val home = ProfileDetails(ProfileId(2), "Home", ProcessingSettings(), listOf(buds), false, true)
    private var state by mutableStateOf(ProfilesState(listOf(bypass, car, home), unreadable = listOf("Newer")))
    private var opened by mutableStateOf<ProfileId?>(null)
    private var dialog by mutableStateOf(ProfileDialog.None)
    private val log = mutableListOf<String>()

    private fun button(text: String) = compose.onNode(hasText(text) and hasClickAction())

    private fun row(text: String) = compose.onNode(hasText(text, substring = true) and hasClickAction())

    private fun show(fontScale: Float = 1f) =
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                AudioTheme {
                    ProfilesScreen(
                        state = state,
                        actions =
                            ProfilesActions(
                                onUse = { log += "use ${it.value}" },
                                onSetDefault = { log += "default ${it.value}" },
                                onCreate = { log += "create $it" },
                                onRename = { id, name -> log += "rename ${id.value} $name" },
                                onDuplicate = { log += "duplicate ${it.value}" },
                                onDelete = { log += "delete ${it.value}" },
                                onShare = { log += "share ${it.value}" },
                                onImport = { log += "import" },
                                onAddConnection = { log += "add to ${it.value}" },
                                onRemoveConnection = { log += "remove $it" },
                            ),
                        opened = opened,
                        onOpen = { opened = it },
                        dialog = dialog,
                        onDialog = { dialog = it },
                        isDev = true,
                    )
                }
            }
        }

    @Test
    @Config(qualifiers = COVER)
    fun `a compact window goes from the list to a profile and back`() {
        show()
        compose.onNodeWithText("Active · 2 connections").assertIsDisplayed()
        compose.onNodeWithText("Default · 1 connection").assertIsDisplayed()
        compose.onNodeWithText("Newer").assertIsDisplayed()

        row("Home").performClick()
        compose.onNodeWithText("Buds").assertIsDisplayed()
        compose.onNodeWithText("New profile").assertDoesNotExist()

        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithText("New profile").assertIsDisplayed()
        row("Car").performClick()
        compose.onNodeWithText("Family car").assertIsDisplayed()
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithText("New profile").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = COVER)
    fun `the list is where it was after a look at a profile`() {
        val many = List(30) { home.copy(id = ProfileId(it + 10L), name = "Profile $it", isDefault = false) }
        state = ProfilesState(listOf(bypass) + many, emptyList())
        show()

        row("Profile 25").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Back").performClick()

        row("Profile 25").assertIsDisplayed()
    }

    @Test
    fun `the dialog says why there are no Bluetooth devices`() {
        var canRead by mutableStateOf(false)
        compose.setContent {
            AudioTheme {
                ConnectionDialog(
                    choices = listOf(ConnectionChoice(Connection.Speaker, "Car")),
                    onAllowBluetooth = { log += "allow" }.takeUnless { canRead },
                    onTurnOnBluetooth = { log += "turn on" }.takeIf { canRead },
                    onDismiss = {},
                    onChoose = { log += "choose ${it.connection}" },
                )
            }
        }
        compose.onNodeWithText("Now bound to Car").assertExists()
        row("Show Bluetooth devices").performClick()
        canRead = true
        compose.onNodeWithText("Show Bluetooth devices").assertDoesNotExist()
        row("Turn on Bluetooth").performClick()
        assertEquals(listOf("allow", "turn on"), log)
    }

    @Test
    @Config(qualifiers = UNFOLDED)
    fun `a wide window has the list and the active profile side by side`() {
        show()

        val list = row("Active · 2").assertIsSelected().getBoundsInRoot()
        val details = compose.onNodeWithText("Family car").assertIsDisplayed().getBoundsInRoot()
        assertTrue("$list, $details", list.right <= details.left)
        compose.onNodeWithContentDescription("Back").assertDoesNotExist()

        row("Default · 1").performClick()
        compose.onNodeWithText("Buds").assertIsDisplayed()
        compose.onNodeWithText("Family car").assertDoesNotExist()
    }

    @Test
    fun `Bypass can be used, made the default and bound, and nothing else`() {
        opened = ProfileId.BYPASS
        show()

        listOf("Rename", "Duplicate", "Delete", "Save to a file").forEach {
            compose.onNodeWithText(it).assertDoesNotExist()
        }
        button("Add a connection").performScrollTo().performClick()
        button("Use now").performScrollTo().performClick()
        row("Make default").performScrollTo().performClick()
        assertEquals(listOf("add to 0", "use 0", "default 0"), log)
    }

    @Test
    fun `a profile's connections can be removed one by one, and it can be copied and saved`() {
        opened = car.id
        show()

        compose.onNodeWithContentDescription("Remove Family car").performScrollTo().performClick()
        button("Duplicate").performScrollTo().performClick()
        button("Save to a file").performScrollTo().performClick()
        assertEquals(listOf("remove $carScreen", "duplicate 1", "share 1"), log)
    }

    @Test
    fun `a name is taken only if it is valid and free`() {
        opened = home.id
        show()
        button("Rename").performScrollTo().performClick()
        val field = compose.onNode(hasSetTextAction())
        // The other one is behind the dialog.
        val confirm = compose.onAllNodes(hasText("Rename") and hasClickAction())[1]

        listOf("Car", "Newer", "Bypass / Off", " ", "x".repeat(61)).forEach {
            field.performTextReplacement(it)
            confirm.assertIsNotEnabled()
        }
        field.performTextReplacement(" Kitchen ")
        confirm.assertIsEnabled().performClick()

        assertEquals(listOf("rename 2 Kitchen"), log)
        assertEquals(ProfileDialog.None, dialog)
    }

    @Test
    fun `deleting says what goes with the profile, and needs a second tap`() {
        opened = home.id
        show()
        button("Delete").performScrollTo().performClick()

        compose.onNodeWithText("Delete Home?").assertIsDisplayed()
        compose.onNodeWithText("Bypass becomes the default", substring = true).assertIsDisplayed()
        button("Cancel").performClick()
        assertTrue(log.isEmpty())

        button("Delete").performScrollTo().performClick()
        compose.onAllNodes(hasText("Delete") and hasClickAction())[1].performClick()
        assertEquals(listOf("delete 2"), log)
    }

    @Test
    @Config(qualifiers = COVER)
    fun `a profile that is gone leads back to the list`() {
        opened = home.id
        show()
        compose.onNodeWithText("New profile").assertDoesNotExist()

        state = state.copy(profiles = state.profiles - home)
        compose.onNodeWithText("New profile").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = COVER)
    fun `a dialog opened on a wide window belongs to a profile that stays open when it is folded`() {
        show()
        row("Car").performClick()
        button("Rename").performScrollTo().performClick()

        assertEquals(car.id, opened)
        assertEquals(ProfileDialog.Rename, dialog)
    }

    @Test
    @Config(qualifiers = COVER)
    fun `everything can be touched and reached in the largest text`() {
        show(fontScale = 2f)
        listOf(button("New profile"), button("Import from a file"), row("Active · 2")).forEach {
            it.assertIsDisplayed().assertHeightIsAtLeast(40.dp)
        }
        row("Active · 2").performClick()

        compose
            .onNodeWithContentDescription("Remove Family car")
            .performScrollTo()
            .assertIsDisplayed()
            .assertWidthIsAtLeast(40.dp)
        button("Delete").performScrollTo().assertIsDisplayed()
    }
}
