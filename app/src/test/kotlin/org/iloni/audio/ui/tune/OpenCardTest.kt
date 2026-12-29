package org.iloni.audio.ui.tune

import android.graphics.Canvas
import android.view.KeyEvent
import androidx.activity.BackEventCompat
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedDispatcher
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.GlobalPositionAwareModifierNode
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.unit.width
import androidx.core.graphics.createBitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.launch
import org.iloni.audio.dsp.GraphicEqPreset
import org.iloni.audio.dsp.GraphicEqSettings
import org.iloni.audio.dsp.ProcessingSettings
import org.iloni.audio.dsp.certain48
import org.iloni.audio.dsp.dynamicsOf
import org.iloni.audio.dsp.plan
import org.iloni.audio.dsp.range
import org.iloni.audio.ui.AudioApp
import org.iloni.audio.ui.Destination
import org.iloni.audio.ui.DestinationScaffold
import org.iloni.audio.ui.power.PowerState
import org.iloni.audio.ui.power.PowerStatus
import org.iloni.audio.ui.profiles.ProfileItem
import org.iloni.audio.ui.profiles.ProfileSwitcherActions
import org.iloni.audio.ui.profiles.ProfileSwitcherState
import org.iloni.audio.ui.theme.AudioTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter

private val COVER = DpSize(411.dp, 960.dp)
private val SMALL_COVER = DpSize(360.dp, 840.dp)
private val COVER_ON_ITS_SIDE = DpSize(840.dp, 360.dp)
private val SPLIT = DpSize(411.dp, 440.dp)
private val UNFOLDED = DpSize(750.dp, 830.dp)
private val UNFOLDED_ON_ITS_SIDE = DpSize(830.dp, 750.dp)

