package org.iloni.swell.ui.tune

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTouchHeightIsEqualTo
import androidx.compose.ui.test.assertTouchWidthIsEqualTo
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.iloni.swell.dsp.AutoEqSettings
import org.iloni.swell.dsp.BandDynamicsSettings
import org.iloni.swell.dsp.BassTunerSettings
import org.iloni.swell.dsp.CurveReference
import org.iloni.swell.dsp.DynamicsPreset
import org.iloni.swell.dsp.EffectLimits
import org.iloni.swell.dsp.GraphicEqPreset
import org.iloni.swell.dsp.GraphicEqSettings
import org.iloni.swell.dsp.HeadroomSettings
import org.iloni.swell.dsp.ProcessingSettings
import org.iloni.swell.dsp.RangeDynamics
import org.iloni.swell.dsp.autoEqCurve
import org.iloni.swell.dsp.certain48
import org.iloni.swell.dsp.dynamicsOf
import org.iloni.swell.dsp.plan
import org.iloni.swell.dsp.range
import org.iloni.swell.ui.theme.SwellTheme
import org.iloni.swell.visualizer.SpectrumFrame
import org.iloni.swell.visualizer.SpectrumScaling
import org.iloni.swell.visualizer.SpectrumSmoother
import org.iloni.swell.visualizer.SpectrumTap
import org.iloni.swell.visualizer.powersOf
import org.iloni.swell.visualizer.tone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.Locale
import kotlin.math.roundToInt

