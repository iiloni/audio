package org.iloni.swell.ui.tune

import android.Manifest
import android.app.Activity
import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isNotDisplayed
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.update
import org.iloni.swell.autoeq.AutoEqCatalog
import org.iloni.swell.autoeq.AutoEqCurve
import org.iloni.swell.autoeq.AutoEqEntry
import org.iloni.swell.autoeq.AutoEqFilter
import org.iloni.swell.autoeq.AutoEqPoint
import org.iloni.swell.autoeq.AutoEqSnapshot
import org.iloni.swell.autoeq.AutoEqSource
import org.iloni.swell.autoeq.GraphicEqError
import org.iloni.swell.autoeq.GraphicEqImport
import org.iloni.swell.autoeq.GraphicEqResult
import org.iloni.swell.data.FakePreferences
import org.iloni.swell.data.FakeProfiles
import org.iloni.swell.data.GraphSpan
import org.iloni.swell.data.GraphWidth
import org.iloni.swell.data.Profile
import org.iloni.swell.data.ProfileEditor
import org.iloni.swell.data.ProfileId
import org.iloni.swell.data.SpectrumDelays
import org.iloni.swell.dsp.ControllerState
import org.iloni.swell.dsp.ProcessingSettings
import org.iloni.swell.routing.BluetoothAddress
import org.iloni.swell.routing.Connection
import org.iloni.swell.routing.DetectedOutput
import org.iloni.swell.ui.theme.SwellTheme
import org.iloni.swell.visualizer.SpectrumFrame
import org.iloni.swell.visualizer.SpectrumScaling
import org.iloni.swell.visualizer.SpectrumSmoother
import org.iloni.swell.visualizer.SpectrumSource
import org.iloni.swell.visualizer.SpectrumTap
import org.iloni.swell.visualizer.powersOf
import org.iloni.swell.visualizer.tone
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w360dp-h840dp")
class TuneDestinationTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val home = Profile(ProfileId(1), "Home", ProcessingSettings())
    private val car = Profile(ProfileId(2), "Car", ProcessingSettings())
    private val profiles = FakeProfiles(home, car)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val listeners = MutableStateFlow(0)
    private var starts = 0
    private var file: GraphicEqResult = GraphicEqResult.Failure(GraphicEqError.NoGraphicEq)

    private val spectrum =
        object : SpectrumSource {
            override val frames: Flow<SpectrumFrame?> =
                flow {
                    listeners.update { it + 1 }
                    starts++
                    try {
                        val spectrum = SpectrumSmoother().add(powersOf(tone(1_000.0, -20.0)), 500.0)
                        emit(SpectrumFrame(spectrum, SpectrumTap.Player, SpectrumScaling.AsPlayed))
                        awaitCancellation()
                    } finally {
                        listeners.update { it - 1 }
                    }
                }
        }

    private val headphones =
        DetectedOutput.Known(
            Connection.Bluetooth(BluetoothAddress.parse("AA:BB:CC:00:11:22"), "Buds"),
        )
    private val output = MutableStateFlow<DetectedOutput?>(headphones)

    private val sources =
        TuneSources(
            editor = ProfileEditor(profiles, scope),
            catalog = NoCatalog,
            importCurve = { GraphicEqImport("my-curve.txt", file) },
            spectrum = spectrum,
            effects = MutableStateFlow(ControllerState()),
            graphWidth = GraphWidth(FakePreferences(), scope),
            graphSpan = GraphSpan(FakePreferences(), scope),
            output = output,
            spectrumDelays = SpectrumDelays(FakePreferences(), scope),
        )

    private fun show() = compose.setContent { SwellTheme { TuneDestination(sources, {}, {}) } }

    private fun allowMicrophone() =
        shadowOf(ApplicationProvider.getApplicationContext<Application>())
            .grantPermissions(Manifest.permission.RECORD_AUDIO)

    private fun button(text: String) = compose.onNode(hasText(text) and hasClickAction())

    /** Picks a file, with [meanwhile] while Android's picker is open. */
    private fun importFile(meanwhile: () -> Unit = {}) {
        if (button("Import .txt").isNotDisplayed()) compose.openCard("AutoEq")
        button("Import .txt").performClick()
        val request = shadowOf(compose.activity).nextStartedActivityForResult
        assertEquals(Intent.ACTION_OPEN_DOCUMENT, request.intent.action)
        compose.runOnUiThread(meanwhile)
        compose.waitForIdle()
        compose.runOnUiThread {
            shadowOf(compose.activity).receiveResult(
                request.intent,
                Activity.RESULT_OK,
                Intent().setData(Uri.parse("content://files/1")),
            )
        }
        compose.waitForIdle()
    }

    @After
    fun stop() = scope.cancel()

    @Test
    fun `it changes the active profile and stores that`() {
        show()
        compose.openCard("Graphic EQ")
        button("Bass boost").performClick()
        compose.waitForIdle()

        assertTrue(profiles.settings(home.id) != ProcessingSettings())
        assertEquals(ProcessingSettings(), profiles.settings(car.id))
    }

    @Test
    fun `the spectrum is there only while the screen is in front`() {
        allowMicrophone()
        show()
        compose.onNodeWithContentDescription("Spectrum:", substring = true).assertIsDisplayed()
        assertEquals(1, listeners.value)

        // Still visible, as behind a dialog of another app.
        compose.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        compose.waitForIdle()
        assertEquals(0, listeners.value)

        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        compose.waitForIdle()
        assertEquals(1, listeners.value)
    }

    @Test
    @Config(qualifiers = "w750dp-h830dp")
    fun `the width of the graph is stored, and the spectrum goes on when it changes`() {
        allowMicrophone()
        show()
        val toggle = compose.onNode(hasContentDescription("Full-width graph") and isToggleable())
        toggle.assertIsOff().performClick()
        compose.waitUntil { sources.graphWidth.isWide.value == true }

        toggle.assertIsOn()
        compose.onNodeWithContentDescription("Spectrum:", substring = true).assertIsDisplayed()
        assertEquals(1, starts)
    }

    @Test
    fun `the delay is set for the output that plays, and others keep theirs`() {
        allowMicrophone()
        show()
        compose.onNodeWithContentDescription("Spectrum delay").performClick()
        compose.onNodeWithText("For Buds").assertIsDisplayed()
        compose
            .onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress) and hasDelayName)
            .performSemanticsAction(SemanticsActions.SetProgress) { it(0.3f) }
        compose.onNodeWithText("150 ms").assertIsDisplayed()

        output.value = DetectedOutput.Known(Connection.Speaker)
        compose.onNodeWithText("For Speaker").assertIsDisplayed()
        compose.onNodeWithText("0 ms").assertIsDisplayed()

        output.value = headphones
        compose.onNodeWithText("150 ms").assertIsDisplayed()
        assertEquals(mapOf(headphones.key to 150), sources.spectrumDelays.byOutput.value)
    }

    private val hasDelayName = hasContentDescription("Spectrum delay", substring = true)

    @Test
    fun `there is no delay to set without a spectrum`() {
        show()
        compose.onNodeWithContentDescription("Spectrum delay").assertDoesNotExist()
    }

    @Test
    fun `without the permission nothing listens, and it explains before Android asks`() {
        show()
        assertEquals(0, listeners.value)
        button("Show live spectrum").performClick()
        compose.onNodeWithText("records anything", substring = true).assertIsDisplayed()
        assertNull(shadowOf(compose.activity).lastRequestedPermission)

        button("Continue").performClick()
        compose.waitForIdle()
        assertEquals(
            listOf(Manifest.permission.RECORD_AUDIO),
            shadowOf(compose.activity).lastRequestedPermission.requestedPermissions.toList(),
        )
    }

    @Test
    fun `Android's last refusal is told from its first, and from a dialog that was only closed`() {
        // The first refusal, and closing the first dialog.
        assertFalse(isRefusedForGood(hadRefusedOnce = false, hasRefusedOnce = true, answeredAfterMs = 3_000))
        assertFalse(isRefusedForGood(hadRefusedOnce = false, hasRefusedOnce = false, answeredAfterMs = 3_000))
        // The second refusal, and every request after it, which Android answers by itself.
        assertTrue(isRefusedForGood(hadRefusedOnce = true, hasRefusedOnce = false, answeredAfterMs = 3_000))
        assertTrue(isRefusedForGood(hadRefusedOnce = false, hasRefusedOnce = false, answeredAfterMs = 150))
    }

    @Test
    fun `the headphones opened for one profile do not open again when it is back`() {
        show()

        fun select(id: ProfileId) {
            compose.runOnUiThread { profiles.state.update { it?.copy(activeId = id) } }
            compose.waitForIdle()
        }
        compose.openCard("AutoEq")
        button("Choose headphones").performClick()
        select(car.id)
        select(home.id)

        compose.onNodeWithText("Search headphones").assertDoesNotExist()
    }

    @Test
    fun `a file becomes the profile's curve under its name`() {
        file = GraphicEqResult.Success(AutoEqCurve(listOf(AutoEqPoint(20f, -3f), AutoEqPoint(20_000f, 2f))))
        show()
        importFile()

        assertEquals(
            "my-curve.txt",
            profiles
                .settings(home.id)
                ?.autoEq
                ?.reference
                ?.name,
        )
        compose.onNodeWithText("my-curve.txt").assertIsDisplayed()
    }

    @Test
    fun `a tap on the graph's numbers stores the next scale`() {
        show()
        compose.onNodeWithContentDescription("Graph scale").performClick()
        compose.waitUntil { sources.graphSpan.db.value == 24 }
    }

    @Test
    fun `another curve keeps the profile's strength`() {
        file = GraphicEqResult.Success(AutoEqCurve(listOf(AutoEqPoint(20f, -3f), AutoEqPoint(20_000f, 2f))))
        show()
        importFile()
        compose
            .onNode(hasContentDescription("Strength") and SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress))
            .performSemanticsAction(SemanticsActions.SetProgress) { it(0.4f) }
        importFile()

        assertEquals(40, profiles.settings(home.id)?.autoEq?.strengthPercent)
    }

    @Test
    fun `a file that is none of these says why, until one is`() {
        show()
        importFile()
        assertNull(profiles.settings(home.id)?.autoEq?.curve)
        compose.onNodeWithText("No \"GraphicEQ:\" line found", substring = true).assertIsDisplayed()

        file = GraphicEqResult.Success(AutoEqCurve(listOf(AutoEqPoint(20f, -3f), AutoEqPoint(20_000f, 2f))))
        importFile()
        compose.onNodeWithText("No \"GraphicEQ:\" line found", substring = true).assertDoesNotExist()
    }

    @Test
    fun `a curve does not go to a profile that became active while it was chosen`() {
        file = GraphicEqResult.Success(AutoEqCurve(listOf(AutoEqPoint(20f, -3f), AutoEqPoint(20_000f, 2f))))
        show()
        importFile(meanwhile = { profiles.state.update { it?.copy(activeId = car.id) } })

        assertNull(profiles.settings(car.id)?.autoEq?.curve)
        assertNull(profiles.settings(home.id)?.autoEq?.curve)
    }
}

private object NoCatalog : AutoEqCatalog {
    override suspend fun search(
        query: String,
        filter: AutoEqFilter,
        limit: Int,
    ): List<AutoEqEntry> = emptyList()

    override suspend fun sources(): List<AutoEqSource> = emptyList()

    override suspend fun curve(id: Long): AutoEqCurve? = null

    override suspend fun snapshot(): AutoEqSnapshot = throw UnsupportedOperationException()
}
