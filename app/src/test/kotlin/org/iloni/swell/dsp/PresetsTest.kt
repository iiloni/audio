package org.iloni.swell.dsp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class PresetsTest {
    /** What a compressor does to a steady level, as in docs/dsp-reference.md, "MBC". */
    private fun RangeDynamics.steadyGainDb(levelDb: Float): Float {
        val over = levelDb + preGainDb - thresholdDb
        val reduction =
            when {
                over > kneeDb / 2 -> (1 / ratio - 1) * over
                over > -kneeDb / 2 -> (1 / ratio - 1) * (over + kneeDb / 2) * (over + kneeDb / 2) / (2 * kneeDb)
                else -> 0f
            }
        return reduction + postGainDb
    }

    @Test
    fun `no preset makes a tone at full scale louder, neither at once nor when it lasts`() {
        for (preset in DynamicsPreset.entries) {
            val dynamics = preset.dynamics
            // The RMS of a sine is 3 dB below its peak.
            assertTrue("$preset", dynamics.steadyGainDb(-3f) < 0)
            // A slow attack lets the first blocks through with nothing but the post-gain.
            val isInstant = dynamics.attackMs <= 10f
            assertTrue("$preset", isInstant || dynamics.postGainDb <= 0f)
        }
    }

    @Test
    fun `rumble raises what is quiet`() {
        assertEquals(6f, DynamicsPreset.BASS_RUMBLE.dynamics.steadyGainDb(-50f), 0f)
    }

    @Test
    fun `a range keeps its preset at another threshold but not with other values`() {
        for (preset in DynamicsPreset.entries) {
            assertEquals(preset, preset.dynamics.preset)
            assertEquals(preset, preset.dynamics.copy(thresholdDb = -40f).preset)
            assertNull(preset.dynamics.copy(ratio = 7f).preset)
        }
    }

    @Test
    fun `the graphic equalizer knows its preset`() {
        for (preset in GraphicEqPreset.entries) assertEquals(preset, GraphicEqSettings(gainsDb = preset.gainsDb).preset)
        assertNull(GraphicEqSettings(gainsDb = List(10) { 1f }).preset)
    }

    private val own = List(10) { it - 4f }
    private val bass = GraphicEqPreset.BASS_BOOST

    @Test
    fun `Custom comes back after another preset`() {
        val custom = GraphicEqSettings(gainsDb = own)
        val preset = custom.withPreset(bass)

        assertEquals(bass.gainsDb, preset.gainsDb)
        assertEquals(own, preset.customDb)
        assertEquals(custom, preset.withCustom())
    }

    @Test
    fun `an edit changes Custom while it is chosen, also one with the gains of a preset`() {
        val edited = GraphicEqSettings(gainsDb = own).withBand(3, 7f)
        assertNull(edited.preset)
        assertEquals(7f, edited.gainsDb[3])
        assertEquals(edited.gainsDb, edited.customDb)

        val likePreset = GraphicEqSettings(gainsDb = bass.gainsDb, preset = null)
        assertNull(likePreset.preset)
        assertEquals(bass.gainsDb, likePreset.customDb)
        assertNull(likePreset.withBand(9, 1f).withBand(9, 0f).preset)
    }

    @Test
    fun `an edited preset creates Custom only if there is none`() {
        val created = GraphicEqSettings(gainsDb = bass.gainsDb).withBand(9, 2f)
        assertNull(created.preset)
        assertEquals(created.gainsDb, created.customDb)

        val edited = GraphicEqSettings(gainsDb = own).withPreset(bass).withBand(9, 2f)
        assertEquals(bass, edited.preset)
        assertTrue(edited.isEdited && edited.canReplaceCustom)
        assertEquals(2f, edited.gainsDb[9])
        assertEquals(own, edited.customDb)

        // Any choice drops what was not saved, the same preset too.
        assertEquals(own, edited.withCustom().gainsDb)
        assertEquals(bass.gainsDb, edited.withPreset(bass).gainsDb)
        assertFalse(edited.withBand(9, 0f).isEdited)
    }

    @Test
    fun `Custom is replaced by what is heard`() {
        val edited = GraphicEqSettings(gainsDb = own).withPreset(bass).withBand(9, 2f)
        val replaced = edited.replacingCustom()

        assertNull(replaced.preset)
        assertEquals(edited.gainsDb, replaced.gainsDb)
        assertEquals(edited.gainsDb, replaced.customDb)
        assertFalse(replaced.canReplaceCustom)
    }

    @Test
    fun `Custom begins as what is heard if there is none`() {
        val custom = GraphicEqSettings(gainsDb = bass.gainsDb).withCustom()

        assertNull(custom.preset)
        assertEquals(bass.gainsDb, custom.gainsDb)
        assertEquals(bass.gainsDb, custom.customDb)
    }

    @Test
    fun `an edit that ends where it began is none`() {
        val start = GraphicEqSettings(gainsDb = bass.gainsDb)
        val meanwhile = start.withBand(9, 2f, start)

        assertNull(meanwhile.preset)
        assertEquals(start, meanwhile.withBand(9, 0f, start))
        assertEquals(start, start.withBand(9, 0f))
    }

    @Test
    fun `a preset with other gains than in this version keeps them, as an edited one`() {
        val old = GraphicEqSettings(gainsDb = own, preset = bass, customDb = null)

        assertTrue(old.isEdited)
        assertFalse(old.canReplaceCustom)
        assertEquals(own, old.withCustom().customDb)
        assertEquals(own.toMutableList().also { it[0] = 1f }, old.withBand(0, 1f).customDb)
    }

    @Test
    fun `every preset of the graphic equalizer is distinct and within the range`() {
        val presets = GraphicEqPreset.entries

        assertEquals(presets.size, presets.distinctBy { it.gainsDb }.size)
        for (preset in presets) {
            assertEquals("$preset", GraphicEqSettings.CENTERS_HZ.size, preset.gainsDb.size)
            assertTrue("$preset", preset.gainsDb.all { it in GraphicEqSettings.GAIN_RANGE_DB })
        }
    }

    @Test
    fun `the graphic equalizer meets each band's gain at its center`() {
        val settings = GraphicEqSettings(gainsDb = GraphicEqPreset.VOCAL_BOOST.gainsDb)
        GraphicEqSettings.CENTERS_HZ.zip(settings.gainsDb).forEach { (hz, gainDb) ->
            assertEquals(gainDb.toDouble(), settings.curve.gainAtDb(hz.toDouble()), 1e-6)
        }
    }

    @Test
    fun `the shelf falls from its whole gain to none`() {
        val shelf = BassTunerSettings(cutoffHz = 100f, gainDb = 10f)

        assertEquals(10.0, shelf.gainAtDb(1.0), 0.01)
        assertEquals(5.0, shelf.gainAtDb(100.0), 1e-6)
        assertEquals(0.1, shelf.gainAtDb(1_000.0), 0.01)
    }

    @Test
    fun `values out of range and ranges that overlap are refused`() {
        val refused =
            listOf<() -> Any>(
                { dynamicsOf(range(60, 150), range(149, 400)) },
                { dynamicsOf(range(400, 1_000), range(60, 150)) },
                { range(150, 150) },
                { range(10, 150) },
                { ChannelBalance(leftDb = 1f) },
                { ChannelBalance(rightDb = Float.NaN) },
                { GraphicEqSettings(gainsDb = listOf(0f)) },
                { GraphicEqSettings(gainsDb = List(10) { 13f }) },
                { GraphicEqSettings(customDb = List(10) { 13f }) },
                { GraphicEqSettings(customDb = listOf(0f)) },
                { GraphicEqSettings(preset = null, customDb = List(10) { 1f }) },
                { BassTunerSettings(cutoffHz = 5f) },
                { HeadroomSettings(manualGainDb = 3f) },
                { LimiterSettings(ratio = 0.5f) },
                { DynamicsPreset.HARD_LIMITER.dynamics.copy(attackMs = -1f) },
            )
        for (create in refused) assertThrows(IllegalArgumentException::class.java) { create() }
    }
}