private const val COVER = "w360dp-h840dp"
private const val UNFOLDED = "w750dp-h830dp"
private const val TABLET = "w1280dp-h800dp"
private const val COVER_ON_ITS_SIDE = "w840dp-h360dp"

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = COVER)
class TuneScreenTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private var settings by mutableStateOf(ProcessingSettings())
    private var limits by mutableStateOf(EffectLimits.FULL)
    private var other by mutableStateOf<TuneState?>(null)
    private var profile by mutableIntStateOf(1)
    private var frame by mutableStateOf<SpectrumFrame?>(null)
    private var isSpectrumOn by mutableStateOf(true)
    private var isGraphWide by mutableStateOf(false)
    private var spanDb by mutableIntStateOf(18)
    private var sharedEqProfiles by mutableIntStateOf(1)
    private var changes = 0
    private var stored = 0
    private val asked = mutableListOf<String>()

    private val actions =
        TuneActions(
            onChange = {
                settings = it(settings)
                changes++
            },
            onDone = { stored++ },
            onChooseHeadphones = { asked += "headphones" },
            onImportCurve = { asked += "import" },
            onChooseProfile = { asked += "profile" },
            onCreateProfile = { asked += "create" },
        )

    private fun show(fontScale: Float = 1f) = show(compose::setContent, fontScale)

    private fun show(
        setContent: (@Composable () -> Unit) -> Unit,
        fontScale: Float? = 1f,
    ) = setContent {
        val density = LocalDensity.current
        CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale ?: density.fontScale)) {
            SwellTheme {
                Box {
                    TuneScreen(
                        state =
                            other ?: TuneState.Editable(
                                settings,
                                settings.plan(certain48, limits),
                                limits,
                                sharedEqProfiles = sharedEqProfiles,
                                profileKey = profile,
                            ),
                        actions = actions,
                        isSpectrumOn = isSpectrumOn,
                        onTurnSpectrumOn = { asked += "spectrum" },
                        frame = { frame },
                        isGraphWide = isGraphWide,
                        onGraphWideChange = {},
                        graphSpanDb = spanDb,
                        onGraphSpanChange = { spanDb = it },
                    )
                }
            }
        }
    }

    private val graph get() = compose.onNodeWithContentDescription("Frequency graph, 20 Hz", substring = true)

    private fun title(text: String) = compose.onNode(hasText(text) and isCardHeading)

    /** Not a card's heading, which can say the same: which preset is chosen. */
    private fun button(text: String) = compose.onNode(hasText(text) and hasClickAction() and !isCardHeading)

    private fun open(module: String) = compose.openCard(module)

    private val importButton get() = compose.onNodeWithContentDescription("Import values")

    private fun slider(name: String) =
        compose.onNode(
            hasContentDescription(name, substring = true) and
                SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress),
        )

    private fun number(name: String) = compose.onNode(hasContentDescription(name) and hasClickAction())

    private fun switchOf(module: String) = compose.onNode(hasContentDescription(module) and isToggleable())

    private fun says(text: String) = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, text)

    @Test
    fun `a compact window has the graph above the cards, and it stays while they scroll`() {
        show()

        val bounds = graph.assertIsDisplayed().getBoundsInRoot()
        assertTrue("$bounds", title("AutoEq").getBoundsInRoot().top > bounds.bottom)
        title("Balance").performScrollTo().assertIsDisplayed()
        assertEquals(bounds, graph.assertIsDisplayed().getBoundsInRoot())
    }

    @Test
    @Config(qualifiers = UNFOLDED)
    fun `an unfolded phone has the graph on the left and the cards on the right`() = assertTwoPanes()

    @Test
    @Config(qualifiers = TABLET)
    fun `a tablet has the graph on the left and the cards on the right`() = assertTwoPanes()

    @Test
    @Config(qualifiers = COVER_ON_ITS_SIDE)
    fun `a phone on its side has the graph on the left and the cards on the right`() = assertTwoPanes()

    private fun assertTwoPanes() {
        show()

        val bounds = graph.assertIsDisplayed().getBoundsInRoot()
        assertTrue("$bounds", title("AutoEq").getBoundsInRoot().left > bounds.right)
        assertTrue("$bounds", bounds.bottom - bounds.top > 100.dp)
        title("Balance").performScrollTo().assertIsDisplayed()
        assertEquals(bounds, graph.assertIsDisplayed().getBoundsInRoot())
    }

    @Test
    @Config(qualifiers = "w360dp-h400dp")
    fun `in a low window the graph scrolls with the cards`() {
        show()

        title("Balance").performScrollTo().assertIsDisplayed()
        graph.assertIsNotDisplayed()
    }

    @Test
    fun `at first every module is a line that says what it is set to, and so does its open card`() {
        show()

        button("Choose headphones").assertDoesNotExist()
        slider("Range").assertDoesNotExist()
        mapOf(
            "AutoEq" to "No headphones",
            "Graphic EQ" to "Flat",
            "Bass Tuner" to "Flat",
            "Band Dynamics" to "No ranges",
            "Limiter" to "Off",
            "Headroom" to "-1.0 dB",
            "Balance" to "Centered",
        ).forEach { (module, state) ->
            compose.closeCard()
            title(module).performScrollTo().assert(hasText(state))
            open(module)
            title(module).assertIsDisplayed().assert(hasText(state))
        }
    }

    @Test
    fun `a preset sets the curve and is stored`() {
        show()
        open("Graphic EQ")
        button("Bass boost").performScrollTo().performClick()

        assertEquals(GraphicEqPreset.BASS_BOOST, settings.graphicEq.preset)
        assertEquals(1, stored)
        button("Bass boost").assertIsSelected()
    }

    private val headphones = AutoEqSettings(curve = autoEqCurve(), reference = CurveReference("HD 600"))

    @Test
    fun `AutoEq has the Shared EQ, and says how many profiles a change is heard in`() {
        settings = ProcessingSettings(autoEq = headphones)
        sharedEqProfiles = 3
        show()
        title("AutoEq").assert(hasText("HD 600"))
        open("AutoEq")
        compose.onNodeWithText("Changes all 3 profiles with AutoEq on").performScrollTo().assertIsDisplayed()
        button("Bass boost").performScrollTo().performClick()
        importButton.performScrollTo().assertIsEnabled()

        assertEquals(GraphicEqPreset.BASS_BOOST, settings.sharedEq.preset)
        assertEquals(ProcessingSettings(autoEq = headphones), settings.own)
        slider("1 kHz").performScrollTo().performSemanticsAction(SemanticsActions.SetProgress) { it(1f) }
        assertEquals(12f, settings.sharedEq.customDb!![5])
        sharedEqProfiles = 1
        compose.onNodeWithText("Changes 1 profile, the only one with AutoEq on").assertExists()
        compose.closeCard()
        title("AutoEq").assert(hasText("HD 600, with Shared EQ"))
    }

    @Test
    fun `the Shared EQ goes on and off with AutoEq, and needs a curve`() {
        sharedEqProfiles = 0
        show()
        open("AutoEq")
        compose.onNodeWithText("Choose headphones first to use it in this profile").assertExists()
        importButton.assertIsNotEnabled()

        settings = ProcessingSettings(autoEq = headphones, sharedEq = withCustom)
        importButton.assertIsEnabled()
        switchOf("AutoEq").performClick()
        importButton.assertIsNotEnabled()
        compose.onNodeWithText("Changes every profile with AutoEq on").assertExists()
        assertEquals(withCustom, settings.sharedEq)
    }

    @Test
    fun `removing the curve leaves the Shared EQ, which is not this profile's alone`() {
        settings = ProcessingSettings(autoEq = headphones, sharedEq = withCustom)
        show()
        open("AutoEq")
        button("Remove").performScrollTo().performClick()

        assertEquals(ProcessingSettings(sharedEq = withCustom), settings)
    }

    @Test
    fun `replacing the Shared EQ's Custom can be undone`() {
        val before = withCustom.withPreset(GraphicEqPreset.BASS_BOOST).withBand(5, 3f)
        settings = ProcessingSettings(autoEq = headphones, sharedEq = before)
        show()
        open("AutoEq")
        button("Replace Custom").performScrollTo().performClick()
        assertEquals(before.gainsDb, settings.sharedEq.customDb)
        button("Undo").performScrollTo().performClick()

        assertEquals(before, settings.sharedEq)
    }

    @Test
    fun `the graph's points change the graphic EQ and never the Shared EQ`() {
        settings = ProcessingSettings(autoEq = headphones, sharedEq = withCustom)
        show()
        open("AutoEq")
        graph.performTouchInput {
            down(Offset(width * 0.57f, height * 0.3f))
            repeat(10) { moveBy(Offset(0f, 8f)) }
            up()
        }

        assertTrue(settings.graphicEq != GraphicEqSettings())
        assertEquals(withCustom, settings.sharedEq)
    }

    private val own = List(10) { if (it < 5) 4f else -2f }
    private val withCustom = GraphicEqSettings(gainsDb = own)

    @Test
    fun `Custom brings the user's own gains back, and changes with every edit while it is chosen`() {
        settings = ProcessingSettings(graphicEq = withCustom)
        show()
        open("Graphic EQ")
        button("Custom").performScrollTo().assertIsSelected()
        button("Bass boost").performScrollTo().performClick()
        button("Bass boost").assertIsSelected()
        button("Custom").performScrollTo().performClick().assertIsSelected()
        assertEquals(withCustom, settings.graphicEq)

        slider("1 kHz").performScrollTo().performSemanticsAction(SemanticsActions.SetProgress) { it(1f) }
        assertEquals(12f, settings.graphicEq.customDb!![5])
        button("Custom").performScrollTo().assertIsSelected()
        button("Replace Custom").assertDoesNotExist()
    }

    @Test
    fun `the first edit of a preset creates Custom`() {
        show()
        open("Graphic EQ")
        button("Bass boost").performScrollTo().performClick()
        slider("1 kHz").performScrollTo().performSemanticsAction(SemanticsActions.SetProgress) { it(1f) }

        button("Custom").performScrollTo().assertIsSelected()
        button("Replace Custom").assertDoesNotExist()
        assertEquals(settings.graphicEq.gainsDb, settings.graphicEq.customDb)
    }

    @Test
    fun `an edited preset leaves Custom alone until the button replaces it, which can be undone`() {
        settings = ProcessingSettings(graphicEq = withCustom.withPreset(GraphicEqPreset.BASS_BOOST))
        show()
        open("Graphic EQ")
        button("Replace Custom").assertDoesNotExist()
        graph.performTouchInput {
            down(Offset(width * 0.57f, height * 0.3f))
            repeat(10) { moveBy(Offset(0f, 8f)) }
            up()
        }
        val edited = settings.graphicEq
        assertEquals(own, edited.customDb)
        assertTrue(edited.isEdited)
        compose.onNodeWithContentDescription("Bass boost, edited").assertIsSelected()
        title("Graphic EQ").assert(hasText("Bass boost, edited"))

        button("Replace Custom").assertIsDisplayed().performClick()
        button("Custom").assertIsSelected()
        button("Replace Custom").assertDoesNotExist()
        assertEquals(edited.gainsDb, settings.graphicEq.gainsDb)
        assertEquals(edited.gainsDb, settings.graphicEq.customDb)

        button("Undo").performClick()
        assertEquals(edited, settings.graphicEq)
        button("Undo").assertDoesNotExist()
        button("Replace Custom").performClick()
        button("Undo").assertExists()
        button("Flat").performScrollTo().performClick()
        button("Undo").assertDoesNotExist()
        // Not even once the same is chosen again.
        button("Custom").performScrollTo().performClick()
        button("Undo").assertDoesNotExist()
    }

    @Test
    fun `the import is an icon beside the presets, which leave it in view however they are scrolled`() {
        show()
        importButton.assertDoesNotExist()
        open("Graphic EQ")
        importButton
            .assertIsDisplayed()
            .assertIsEnabled()
            .assertTouchHeightIsEqualTo(48.dp)
            .assertTouchWidthIsEqualTo(48.dp)
        button("Custom").performScrollTo().assertIsDisplayed()
        importButton.assertIsDisplayed()
        switchOf("Graphic EQ").performClick()
        importButton.assertIsNotEnabled()
    }

    @Test
    @Config(qualifiers = TABLET)
    fun `with more width the import says what it is`() {
        isGraphWide = true
        show()
        open("Graphic EQ")
        button("Import values").assertIsDisplayed()
        listOf("Flat", "Clear", "Custom").forEach { button(it).assertIsDisplayed() }
    }

    @Test
    fun `an import becomes Custom, and can be undone`() {
        val before = withCustom.withPreset(GraphicEqPreset.BASS_BOOST).withBand(5, 1f)
        settings = ProcessingSettings(graphicEq = before)
        show()
        open("Graphic EQ")
        compose.waitForIdle()
        // The sheet's window has a text field, so it never becomes idle.
        compose.mainClock.autoAdvance = false
        importButton.performClick()
        compose.mainClock.advanceTimeBy(1_000)
        compose.onNode(hasSetTextAction()).performTextReplacement("1 2 3 4 5 6 7 8 9 10")
        compose.mainClock.advanceTimeBy(500)
        assertEquals(before, settings.graphicEq)
        compose.onNode(hasText("Replace Custom") and hasClickAction() and hasAnyAncestor(isDialog())).performClick()
        compose.mainClock.advanceTimeBy(2_000)
        compose.mainClock.autoAdvance = true

        val gains = List(10) { it + 1f }
        assertEquals(GraphicEqSettings(gainsDb = gains, preset = null), settings.graphicEq)
        button("Custom").performScrollTo().assertIsSelected()
        button("Undo").assertIsDisplayed().performClick()
        assertEquals(before, settings.graphicEq)
        button("Undo").assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "w752dp-h830dp")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `the buttons after the chips do not push their lines apart`() = assertEvenLines()

    @Test
    @Config(qualifiers = "w1472dp-h800dp")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `nor do they with the largest text`() = assertEvenLines(fontScale = 2f)

    private fun assertEvenLines(fontScale: Float = 1f) {
        val custom = GraphicEqSettings(gainsDb = List(GraphicEqSettings.CENTERS_HZ.size) { 1f })
        settings = ProcessingSettings(graphicEq = custom.withPreset(GraphicEqPreset.BASS_BOOST).withBand(5, -3f))
        isGraphWide = true
        show(fontScale)
        open("Graphic EQ")

        val names = listOf("Flat", "Treble boost", "Vocal boost", "Clear", "Custom", "Import values", "Replace Custom")
        val lines =
            names
                .map { button(it).getUnclippedBoundsInRoot() }
                .groupBy { it.top.value.roundToInt() }
                .toSortedMap()
                .values
                .toList()
        if (fontScale == 1f) assertTrue("$lines", lines.size > 1)
        lines.zipWithNext { line, next -> assertEquals(8f, (next.first().top - line.first().bottom).value, 1f) }
        lines.forEach { line -> assertEquals("$line", 1, line.distinctBy { it.height.value.roundToInt() }.size) }
    }

    @Test
    fun `a slider that ends where it began has edited nothing, and moves no chips meanwhile`() {
        val start = GraphicEqSettings(gainsDb = GraphicEqPreset.BASS_BOOST.gainsDb)
        settings = ProcessingSettings(graphicEq = start)
        show()
        open("Graphic EQ")
        val slider = slider("1 kHz").performScrollTo()
        slider.performTouchInput {
            down(center)
            repeat(10) { moveBy(Offset(8f, 0f)) }
        }
        compose.waitForIdle()
        assertEquals(null, settings.graphicEq.preset)
        button("Bass boost").assertIsSelected()
        slider.performTouchInput {
            // The slider moves only by what goes beyond the touch slop.
            moveTo(center + Offset(viewConfiguration.touchSlop, 0f))
            up()
        }
        assertEquals(start, settings.graphicEq)

        slider.performTouchInput {
            down(center)
            repeat(10) { moveBy(Offset(8f, 0f)) }
            up()
        }
        button("Custom").assertIsSelected()
    }

    @Test
    fun `dragging a point of the graph is heard all along and stored once`() {
        show()
        graph.performTouchInput {
            down(Offset(width * 0.57f, height * 0.3f))
            repeat(10) { moveBy(Offset(0f, 8f)) }
        }
        val whileDragging = changes
        assertTrue("$whileDragging", whileDragging > 3)
        assertEquals(0, stored)
        graph.performTouchInput { up() }

        assertEquals(1, stored)
        val (band, gainDb) =
            settings.graphicEq.gainsDb
                .withIndex()
                .single { it.value != 0f }
        assertEquals(5, band)
        assertTrue("$gainDb", gainDb < -2)
    }

    @Test
    fun `dragging in the graph changes a range once Dynamics is chosen`() {
        settings = ProcessingSettings(bandDynamics = dynamicsOf(range(100, 10_000)))
        show()
        button("Dynamics").performClick()
        graph.performTouchInput {
            down(Offset(width * 0.55f, height * 0.6f))
            repeat(10) { moveBy(Offset(0f, 8f)) }
            up()
        }

        val changed = settings.bandDynamics.ranges.single()
        assertTrue("$changed", changed.dynamics.thresholdDb < DynamicsPreset.HARD_LIMITER.dynamics.thresholdDb - 5)
        assertEquals(100f to 10_000f, changed.lowHz to changed.highHz)
    }

    @Test
    fun `a drag does not go on in the profile that took over`() {
        show()
        graph.performTouchInput {
            down(Offset(width * 0.57f, height * 0.3f))
            repeat(5) { moveBy(Offset(0f, 8f)) }
        }
        settings = ProcessingSettings()
        profile = 2
        compose.waitForIdle()
        graph.performTouchInput {
            repeat(5) { moveBy(Offset(0f, 8f)) }
            up()
        }

        assertEquals(ProcessingSettings(), settings)
    }

    @Test
    fun `a slider says its value and goes in useful steps for a screen reader`() {
        settings = ProcessingSettings(bassTuner = BassTunerSettings(gainDb = 2f))
        show()
        open("Bass Tuner")
        slider("Bass").performScrollTo().assert(says("+2.0 dB"))
        slider("Cutoff").performScrollTo().assert(says("90 Hz"))

        val range = slider("Bass").fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo]
        slider(
            "Bass",
        ).performSemanticsAction(SemanticsActions.SetProgress) { it(range.current + 1f / (range.steps + 1)) }

        assertEquals(2.5f, settings.bassTuner.gainDb)
        assertEquals(1, stored)
    }

    @Test
    fun `every band of the equalizer has a slider and a number`() {
        show()
        open("Graphic EQ")

        listOf("31 Hz", "500 Hz", "1 kHz", "16 kHz").forEach {
            slider(it).performScrollTo().assert(says("0.0 dB"))
            number(it).assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
        }
    }

    @Test
    fun `a module that is off keeps its settings, and disables its controls until it is on again`() {
        settings = ProcessingSettings(graphicEq = GraphicEqSettings(gainsDb = GraphicEqPreset.TREBLE_BOOST.gainsDb))
        show()
        switchOf("Graphic EQ").performScrollTo().assertIsOn().performClick()

        switchOf("Graphic EQ").assertIsOff()
        open("Graphic EQ")
        button("Treble boost").assertIsNotEnabled().assertIsSelected()
        assertEquals(GraphicEqPreset.TREBLE_BOOST, settings.graphicEq.preset)

        switchOf("Graphic EQ").performClick().assertIsOn()
        button("Treble boost").assertIsEnabled()
    }

    @Test
    fun `a range is added, tuned and removed again`() {
        show()
        open("Band Dynamics")
        button("Add range").performScrollTo().performClick()
        assertEquals(listOf(range(60, 150, DynamicsPreset.SOFT_LIMITER.dynamics)), settings.bandDynamics.ranges)

        button("Bass rumble").performScrollTo().performClick()
        assertEquals(
            DynamicsPreset.BASS_RUMBLE,
            settings.bandDynamics.ranges
                .single()
                .dynamics.preset,
        )
        compose.onNodeWithText("Detector gain (pre-gain)").assertDoesNotExist()
        button("Advanced").performScrollTo().performClick()
        slider("Range 1, Attack").performScrollTo().assert(says("5 ms"))

        compose.onNodeWithContentDescription("Range 1, Remove").performScrollTo().performClick()
        assertEquals(BandDynamicsSettings(), settings.bandDynamics)
    }

    @Test
    fun `it warns of a range that can clip, in the list and beside the range`() {
        val loud = RangeDynamics(thresholdDb = -10f, ratio = 1f, attackMs = 1f, releaseMs = 100f, postGainDb = 6f)
        settings = ProcessingSettings(bandDynamics = dynamicsOf(range(60, 150, loud)))
        show()

        val warning =
            compose.onNodeWithText("Loud sound in this range can be up to 5.0 dB too loud", substring = true)
        warning.performScrollTo().assertIsDisplayed()
        open("Band Dynamics")
        val warnings = compose.onAllNodes(hasText("can be up to 5.0 dB too loud", substring = true))
        assertEquals("beside the range", 1, warnings.fetchSemanticsNodes().indices.count { warnings[it].isDisplayed() })

        settings = settings.copy(headroom = HeadroomSettings(safetyMarginDb = 6f))
        compose.onNodeWithText("can be up to", substring = true).assertDoesNotExist()
    }

    @Test
    fun `a range that the device leaves out does not warn of its own sound`() {
        val loud = RangeDynamics(thresholdDb = -10f, ratio = 1f, attackMs = 1f, releaseMs = 100f, postGainDb = 6f)
        settings = ProcessingSettings(bandDynamics = dynamicsOf(range(60, 150), range(2_000, 4_000, loud)))
        limits = EffectLimits.FULL.copy(mbcBands = 3)
        show()
        open("Band Dynamics")

        compose.onNodeWithText("The highest range won't be applied", substring = true).assertExists()
        compose.onNodeWithText("can be up to", substring = true).assertDoesNotExist()
    }

    private fun heading(range: String) = compose.onNode(hasText(range) and hasClickAction())

    private fun action(
        range: String,
        name: String,
    ) = compose.onNode(hasContentDescription("$range, $name") and hasClickAction())

    @Test
    fun `ranges are folded to their name and frequencies, and what is open stays with its range`() {
        val two = dynamicsOf(range(60, 150), range(2_000, 4_000)).withName(2, "Snare")
        settings = ProcessingSettings(bandDynamics = two)
        show()
        open("Band Dynamics")
        heading("Snare").performScrollTo().assert(hasText("2 kHz to 4 kHz")).assertHeightIsAtLeast(48.dp)
        slider("Snare, From").assertDoesNotExist()

        heading("Snare").performClick()
        button("Advanced").performScrollTo().performClick()
        slider("Snare, Attack").assertExists()
        slider("Range 1, From").assertDoesNotExist()

        button("Add range").performScrollTo().performClick()
        slider("Range 3, From").assertExists()
        slider("Snare, Attack").assertExists()

        action("Snare", "Move lower").performScrollTo().performClick()
        assertEquals(
            listOf(1, 2, 3),
            settings.bandDynamics.ranges.map { it.number },
        )
        slider("Snare, Attack").assertExists()

        action("Range 3", "Remove").performScrollTo().performClick()
        slider("Snare, Attack").assertExists()
        slider("Range 1, From").assertDoesNotExist()
    }

    @Test
    fun `a range is moved without a drag where there is room`() {
        settings = ProcessingSettings(bandDynamics = dynamicsOf(range(60, 150), range(2_000, 4_000)))
        show()
        open("Band Dynamics")
        heading("Range 1").performScrollTo().performClick()
        action("Range 1", "Move lower").assertIsNotEnabled()
        action("Range 1", "Move higher").performScrollTo().performClick()

        assertEquals(listOf(2, 1), settings.bandDynamics.ranges.map { it.number })
        assertEquals(1, stored)
        action("Range 1", "Move higher").assertIsNotEnabled()
        action("Range 1", "Move lower").assertIsEnabled()
    }

    @Test
    fun `a range that is off says so, keeps its settings and does not warn`() {
        val loud = RangeDynamics(thresholdDb = -10f, ratio = 1f, attackMs = 1f, releaseMs = 100f, postGainDb = 6f)
        settings = ProcessingSettings(bandDynamics = dynamicsOf(range(60, 150, loud), range(2_000, 4_000)))
        show()
        open("Band Dynamics")
        val warnings = compose.onAllNodes(hasText("can be up to", substring = true))
        assertTrue("also while it is folded", warnings.fetchSemanticsNodes().indices.any { warnings[it].isDisplayed() })

        switchOf("Range 1")
            .performScrollTo()
            .assertIsOn()
            .performClick()
            .assertIsOff()

        heading("Range 1").assert(hasText("60 Hz to 150 Hz, off"))
        title("Band Dynamics").assert(hasText("1 of 2 ranges on"))
        compose.onNodeWithText("can be up to", substring = true).assertDoesNotExist()
        assertEquals(loud, settings.bandDynamics.range(1)!!.dynamics)
        heading("Range 1").performClick()
        button("Hard limiter").performScrollTo().assertIsNotEnabled()
        action("Range 1", "Remove").assertIsEnabled()
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `the graph draws names, knees and a range that is off, also where there is little room`() {
        val soft = DynamicsPreset.SOFT_LIMITER.dynamics
        val high = soft.copy(thresholdDb = -1f, kneeDb = 24f)
        val ranges = dynamicsOf(range(60, 68, high), range(200, 4_000, soft), range(5_000, 9_000, soft))
        settings =
            ProcessingSettings(bandDynamics = ranges.withName(1, "Kick").withName(2, "Snare").withRangeOn(3, false))
        frame = frameOf(SpectrumTap.Player)
        show()
        button("Dynamics").performClick()

        graph.captureToImage()
        compose
            .onNodeWithContentDescription(
                "Kick: 60 Hz to 68 Hz, above -1.0 dB, Snare: 200 Hz to 4 kHz, above -18.0 dB, 5 kHz to 9 kHz, off.",
                substring = true,
            ).assertExists()
    }

    private fun help(module: String) = compose.onNodeWithContentDescription("Help for $module")

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `an open card explains its module behind a button, which does not close it`() {
        show()
        listOf("AutoEq", "Graphic EQ", "Bass Tuner", "Band Dynamics", "Limiter", "Headroom", "Balance").forEach {
            help(it).assertDoesNotExist()
            open(it)
            help(it).assertIsDisplayed().assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
        }
        open("Limiter")
        compose.onNodeWithText("brief peaks", substring = true).assertDoesNotExist()

        help("Limiter").performClick()
        compose.onNodeWithText("brief peaks still pass through", substring = true).assertIsDisplayed()
        compose.onNode(hasText("Ratio") and hasText("1 : 1 does nothing", substring = true)).assertExists()
        button("Close").performClick()
        compose.onNodeWithText("brief peaks", substring = true).assertDoesNotExist()
        title("Limiter").assert(isOpenCard)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `the help stays open when the activity is recreated`() {
        val restoration = StateRestorationTester(compose)
        show(restoration::setContent)
        open("Limiter")
        help("Limiter").performClick()
        restoration.emulateSavedInstanceStateRestore()

        compose.onNodeWithText("brief peaks still pass through", substring = true).assertIsDisplayed()
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "w320dp-h840dp")
    fun `the button for help makes no heading higher, and has its own line where the title leaves no room`() {
        var fontScale by mutableFloatStateOf(1f)
        show({ content ->
            compose.setContent {
                CompositionLocalProvider(
                    LocalDensity provides Density(LocalDensity.current.density, fontScale),
                    content,
                )
            }
        }, fontScale = null)
        val inList = title("Band Dynamics").getBoundsInRoot().height
        open("Band Dynamics")
        assertEquals(inList, title("Band Dynamics").getBoundsInRoot().height)
        assertTrue(help("Band Dynamics").getBoundsInRoot().top < title("Band Dynamics").getBoundsInRoot().bottom)

        fontScale = 2f
        assertTrue(help("Band Dynamics").getBoundsInRoot().top >= title("Band Dynamics").getBoundsInRoot().bottom)
    }

    @Test
    fun `a device without the effect for ranges says so and offers none`() {
        limits = EffectLimits.FULL.copy(mbcBands = 0)
        show()
        open("Band Dynamics")

        compose.onNodeWithText("Band Dynamics isn't supported", substring = true).assertExists()
        button("Add range").performScrollTo().assertIsNotEnabled()
    }

    @Test
    fun `AutoEq shows its curve, that the device takes only part of it, and removes it`() {
        settings =
            ProcessingSettings(
                autoEq = AutoEqSettings(curve = autoEqCurve(), reference = CurveReference("Sony WF-1000XM4", "Rtings")),
            )
        limits = EffectLimits.FULL.copy(preEqBands = 32)
        show()

        title("AutoEq").assert(hasText("Sony WF-1000XM4"))
        open("AutoEq")
        title("AutoEq").assert(hasText("Sony WF-1000XM4, Rtings"))
        compose.onNodeWithText("32-band mode").assertIsDisplayed()
        button("Change").performClick()
        button("Import .txt").performClick()
        assertEquals(listOf("headphones", "import"), asked)

        button("Remove").performScrollTo().performClick()
        assertEquals(AutoEqSettings(), settings.autoEq)
    }

    @Test
    fun `AutoEq's strength moves in whole percents, and goes back to all with the curve`() {
        val curve = autoEqCurve { 6f }
        settings = ProcessingSettings(autoEq = AutoEqSettings(curve = curve, reference = CurveReference("HD 600")))
        show()
        // Also while it is off, when it has no action to find it by.
        val strength =
            compose.onNode(
                hasContentDescription("Strength") and
                    SemanticsMatcher.keyIsDefined(SemanticsProperties.StateDescription),
            )
        title("AutoEq").assert(hasText("HD 600"))
        open("AutoEq")
        slider("Strength").performScrollTo().assert(says("100%"))
        slider("Strength").performSemanticsAction(SemanticsActions.SetProgress) { it(0.504f) }

        slider("Strength").assert(says("50%"))
        assertEquals(50, settings.autoEq.strengthPercent)
        assertEquals("the curve is kept as it is", curve, settings.autoEq.curve)
        assertEquals(1, stored)
        title("AutoEq").assert(hasText("HD 600"))
        compose.closeCard()
        title("AutoEq").assert(hasText("HD 600, 50%"))

        open("AutoEq")
        switchOf("AutoEq").performClick()
        strength.assertIsNotEnabled()
        switchOf("AutoEq").performClick()
        slider("Strength").assertIsEnabled()
        button("Remove").performScrollTo().performClick()
        strength.assertIsNotEnabled().assert(says("100%"))
    }

    private val graphScale get() = compose.onNodeWithContentDescription("Graph scale")

    @Test
    fun `the graph's scale changes with a tap on its numbers, and never with the curve`() {
        show()
        graphScale.assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp).assert(says("±18 dB"))
        settings = ProcessingSettings(autoEq = AutoEqSettings(curve = autoEqCurve { -40f }))
        graphScale.assert(says("±18 dB"))
        listOf("±24 dB", "±12 dB", "±18 dB").forEach { graphScale.performClick().assert(says(it)) }
        assertEquals(0, changes)

        button("Dynamics").performClick()
        graphScale.assertDoesNotExist()
    }

    @Test
    fun `a drag that begins on the numbers moves the last band and leaves the scale`() {
        show()
        graphScale.performTouchInput {
            down(center)
            repeat(10) { moveBy(Offset(0f, 8f)) }
            up()
        }

        assertTrue(settings.graphicEq.gainsDb.last() < 0)
        assertEquals(18, spanDb)
    }

    @Test
    fun `headroom says what it does now, and by hand goes on from there`() {
        settings = ProcessingSettings(bassTuner = BassTunerSettings(gainDb = 6f))
        show()
        open("Headroom")
        val before = settings.plan(certain48).headroom.gainDb
        title("Headroom").assert(hasText("%.1f dB".format(Locale.US, before)))

        button("Automatic").performScrollTo().performClick()
        assertEquals(before, settings.headroom.manualGainDb, 0.01f)

        settings = settings.copy(headroom = settings.headroom.copy(manualGainDb = 0f))
        compose.onNodeWithText("so loud audio can distort", substring = true).assertExists()
    }

    @Test
    fun `Bypass has nothing to change and leads to the profiles`() {
        other = TuneState.Bypass(hasProfiles = true)
        show()

        graph.assertIsDisplayed()
        compose.onNodeWithText("Bypass is on").assertIsDisplayed()
        compose.onNodeWithText("Graphic EQ").assertDoesNotExist()
        compose.onNodeWithText("Equalizer").assertDoesNotExist()
        button("Choose profile").performClick()

        other = TuneState.Bypass(hasProfiles = false)
        button("Create profile").performClick()
        assertEquals(listOf("profile", "create"), asked)
    }

    @Test
    fun `it says that a change could not be saved, until one is`() {
        other = TuneState.Editable(settings, settings.plan(certain48), isUnsaved = true)
        show()
        compose.onNodeWithText("Couldn't save your last change", substring = true).assertIsDisplayed()

        other = null
        compose.onNodeWithText("Couldn't save your last change", substring = true).assertDoesNotExist()
    }

    @Test
    fun `a profile from a newer version says that it cannot be read`() {
        other = TuneState.Unreadable
        show()

        compose.onNodeWithText("Profile can't be read").assertIsDisplayed()
        button("Choose profile").assertIsDisplayed()
    }

    @Test
    fun `without the permission it offers the spectrum, and the graph works all the same`() {
        isSpectrumOn = false
        show()

        graph.assertIsDisplayed()
        button("Show live spectrum").performClick()
        assertEquals(listOf("spectrum"), asked)
    }

    @Test
    fun `a drag that begins on the offer of the spectrum is the graph's`() {
        isSpectrumOn = false
        show()
        settings = settings.copy(graphicEq = settings.graphicEq.copy(isOn = true))
        val offer = button("Show live spectrum")
        val from = offer.getBoundsInRoot()
        val within = graph.getBoundsInRoot()
        assertTrue("$from", from.top > within.top && from.bottom <= within.bottom)

        offer.performTouchInput {
            down(center)
            repeat(10) { moveBy(Offset(0f, -8f)) }
            up()
        }

        assertEquals(emptyList<String>(), asked)
        assertEquals(1, stored)
        assertTrue(settings.graphicEq.gainsDb.any { it > 2 })
    }

    @Test
    fun `the graph's description says which sound the spectrum is of`() {
        show()

        fun assertSays(text: String) =
            compose
                .onNodeWithContentDescription(
                    "All values are editable in the cards below. Spectrum: $text",
                    substring = true,
                ).assertIsDisplayed()
        compose.onNodeWithContentDescription("Spectrum:", substring = true).assertDoesNotExist()

        frame = frameOf(SpectrumTap.Player)
        assertSays("sound before the equalizer (unaffected by volume).")
        frame = frameOf(SpectrumTap.Output)
        assertSays("what you hear, at current volume. Thresholds use the louder level before volume.")
        frame = frameOf(SpectrumTap.MixBeforeEffect)
        assertSays("sound before the equalizer (at current volume).")
        frame = frameOf(SpectrumTap.Player, SpectrumScaling.Normalized)
        assertSays("shape only, not how loud it is.")
    }

    @Test
    fun `below the graph is only the switch, and then the cards`() {
        settings = settings.copy(graphicEq = settings.graphicEq.copy(isOn = false))
        show()

        val switch = button("Equalizer").getBoundsInRoot()
        assertTrue("$switch", switch.top - graph.getBoundsInRoot().bottom < 16.dp)
        assertTrue("$switch", title("AutoEq").getBoundsInRoot().top - switch.bottom < 24.dp)
    }

    private fun frameOf(
        tap: SpectrumTap,
        scaling: SpectrumScaling = SpectrumScaling.AsPlayed,
    ) = SpectrumFrame(SpectrumSmoother().add(powersOf(tone(1_000.0, -20.0)), 500.0), tap, scaling)

    @Test
    fun `the graph says in words what it shows`() {
        settings =
            ProcessingSettings(
                graphicEq = GraphicEqSettings(gainsDb = List(10) { if (it == 5) 4f else 0f }),
                bandDynamics = dynamicsOf(range(60, 150)),
            )
        show()

        compose
            .onNodeWithContentDescription(
                "Frequency graph, 20 Hz to 20 kHz. EQ curve from 0.0 dB to +4.0 dB. " +
                    "All values are editable in the cards below. " +
                    "Band Dynamics ranges: 60 Hz to 150 Hz, above -18.0 dB.",
            ).assertIsDisplayed()
    }

    @Test
    fun `everything can be reached with the largest text`() = assertReachable()

    @Test
    @Config(qualifiers = COVER_ON_ITS_SIDE)
    fun `everything can be reached with the largest text on a phone on its side`() = assertReachable()

    private fun assertReachable() {
        settings = ProcessingSettings(bandDynamics = dynamicsOf(range(60, 150)))
        show(fontScale = 2f)

        val names = listOf("AutoEq", "Graphic EQ", "Bass Tuner", "Band Dynamics", "Limiter", "Headroom", "Balance")
        names.forEach { title(it).performScrollTo().assertIsDisplayed().assertHeightIsAtLeast(48.dp) }
        open("Band Dynamics")
        slider("Range 1, Threshold").performScrollTo().assertIsDisplayed().assertWidthIsAtLeast(100.dp)
        button("Dynamics").assertIsDisplayed()
    }
}
