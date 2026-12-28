package org.iloni.audio.service

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.iloni.audio.data.AudioSession
import org.iloni.audio.dsp.BassTunerSettings
import org.iloni.audio.dsp.EffectController
import org.iloni.audio.dsp.EffectParameter
import org.iloni.audio.dsp.FakeEffects
import org.iloni.audio.dsp.ProcessingSettings
import org.iloni.audio.dsp.SessionState
import org.iloni.audio.routing.BluetoothAddress
import org.iloni.audio.routing.Connection
import org.iloni.audio.routing.DetectedOutput
import org.iloni.audio.routing.MediaOutput
import org.iloni.audio.routing.Playback
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalCoroutinesApi::class)
class ProcessorTest {
    private class FakeProfile : ActiveProfile {
        override val current = MutableStateFlow(HEADPHONES)

        override suspend fun setBypassed(isBypassed: Boolean) {
            current.value = if (isBypassed) ActiveProcessing(null, null) else HEADPHONES
        }
    }

    private val effects = FakeEffects()
    private val controller = EffectController(effects)
    private val targets = MutableStateFlow(players(7))
    private val profile = FakeProfile()
    private val output = MutableStateFlow<DetectedOutput?>(null)
    private val playback = MutableStateFlow(Playback(MediaOutput(MediaOutput.Kind.SPEAKER), 1, 0, 0))

    private fun players(vararg ids: Int): EffectTargets = EffectTargets.Players(ids.map { AudioSession(it) })

    private fun TestScope.processor() =
        Processor(controller, targets, profile, playback, output, StandardTestDispatcher(testScheduler))

    private fun TestScope.start(processor: Processor = processor()) =
        backgroundScope.launch { processor.run() }.also { runCurrent() }

    private fun startLog() = effects.log.clear()

    @Test
    fun `sessions that come and go get and lose their effect`() =
        runTest {
            start()
            assertEquals(listOf("create 7", "enable 7"), effects.log)
            startLog()

            targets.value = players(7, 9)
            runCurrent()
            targets.value = players(9)
            runCurrent()

            assertEquals(listOf("create 9", "enable 9", "release 7"), effects.log)
        }

    @Test
    fun `the end releases every effect`() =
        runTest {
            val processor = processor()
            val run = start(processor)
            run.cancelAndJoin()

            assertEquals(emptyList<Any>(), effects.alive)
            assertEquals(emptyMap<Int, SessionState>(), controller.state.value.sessions)
            assertNull(processor.input.value)
        }

    @Test
    fun `a new run waits until the last one has released its effects, and keeps its own`() =
        runTest {
            val processor = processor()
            val first = start(processor)
            startLog()

            first.cancel()
            backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) { processor.run() }
            runCurrent()

