package org.iloni.swell.service

import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.iloni.swell.data.AudioSession
import org.iloni.swell.data.FakeProfiles
import org.iloni.swell.data.Profile
import org.iloni.swell.data.ProfileEditor
import org.iloni.swell.data.ProfileId
import org.iloni.swell.dsp.BassTunerSettings
import org.iloni.swell.dsp.EffectController
import org.iloni.swell.dsp.EffectParameter
import org.iloni.swell.dsp.FakeEffects
import org.iloni.swell.dsp.ProcessingSettings
import org.iloni.swell.dsp.certain48
import org.iloni.swell.dsp.dynamicsOf
import org.iloni.swell.dsp.plan
import org.iloni.swell.dsp.range
import org.iloni.swell.routing.MediaOutput
import org.iloni.swell.routing.Playback
import org.iloni.swell.ui.tune.withLow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** From a finger on Tune to the effect: the editor, the active profile, the processor and the controller together. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class TuningToEffectTest {
    private val ranges = dynamicsOf(range(60, 150), range(300, 600))
    private val home = Profile(ProfileId(1), "Home", ProcessingSettings(bandDynamics = ranges))
    private val profiles = FakeProfiles(home)
    private val effects = FakeEffects()

    private fun TestScope.start(): ProfileEditor {
        val editor = ProfileEditor(profiles, backgroundScope)
        val processor =
            Processor(
                EffectController(effects),
                MutableStateFlow(EffectTargets.Players(listOf(AudioSession(7)))),
                SelectedProfile(profiles, FakeSettings(), editor.library),
                MutableStateFlow(Playback(MediaOutput(MediaOutput.Kind.SPEAKER), 1, 0, 0)),
                flowOf(null),
                StandardTestDispatcher(testScheduler),
            )
        backgroundScope.launch { processor.run() }
        advanceTimeBy(1_000)
        return editor
    }

    private fun ProfileEditor.bass(gainDb: Float) =
        change(home.id) { it.copy(bassTuner = BassTunerSettings(gainDb = gainDb)) }

    private fun assertHasBass(gainDb: Float) {
        val expected = home.settings.copy(bassTuner = BassTunerSettings(gainDb = gainDb)).plan(certain48)
        assertEquals(expected.headroom.gainDb, inputGainDb, 0.01f)
    }

    private val effect get() = effects.alive.single()
    private val inputGainDb get() =
        effect.parameters
            .filterIsInstance<EffectParameter.InputGain>()
            .single()
            .leftDb

    @Test
    fun `a drag is heard at once, and stored when the finger lifts`() =
        runTest {
            val editor = start()
            assertHasBass(0f)

            editor.bass(3f)
            runCurrent()
            assertHasBass(3f)
            for (step in 1..60) {
                editor.bass(3f + step / 20f)
                advanceTimeBy(16)
            }
            advanceTimeBy(60)
            assertHasBass(6f)
            assertEquals(0, profiles.updates.size)
            val writes = effect.writes.count { it is EffectParameter.InputGain }
            assertTrue("$writes", writes in 10..25)

            editor.save()
            runCurrent()
            assertEquals(6f, profiles.settings(home.id)?.bassTuner?.gainDb)
            advanceTimeBy(1_000)
            assertHasBass(6f)
        }

    @Test
    fun `it is heard while the storage is busy, too`() =
        runTest {
            val editor = start()
            profiles.onUpdate = { awaitCancellation() }
            editor.bass(3f)
            editor.save()
            advanceTimeBy(5_000)
            editor.bass(6f)
            advanceTimeBy(100)

            assertHasBass(6f)
        }

    @Test
    fun `dragging a range up to its neighbor leaves the effect where it is, without a gap in the sound`() =
        runTest {
            val editor = start()
            for (hz in 300 downTo 140 step 5) {
                editor.change(home.id) { it.copy(bandDynamics = it.bandDynamics.withLow(1, hz.toFloat())) }
                advanceTimeBy(60)
            }

            assertEquals(listOf("create 7", "enable 7"), effects.log)
        }
}
