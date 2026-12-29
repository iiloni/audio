package org.iloni.swell.service

import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.iloni.swell.data.AudioSession
import org.iloni.swell.dsp.ControllerState
import org.iloni.swell.dsp.ProcessingSettings
import org.iloni.swell.dsp.SessionState
import org.iloni.swell.routing.Connection
import org.iloni.swell.routing.DetectedOutput
import org.iloni.swell.routing.MediaOutput
import org.iloni.swell.routing.Playback
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class ProcessingTest {
    /** Stands in for Android and the service. */
    private class FakeHost : ServiceHost {
        var starts = 0
        var isRefusing = false
        var shown: ServiceFailure? = null

        override fun start() {
            starts++
            if (isRefusing) throw IllegalStateException("not from the background")
        }

        override fun showFailure(failure: ServiceFailure) {
            shown = failure
        }

        override fun hideFailure() {
            shown = null
        }
    }

    private class FakeProfile : ActiveProfile {
        override val current = emptyFlow<ActiveProcessing>()
        var bypassed: Boolean? = null
        var isStorageBroken = false

        override suspend fun setBypassed(isBypassed: Boolean) {
            if (isStorageBroken) throw IOException("full")
            bypassed = isBypassed
        }
    }

    private val settings = FakeSettings()
    private val profile = FakeProfile()
    private val input = MutableStateFlow<ProcessingInput?>(null)
    private val effects = MutableStateFlow(ControllerState())
    private val host = FakeHost()

    private fun TestScope.processing() =
        Processing(settings, profile, input, effects, host, backgroundScope).also { runCurrent() }

    private val isOn get() = settings.settings.value.isProcessingOn

    private fun input(active: ActiveProcessing = ActiveProcessing("Headphones", ProcessingSettings())) =
        ProcessingInput(
            EffectTargets.Players(listOf(AudioSession(7, "com.example.player"), AudioSession(9))),
            active,
            Playback(MediaOutput(MediaOutput.Kind.SPEAKER), 1, 0, 0),
            DetectedOutput.Known(Connection.Speaker),
        )

    @Test
    fun `it is off until the user turns it on`() =
        runTest {
            val processing = processing()

            processing.startIfOn()
            assertEquals(0, host.starts)
            assertEquals(ProcessingState(), processing.state.value)

            processing.toggle()
            assertTrue(isOn)
            assertEquals(1, host.starts)
        }

    @Test
    fun `a tap turns it off when it runs, and the setting is what ends the service`() =
        runTest {
            val processing = processing()
            processing.toggle()
            processing.onServiceRunning()

            processing.toggle()

            assertFalse(isOn)
            processing.onServiceDestroyed()
            runCurrent()
            assertEquals(ProcessingStatus.Off, processing.state.value.status)
        }

    @Test
    fun `it is started again only when it should run and does not`() =
        runTest {
            settings.setProcessingOn(true)
            val processing = processing()

            processing.startIfOn()
            assertEquals(1, host.starts)
            processing.onServiceRunning()
            processing.startIfOn()

            assertEquals(1, host.starts)
        }

    @Test
    fun `a refused start is no crash, and is shown until it runs`() =
        runTest {
            settings.setProcessingOn(true)
            host.isRefusing = true
            val processing = processing()

            processing.startIfOn()
            runCurrent()
            assertEquals(ServiceFailure.START_REFUSED, host.shown)
            assertEquals(
                ProcessingStatus.Failed(ServiceFailure.START_REFUSED, "not from the background"),
                processing.state.value.status,
            )

            host.isRefusing = false
            processing.toggle()
            assertTrue("A tap after a failure tries again", isOn)
            assertEquals(2, host.starts)
            processing.onServiceRunning()
            runCurrent()
            assertNull(host.shown)
            assertEquals(ProcessingStatus.Running, processing.state.value.status)
        }

    @Test
    fun `a second tap undoes the first, even before the service has followed`() =
        runTest {
            val processing = processing()
            processing.toggle()
            processing.toggle()
            assertFalse("Off again while it is starting", isOn)

            processing.toggle()
            processing.onServiceRunning()
            processing.toggle()
            assertFalse(isOn)
            processing.toggle()
            assertTrue("On again while it is stopping", isOn)
            assertEquals(3, host.starts)
        }

    @Test
    fun `players do not bring back a failure that the user has seen, or hide what it was`() =
        runTest {
            settings.setProcessingOn(true)
            val processing = processing()
            processing.onServiceFailed(ServiceFailure.ERROR, IllegalStateException("broken"))
            host.shown = null
            host.isRefusing = true

            processing.startIfOn()
            runCurrent()
            assertNull(host.shown)
            assertEquals(ProcessingStatus.Failed(ServiceFailure.ERROR, "broken"), processing.state.value.status)

            processing.toggle()
            assertEquals("A tap gets an answer", ServiceFailure.START_REFUSED, host.shown)
        }

    @Test
    fun `a failure outlives the service, and goes when the processing is turned off`() =
        runTest {
            val processing = processing()
            processing.turnOn()
            processing.onServiceRunning()
            processing.onServiceFailed(ServiceFailure.ERROR, IllegalStateException())
            processing.onServiceDestroyed()
            runCurrent()
            assertTrue(processing.state.value.status is ProcessingStatus.Failed)

            processing.turnOff()
            runCurrent()

            assertEquals(ProcessingStatus.Off, processing.state.value.status)
            assertNull(host.shown)
        }

    @Test
    fun `turning it on and off leaves the profile alone`() =
        runTest {
            val processing = processing()
            processing.turnOn()
            processing.turnOff()
            assertNull(profile.bypassed)

            processing.setBypassed(true)
            assertEquals(true, profile.bypassed)
        }

    @Test
    fun `a setting that cannot be stored changes nothing`() =
        runTest {
            settings.isStorageBroken = true
            val processing = processing()
            var complaints = 0

            processing.turnOn { complaints++ }
            processing.turnOff { complaints++ }
            profile.isStorageBroken = true
            processing.setBypassed(true) { complaints++ }

            assertEquals(3, complaints)
            assertEquals(0, host.starts)
            assertEquals(ProcessingStatus.Off, processing.state.value.status)
        }

    @Test
    fun `the state has the profile, the output and what became of each session`() =
        runTest {
            val processing = processing()
            processing.onServiceRunning()
            input.value = input()
            effects.value = ControllerState(sessions = mapOf(7 to SessionState.Processing()))
            runCurrent()

            assertEquals(
                ProcessingState(
                    ProcessingStatus.Running,
                    "Headphones",
                    canResume = false,
                    DetectedOutput.Known(Connection.Speaker),
                    listOf(
                        ProcessedSession(7, "com.example.player", SessionState.Processing()),
                        ProcessedSession(9, null, SessionState.Bypassed),
                    ),
                    isPlaying = true,
                ),
                processing.state.value,
            )

            input.value = input(ActiveProcessing(null, null, canResume = true))
            runCurrent()
            assertEquals(ProcessingStatus.Bypassed, processing.state.value.status)
            assertTrue(processing.state.value.canResume)
        }
}