            assertEquals(listOf("release 7", "create 7", "enable 7"), effects.log)
            assertEquals(1, effects.alive.size)
        }

    @Test
    fun `Bypass takes the effects off, and Resume brings them back`() =
        runTest {
            start()
            startLog()

            profile.setBypassed(true)
            runCurrent()
            assertEquals(listOf("release 7"), effects.log)
            assertEquals(SessionState.Bypassed, controller.state.value.sessions[7])
            profile.setBypassed(false)
            runCurrent()

            assertEquals(listOf("release 7", "create 7", "enable 7"), effects.log)
        }

    @Test
    fun `another output creates the effects again`() =
        runTest {
            start()
            startLog()

            val output = MediaOutput(MediaOutput.Kind.BLUETOOTH)
            playback.value = playback.value.copy(output = output)
            runCurrent()
            assertEquals(emptyList<String>(), effects.log)
            effects.reported = 44_100
            playback.value = playback.value.copy(outputChanges = 1)
            runCurrent()

            assertEquals(listOf("release 7", "create 7", "enable 7"), effects.log)
            assertEquals(44_100, controller.state.value.rate.hz)
        }

    @Test
    fun `Android Auto creates the effects again when it starts and ends, even if media moves nowhere`() =
        runTest {
            start()
            startLog()
            val unknown = DetectedOutput.UnknownCar(DetectedOutput.UnknownCar.Reason.NO_ANSWER)
            val car = Connection.AndroidAuto(BluetoothAddress.parse("AA:BB:CC:00:00:02")!!)

            fun createdFor(next: DetectedOutput): Int {
                output.value = next
                runCurrent()
                return effects.log.count { it == "create 7" }.also { startLog() }
            }

            assertEquals("The first one is no change", 0, createdFor(DetectedOutput.Known(Connection.Speaker)))
            assertEquals(1, createdFor(unknown))
            assertEquals("It only shows which car it is", 0, createdFor(DetectedOutput.Known(car)))
            assertEquals(1, createdFor(DetectedOutput.Known(Connection.Speaker)))
            assertEquals("The playback tells of these", 0, createdFor(DetectedOutput.Known(Connection.Wired)))
        }

    private fun TestScope.newPlayer() {
        playback.value = playback.value.let { it.copy(newPlayers = it.newPlayers + 1) }
        runCurrent()
    }

    @Test
    fun `an effect is created again for the first players after it, and not for a game's every sound`() =
        runTest {
            start()
            startLog()

            repeat(3) { newPlayer() }
            assertEquals(3, effects.log.count { it == "create 7" })
            repeat(20) { newPlayer() }
            assertEquals(3, effects.log.count { it == "create 7" })
        }

    @Test
    fun `new players count again after another output, a new session and Resume`() =
        runTest {
            start()
            repeat(5) { newPlayer() }

            playback.value = playback.value.copy(outputChanges = 1)
            runCurrent()
            startLog()
            newPlayer()
            assertEquals(1, effects.log.count { it == "create 7" })

            repeat(5) { newPlayer() }
            targets.value = players(7, 9)
            runCurrent()
            startLog()
            newPlayer()
            assertEquals(1, effects.log.count { it == "create 9" })

            repeat(5) { newPlayer() }
            profile.setBypassed(true)
            runCurrent()
            profile.setBypassed(false)
            runCurrent()
            startLog()
            newPlayer()
            assertEquals(1, effects.log.count { it == "create 7" })
        }

    @Test
    fun `an output that changes while bypassed counts once it goes on`() =
        runTest {
            start()
            profile.setBypassed(true)
            runCurrent()

            effects.reported = 44_100
            playback.value = playback.value.copy(outputChanges = 1)
            runCurrent()
            profile.setBypassed(false)
            runCurrent()

            assertEquals(44_100, controller.state.value.rate.hz)
        }

    @Test
    fun `an effect that another app has taken is created again when a player starts or stops`() =
        runTest {
            start()
            effects.alive.single().hasControl = false
            startLog()

            playback.value = playback.value.copy(activePlayers = 0)
            runCurrent()

            assertEquals(listOf("release 7", "create 7", "enable 7"), effects.log)
        }

    @Test
    fun `it goes on by itself once another app has let go`() =
        runTest {
            effects.held += 7
            start()
            assertTrue(controller.state.value.sessions[7] is SessionState.HeldByOther)
            advanceTimeBy(1.minutes)
            assertEquals("Tried once, and only looked since", 1, effects.log.count { it == "create 7" })

            effects.held.clear()
            advanceTimeBy(5.seconds)

            assertEquals(SessionState.Processing(), controller.state.value.sessions[7])
        }

    @Test
    fun `it does not look while nothing plays, and starts to look when a player does`() =
        runTest {
            effects.held += 7
            playback.value = playback.value.copy(activePlayers = 0)
            start()
            effects.held.clear()
            advanceTimeBy(1.minutes)
            assertTrue(controller.state.value.sessions[7] is SessionState.HeldByOther)

            playback.value = playback.value.copy(activePlayers = 1)
            runCurrent()
            assertTrue("Free only once", controller.state.value.sessions[7] is SessionState.HeldByOther)
            advanceTimeBy(3.seconds)

            assertEquals(SessionState.Processing(), controller.state.value.sessions[7])
        }

    @Test
    fun `the volume still comes back if the processing ends right after a takeover`() =
        runTest {
            val job = start()
            advanceTimeBy(10.seconds)
            startLog()

            effects.alive.single().takeOver()
            job.cancel()
            advanceTimeBy(1.minutes)

            assertEquals(3, effects.log.count { it == "restore 7" })
            assertEquals("release 7", effects.log.first())
        }

    @Test
    fun `an effect that is taken over is given up at once, and the volume brought back more than once`() =
        runTest {
            start()
            advanceTimeBy(10.seconds)
            startLog()

            effects.alive.single().takeOver()
            runCurrent()
            assertEquals(listOf("restore 7", "release 7", "create 7"), effects.log)
            advanceTimeBy(1.minutes)
            assertEquals(3, effects.log.count { it == "restore 7" })

            playback.value = playback.value.copy(activePlayers = 2)
            runCurrent()
            assertEquals("A paused player has not heard of it", 4, effects.log.count { it == "restore 7" })
        }

    @Test
    fun `a refused session does not keep the others from being processed`() =
        runTest {
            effects.refused += 7
            targets.value = players(7, 9)
            start()

            val sessions = controller.state.value.sessions
            assertEquals(SessionState.Failed("refused"), sessions[7])
            assertEquals(SessionState.Processing(), sessions[9])
        }

    @Test
    fun `settings that are out of date are skipped`() =
        runTest {
            start()
            val effect = effects.alive.single()
            for (gain in 1..6) {
                val louder = ProcessingSettings(bassTuner = BassTunerSettings(gainDb = gain.toFloat()))
                profile.current.value = ActiveProcessing("Headphones", louder)
            }
            runCurrent()

            val gains = effect.writes.filterIsInstance<EffectParameter.InputGain>().distinct()
            assertEquals(1, gains.size)
        }

    @Test
    fun `the device is described once, off the main thread, and without a player`() =
        runTest {
            val processor = processor()

            val found = processor.describeDevice()
            val tried = effects.created.size

            assertTrue(tried > 0 && effects.alive.isEmpty())
            assertEquals(found, processor.describeDevice())
            assertEquals(tried, effects.created.size)
        }

    private companion object {
        val HEADPHONES = ActiveProcessing("Headphones", ProcessingSettings())
    }
}
