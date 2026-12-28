package org.iloni.audio.ui.backup

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.iloni.audio.data.AppSettings
import org.iloni.audio.data.Backup
import org.iloni.audio.data.BackupBinding
import org.iloni.audio.data.BackupProfile
import org.iloni.audio.data.BackupSettings
import org.iloni.audio.data.ImportChoices
import org.iloni.audio.data.ImportPreview
import org.iloni.audio.data.buds
import org.iloni.audio.data.tuned
import org.iloni.audio.ui.theme.AudioTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ImportDialogTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val profile = Backup(listOf(BackupProfile("Car", tuned)))
    private val everything =
        profile.copy(
            bindings = listOf(BackupBinding(buds, "Car")),
            settings = BackupSettings("Car", AppSettings()),
        )
    private val imported = mutableListOf<ImportChoices>()

    private fun show(preview: ImportPreview) =
        compose.setContent { AudioTheme { ImportDialog(preview, onDismiss = {}, onImport = { imported += it }) } }

    private fun box(text: String) = compose.onNode(hasText(text) and hasClickAction()).performScrollTo()

    @Test
    fun `nothing is replaced unless it is ticked`() {
        show(ImportPreview(everything, listOf("Car"), listOf(buds), listOf(buds)))

        compose.onNodeWithText("so the new ones get a number: Car", substring = true).assertExists()
        compose.onNodeWithText("These keep the profile they have now: Buds").assertExists()
        compose.onNodeWithText("Not paired with this device", substring = true).assertExists()
        box("Replace my app settings").assertIsOff()
        compose.onNodeWithText("Import").performClick()

        assertEquals(listOf(ImportChoices(false, false, false)), imported)
    }

    @Test
    fun `what is ticked says what is lost`() {
        show(ImportPreview(everything, listOf("Car"), listOf(buds), emptyList()))

        box("Replace my profiles").performClick()
        compose.onNodeWithText("Your settings in these are lost: Car").assertExists()
        box("Replace my connections").performClick()
        compose.onNodeWithText("These get the profile from the file: Buds").assertExists()
        compose.onNodeWithText("Import").performClick()

        assertEquals(listOf(ImportChoices(true, true, false)), imported)
    }

    @Test
    fun `a shared profile asks nothing`() {
        show(ImportPreview(profile, emptyList(), emptyList(), null))

        compose.onNodeWithText("1 profile").assertExists()
        listOf("Replace my profiles", "Replace my connections", "Replace my app settings").forEach {
            compose.onNodeWithText(it).assertDoesNotExist()
        }
    }

    @Test
    fun `a profile's name becomes a name for its file`() {
        assertEquals("Car.json", fileNameOf("Car"))
        assertEquals("AC_DC_ live_.json", fileNameOf("AC/DC: live?"))
        assertEquals("_.json", fileNameOf(".."))
    }
}
