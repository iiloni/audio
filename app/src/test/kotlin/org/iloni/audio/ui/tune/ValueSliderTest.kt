package org.iloni.audio.ui.tune

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.iloni.audio.ui.theme.AudioTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** One value with everything that changes it. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w360dp-h840dp")
class ValueSliderTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private var value by mutableFloatStateOf(-10f)
    private var isShown by mutableStateOf(true)
    private val changes = mutableListOf<Float>()
    private var stored = 0

    private fun show(
        spec: ValueSpec = ValueSpec.Threshold,
        isRow: Boolean = false,
        width: Int = 300,
        fontScale: Float = 1f,
        enabled: Boolean = true,
    ) = compose.setContent {
        CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
            AudioTheme {
                Column(Modifier.width(width.dp).height(400.dp).verticalScroll(rememberScrollState())) {
                    val onChange = { new: Float ->
                        value = new
                        changes += new
                    }
                    if (isShown && isRow) {
                        ValueSliderRow("Name", value, spec, onChange, { stored++ }, enabled = enabled)
                    } else if (isShown) {
                        ValueSlider("Name", value, spec, onChange, { stored++ }, enabled = enabled)
                    }
                    Column(Modifier.height(1_000.dp)) {}
                }
            }
        }
    }

    private val higher get() = compose.onNodeWithContentDescription("Increase")
    private val lower get() = compose.onNodeWithContentDescription("Decrease")
    private val slider
        get() =
            compose.onNode(
                hasContentDescription("Name") and SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress),
            )

    @Test
    fun `a tap is one step, and stored`() {
        show()
        higher.performClick()
        assertEquals(-9.5f, value)
        assertEquals(1, stored)
        lower.performClick()
        lower.performClick()
        assertEquals(-10.5f, value)
        assertEquals(3, stored)
    }

    @Test
    fun `a held button repeats faster and faster, as one change, and stays where it is`() {
        show()
        val before = higher.getBoundsInRoot()
        higher.performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(1_000)
        val first = changes.size
        assertTrue("$first", first in 3..8)
        compose.mainClock.advanceTimeBy(600)
        assertTrue("$changes", changes.size - first > first)
        assertEquals(0, stored)
        assertEquals(before, higher.getBoundsInRoot())
        // A finger that does not hold still neither ends it nor scrolls the page.
        higher.performTouchInput { moveBy(Offset(0f, -60f)) }
        val now = changes.size
        compose.mainClock.advanceTimeBy(200)
        assertTrue(changes.size > now)
        assertEquals(before, higher.getBoundsInRoot())

        higher.performTouchInput { up() }
        assertEquals(1, stored)
        val last = value
        compose.mainClock.advanceTimeBy(1_000)
        assertEquals(last, value)
        assertEquals(changes.sorted(), changes)
    }

    @Test
    fun `it stops at the end of the range, and a tap there changes nothing`() {
        value = -1f
        show()
        higher.performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(3_000)
        higher.performTouchInput { up() }
        assertEquals(listOf(-0.5f, 0f), changes)
        higher.performClick()
        assertEquals(2, changes.size)
        assertEquals(1, stored)
    }

    @Test
    fun `a held button that goes away changes nothing more, and what it did is stored`() {
        show()
        higher.performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(1_000)
        isShown = false
        compose.waitForIdle()
        val last = value
        compose.mainClock.advanceTimeBy(1_000)
        assertEquals(last, value)
        assertEquals(1, stored)
    }

    @Test
    fun `the page scrolls from a button that is not held yet`() {
        show()
        val top = higher.getUnclippedBoundsInRoot().top
        higher.performTouchInput {
            down(center)
            repeat(4) { moveBy(Offset(0f, -20f)) }
            up()
        }
        assertTrue(higher.getUnclippedBoundsInRoot().top < top)
        assertEquals(emptyList<Float>(), changes)
        assertEquals(0, stored)
    }

    @Test
    fun `everything is large enough to touch, and the number can be typed`() {
        show()
        listOf(higher, lower, compose.onNodeWithText("-10.0 dB")).forEach {
            it.assertIsDisplayed().assertHeightIsAtLeast(if (it == higher || it == lower) 48.dp else 16.dp)
        }
        higher.assertWidthIsAtLeast(48.dp)
        lower.assertWidthIsAtLeast(48.dp)
    }

    @Test
    fun `a screen reader has one element for all of it, which says the value, steps and types`() {
        value = 1_000f
        show(ValueSpec.Edge)
        val spoken =
            compose
                .onAllNodes(
                    SemanticsMatcher.keyNotDefined(SemanticsProperties.HideFromAccessibility),
                ).fetchSemanticsNodes()
        val withText =
            spoken.filter {
                SemanticsProperties.Text in it.config || SemanticsProperties.ContentDescription in it.config
            }
        assertEquals("$withText", 1, withText.size)
        val info = slider.fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo]
        slider.performSemanticsAction(SemanticsActions.SetProgress) { it(info.current + 1f / (info.steps + 1)) }
        assertEquals(1_050f, value)
        assertEquals("enter value", slider.fetchSemanticsNode().config[SemanticsActions.OnClick].label)
    }

    @Test
    fun `what is off cannot be stepped`() {
        show(enabled = false)
        higher.performClick()
        assertEquals(emptyList<Float>(), changes)
    }

    @Test
    fun `a row keeps to one line while its slider has room, and else has two`() {
        value = 3f
        show(ValueSpec.EqBand, isRow = true)
        val inRow = slider.getBoundsInRoot()
        assertTrue("$inRow", inRow.top < higher.getBoundsInRoot().bottom && inRow.right <= lower.getBoundsInRoot().left)
        assertTrue("$inRow", inRow.right - inRow.left >= 80.dp)
    }

    @Test
    fun `a narrow row has two lines`() {
        value = 3f
        show(ValueSpec.EqBand, isRow = true, width = 240)
        assertTrue(slider.getBoundsInRoot().top >= higher.getBoundsInRoot().bottom - 1.dp)
    }

    @Test
    fun `the largest text leaves everything inside`() {
        value = 12_000f
        show(ValueSpec.Edge, fontScale = 2f, width = 260)
        val right = compose.onNode(hasScrollAction()).getBoundsInRoot().right
        assertTrue(lower.assertIsDisplayed().getBoundsInRoot().left >= 0.dp)
        assertTrue(higher.assertIsDisplayed().getBoundsInRoot().right <= right)
    }
}
