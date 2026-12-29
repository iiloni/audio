package org.iloni.swell.ui.tune

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsMatcher.Companion.expectValue
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.iloni.swell.dsp.ProcessingSettings
import org.iloni.swell.dsp.certain48
import org.iloni.swell.dsp.plan
import org.iloni.swell.ui.theme.SwellTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w360dp-h840dp")
class SpectrumDelayWindowTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private var delayMs by mutableIntStateOf(0)
    private var outputName by mutableStateOf<String?>("Buds")
    private var hasSpectrum by mutableStateOf(true)
    private var profile by mutableIntStateOf(1)
    private var stored = 0

    private fun show() =
        compose.setContent {
            SwellTheme {
                TuneScreen(
                    state =
                        TuneState.Editable(
                            ProcessingSettings(),
                            ProcessingSettings().plan(certain48),
                            profileKey = profile,
                        ),
                    actions = TuneActions(onChange = {}, onDone = {}),
                    isSpectrumOn = hasSpectrum,
                    onTurnSpectrumOn = {},
                    frame = { null },
                    isGraphWide = false,
                    onGraphWideChange = {},
                    spectrumDelay =
                        SpectrumDelay(outputName, outputName, delayMs, { delayMs = it }, { stored++ })
                            .takeIf { hasSpectrum },
                )
            }
        }

    private val button get() = compose.onNodeWithContentDescription("Spectrum delay")
    private val slider get() = compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress) and inWindow)
    private val inWindow = expectValue(SemanticsProperties.ContentDescription, listOf("Spectrum delay. For Buds"))

    @Test
    fun `the button takes no height, and is large enough`() {
        hasSpectrum = false
        show()

        fun firstCard() = compose.onNode(hasText("AutoEq") and hasClickAction()).getBoundsInRoot().top
        val before = firstCard()
        hasSpectrum = true
        compose.waitForIdle()

        assertEquals(before, firstCard())
        button.assertIsDisplayed().assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
    }

    @Test
    fun `the window stays open for another profile, as the output can bring one`() {
        show()
        button.performClick()
        compose.onNodeWithText("For Buds").assertIsDisplayed()
        profile = 2
        compose.onNodeWithText("For Buds").assertIsDisplayed()
    }

    @Test
    fun `without an output there is nothing to set`() {
        outputName = null
        show()
        button.performClick()
        compose.onNodeWithText("No output").assertIsDisplayed()
        slider.assertDoesNotExist()
    }

    @Test
    fun `the slider moves by 10 ms up to 500`() {
        assertEquals(50, ValueSpec.SpectrumDelay.stepCount)
        assertEquals(120f, ValueSpec.SpectrumDelay.valueAt(0.243f), 0f)
        assertEquals(500f, ValueSpec.SpectrumDelay.valueAt(1f), 0f)
    }

    private fun placeOf(
        anchor: IntRect,
        window: IntSize,
        isBeside: Boolean,
        direction: LayoutDirection = LayoutDirection.Ltr,
    ): IntRect {
        val size = IntSize(300, 150)
        val at = ClearOfGraph(isBeside, Density(1f)).calculatePosition(anchor, window, direction, size)
        return IntRect(at, size)
    }

    @Test
    fun `it is below the graph, or beside it, and never outside of the window`() {
        val row = IntRect(16, 300, 344, 348)
        assertTrue(placeOf(row, IntSize(360, 840), isBeside = false).top >= row.bottom)

        val left = IntRect(100, 760, 400, 808)
        val beside = placeOf(left, IntSize(750, 830), isBeside = true)
        assertTrue("$beside", beside.left >= left.right && beside.bottom <= left.bottom)

        val right = IntRect(350, 760, 650, 808)
        val mirrored = placeOf(right, IntSize(750, 830), isBeside = true, LayoutDirection.Rtl)
        assertTrue("$mirrored", mirrored.right <= right.left)

        val low = placeOf(IntRect(100, 280, 800, 328), IntSize(840, 360), isBeside = false)
        assertTrue("$low", low.top >= 0 && low.bottom <= 360)
    }
}
