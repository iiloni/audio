package org.iloni.audio.ui.tune

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.iloni.audio.autoeq.AutoEqEntry
import org.iloni.audio.autoeq.HeadphoneType
import org.iloni.audio.ui.theme.AudioTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w360dp-h840dp")
class HeadphonePickerTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val sony =
        listOf(
            AutoEqEntry(1, "Sony WF-1000XM4", "oratory1990", "GRAS 43AG-7", HeadphoneType.IN_EAR, recommended = true),
            AutoEqEntry(2, "Sony WF-1000XM4", "Rtings", null, HeadphoneType.IN_EAR, recommended = false),
        )
    private var search by mutableStateOf(HeadphoneSearch(results = sony))
    private val picked = mutableListOf<Long>()

    private fun show() =
        compose.setContent {
            AudioTheme {
                HeadphonePicker(
                    search = search,
                    onQueryChange = { search = search.copy(query = it) },
                    onTypeChange = { search = search.copy(type = it) },
                    onPick = { picked += it.id },
                )
            }
        }

    @Test
    fun `entries of one headphone differ by who measured it, and AutoEq's pick is named`() {
        show()

        compose.onNodeWithText("oratory1990 · GRAS 43AG-7 · Recommended").assertIsDisplayed()
        compose.onNodeWithText("Rtings").performClick()
        assertEquals(listOf(2L), picked)
        compose.onNodeWithText("Curves from AutoEq", substring = true).assertIsDisplayed()
    }

    @Test
    fun `it says that nothing was found, and what to try`() {
        show()
        compose.onNode(hasSetTextAction()).performTextReplacement("nothing like it")
        search = search.copy(results = emptyList())

        compose.onNodeWithText("No headphones match \"nothing like it\"", substring = true).assertIsDisplayed()
        compose.onNodeWithContentDescription("Clear the search").performClick()
        assertEquals("", search.query)
    }

    @Test
    fun `a type narrows the search, and a second tap ends that`() {
        show()
        val inEar = compose.onNode(hasText("In-ear") and hasClickAction())

        inEar.performClick().assertIsSelected()
        assertEquals(HeadphoneType.IN_EAR, search.type)
        inEar.performClick()
        assertEquals(null, search.type)
    }

    @Test
    fun `other results begin at the top`() {
        val hifiman = sony[0].copy(id = 500, name = "Hifiman Sundara")
        search = HeadphoneSearch(results = listOf(hifiman))
        show()
        search = HeadphoneSearch(results = List(50) { sony[0].copy(id = it.toLong(), name = "Model $it") } + hifiman)

        compose.onNodeWithText("Model 0").assertIsDisplayed()
    }

    @Test
    fun `it says that there are more than it shows`() {
        search = HeadphoneSearch(results = List(100) { sony[0].copy(id = it.toLong()) })
        show()

        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(100)
        compose.onNodeWithText("These are the first 100", substring = true).assertIsDisplayed()
    }
}
