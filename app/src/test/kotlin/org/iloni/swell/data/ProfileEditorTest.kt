package org.iloni.swell.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.iloni.swell.dsp.AutoEqSettings
import org.iloni.swell.dsp.BassTunerSettings
import org.iloni.swell.dsp.ChannelBalance
import org.iloni.swell.dsp.GraphicEqSettings
import org.iloni.swell.dsp.ProcessingSettings
import org.iloni.swell.dsp.autoEqCurve
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** With Robolectric only for the log. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class ProfileEditorTest {
    private val home = Profile(ProfileId(1), "Home", ProcessingSettings())
    private val car = Profile(ProfileId(2), "Car", ProcessingSettings(balance = ChannelBalance(leftDb = -3f)))
    private val profiles = FakeProfiles(home, car)

    private fun TestScope.editor() = ProfileEditor(profiles, backgroundScope).also { runCurrent() }

    private fun ProfileEditor.bass(
        gainDb: Float,
        id: ProfileId = home.id,
    ) = change(id) { it.copy(bassTuner = it.bassTuner.copy(gainDb = gainDb)) }

    private val ProfileEditor.active get() = (tuning.value as ActiveTuning.Editable).settings

    private fun withBass(gainDb: Float) = ProcessingSettings(bassTuner = BassTunerSettings(gainDb = gainDb))

    @Test
    fun `it has the active profile, and Bypass as nothing to change`() =
        runTest {
            val editor = editor()
            assertEquals(ActiveTuning.Editable(home.id, home.settings, sharedEqProfiles = 0), editor.tuning.value)

            profiles.select(car.id)
            runCurrent()
            assertEquals(ActiveTuning.Editable(car.id, car.settings, sharedEqProfiles = 0), editor.tuning.value)

            profiles.select(ProfileId.BYPASS)
            runCurrent()
            assertEquals(ActiveTuning.Bypass(hasProfiles = true), editor.tuning.value)

            profiles.select(ProfileId(9))
            runCurrent()
            assertEquals(ActiveTuning.Unreadable, editor.tuning.value)
        }

    @Test
    fun `it has nothing before the profiles are read`() =
        runTest {
            profiles.state.value = null
            val editor = editor()
            editor.bass(3f)

            assertNull(editor.tuning.value)
        }

    @Test
    fun `a drag shows each step at once and stores only the last`() =
        runTest {
            val editor = editor()
            for (step in 1..12) {
                editor.bass(step / 2f)
                assertEquals(step / 2f, editor.active.bassTuner.gainDb)
                advanceTimeBy(16)
            }
            assertEquals(0, profiles.updates.size)

            editor.save()
            runCurrent()
            assertEquals(listOf(home.id to withBass(6f)), profiles.updates)
            assertEquals(withBass(6f), editor.active)
        }

    @Test
    fun `a drag that ends without a word is stored soon after`() =
        runTest {
            val editor = editor()
            editor.bass(4f)
            advanceTimeBy(1_000)
            editor.bass(5f)
            advanceTimeBy(1_500)
            assertEquals(0, profiles.updates.size)

            advanceTimeBy(1_000)
            assertEquals(listOf(home.id to withBass(5f)), profiles.updates)
        }

    @Test
    fun `what was there before never shows while a change is being stored`() =
        runTest {
            val editor = editor()
            val seen = mutableListOf<Float>()
            backgroundScope.launch { editor.tuning.collect { seen += editor.active.bassTuner.gainDb } }
            runCurrent()
            val disk = CompletableDeferred<Unit>()
            profiles.onUpdate = { disk.await() }

            editor.bass(4f)
            editor.save()
            advanceTimeBy(500)
            disk.complete(Unit)
            advanceTimeBy(5_000)

            assertEquals(listOf(0f, 4f), seen.distinct())
            assertEquals(2, seen.size)
        }

    @Test
    fun `a change made while another is being stored is kept and stored after it`() =
        runTest {
            val editor = editor()
            val disk = CompletableDeferred<Unit>()
            profiles.onUpdate = { disk.await() }
            editor.bass(4f)
            editor.save()
            runCurrent()

            editor.bass(7f)
            disk.complete(Unit)
            runCurrent()
            assertEquals(7f, editor.active.bassTuner.gainDb)
            editor.save()
            advanceTimeBy(5_000)

            assertEquals(listOf(4f, 7f), profiles.updates.map { it.second.bassTuner.gainDb })
        }

    @Test
    fun `when the output switches the profile in a drag, the next profile stays as it was`() =
        runTest {
            val editor = editor()
            editor.bass(4f)
            profiles.select(car.id)
            runCurrent()
            editor.bass(5f)
            editor.save()
            advanceTimeBy(5_000)

            assertEquals(car.settings, editor.active)
            assertEquals(listOf(home.id to withBass(4f)), profiles.updates)
        }

    @Test
    fun `a change that cannot be stored is still heard, and stored with the next`() =
        runTest {
            val editor = editor()
            profiles.onUpdate = profiles.fail()
            editor.bass(4f)
            editor.save()
            advanceTimeBy(5_000)
            assertEquals(4f, editor.active.bassTuner.gainDb)
            assertTrue(editor.isUnsaved.value)

            profiles.onUpdate = {}
            editor.change(home.id) { it.copy(balance = ChannelBalance(rightDb = -2f)) }
            editor.save()
            advanceTimeBy(5_000)
            assertEquals(withBass(4f).copy(balance = ChannelBalance(rightDb = -2f)), profiles.settings(home.id))
            assertFalse(editor.isUnsaved.value)
        }

    @Test
    fun `a profile that is deleted meanwhile does not come back`() =
        runTest {
            val editor = editor()
            editor.bass(4f)
            profiles.delete(home.id)
            profiles.select(car.id)
            runCurrent()
            editor.save()
            advanceTimeBy(5_000)

            assertEquals(ActiveTuning.Editable(car.id, car.settings, sharedEqProfiles = 0), editor.tuning.value)
            assertNull(profiles.settings(home.id))
        }

    @Test
    fun `the effects get the first step at once, far fewer than all, and always the last`() =
        runTest {
            val editor = editor()
            val applied = mutableListOf<ProcessingSettings?>()
            backgroundScope.launch { editor.library.map { it.activeSettings }.toList(applied) }
            advanceTimeBy(1_000)
            applied.clear()

            editor.bass(0.01f)
            runCurrent()
            assertEquals(0.01f, applied.single()?.bassTuner?.gainDb)
            for (step in 2..200) {
                editor.bass(step / 100f)
                advanceTimeBy(5)
            }
            advanceTimeBy(100)

            assertTrue("${applied.size}", applied.size in 15..25)
            assertEquals(2f, applied.last()?.bassTuner?.gainDb)

            profiles.select(ProfileId.BYPASS)
            advanceTimeBy(100)
            assertNull(applied.last())
        }

    private val shared = GraphicEqSettings(gainsDb = List(10) { 5f })

    private fun ProfileEditor.shared(change: (GraphicEqSettings) -> GraphicEqSettings) =
        change(home.id) { it.copy(sharedEq = change(it.sharedEq)) }

    @Test
    fun `a change of the Shared EQ is in every profile at once, and is stored once and in none of them`() =
        runTest {
            val editor = editor()
            editor.shared { shared }
            assertEquals(shared, editor.active.sharedEq)
            profiles.select(car.id)
            runCurrent()
            assertEquals(shared, editor.active.sharedEq)

            editor.save()
            advanceTimeBy(5_000)
            assertEquals(listOf(shared), profiles.sharedEqUpdates)
            assertEquals(0, profiles.updates.size)
            assertEquals(shared, editor.active.sharedEq)
        }

    @Test
    fun `it knows how many profiles the Shared EQ is heard in, before that is stored too`() =
        runTest {
            val editor = editor()
            editor.change(home.id) { it.copy(autoEq = AutoEqSettings(curve = autoEqCurve())) }
            assertEquals(1, (editor.tuning.value as ActiveTuning.Editable).sharedEqProfiles)
            editor.change(home.id) { it.copy(autoEq = it.autoEq.copy(isOn = false)) }
            assertEquals(0, (editor.tuning.value as ActiveTuning.Editable).sharedEqProfiles)
        }

    @Test
    fun `a Shared EQ that cannot be stored is still heard, and stored with the next change`() =
        runTest {
            val editor = editor()
            profiles.onUpdate = profiles.fail()
            editor.shared { shared }
            editor.save()
            advanceTimeBy(5_000)
            assertEquals(shared, editor.active.sharedEq)
            assertTrue(editor.isUnsaved.value)

            profiles.onUpdate = {}
            editor.bass(4f)
            editor.save()
            advanceTimeBy(5_000)
            assertEquals(withBass(4f).copy(sharedEq = shared), profiles.settings(home.id))
            assertEquals(shared, profiles.state.value!!.sharedEq)
            assertFalse(editor.isUnsaved.value)
        }

    @Test
    fun `an import takes the place of a Shared EQ that could not be stored`() =
        runTest {
            val editor = editor()
            profiles.onUpdate = profiles.fail()
            editor.shared { shared }
            editor.save()
            advanceTimeBy(5_000)

            profiles.onUpdate = {}
            val imported = GraphicEqSettings(gainsDb = List(10) { -2f })
            profiles.updateSharedEq(imported)
            runCurrent()
            assertEquals(imported, editor.active.sharedEq)
            editor.bass(4f)
            editor.save()
            advanceTimeBy(5_000)
            assertEquals(imported, profiles.state.value!!.sharedEq)
        }

    @Test
    fun `a Shared EQ that is changed while it is being stored is stored again`() =
        runTest {
            val editor = editor()
            val disk = CompletableDeferred<Unit>()
            profiles.onUpdate = { disk.await() }
            editor.shared { it.withBand(0, 4f) }
            editor.save()
            runCurrent()
            editor.shared { it.withBand(0, 7f) }
            disk.complete(Unit)
            runCurrent()
            assertEquals(7f, editor.active.sharedEq.gainsDb[0])
            editor.save()
            advanceTimeBy(5_000)

            assertEquals(listOf(4f, 7f), profiles.sharedEqUpdates.map { it.gainsDb[0] })
        }
}
