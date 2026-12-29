package org.iloni.audio.ui.tune

import android.content.ClipData
import android.content.ClipboardManager
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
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
import org.iloni.audio.autoeq.BandListParser
import org.iloni.audio.ui.theme.AudioTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Without the sheet around it: in Robolectric, a dialog's window with a text field never stops laying itself out. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w360dp-h840dp")
class BandImportTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val imported = mutableListOf<List<Float>>()

    private fun show(
        replacesCustom: Boolean = false,
        fontScale: Float = 1f,
    ) = compose.setContent {
        CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
            AudioTheme { BandImport(replacesCustom, { imported += it }) }
        }
    }

    private val field get() = compose.onNode(hasSetTextAction())

    private fun button(text: String) = compose.onNode(hasText(text) and hasClickAction())

    private fun says(text: String) =
        compose.onNodeWithText(text, substring = true).performScrollTo().assertIsDisplayed()

    private fun enter(text: String) = field.performTextReplacement(text)

    private fun copy(text: String) =
        compose.activity
            .getSystemService(ClipboardManager::class.java)
            .setPrimaryClip(ClipData.newPlainText(null, text))

    @Test
    fun `ten values are used as they are once the button is tapped`() {
        show()
        button("Save as Custom").assertIsNotEnabled()
        enter("1, 2, 3, 4, 5, 6, 7, 8, 9, -2.5")

        says("10 bands, no conversion needed")
        compose.onNodeWithContentDescription("31 Hz, +1.0 dB").assertIsDisplayed()
        compose.onNodeWithContentDescription("16 kHz, -2.5 dB").assertIsDisplayed()
        compose.onNodeWithText("Lowest", substring = true).assertDoesNotExist()
        assertEquals(0, imported.size)
        button("Save as Custom").performClick()
        assertEquals(listOf(listOf(1f, 2f, 3f, 4f, 5f, 6f, 7f, 8f, 9f, -2.5f)), imported)
    }

    @Test
    fun `other numbers of bands say what is assumed and what becomes of them`() {
        show(replacesCustom = true)
        enter(List(15) { 2 }.joinToString())

        says("15 bands. Assumed range")
        button("Lowest: 25 Hz").assertIsDisplayed()
        button("Highest: 16 kHz").assertIsDisplayed()
        says("Converted to 10 bands")
        button("Replace Custom").performClick()
        assertEquals(listOf(List(10) { 2f }), imported)

        enter(List(31) { 2 }.joinToString())
        button("Lowest: 20 Hz").assertIsDisplayed()
        enter("31 1; 1000 2; 16000 3")
        says("3 points, 31 Hz to 16 kHz")
        compose.onNodeWithText("Lowest", substring = true).assertDoesNotExist()
    }

    @Test
    fun `an error names the value, keeps the text and leaves nothing to import`() {
        show()
        enter("3, x, 1")
        says("Value 2 isn't a number: \"x\"")
        field.assertTextContains("3, x, 1")
        button("Save as Custom").assertIsNotEnabled()
        enter("3, 440")
        says("Value 2 must be -60 to 60 dB: \"440\"")
        enter("3")
        says("Enter at least 2 values")
        enter("3, -")
        compose.onNodeWithText("isn't a number", substring = true).assertDoesNotExist()
        enter("")
        says("Lowest band first")
    }

    @Test
    fun `a text that is too long changes nothing`() {
        show()
        enter("3, 2")
        enter("1 ".repeat(BandListParser.MAX_LENGTH))
        says("Over the limit")
        field.assertTextContains("3, 2")
        button("Save as Custom").assertIsEnabled()
        enter("3, 2, 1")
        compose.onNodeWithText("Over the limit", substring = true).assertDoesNotExist()
    }

    @Test
    fun `the clipboard is pasted with a tap`() {
        show()
        button("Paste").performClick()
        says("The clipboard has no text to paste")
        copy("4 4 4")
        button("Paste").assertHeightIsAtLeast(40.dp).performClick()
        field.assertTextContains("4 4 4")
        button("Paste").assertDoesNotExist()
        compose.onNodeWithContentDescription("Clear values").performClick()
        button("Paste").assertIsDisplayed()
    }

    @Test
    fun `gains that do not fit are named`() {
        show()
        enter("15 0 0 0 0 0 0 0 0 -13")
        says("Beyond the ±12 dB of the graphic EQ, so set to its limit: 31 Hz (+15.0 dB), 16 kHz (-13.0 dB)")
        button("Save as Custom").performClick()
        assertEquals(listOf(12f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, -12f), imported.single())
    }

    @Test
    fun `a comma that can mean two things says how it is read, and can be read the other way`() {
        show()
        enter("3,5 1,5 2,5")
        says("\"3,5\" is read as one value.")
        says("3 bands")
        button("Read as two").performClick()
        says("\"3,5\" is read as two values.")
        says("6 bands")
        button("Read as one").performClick()
        says("3 bands")
    }

    @Test
    fun `the button stays in sight with large text`() {
        show(fontScale = 2f)
        enter(List(15) { 15 }.joinToString())
        button("Save as Custom").assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        compose.onNodeWithContentDescription("16 kHz, +12.0 dB").performScrollTo().assertIsDisplayed()
        button("Highest: 16 kHz").performScrollTo().assert(hasClickAction()).assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w840dp-h360dp")
    fun `in a low window everything can be reached`() {
        show()
        enter(List(15) { 15 }.joinToString())
        button("Save as Custom").performScrollTo().assertIsDisplayed().performClick()
        assertEquals(1, imported.size)
    }
}
