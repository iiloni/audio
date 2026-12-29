package org.iloni.audio.ui.tune

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.iloni.audio.dsp.ProcessingSettings
import org.iloni.audio.dsp.certain48
import org.iloni.audio.dsp.dynamicsOf
import org.iloni.audio.dsp.plan
import org.iloni.audio.dsp.range
import org.iloni.audio.ui.theme.AudioTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

private val COVER = DpSize(360.dp, 840.dp)
private val COVER_ON_ITS_SIDE = DpSize(840.dp, 360.dp)
private val UNFOLDED = DpSize(750.dp, 830.dp)
private val UNFOLDED_ON_ITS_SIDE = DpSize(830.dp, 750.dp)
private val TABLET = DpSize(1280.dp, 800.dp)
private val TABLET_UPRIGHT = DpSize(800.dp, 1280.dp)

/** The graph at full width and beside the cards, in windows that change size while they are shown. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w1300dp-h1300dp")
class TuneLayoutTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private var settings by mutableStateOf(ProcessingSettings(bandDynamics = dynamicsOf(range(60, 150))))
    private var isBypassed by mutableStateOf(false)
    private var window by mutableStateOf(UNFOLDED)
    private var isWide by mutableStateOf(true)
    private var stored = 0

    private val actions = TuneActions(onChange = { settings = it(settings) }, onDone = { stored++ })

    private val windowInfo =
        object : WindowInfo {
            override val isWindowFocused = true
            override val containerDpSize get() = window
            override val containerSize get() = IntSize(window.width.value.toInt(), window.height.value.toInt())
        }

    private fun show(
        size: DpSize = window,
        fontScale: Float = 1f,
    ) {
        window = size
        compose.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(LocalDensity.current.density, fontScale),
                LocalWindowInfo provides windowInfo,
            ) {
                AudioTheme {
                    // About what the system bars and the toolbar lie over. The rail is beside it.
                    val hasRail = window.width >= 600.dp
                    TuneScreen(
                        state =
                            if (isBypassed) {
                                TuneState.Bypass(hasProfiles = true)
                            } else {
                                TuneState.Editable(settings, settings.plan(certain48), profileKey = 1)
                            },
                        actions = actions,
                        isSpectrumOn = true,
                        onTurnSpectrumOn = {},
                        frame = { null },
                        isGraphWide = isWide,
                        onGraphWideChange = { isWide = it },
                        modifier = Modifier.requiredSize(window).padding(start = if (hasRail) 96.dp else 0.dp),
                        insets = PaddingValues(top = 24.dp, bottom = if (hasRail) 24.dp else 112.dp),
                    )
                }
            }
        }
    }

    private val graph get() = compose.onNodeWithContentDescription("Frequency graph, 20 Hz", substring = true)
    private val toggle get() = compose.onNode(hasContentDescription("Full-width graph") and isToggleable())

    private fun title(text: String) = compose.onNode(hasText(text) and hasClickAction())

    private fun slider(name: String) =
        compose.onNode(hasContentDescription(name) and SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress))

    private fun boundsOf(title: String) = title(title).getUnclippedBoundsInRoot()

    private fun lefts() = TITLES.map { boundsOf(it).left.value.toInt() }

    @Test
    fun `an unfolded phone has the graph over two columns, and it stays while they scroll`() =
        assertWide(UNFOLDED, listOf(3, 4))

    @Test
    fun `so does an unfolded phone on its side`() = assertWide(UNFOLDED_ON_ITS_SIDE, listOf(3, 4))

    @Test
    fun `a tablet has three columns below the graph`() = assertWide(TABLET, listOf(2, 2, 3))

    @Test
    fun `a tablet held upright has two`() = assertWide(TABLET_UPRIGHT, listOf(3, 4))

    private fun assertWide(
        size: DpSize,
        columns: List<Int>,
    ) {
        show(size)

        val bounds = graph.assertIsDisplayed().getBoundsInRoot()
        assertEquals(size.width.value - 96 - 32, (bounds.right - bounds.left).value, 1f)
        assertTrue("$bounds", boundsOf("AutoEq").top > bounds.bottom)
        assertEquals(
            columns,
            lefts()
                .groupBy { it }
                .toSortedMap()
                .values
                .map { it.size },
        )
        assertEquals("in the order of the cards", lefts().sorted(), lefts())
        // Enough of the cards is in view to change something.
        assertTrue("$bounds", size.height - 24.dp - boundsOf("AutoEq").top > 230.dp)

        TITLES.forEach { title(it).performScrollTo().performClick() }
        TITLES.forEach { title(it).performScrollTo().assertIsDisplayed() }
        assertEquals(bounds, graph.assertIsDisplayed().getBoundsInRoot())
    }

    @Test
    fun `the toggle switches both ways, says its state and is large enough`() {
        isWide = false
        show()
        val beside = graph.getBoundsInRoot()
        assertTrue("$beside", boundsOf("AutoEq").left > beside.right)

        toggle
            .assertIsOff()
            .assertHeightIsAtLeast(48.dp)
            .assertWidthIsAtLeast(48.dp)
            .performClick()
        assertTrue(boundsOf("AutoEq").top > graph.getBoundsInRoot().bottom)

        toggle.assertIsOn().assertIsDisplayed().performClick()
        assertEquals(beside, graph.getBoundsInRoot())
    }

    @Test
    fun `a compact window has no toggle, and one column whatever was chosen`() {
        show(COVER)

        toggle.assertDoesNotExist()
        assertEquals(1, lefts().distinct().size)
        val bounds = graph.getBoundsInRoot()
        isWide = false
        compose.waitForIdle()
        assertEquals(bounds, graph.getBoundsInRoot())
    }

    @Test
    fun `the toggle is beside the switch of the graph, not above it`() {
        show()

        val bounds = toggle.getBoundsInRoot()
        assertTrue("$bounds", bounds.top >= graph.getBoundsInRoot().bottom)
        assertTrue("$bounds", bounds.left > boundsOf("Dynamics").right)
    }

    @Test
    fun `the cards go on to the edge of a compact window, and their end is clear of the toolbar`() {
        show(COVER)
        TITLES.forEach { title(it).performScrollTo().performClick() }

        val cards = compose.onAllNodes(hasScrollAction()).fetchSemanticsNodes().map { it.boundsInRoot }
        assertTrue("$cards", cards.any { it.bottom >= with(compose.density) { COVER.height.toPx() } - 1 })
        title("Balance").performScrollTo().performClick()
        title("Balance").performScrollTo()
        compose.onNode(hasScrollAction() and hasAnyDescendant(hasText("Balance"))).performTouchInput { swipeUp() }
        assertTrue(boundsOf("Balance").bottom <= COVER.height - 112.dp)
    }

    @Test
    fun `the choice holds while the phone is closed and opened again`() {
        show()
        val wide = graph.getBoundsInRoot()
        window = COVER
        compose.waitForIdle()
        toggle.assertDoesNotExist()
        window = UNFOLDED
        compose.waitForIdle()

        assertEquals(wide, graph.getBoundsInRoot())
    }

    @Test
    fun `opening a card scrolls all columns, and only pushes down the cards below it in its own`() {
        show()
        val before = TITLES.associateWith(::boundsOf)
        title("Limiter").performClick()

        val scrolled = before.getValue("Limiter").top - boundsOf("Limiter").top
        assertTrue("$scrolled", scrolled > 0.dp)
        listOf("AutoEq", "Graphic EQ", "Bass Tuner", "Band Dynamics").forEach {
            assertEquals(it, (before.getValue(it).top - scrolled).value, boundsOf(it).top.value, 1f)
        }
        assertTrue(boundsOf("Headroom").top > before.getValue("Headroom").top - scrolled)
    }

    @Test
    fun `folding a card does not scroll`() {
        isWide = false
        show(COVER)
        title("Band Dynamics").performScrollTo().performClick()
        title("AutoEq").performScrollTo()
        val before = boundsOf("AutoEq")
        title("Band Dynamics").performSemanticsAction(SemanticsActions.OnClick)

        assertEquals(before, boundsOf("AutoEq"))
    }

    @Test
    fun `a screen reader goes through one column after the other`() {
        show()

        val order =
            TITLES.map { name ->
                generateSequence(title(name).fetchSemanticsNode()) { it.parent }
                    .firstNotNullOf { it.config.getOrNull(SemanticsProperties.TraversalIndex) }
            }
        assertEquals(order.sorted().distinct(), order)
    }

    @Test
    fun `open cards, what is unfolded in them and the mode of the graph survive the switch`() {
        isWide = false
        show()
        title("Band Dynamics").performScrollTo().performClick()
        title("Advanced").performScrollTo().performClick()
        title("AutoEq").performScrollTo().performClick()
        title("Dynamics").performClick()

        fun assertKept() {
            slider("Range 1, Attack").assertExists()
            title("Choose headphones").assertDoesNotExist()
            title("Dynamics").assertIsOn()
        }
        toggle.performClick()
        assertKept()
        window = COVER
        compose.waitForIdle()
        assertKept()
        window = TABLET
        compose.waitForIdle()
        assertKept()
    }

    @Test
    fun `the card at the top stays there when the arrangement changes`() {
        isWide = false
        show()
        TITLES.forEach { if (it != "AutoEq" && it != "Graphic EQ") title(it).performScrollTo().performClick() }
        title("Balance").performScrollTo()
        val first = "Band Dynamics"
        title(first).performScrollTo()
        val before = boundsOf(first)

        toggle.performClick()
        title(first).assertIsDisplayed()
        toggle.performClick()
        assertEquals(before, boundsOf(first))
    }

    @Test
    fun `a card further down its column is scrolled to when the arrangement changes`() {
        show()
        TITLES.forEach { title(it).performScrollTo().performClick() }
        title("AutoEq").performScrollTo().performClick()
        title("Balance").performScrollTo()
        val first = TITLES.first { title(it).isDisplayed() }

        toggle.performClick()
        title("AutoEq").assertIsNotDisplayed()
        title(first).assertIsDisplayed()
    }

    @Test
    fun `a drag goes on through the switch, and through folding`() {
        isWide = false
        show()
        graph.performTouchInput {
            down(Offset(width * 0.57f, height * 0.5f))
            repeat(8) { moveBy(Offset(0f, 8f)) }
        }
        val before = heldGain()
        assertTrue("$before", before < 0)
        listOf({ isWide = true }, { window = COVER }, { window = UNFOLDED_ON_ITS_SIDE }).forEach { change ->
            val last = heldGain()
            change()
            compose.waitForIdle()
            assertEquals(last, heldGain())
            graph.performTouchInput { moveBy(Offset(0f, 8f)) }
            val next = heldGain()
            assertTrue("from $last to $next", next < last && next > last - 2)
        }
        assertEquals(0, stored)
        graph.performTouchInput { up() }
        assertEquals(1, stored)
    }

    private fun heldGain() =
        settings.graphicEq.gainsDb
            .single { it != 0f }

    @Test
    fun `on a phone on its side the wide graph comes first and scrolls with the cards`() {
        isWide = false
        show(COVER_ON_ITS_SIDE)
        title("Balance").performScrollTo()
        toggle.performClick()

        graph.assertIsDisplayed()
        title("Balance").performScrollTo().assertIsDisplayed()
        graph.assertIsNotDisplayed()
        toggle.performScrollTo().performClick()
        graph.assertIsDisplayed()
    }

    @Test
    fun `Bypass has the toggle too`() {
        isBypassed = true
        show()

        toggle.assertIsOn().performClick()
        toggle.assertIsOff()
        title("Choose profile").assertIsDisplayed()
    }

    @Test
    fun `everything can be reached with the largest text on an unfolded phone`() = assertReachable(UNFOLDED)

    @Test
    fun `everything can be reached with the largest text on its side`() = assertReachable(UNFOLDED_ON_ITS_SIDE)

    @Test
    fun `everything can be reached with the largest text on a tablet`() = assertReachable(TABLET)

    @Test
    fun `everything can be reached with the largest text on a tablet held upright`() = assertReachable(TABLET_UPRIGHT)

    private fun assertReachable(size: DpSize) {
        show(size, fontScale = 2f)

        listOf(true, false).forEach {
            isWide = it
            compose.waitForIdle()
            TITLES.forEach { name ->
                title(name).performScrollTo().assertIsDisplayed().assertHeightIsAtLeast(48.dp)
            }
            if (it) title("Band Dynamics").performScrollTo().performClick()
            slider("Range 1, Threshold").performScrollTo().assertIsDisplayed().assertWidthIsAtLeast(100.dp)
        }
    }
}

private val TITLES = listOf("AutoEq", "Graphic EQ", "Bass Tuner", "Band Dynamics", "Limiter", "Headroom", "Balance")
