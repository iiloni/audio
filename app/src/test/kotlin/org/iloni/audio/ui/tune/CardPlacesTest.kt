package org.iloni.audio.ui.tune

import androidx.activity.ComponentActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ComposeUiTestConfig
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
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
private val TABLET = DpSize(1280.dp, 800.dp)

private val STATUS_BAR = 24.dp
private val TOOLBAR = 112.dp

/** Where opening a card scrolls to. The cards here have fixed heights, as those of the real ones change with their content. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w1300dp-h1300dp")
class CardPlacesTest {
    private var animationScale = 1f

    @get:Rule
    val compose =
        createAndroidComposeRule<ComponentActivity>(
            ComposeUiTestConfig(
                object : MotionDurationScale {
                    override val scaleFactor get() = animationScale
                },
            ),
        )

    private var window by mutableStateOf(COVER)
    private var isWide by mutableStateOf(false)
    private var open by mutableStateOf(emptySet<Module>())
    private var contentHeight = 700.dp
    private lateinit var places: CardPlaces

    private val windowInfo =
        object : WindowInfo {
            override val isWindowFocused = true
            override val containerDpSize get() = window
            override val containerSize get() = IntSize(window.width.value.toInt(), window.height.value.toInt())
        }

    /** A heading takes no focus in touch mode, and whether a test starts in that depends on those before it. */
    private val keyboardMode =
        object : InputModeManager {
            override val inputMode = InputMode.Keyboard

            override fun requestInputMode(inputMode: InputMode) = inputMode == InputMode.Keyboard
        }

    private fun show(
        size: DpSize,
        isWide: Boolean = false,
    ) {
        window = size
        this.isWide = isWide
        compose.setContent {
            CompositionLocalProvider(
                LocalWindowInfo provides windowInfo,
                LocalInputModeManager provides keyboardMode,
            ) {
                AudioTheme {
                    places = rememberCardPlaces()
                    TuneLayout(
                        isGraphWide = this.isWide,
                        insets = PaddingValues(top = STATUS_BAR, bottom = TOOLBAR),
                        places = places,
                        graph = {
                            Box(
                                (
                                    it.graphHeight?.let { height ->
                                        Modifier.height(height)
                                    } ?: Modifier
                                ).testTag("graph"),
                            )
                        },
                        header = {},
                        cards = { Module.entries.forEach { Card(it) } },
                        modifier = Modifier.requiredSize(window).testTag("window"),
                    )
                }
            }
        }
    }

    @Composable
    private fun Card(module: Module) =
        Column(Modifier.testTag("card $module")) {
            val toggle = {
                if (module in open) {
                    open -= module
                    places.stay()
                } else {
                    open += module
                    places.bringToTop(module)
                }
            }
            Text(
                "$module",
                Modifier
                    .fillMaxWidth()
                    .height(60.dp)
                    .testTag("$module")
                    .clickable(onClick = toggle),
            )
            AnimatedVisibility(module in open) { Box(Modifier.fillMaxWidth().height(contentHeight)) }
        }

    private fun heading(module: Module) = compose.onNodeWithTag("$module")

    private fun bounds(tag: String) = compose.onNodeWithTag(tag).getUnclippedBoundsInRoot()

    /** From the top of the window. */
    private fun topOf(module: Module) = bounds("$module").top - bounds("window").top

    private fun assertTop(
        expected: Dp,
        module: Module,
    ) = assertEquals("$module", expected.value, topOf(module).value, 1f)

    private fun belowGraph() = bounds("graph").bottom - bounds("window").top + 8.dp

    /** Between the tap and the end of the movement. */
    private fun during(
        frames: Int = 6,
        action: () -> Unit,
    ) {
        compose.mainClock.autoAdvance = false
        repeat(frames) { compose.mainClock.advanceTimeByFrame() }
        action()
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
    }

    @Test
    fun `below a graph that stays, an opened card goes up to it`() {
        show(COVER)
        val top = belowGraph()
        assertTrue(topOf(Module.BandDynamics) > top)
        heading(Module.BandDynamics).performClick()

        assertTop(top, Module.BandDynamics)
        assertEquals(top, belowGraph())
    }

    @Test
    fun `beside the graph, it goes to where the graph begins`() {
        show(UNFOLDED)
        heading(Module.BandDynamics).performClick()

        assertTop(STATUS_BAR + 8.dp, Module.BandDynamics)
    }

    @Test
    fun `in two columns below the graph, all scroll until it is there`() {
        show(UNFOLDED, isWide = true)
        heading(Module.Limiter).performClick()

        assertTop(belowGraph(), Module.Limiter)
        assertTop(belowGraph(), Module.GraphicEq)
    }

    @Test
    fun `and in three`() {
        show(TABLET, isWide = true)
        heading(Module.Balance).performClick()

        assertTop(belowGraph(), Module.Balance)
    }

    @Test
    fun `where the graph scrolls along, it goes to the top of the window, clear of the status bar`() {
        show(COVER_ON_ITS_SIDE, isWide = true)
        heading(Module.BassTuner).performSemanticsAction(SemanticsActions.OnClick)

        assertTop(STATUS_BAR + 8.dp, Module.BassTuner)
    }

    @Test
    fun `the last card goes up as far as its content allows, and all of that is in view`() {
        contentHeight = 300.dp
        show(COVER)
        heading(Module.Balance).performClick()

        assertTrue(topOf(Module.Balance) > belowGraph())
        val end = bounds("card ${Module.Balance}").bottom - bounds("window").top
        assertEquals((COVER.height - TOOLBAR - 16.dp).value, end.value, 1f)
        assertEquals(places.cardScroll.maxValue, places.cardScroll.value)
    }

    @Test
    fun `it moves up in one movement`() {
        show(COVER)
        open = setOf(Module.AutoEq)
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        heading(Module.BassTuner).performSemanticsAction(SemanticsActions.OnClick)
        val tops =
            List(60) {
                compose.mainClock.advanceTimeByFrame()
                topOf(Module.BassTuner).value
            }

        val steps = tops.zipWithNext { a, b -> a - b }
        val way = tops.first() - tops.last()
        assertTrue("$tops", way > 500)
        assertTrue("no jump: $tops", steps.max() < way / 5)
        // The theme's motion goes a little too far and comes back.
        assertTrue("$tops", tops.min() > tops.last() - way / 20)
        assertEquals(belowGraph().value, tops.last(), 1f)
    }

    @Test
    fun `folding a card does not scroll`() {
        show(COVER)
        heading(Module.BandDynamics).performClick()
        heading(Module.GraphicEq).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        val scrolled = places.cardScroll.value
        assertTrue("$scrolled", scrolled > 0)
        heading(Module.BandDynamics).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()

        assertEquals(scrolled, places.cardScroll.value)
    }

    @Test
    fun `folding it again on its way ends the movement`() {
        show(COVER)
        heading(Module.BassTuner).performClick()
        var scrolled = 0
        heading(Module.BandDynamics).openWithoutWaiting()
        during {
            heading(Module.BandDynamics).performSemanticsAction(SemanticsActions.OnClick)
            scrolled = places.cardScroll.value
        }

        assertEquals(scrolled, places.cardScroll.value)
    }

    @Test
    fun `cards that are open when the screen appears or its layout changes do not scroll`() {
        open = setOf(Module.BandDynamics, Module.Limiter)
        show(COVER)
        assertEquals(0, places.cardScroll.value)

        listOf(UNFOLDED to false, UNFOLDED to true, COVER_ON_ITS_SIDE to true, COVER to true).forEach { (size, wide) ->
            window = size
            isWide = wide
            compose.waitForIdle()
            assertEquals("$size", 0, places.cardScroll.value + places.pageScroll.value)
        }
    }

    @Test
    fun `a touch on the way ends the movement for good`() {
        show(COVER)
        heading(Module.BandDynamics).openWithoutWaiting()
        var scrolled = 0
        during {
            compose.onNodeWithTag("window").performTouchInput { down(Offset(5f, height - 5f)) }
            scrolled = places.cardScroll.value
        }
        assertTrue("$scrolled", scrolled > 0)
        assertEquals(scrolled, places.cardScroll.value)

        compose.onNodeWithTag("window").performTouchInput { up() }
        compose.waitForIdle()
        assertEquals(scrolled, places.cardScroll.value)
        assertTrue(topOf(Module.BandDynamics) > belowGraph())
    }

    @Test
    fun `of two cards opened quickly after each other, the second ends at the top`() {
        show(COVER)
        heading(Module.GraphicEq).openWithoutWaiting()
        // A tap, which must open the card and not only stop the movement.
        during(frames = 2) { heading(Module.BassTuner).performTouchInput { click() } }

        assertEquals(setOf(Module.GraphicEq, Module.BassTuner), open)
        assertTop(belowGraph(), Module.BassTuner)
    }

    @Test
    fun `without animations it jumps there`() {
        animationScale = 0f
        show(COVER)
        compose.mainClock.autoAdvance = false
        heading(Module.BandDynamics).performSemanticsAction(SemanticsActions.OnClick)
        repeat(4) { compose.mainClock.advanceTimeByFrame() }

        assertTop(belowGraph(), Module.BandDynamics)
    }

    @Test
    fun `without animations the last card gets as far as it can too`() {
        animationScale = 0f
        contentHeight = 300.dp
        show(COVER)
        heading(Module.Balance).performClick()
        compose.waitForIdle()

        assertTrue(places.cardScroll.value > 0)
        assertEquals(places.cardScroll.maxValue, places.cardScroll.value)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `a keyboard does the same as a tap, and the focus stays on the heading`() {
        show(COVER)
        heading(Module.BandDynamics).performSemanticsAction(SemanticsActions.RequestFocus)
        heading(Module.BandDynamics).assertIsFocused()
        heading(Module.BandDynamics).performKeyInput { pressKey(Key.Enter) }
        compose.waitForIdle()

        assertEquals(setOf(Module.BandDynamics), open)
        assertTop(belowGraph(), Module.BandDynamics)
        heading(Module.BandDynamics).assertIsFocused()
    }

    /** Leaves the clock where it is, for [during]. */
    private fun SemanticsNodeInteraction.openWithoutWaiting() {
        compose.mainClock.autoAdvance = false
        performSemanticsAction(SemanticsActions.OnClick)
    }
}
