package org.iloni.audio.ui.tune

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.iloni.audio.dsp.AutoEqSettings
import org.iloni.audio.dsp.BandDynamicsSettings
import org.iloni.audio.dsp.BassTunerSettings
import org.iloni.audio.dsp.CurveReference
import org.iloni.audio.dsp.DynamicsPreset
import org.iloni.audio.dsp.EffectLimits
import org.iloni.audio.dsp.GraphicEqPreset
import org.iloni.audio.dsp.GraphicEqSettings
import org.iloni.audio.dsp.HeadroomSettings
import org.iloni.audio.dsp.ProcessingSettings
import org.iloni.audio.dsp.RangeDynamics
import org.iloni.audio.dsp.autoEqCurve
import org.iloni.audio.dsp.certain48
import org.iloni.audio.dsp.dynamicsOf
import org.iloni.audio.dsp.plan
import org.iloni.audio.dsp.range
import org.iloni.audio.ui.theme.AudioTheme
import org.iloni.audio.visualizer.SpectrumFrame
import org.iloni.audio.visualizer.SpectrumScaling
import org.iloni.audio.visualizer.SpectrumSmoother
import org.iloni.audio.visualizer.SpectrumTap
import org.iloni.audio.visualizer.powersOf
import org.iloni.audio.visualizer.tone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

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

    private fun show(fontScale: Float = 1f) =
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                AudioTheme {
                    Box {
                        TuneScreen(
                            state =
                                other ?: TuneState.Editable(
                                    settings,
                                    settings.plan(certain48, limits),
                                    limits,
                                    profileKey = profile,
                                ),
                            actions = actions,
                            isSpectrumOn = isSpectrumOn,
                            onTurnSpectrumOn = { asked += "spectrum" },
                            frame = { frame },
                            isGraphWide = false,
                            onGraphWideChange = {},
                        )
                    }
                }
            }
        }

    private val graph get() = compose.onNodeWithContentDescription("Graph from 20 Hz", substring = true)

    private fun title(text: String) = compose.onNode(hasText(text) and hasClickAction())

    private fun button(text: String) = compose.onNode(hasText(text) and hasClickAction())

    private fun slider(name: String) =
        compose.onNode(
            hasContentDescription(name) and SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress),
        )

    private fun number(name: String) = compose.onNode(hasContentDescription(name) and hasClickAction())

    private fun switchOf(module: String) =
        compose.onNode(hasContentDescription("Turn $module on or off") and isToggleable())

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
    fun `at first there is something to do with one tap, and every module says what it is for`() {
        show()

        button("Choose headphones").assertIsDisplayed()
        button("Bass boost").performScrollTo().assertIsDisplayed()
        listOf(
            "Adds or takes away deep bass",
            "Holds back one part of the sound when it gets too loud",
            "Holds back the whole sound when it gets too loud",
            "Turns down the left or the right side",
        ).forEach { compose.onNodeWithText(it).performScrollTo().assertIsDisplayed() }
    }

    @Test
    fun `a preset sets the curve and is stored`() {
        show()
        button("Bass boost").performScrollTo().performClick()

        assertEquals(GraphicEqPreset.BASS_BOOST, settings.graphicEq.preset)
        assertEquals(1, stored)
        button("Bass boost").assertIsSelected()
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
        title("Bass Tuner").performScrollTo().performClick()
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
        button("Set each band").performScrollTo().performClick()

        listOf("31 Hz", "500 Hz", "1 kHz", "16 kHz").forEach {
            slider(it).performScrollTo().assert(says("0.0 dB"))
            number(it).assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
        }
    }

    @Test
    fun `a module that is off keeps its settings, disables its controls and offers itself in the graph`() {
        settings = ProcessingSettings(graphicEq = GraphicEqSettings(gainsDb = GraphicEqPreset.TREBLE_BOOST.gainsDb))
        show()
        switchOf("Graphic EQ").performScrollTo().assertIsOn().performClick()

        switchOf("Graphic EQ").assertIsOff()
        button("Treble boost").assertIsNotEnabled().assertIsSelected()
        assertEquals(GraphicEqPreset.TREBLE_BOOST, settings.graphicEq.preset)

        button("Turn on").performClick()
        switchOf("Graphic EQ").assertIsOn()
    }

    @Test
    fun `a range is added, tuned and removed again`() {
        show()
        title("Band Dynamics").performScrollTo().performClick()
        button("Add a range").performScrollTo().performClick()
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
        compose.onNodeWithText("It never makes the sound itself louder.", substring = true).assertExists()
        slider("Range 1, Attack").performScrollTo().assert(says("5 ms"))

        compose.onNodeWithContentDescription("Remove range 1").performScrollTo().performClick()
        assertEquals(BandDynamicsSettings(), settings.bandDynamics)
    }

    @Test
    fun `it warns of a range that can clip, also from a closed card`() {
        val loud = RangeDynamics(thresholdDb = -10f, ratio = 1f, attackMs = 1f, releaseMs = 100f, postGainDb = 6f)
        settings = ProcessingSettings(bandDynamics = dynamicsOf(range(60, 150, loud)))
        show()

        compose
            .onNodeWithText("Loud sound in this range can end up to 5.0 dB too high", substring = true)
            .performScrollTo()
            .assertIsDisplayed()

        settings = settings.copy(headroom = HeadroomSettings(safetyMarginDb = 6f))
        compose.onNodeWithText("too high", substring = true).assertDoesNotExist()
    }

    @Test
    fun `a range that the device leaves out does not warn of its own sound`() {
        val loud = RangeDynamics(thresholdDb = -10f, ratio = 1f, attackMs = 1f, releaseMs = 100f, postGainDb = 6f)
        settings = ProcessingSettings(bandDynamics = dynamicsOf(range(60, 150), range(2_000, 4_000, loud)))
        limits = EffectLimits.FULL.copy(mbcBands = 3)
        show()
        title("Band Dynamics").performScrollTo().performClick()

        compose.onNodeWithText("no room for the highest range", substring = true).assertExists()
        compose.onNodeWithText("too high", substring = true).assertDoesNotExist()
    }

    @Test
    fun `advanced controls stay with their range when another is added or removed`() {
        settings = ProcessingSettings(bandDynamics = dynamicsOf(range(60, 150), range(2_000, 4_000)))
        show()
        title("Band Dynamics").performScrollTo().performClick()
        compose.onAllNodes(hasText("Advanced") and hasClickAction())[1].performScrollTo().performClick()
        slider("Range 2, Attack").assertExists()

        button("Add a range").performScrollTo().performClick()
        assertEquals(2_000f, settings.bandDynamics.ranges[2].lowHz)
        slider("Range 3, Attack").assertExists()
        slider("Range 2, Attack").assertDoesNotExist()

        compose.onNodeWithContentDescription("Remove range 1").performScrollTo().performClick()
        slider("Range 2, Attack").assertExists()
        slider("Range 1, Attack").assertDoesNotExist()
    }

    @Test
    fun `the explanation of a value is read aloud with it`() {
        show()
        title("Bass Tuner").performScrollTo().performClick()

        number("Cutoff. Everything below is changed. A higher cutoff takes in more than deep bass.")
            .performScrollTo()
            .assert(says("90 Hz"))
    }

    @Test
    fun `a device without the effect for ranges says so and offers none`() {
        limits = EffectLimits.FULL.copy(mbcBands = 0)
        show()
        title("Band Dynamics").performScrollTo().performClick()

        compose.onNodeWithText("This device doesn't offer the effect", substring = true).assertExists()
        button("Add a range").performScrollTo().assertIsNotEnabled()
        button("Dynamics").performClick()
        compose.onNodeWithText("There is no range yet to hold back.").assertIsDisplayed()
    }

    @Test
    fun `AutoEq shows its curve, that the device takes only part of it, and removes it`() {
        settings =
            ProcessingSettings(
                autoEq = AutoEqSettings(curve = autoEqCurve(), reference = CurveReference("Sony WF-1000XM4", "Rtings")),
            )
        limits = EffectLimits.FULL.copy(preEqBands = 32)
        show()

        compose.onNodeWithText("Sony WF-1000XM4").assertIsDisplayed()
        compose.onNodeWithText("Rtings").assertIsDisplayed()
        compose.onNodeWithText("32-band mode").assertIsDisplayed()
        button("Change").performClick()
        button("Import a .txt file").performClick()
        assertEquals(listOf("headphones", "import"), asked)

        button("Remove").performScrollTo().performClick()
        assertEquals(AutoEqSettings(), settings.autoEq)
    }

    @Test
    fun `headroom says what it does now, and by hand goes on from there`() {
        settings = ProcessingSettings(bassTuner = BassTunerSettings(gainDb = 6f))
        show()
        title("Headroom").performScrollTo().performClick()
        val before = settings.plan(certain48).headroom.gainDb
        compose.onNodeWithText("of margin.", substring = true).assertExists()

        button("Automatic").performScrollTo().performClick()
        assertEquals(before, settings.headroom.manualGainDb, 0.01f)

        settings = settings.copy(headroom = settings.headroom.copy(manualGainDb = 0f))
        compose.onNodeWithText("so loud music can distort", substring = true).assertExists()
    }

    @Test
    fun `Bypass has nothing to change and leads to the profiles`() {
        other = TuneState.Bypass(hasProfiles = true)
        show()

        graph.assertIsDisplayed()
        compose.onNodeWithText("Bypass is on").assertIsDisplayed()
        compose.onNodeWithText("Graphic EQ").assertDoesNotExist()
        compose.onNodeWithText("Equalizer").assertDoesNotExist()
        button("Choose a profile").performClick()

        other = TuneState.Bypass(hasProfiles = false)
        button("Create profile").performClick()
        assertEquals(listOf("profile", "create"), asked)
    }

    @Test
    fun `it says that a change could not be saved, until one is`() {
        other = TuneState.Editable(settings, settings.plan(certain48), isUnsaved = true)
        show()
        compose.onNodeWithText("couldn't be saved", substring = true).assertIsDisplayed()

        other = null
        compose.onNodeWithText("couldn't be saved", substring = true).assertDoesNotExist()
    }

    @Test
    fun `a profile from a newer version says that it cannot be read`() {
        other = TuneState.Unreadable
        show()

        compose.onNodeWithText("This profile can't be read").assertIsDisplayed()
        button("Choose a profile").assertIsDisplayed()
    }

    @Test
    fun `without the permission it offers the spectrum, and the graph works all the same`() {
        isSpectrumOn = false
        show()

        graph.assertIsDisplayed()
        button("Show the live spectrum").performClick()
        assertEquals(listOf("spectrum"), asked)
    }

    @Test
    fun `it says which sound the spectrum is of`() {
        show()
        compose.onNodeWithText("Spectrum:", substring = true).assertDoesNotExist()

        frame = frameOf(SpectrumTap.Player)
        compose.onNodeWithText("The volume makes no difference.", substring = true).assertIsDisplayed()
        frame = frameOf(SpectrumTap.Output)
        compose.onNodeWithText("The thresholds go by a louder level", substring = true).assertIsDisplayed()
        frame = frameOf(SpectrumTap.MixBeforeEffect)
        compose.onNodeWithText("at the current volume.", substring = true).assertIsDisplayed()
        frame = frameOf(SpectrumTap.Player, SpectrumScaling.Normalized)
        compose.onNodeWithText("only its shape", substring = true).assertIsDisplayed()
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
                "Graph from 20 Hz to 20 kHz. The curve goes from 0.0 dB to +4.0 dB. " +
                    "The cards have every value in it. " +
                    "Limited ranges: 60 Hz to 150 Hz, above -18.0 dB.",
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
        title("Band Dynamics").performScrollTo().performClick()
        slider("Range 1, Threshold").performScrollTo().assertIsDisplayed().assertWidthIsAtLeast(100.dp)
        button("Dynamics").assertIsDisplayed()
    }
}
