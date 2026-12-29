package org.iloni.swell.ui.profiles

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.iloni.swell.ui.theme.SwellTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
class ProfileSwitcherTest {
    @get:Rule
    val compose = createComposeRule()

    private val newOutput = OutputItem("a", "Momentum 4", OutputKind.Bluetooth, isRecognized = false)
    private var state by mutableStateOf(
        ProfileSwitcherState(
            profiles = listOf(ProfileItem("1", "Commute"), ProfileItem("2", "Car")),
            activeProfileId = "1",
            output = newOutput.copy(isRecognized = true),
        ),
    )
    private val events = mutableListOf<String>()

    private fun show() =
        compose.setContent {
            SwellTheme {
                ProfileSwitcher(
                    state = state,
                    actions =
                        ProfileSwitcherActions(
                            onSelectProfile = { events += "select $it" },
                            onAutoSwitchChange = {
                                events += "auto $it"
                                state = state.copy(isAutoSwitchOn = it)
                            },
                            onBindOutput = { output, profile -> events += "bind $output to $profile" },
                            onCreateProfile = { events += "create for $it" },
                            onAllowBluetooth = { events += "allow" },
                        ),
                    onDone = { events += "done" },
                )
            }
        }

    @Test
    fun `it marks the active profile and picks another in one tap`() {
        show()

        compose.onNodeWithText("Output: Momentum 4").assertIsDisplayed()
        compose.onNode(hasText("Commute") and isHeading()).assertIsDisplayed()
        compose
            .onNode(hasText("Commute") and hasClickAction())
            .assertIsSelected()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton))
        compose
            .onNodeWithText("Car")
            .assertIsNotSelected()
            .assertHeightIsAtLeast(48.dp)
            .performClick()

        assertEquals(listOf("select 2", "done"), events)
    }

    @Test
    fun `automatic switching is one switch, and leaves the window open`() {
        show()

        compose
            .onNode(isToggleable())
            .assertIsOn()
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        assertEquals(listOf("auto false"), events)
        compose.onNodeWithText("Keeps your chosen profile on all outputs.").assertIsDisplayed()

        compose.onNode(isToggleable()).performClick()
        assertEquals(listOf("auto false", "auto true"), events)
    }

    @Test
    fun `a recognized output needs nothing`() {
        show()

        compose.onNodeWithText("Assign to profile").assertDoesNotExist()
        compose.onNodeWithText("Create profile").assertDoesNotExist()
    }

    @Test
    fun `a new output can be bound to a profile`() {
        state = state.copy(output = newOutput)
        show()

        compose.onNodeWithText("No profile for Momentum 4").assertIsDisplayed()
        compose.onNodeWithText("Assign to profile").performClick()
        compose.onNodeWithText("Assign Momentum 4 to").assertIsDisplayed()
        compose.onNodeWithText("Car").performClick()

        assertEquals(listOf("bind a to 2", "done"), events)
    }

    @Test
    fun `an unknown car asks for the permission that would tell it, and offers nothing that cannot work`() {
        val car = OutputItem("car", "Android Auto — Unknown Car", OutputKind.AndroidAuto, false, canBind = false)
        state = state.copy(output = car, hint = OutputHint.CarNeedsPermission)
        show()

        compose.onNodeWithText("Car not recognized").assertIsDisplayed()
        compose.onNodeWithText("Assign to profile").assertDoesNotExist()
        compose.onNodeWithText("Allow").assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(listOf("allow"), events)

        state = state.copy(hint = OutputHint.CarNotFound)
        compose.onNodeWithText("No car found", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Allow").assertDoesNotExist()
    }

    @Test
    fun `without automatic switching a new output is offered nothing`() {
        state = state.copy(output = newOutput, isAutoSwitchOn = false)
        show()

        compose.onNodeWithText("No profile for Momentum 4").assertDoesNotExist()
        compose.onNodeWithText("Assign to profile").assertDoesNotExist()
    }

    @Test
    fun `binding can be cancelled`() {
        state = state.copy(output = newOutput)
        show()

        compose.onNodeWithText("Assign to profile").performClick()
        compose.onNodeWithText("Cancel").performClick()

        compose.onNodeWithText("Output: Momentum 4").assertIsDisplayed()
        assertEquals(emptyList<String>(), events)
    }

    @Test
    fun `another output ends the binding of the one before`() {
        state = state.copy(output = newOutput)
        show()
        compose.onNodeWithText("Assign to profile").performClick()

        state = state.copy(output = newOutput.copy(id = "b", name = "Kitchen"))

        compose.onNodeWithText("No profile for Kitchen").assertIsDisplayed()
        compose.onNodeWithText("Assign Kitchen to").assertDoesNotExist()
    }

    @Test
    fun `a new output can have a profile of its own`() {
        state = state.copy(output = newOutput)
        show()

        compose.onNodeWithText("Create profile").performScrollTo().performClick()

        assertEquals(listOf("create for a", "done"), events)
    }

    @Test
    fun `the first profile can be made for a new output`() {
        state = ProfileSwitcherState(output = newOutput)
        show()

        compose.onNodeWithText("Create profile").assertHasClickAction().assertIsEnabled()
        compose.onNodeWithText("Assign to profile").assertDoesNotExist()
        compose.onNode(isToggleable()).assertIsNotEnabled()
        compose.onNodeWithText("No profiles yet.").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w840dp-h360dp-land")
    fun `everything can be reached in a low window`() {
        state = state.copy(profiles = List(12) { ProfileItem("$it", "Profile $it") }, output = newOutput)
        show()

        compose
            .onNodeWithText("Profile 11")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()

        assertEquals(listOf("select 11", "done"), events)
    }
}
