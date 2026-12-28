package org.iloni.audio.ui.tune

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.iloni.audio.ui.theme.AudioTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Without the dialog around it: in Robolectric, a dialog's window with a text field never stops laying itself out. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w360dp-h840dp")
class ValueEntryTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private var text by mutableStateOf("")
    private var done = 0

    private fun show(
        value: Float,
        spec: ValueSpec,
    ) {
        text = value.toString()
        compose.setContent { AudioTheme { ValueEntry(text, { text = it }, value, spec, { done++ }) } }
    }

    private fun tap(description: String) =
        compose
            .onNodeWithContentDescription(description)
            .assertWidthIsAtLeast(40.dp)
            .assertHeightIsAtLeast(40.dp)
            .performClick()

    @Test
    fun `it says what is possible, and when what was typed is not`() {
        show(90f, ValueSpec.BassCutoff)
        compose.onNodeWithText("From 30 Hz to 300 Hz").assertIsDisplayed()

        compose.onNode(hasSetTextAction()).performTextReplacement("900")
        assertEquals("900", text)
        compose.onNodeWithText("Enter a number from 30 Hz to 300 Hz").assertIsDisplayed()
        compose.onNode(hasSetTextAction()).performImeAction()
        assertEquals(1, done)
    }

    @Test
    fun `it goes in steps, from the old value if what was typed is not possible`() {
        show(3f, ValueSpec.EqBand)
        tap("Higher")
        assertEquals("+3.5", text)
        tap("Lower")
        tap("Lower")
        assertEquals("+2.5", text)

        text = "abc"
        tap("Higher")
        assertEquals("+3.5", text)
    }

    @Test
    fun `a sign can be changed without a minus on the keyboard`() {
        show(3f, ValueSpec.EqBand)
        tap("Change the sign")
        assertEquals("-3.0", text)
        tap("Change the sign")
        assertEquals("3.0", text)
    }
}