/** A card on its way from the list to the whole settings area and back, in the app with its toolbar. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w1000dp-h1000dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class OpenCardTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private var settings by mutableStateOf(ProcessingSettings(bandDynamics = dynamicsOf(range(60, 150))))
    private var profile by mutableIntStateOf(1)
    private var isBypassed by mutableStateOf(false)
    private var window by mutableStateOf(COVER)
    private var isWide by mutableStateOf(false)

    private val highlight = RecordedHighlight()

    private val windowInfo =
        object : WindowInfo {
            override val isWindowFocused = true
            override val containerDpSize get() = window
            override val containerSize get() = IntSize(window.width.value.toInt(), window.height.value.toInt())
        }

    private fun show(
        size: DpSize = COVER,
        fontScale: Float = 1f,
        setContent: (@Composable () -> Unit) -> Unit = compose::setContent,
    ) {
        window = size
        setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(LocalDensity.current.density, fontScale),
                LocalWindowInfo provides windowInfo,
            ) {
                AudioTheme {
                    CompositionLocalProvider(LocalIndication provides highlight) {
                        Box(Modifier.requiredSize(window)) { App() }
                    }
                }
            }
        }
    }

    @Composable
    private fun App() =
        AudioApp(
            power = PowerState(if (isBypassed) PowerStatus.Bypassed else PowerStatus.On),
            onPowerChange = { isBypassed = !it },
            switcher = ProfileSwitcherState(listOf(ProfileItem("1", "Commute")), "1"),
            switcherActions = ProfileSwitcherActions({}, {}, { _, _ -> }, {}, {}),
            profiles = {},
            settings = { _, _ -> },
        ) { surroundings ->
            DestinationScaffold(Destination.Tune) { insets ->
                TuneScreen(
                    state =
                        if (isBypassed) {
                            TuneState.Bypass(hasProfiles = true)
                        } else {
                            TuneState.Editable(settings, settings.plan(certain48), profileKey = profile)
                        },
                    actions = TuneActions(onChange = { settings = it(settings) }, onDone = {}),
                    isSpectrumOn = true,
                    onTurnSpectrumOn = {},
                    frame = { null },
                    isGraphWide = isWide,
                    onGraphWideChange = { isWide = it },
                    insets = insets,
                    systemBottom = 0.dp,
                    powerButton = surroundings.powerButton.takeIf { window.width < 600.dp },
                    onCardOpenChange = surroundings.onCardOpenChange,
                )
            }
        }

    private val graph get() = compose.onNodeWithContentDescription("Frequency graph, 20 Hz", substring = true)
    private val toggle get() = compose.onNode(hasContentDescription("Full-width graph") and isToggleable())

    /** The one that can be seen: in the toolbar or on the open card. */
    private val power: SemanticsNodeInteraction
        get() {
            compose.waitForIdle()
            val all = compose.onAllNodes(hasContentDescription("Sound processing"))
            return all[all.fetchSemanticsNodes().indices.single { all[it].isDisplayed() }]
        }
    private val profileButton get() = compose.onNodeWithContentDescription("Active profile", substring = true)

    private fun title(text: String) = compose.onNode(hasText(text) and isCardHeading)

    private fun button(text: String) = compose.onNode(hasText(text) and hasClickAction() and !isCardHeading)

    private fun slider(name: String) =
        compose.onNode(
            hasContentDescription(name, substring = true) and
                SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo),
        )

    private fun assertOpen(module: String) = title(module).assertIsDisplayed().assert(isOpenCard)

    private fun assertList() = compose.onNode(isOpenCard).assertDoesNotExist()

    private fun back() {
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
    }

    private fun escape() {
        compose.runOnUiThread {
            listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP).forEach {
                val event = KeyEvent(it, KeyEvent.KEYCODE_ESCAPE)
                val root = compose.activity.window.decorView
                // Android does the second part once nothing has used the key, which the first does not include.
                if (!root.dispatchKeyEvent(event)) {
                    val key = ClassParameter.from(KeyEvent::class.java, event)
                    ReflectionHelpers.callInstanceMethod<Any?>(root, "dispatchUnhandledKeyEvent", key)
                }
            }
        }
        compose.waitForIdle()
    }

    @Test
    fun `a card opens over the whole area below the graph, and goes back to its place`() {
        settings = settings.copy(bandDynamics = dynamicsOf(range(60, 150), range(2_000, 4_000)))
        show(SMALL_COVER, fontScale = 1.5f)
        val graphBefore = graph.getBoundsInRoot()
        title("Balance").performScrollTo()
        val before = TITLES.associateWith { title(it).getUnclippedBoundsInRoot() }

        listOf<() -> Unit>({ title("Limiter").performArrowClick() }, ::back, ::escape).forEach { close ->
            compose.openCard("Limiter")
            assertOpen("Limiter")
            val top = title("Limiter").getBoundsInRoot().top
            assertTrue("$top", top > graphBefore.bottom && top < graphBefore.bottom + 80.dp)
            assertEquals(graphBefore, graph.assertIsDisplayed().getBoundsInRoot())
            (TITLES - "Limiter").forEach { title(it).assertIsNotDisplayed() }

            close()
            compose.waitForIdle()
            assertList()
            slider("Release").assertDoesNotExist()
            assertEquals(before, TITLES.associateWith { title(it).getUnclippedBoundsInRoot() })
        }
        assertTrue(!compose.activity.isFinishing)
    }

    @Test
    fun `a back gesture moves the card with the finger, and leaves it open if it is given up`() {
        show()
        val inList = title("Limiter").getUnclippedBoundsInRoot().top
        compose.openCard("Limiter")
        val open = title("Limiter").getUnclippedBoundsInRoot().top

        fun gesture(what: OnBackPressedDispatcher.() -> Unit) {
            compose.runOnUiThread { compose.activity.onBackPressedDispatcher.what() }
            compose.waitForIdle()
        }

        fun at(progress: Float) = BackEventCompat(0f, 0f, progress, BackEventCompat.EDGE_LEFT)
        gesture { dispatchOnBackStarted(at(0f)) }
        gesture { dispatchOnBackProgressed(at(0.8f)) }
        val held = title("Limiter").getUnclippedBoundsInRoot().top
        assertTrue("$open, $held, $inList", held > open + 10.dp && held < inList)
        gesture { dispatchOnBackCancelled() }
        assertEquals(open, title("Limiter").getUnclippedBoundsInRoot().top)
        assertOpen("Limiter")
    }

    /** Taps, without waiting for the card to be there. */
    private fun press(module: String) = title(module).performSemanticsAction(SemanticsActions.OnClick)

    @Test
    fun `every card opens again and again, however it was closed`() {
        show()
        TITLES.forEach { module ->
            listOf<() -> Unit>({ title(module).performArrowClick() }, ::back, ::escape).forEach { close ->
                press(module)
                compose.waitForIdle()
                assertOpen(module)
                close()
                compose.waitForIdle()
                assertList()
            }
        }
    }

    @Test
    fun `every card can close and open again while each frame is drawn`() {
        show()
        compose.mainClock.autoAdvance = false
        TITLES.forEach { module ->
            repeat(2) {
                press(module)
                repeat(SETTLED) { nextFrame() }
                assertOpen(module)
                back()
                repeat(SETTLED) { nextFrame() }
                assertList()
            }
        }
    }

    @Test
    fun `every card can be interrupted on its way there and back`() {
        show()
        assertInterruptible()
    }

    /** Draws as well, as a device does. That lays out what has changed, which can be before it is composed again. */
    private fun nextFrame() {
        compose.mainClock.advanceTimeByFrame()
        compose.runOnUiThread {
            compose.activity.window.decorView
                .draw(canvas)
        }
    }

    /** Small, as nobody looks at it. */
    private val canvas = Canvas(createBitmap(1, 1))

    private fun assertInterruptible(modules: List<String> = TITLES) {
        compose.mainClock.autoAdvance = false
        modules.forEach { module ->
            listOf(1, 3, 8, 20).forEach { frames ->
                repeat(4) {
                    press(module)
                    repeat(frames) { nextFrame() }
                }
            }
            compose.mainClock.advanceTimeBy(3_000)
            // Two taps within a frame are one, so either way is right.
            compose.closeCard()
            compose.mainClock.advanceTimeBy(3_000)
            assertList()
        }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
    }

    @Test
    fun `every card opens again after another profile, Bypass, folding and rotating`() {
        show()
        val between =
            listOf(
                { profile++ },
                { isBypassed = true },
                { isBypassed = false },
                { window = UNFOLDED },
                { isWide = true },
                { window = COVER_ON_ITS_SIDE },
                { window = SPLIT },
                { isWide = false },
                { window = COVER },
            )
        TITLES.forEach { module ->
            between.forEach { change ->
                // While it is open and on its way back.
                listOf(false, true).forEach { isOnItsWayBack ->
                    if (!isBypassed) compose.openCard(module)
                    compose.mainClock.autoAdvance = false
                    if (isOnItsWayBack) {
                        back()
                        repeat(4) { nextFrame() }
                    }
                    change()
                    repeat(if (isOnItsWayBack) SETTLED else 5) { nextFrame() }
                    compose.mainClock.autoAdvance = true
                    compose.closeCard()
                    assertList()
                }
            }
        }
    }

    @Test
    fun `the graphic equalizer opens again with whatever it is set to`() {
        val own = GraphicEqSettings(gainsDb = List(10) { 3f })
        val edited = own.withPreset(GraphicEqPreset.TREBLE_BOOST).withBand(5, 1f)
        show()
        listOf(own, own.withPreset(GraphicEqPreset.BASS_BOOST), edited).forEach { eq ->
            settings = settings.copy(graphicEq = eq)
            assertInterruptible(listOf("Graphic EQ"))
        }
        compose.openCard("Graphic EQ")
        button("Replace Custom").performClick()
        repeat(3) {
            button("Undo").assertIsDisplayed()
            repeat(5) { nextFrame() }
            compose.closeCard()
            compose.openCard("Graphic EQ")
        }
    }

    @Test
    fun `the highlight of a tap has one surface all the way there and back, which covers the heading`() {
        show()
        listOf(COVER to false, UNFOLDED to true, UNFOLDED to false, COVER_ON_ITS_SIDE to true).forEach { (size, wide) ->
            window = size
            isWide = wide
            compose.waitForIdle()
            compose.mainClock.autoAdvance = false
            val surfaces = mutableSetOf<Size>()
            repeat(2) {
                highlight.surface = null
                title("Limiter").performTouchInput { down(centerLeft + Offset(20.dp.toPx(), 0f)) }
                repeat(10) { nextFrame() }
                title("Limiter").performTouchInput { up() }
                repeat(SETTLED) {
                    nextFrame()
                    val surface = checkNotNull(highlight.surface)
                    val heading = title("Limiter").fetchSemanticsNode()
                    surfaces += surface.size
                    assertEquals(heading.positionInRoot.x, surface.left, 1f)
                    assertTrue("$surface over ${heading.size}", surface.width >= heading.size.width)
                }
            }
            compose.mainClock.autoAdvance = true
            assertList()
            // A ripple that is under way starts anew from the middle of a surface that changes.
            assertEquals("$surfaces", 1, surfaces.size)
        }
    }

    @Test
    fun `it is one card that grows on the way`() {
        show()
        val from = title("Limiter").getUnclippedBoundsInRoot()
        compose.mainClock.autoAdvance = false
        title("Limiter").performClick()
        val ways =
            List(30) {
                compose.mainClock.advanceTimeByFrame()
                title("Limiter").getUnclippedBoundsInRoot().top
            }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        val to = title("Limiter").getUnclippedBoundsInRoot()

        assertTrue("$ways", ways.zipWithNext().all { (a, b) -> b <= a + 1.dp })
        assertTrue("$ways", ways.count { it < from.top - 10.dp && it > to.top + 10.dp } > 3)
    }

    @Test
    fun `the toolbar makes room for the card, which has the power button meanwhile`() {
        show()
        val toolbar = profileButton.assertIsDisplayed().getBoundsInRoot()
        compose.openCard("Graphic EQ")

        profileButton.assertIsNotDisplayed()
        compose.onNode(hasText("Settings") and hasClickAction()).assertIsNotDisplayed()
        val bounds = power.assertIsDisplayed().getBoundsInRoot()
        assertTrue("$bounds", bounds.top < title("Graphic EQ").getBoundsInRoot().bottom && bounds.width >= 48.dp)
        assertTrue(slider("16 kHz").getUnclippedBoundsInRoot().bottom > toolbar.top)

        compose.closeCard()
        assertEquals(toolbar, profileButton.assertIsDisplayed().getBoundsInRoot())
        assertTrue(power.getBoundsInRoot().top >= toolbar.top - 16.dp)
    }

    @Test
    fun `beside a rail, which stays, the card needs no power button`() {
        show(UNFOLDED)
        val before = power.getBoundsInRoot()
        compose.openCard("Limiter")

        profileButton.assertIsDisplayed()
        assertEquals(before, power.assertIsDisplayed().getBoundsInRoot())
    }

    @Test
    fun `all ten bands are in view on a phone, and unfolded in both layouts`() {
        show()
        compose.openCard("Graphic EQ")

        fun assertBands() {
            compose.waitForIdle()
            BANDS.forEach { slider(it).assertIsDisplayed() }
            val last = slider("16 kHz").getUnclippedBoundsInRoot()
            assertTrue("$last in $window", last.bottom <= window.height)
        }
        assertBands()
        window = UNFOLDED
        assertBands()
        isWide = true
        assertBands()
    }

    @Test
    fun `below a wide graph the bands are in two columns, and the sliders of one module are in one`() {
        isWide = true
        show(UNFOLDED)
        val list = title("Limiter").getBoundsInRoot().width
        compose.openCard("Graphic EQ")
        val low = slider("31 Hz").getBoundsInRoot()
        assertTrue(slider("16 kHz").getBoundsInRoot().left > low.right)
        assertTrue(slider("500 Hz").getBoundsInRoot().left == low.left)

        compose.openCard("Bass Tuner")
        assertEquals(slider("Bass").getBoundsInRoot().left, slider("Cutoff").getBoundsInRoot().left)
        assertTrue(slider("Bass").getBoundsInRoot().width > list)
    }

    @Test
    fun `it stays open through folding, rotating, another layout and another profile`() {
        show(UNFOLDED)
        compose.openCard("Band Dynamics")
        button("Advanced").performScrollTo().performClick()
        val changes =
            listOf(
                { isWide = true },
                { window = COVER },
                { window = COVER_ON_ITS_SIDE },
                { window = SPLIT },
                { window = UNFOLDED_ON_ITS_SIDE },
                { isWide = false },
            )
        changes.forEach { change ->
            change()
            compose.waitForIdle()
            assertOpen("Band Dynamics")
            graph.assertIsDisplayed()
            title("Limiter").assertIsNotDisplayed()
            slider("Range 1, Attack").assertExists()
        }

        profile = 2
        settings = ProcessingSettings()
        compose.waitForIdle()
        assertOpen("Band Dynamics")
        compose.closeCard()
        TITLES.forEach { title(it).performScrollTo().assertIsDisplayed() }
    }

    @Test
    fun `it is still open in a process that was ended`() {
        val restoration = StateRestorationTester(compose)
        show(setContent = restoration::setContent)
        compose.openCard("Limiter")
        restoration.emulateSavedInstanceStateRestore()

        assertOpen("Limiter")
        profileButton.assertIsNotDisplayed()
        back()
        assertList()
        profileButton.assertIsDisplayed()
    }

    @Test
    fun `sound without processing can be compared from the open card`() {
        settings = settings.copy(graphicEq = GraphicEqSettings(gainsDb = List(10) { 3f }))
        show()
        compose.openCard("Graphic EQ")
        power.assertIsOn().performClick()

        power.assertIsOff()
        assertOpen("Graphic EQ")
        title("Graphic EQ").assert(hasText("Bypassed"))
        slider("1 kHz").assertIsNotEnabled()
        power.performClick()
        title("Graphic EQ").assert(hasText("Custom"))

        power.performClick()
        compose.closeCard()
        button("Choose profile").assertIsDisplayed()
        // It does not open by itself later.
        isBypassed = false
        compose.waitForIdle()
        assertList()
    }

    @Test
    fun `a phone on its side has the graph and the open card side by side, whatever was chosen`() {
        isWide = true
        show(COVER_ON_ITS_SIDE)
        title("Limiter").performScrollTo()
        val before = title("Limiter").getUnclippedBoundsInRoot()
        compose.openCard("Limiter")

        val bounds = graph.assertIsDisplayed().getUnclippedBoundsInRoot()
        val card = title("Limiter").assertIsDisplayed().getBoundsInRoot()
        assertTrue("$bounds, $card", card.left > bounds.right && bounds.top >= 0.dp && bounds.bottom <= 360.dp)
        slider("Threshold").assertIsDisplayed()
        compose.closeCard()
        assertEquals(before, title("Limiter").getUnclippedBoundsInRoot())
    }

    @Test
    fun `half of a narrow screen keeps a small graph above the open card`() {
        show(SPLIT)
        compose.openCard("Limiter")

        val bounds = graph.assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue("$bounds", bounds.top >= 0.dp && bounds.height >= 90.dp)
        assertTrue(title("Limiter").getBoundsInRoot().top >= bounds.bottom)
        slider("Threshold").assertIsDisplayed()
    }

    @Test
    fun `a point of the graph can be dragged while a card is open`() {
        show()
        compose.openCard("Limiter")
        graph.performTouchInput {
            down(Offset(width * 0.57f, height * 0.3f))
            repeat(10) { moveBy(Offset(0f, 8f)) }
            up()
        }

        assertTrue(settings.graphicEq.gainsDb.any { it < -1 })
        assertOpen("Limiter")
    }

    @Test
    fun `with a keyboard the focus goes to the heading of the card, and stays there on the way back`() {
        show()
        compose.runOnUiThread { compose.activity.window.setLocalFocus(true, false) }
        compose.waitForIdle()
        val isFocused = SemanticsMatcher.expectValue(SemanticsProperties.Focused, true)
        compose.openCard("Limiter")
        title("Limiter").assert(isFocused)
        escape()
        assertList()
        title("Limiter").assertIsDisplayed().assert(isFocused)
    }

    @Test
    fun `everything on an open card can be reached with the largest text`() {
        show(SMALL_COVER, fontScale = 2f)
        listOf(SMALL_COVER, SPLIT, COVER_ON_ITS_SIDE, UNFOLDED).forEach { size ->
            window = size
            compose.openCard("Graphic EQ")
            slider("16 kHz").performScrollTo().assertIsDisplayed()
            compose.openCard("Band Dynamics")
            slider("Range 1, Threshold").performScrollTo().assertIsDisplayed()
            title("Band Dynamics").assertIsDisplayed()
        }
    }
}

/** So many frames after a tap, a card is where it goes. */
private const val SETTLED = 60

private val TITLES = listOf("AutoEq", "Graphic EQ", "Bass Tuner", "Band Dynamics", "Limiter", "Headroom", "Balance")

private val BANDS =
    listOf("31 Hz", "62 Hz", "125 Hz", "250 Hz", "500 Hz", "1 kHz", "2 kHz", "4 kHz", "8 kHz", "16 kHz")

/** In place of the ripple. Knows where the one that was pressed last is drawn. */
private class RecordedHighlight : IndicationNodeFactory {
    var surface: Rect? = null
    private var pressed: Any? = null

    override fun create(interactionSource: InteractionSource): DelegatableNode =
        object : Modifier.Node(), GlobalPositionAwareModifierNode {
            override fun onAttach() {
                coroutineScope.launch {
                    interactionSource.interactions.collect {
                        if (it is PressInteraction.Press) pressed = interactionSource
                    }
                }
            }

            override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
                if (pressed !== interactionSource) return
                surface = Rect(coordinates.positionInRoot(), coordinates.size.toSize())
            }
        }

    override fun equals(other: Any?) = this === other

    override fun hashCode() = System.identityHashCode(this)
}
