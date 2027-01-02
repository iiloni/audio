package org.iloni.swell.ui.tune

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.iloni.swell.dsp.ChannelBalance
import org.iloni.swell.dsp.EffectLimits
import org.iloni.swell.dsp.ProcessingSettings
import org.iloni.swell.dsp.certain48
import org.iloni.swell.dsp.plan
import org.iloni.swell.ui.theme.SwellTheme
import org.iloni.swell.visualizer.SpectrumFrame
import org.iloni.swell.visualizer.SpectrumScaling
import org.iloni.swell.visualizer.SpectrumSmoother
import org.iloni.swell.visualizer.SpectrumTap
import org.iloni.swell.visualizer.StageRange
import org.iloni.swell.visualizer.powersOf
import org.iloni.swell.visualizer.tone
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

private const val RENDER_MODE = "robolectric.pixelCopyRenderMode"

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w360dp-h840dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SoundstageViewTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val stage = Soundstage()
    private var image by mutableStateOf(StageImage())
    private var frame by mutableStateOf<SpectrumFrame?>(null)
    private val renderMode = System.getProperty(RENDER_MODE)

    @Before
    fun drawShaders() {
        System.setProperty(RENDER_MODE, "hardware")
    }

    @After
    fun restoreRenderMode() {
        if (renderMode == null) System.clearProperty(RENDER_MODE) else System.setProperty(RENDER_MODE, renderMode)
    }

    private fun frameOf(
        hz: Double,
        peakDbfs: Double = -6.0,
    ) = SpectrumFrame(
        SpectrumSmoother().add(powersOf(tone(hz, peakDbfs)), 500.0),
        SpectrumTap.Player,
        SpectrumScaling.AsPlayed,
    )

    @Composable
    private fun View() = SoundstageView(image, stage, { frame }, Modifier.size(300.dp, 250.dp).testTag("stage"))

    private fun showView(isDark: Boolean = false) =
        compose.setContent { SwellTheme(isDark = isDark, useDynamicColor = false) { View() } }

    /** At a mdpi screen, so a pixel is a dp. The listener is at 150, 200. */
    private fun picture(): Bitmap = compose.onNodeWithTag("stage").captureToImage().asAndroidBitmap()

    /** How far the color at [x] and [y] is from the plain background, in the lowest corner. */
    private fun Bitmap.lightAt(
        x: Int,
        y: Int,
    ): Int {
        val here = getPixel(x, y)
        val plain = getPixel(40, 245)
        return listOf(16, 8, 0).sumOf { abs((here shr it and 0xFF) - (plain shr it and 0xFF)) }
    }

    @Test
    fun `the shader draws the lobes on both sides, in light and dark`() {
        var isDark by mutableStateOf(false)
        compose.setContent { SwellTheme(isDark = isDark, useDynamicColor = false) { View() } }
        image = StageImage(width = 0.5f)
        frame = frameOf(1_000.0)
        listOf(false, true).forEach { dark ->
            isDark = dark
            compose.waitForIdle()
            val picture = picture()
            val left = picture.lightAt(75, 145)
            assertTrue("$dark $left", left > 60)
            assertEquals("$dark", left.toFloat(), picture.lightAt(224, 145).toFloat(), 8f)
        }
    }

    @Test
    fun `balance fades one side, and width moves the lobes apart`() {
        showView()
        frame = frameOf(1_000.0)
        compose.waitForIdle()
        val ahead = picture().lightAt(130, 120)

        image = StageImage(width = 0.5f, leftCut = 1f)
        compose.waitForIdle()
        val turned = picture()
        assertTrue(turned.lightAt(224, 145) > 2 * turned.lightAt(75, 145))

        image = StageImage(width = 1f)
        compose.waitForIdle()
        assertTrue(picture().lightAt(130, 120) < ahead / 2)
    }

    @Test
    fun `bass lights the core`() {
        showView()
        compose.waitForIdle()
        val silent = picture().lightAt(125, 200)
        frame = frameOf(80.0)
        compose.waitForIdle()

        assertTrue(picture().lightAt(125, 200) > silent + 30)
    }

    @Test
    fun `new captures draw and compose nothing`() {
        showView()
        frame = frameOf(1_000.0)
        compose.waitForIdle()
        val before = compositions()
        listOf(-20.0, -30.0, -12.0).forEach { db ->
            val energy = stage.energy(StageRange.Mid)
            frame = frameOf(1_000.0, db)
            compose.waitForIdle()
            assertTrue(stage.energy(StageRange.Mid) != energy)
        }

        assertEquals(before, compositions())
        image = StageImage(width = 1f)
        compose.waitForIdle()
        assertTrue(compositions() > before)
    }

    private fun compositions() = Recomposer.runningRecomposers.value.sumOf { it.changeCount }

    @Test
    fun `it rests while it is scrolled out of sight`() {
        compose.setContent {
            SwellTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    View()
                    Spacer(Modifier.height(1_500.dp).fillMaxWidth().testTag("below"))
                }
            }
        }
        frame = frameOf(1_000.0)
        compose.waitForIdle()
        assertEquals(1f, stage.energy(StageRange.Mid), 0f)
        compose.onNodeWithTag("below").performTouchInput { swipeUp(startY = 500f, endY = 0f, durationMillis = 300) }
        compose.waitForIdle()
        assertEquals(0f, stage.energy(StageRange.Mid), 0f)

        compose.onNodeWithTag("stage").performScrollTo()
        compose.waitForIdle()
        assertEquals(1f, stage.energy(StageRange.Mid), 0f)
    }

    private var settings by mutableStateOf(ProcessingSettings())
    private var other by mutableStateOf<TuneState?>(null)
    private var isSpectrumOn by mutableStateOf(true)
    private var changes = 0
    private var asked = 0

    private fun showTune(fontScale: Float = 1f) =
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                SwellTheme {
                    Box {
                        TuneScreen(
                            state =
                                other ?: TuneState.Editable(settings, settings.plan(certain48, EffectLimits.FULL)),
                            actions = TuneActions(onChange = { changes++ }, onDone = {}),
                            isSpectrumOn = isSpectrumOn,
                            onTurnSpectrumOn = { asked++ },
                            frame = { frame },
                            isGraphWide = false,
                            onGraphWideChange = {},
                            spectrumDelay = SpectrumDelay(1, "Headphones", 0, {}, {}).takeIf { isSpectrumOn },
                        )
                    }
                }
            }
        }

    private fun mode(name: String) = compose.onNode((hasText(name) or hasContentDescription(name)) and hasClickAction())

    private val view get() =
        compose.onNodeWithContentDescription(
            "Soundstage preview, not a measurement",
            substring = true,
        )

    private fun assertSays(text: String) =
        view.assertThat(
            SemanticsMatcher("says $text") { text in it.config[SemanticsProperties.ContentDescription].single() },
        )

    private fun SemanticsNodeInteraction.assertThat(matcher: SemanticsMatcher) =
        also { assertTrue(matcher.description, matcher.matches(fetchSemanticsNode())) }

    @Test
    fun `it is in the graph's place, says what is set and has nothing to drag`() {
        showTune()
        val graph = compose.onNodeWithContentDescription("Frequency graph", substring = true)
        val place = graph.getBoundsInRoot()
        mode("Soundstage").performClick().assertIsOn()

        graph.assertDoesNotExist()
        assertEquals(place, view.assertIsDisplayed().getBoundsInRoot())
        assertSays("0% width. Balance: Centered")
        compose.onNodeWithContentDescription("Graph scale").assertDoesNotExist()
        view.performTouchInput { swipeUp() }
        assertEquals(0, changes)

        settings = ProcessingSettings(balance = ChannelBalance(leftDb = -3f))
        compose.waitForIdle()
        assertSays("Left -3.0 dB, right 0.0 dB")
        mode("Equalizer").performClick()
        graph.assertIsDisplayed()
    }

    @Test
    fun `it says that it is a preview, and the help says why`() {
        showTune()
        mode("Soundstage").performClick()
        compose.onNodeWithText("mono copy", substring = true).assertDoesNotExist()
        compose.onNodeWithContentDescription("Help for Soundstage").assertHeightIsAtLeast(48.dp).performClick()

        compose.onNodeWithText("mono copy", substring = true).assertIsDisplayed()
    }

    @Test
    fun `without the permission it shows the settings and offers the spectrum`() {
        isSpectrumOn = false
        settings = ProcessingSettings(balance = ChannelBalance(rightDb = -6f))
        showTune()
        mode("Soundstage").performClick()

        assertSays("right -6.0 dB")
        compose.onNodeWithText("Show live spectrum").performClick()
        assertEquals(1, asked)
    }

    @Test
    fun `with Bypass it is centered, and stays`() {
        settings = ProcessingSettings(balance = ChannelBalance(rightDb = -6f))
        showTune()
        mode("Soundstage").performClick()
        other = TuneState.Bypass(hasProfiles = true)
        compose.waitForIdle()

        assertSays("Centered")
    }

    @Test
    fun `the names fit on a cover screen`() = assertNames()

    @Test
    @Config(qualifiers = "w750dp-h830dp-mdpi")
    fun `the names fit beside the cards of an unfolded phone`() = assertNames()

    @Test
    @Config(qualifiers = "w600dp-h700dp-mdpi")
    fun `where the names don't fit beside the buttons, they are above them`() {
        assertNames()
        val buttons = compose.onNodeWithContentDescription("Spectrum delay").getBoundsInRoot()

        assertTrue(buttons.top >= mode("Soundstage").getBoundsInRoot().bottom)
    }

    private fun assertNames() {
        showTune()
        listOf("Equalizer", "Dynamics", "Soundstage").forEach { name ->
            val layouts = mutableListOf<TextLayoutResult>()
            val node = compose.onNodeWithText(name).assertIsDisplayed()
            node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            val text = layouts.single()
            assertTrue(name, text.multiParagraph.maxIntrinsicWidth <= text.size.width + 1)
            val button = node.getBoundsInRoot()
            assertTrue("$name $button", button.right - button.left >= 48.dp)
        }
    }

    @Test
    @Config(qualifiers = "w750dp-h830dp-mdpi")
    fun `with the largest text the switch has icons with the same names`() {
        showTune(fontScale = 2f)
        listOf("Dynamics", "Soundstage").forEach { name ->
            compose.onNodeWithText(name).assertDoesNotExist()
            compose.onNodeWithContentDescription(name).performClick().assertIsOn()
        }
        view.assertIsDisplayed()
    }
}
