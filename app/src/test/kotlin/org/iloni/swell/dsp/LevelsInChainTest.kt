package org.iloni.swell.dsp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LevelsInChainTest {
    private val gentle = RangeDynamics(thresholdDb = -20f, ratio = 2f, attackMs = 1f, releaseMs = 100f)

    private fun ProcessingSettings.overshootDb(range: DynamicsRange) = plan(certain48).overshootDb(range)

    @Test
    fun `the curve is the sum of the equalizers that are on`() {
        val settings =
            ProcessingSettings(
                autoEq = AutoEqSettings(curve = autoEqCurve { -4f }),
                graphicEq = GraphicEqSettings(gainsDb = List(10) { 3f }),
                bassTuner = BassTunerSettings(cutoffHz = 100f, gainDb = 6f),
            )

        assertEquals(-4 + 3 + 3.0, settings.equalizerGainDb(100.0), 0.01)
        assertEquals(3 + 3.0, settings.copy(autoEq = settings.autoEq.copy(isOn = false)).equalizerGainDb(100.0), 0.01)
        val shared = GraphicEqSettings(gainsDb = List(10) { 2f })
        assertEquals(-4 + 2 + 3 + 3.0, settings.copy(sharedEq = shared).equalizerGainDb(100.0), 0.01)
        assertEquals(-4 + 3.0, settings.copy(bassTuner = BassTunerSettings(isOn = false)).equalizerGainDb(100.0), 0.01)
    }

    @Test
    fun `the curve and the level before the ranges have AutoEq at its strength`() {
        val autoEq = AutoEqSettings(curve = autoEqCurve { -4f }, strengthPercent = 25)
        val settings = ProcessingSettings(autoEq = autoEq)

        assertEquals(-1.0, settings.equalizerGainDb(1_000.0), 1e-6)
        // With 1 dB of margin.
        assertEquals(-1 - 1f, settings.plan(certain48).gainBeforeDynamicsDb(1_000.0), 1e-4f)
    }

    @Test
    fun `the headroom and AutoEq come before the ranges, and the other equalizers after`() {
        val settings =
            ProcessingSettings(
                autoEq = AutoEqSettings(curve = autoEqCurve { -4f }),
                graphicEq = GraphicEqSettings(gainsDb = List(10) { 9f }),
            )

        // 5 dB of curves and 1 dB of margin.
        assertEquals(-6 - 4f, settings.plan(certain48).gainBeforeDynamicsDb(1_000.0), 0.05f)
    }

    @Test
    fun `reduction follows AOSP's rule, through the knee too`() {
        assertEquals(0f, gentle.changeAtDb(-30f), 0f)
        assertEquals(-5f, gentle.changeAtDb(-10f), 0.001f)

        val soft = gentle.copy(kneeDb = 8f)
        assertEquals(0f, soft.changeAtDb(-24f), 0.001f)
        assertEquals(-2f, soft.changeAtDb(-16f), 0.001f)
        assertEquals(-0.5f, soft.changeAtDb(-20f), 0.001f)
    }

    @Test
    fun `no preset can clip with automatic headroom`() {
        DynamicsPreset.entries.forEach { preset ->
            val range = range(60, 150, preset.dynamics)
            assertEquals(preset.name, 0f, ProcessingSettings(bandDynamics = dynamicsOf(range)).overshootDb(range))
        }
    }

    @Test
    fun `post-gain can go above full scale by what the reduction and the headroom leave`() {
        val range = range(60, 150, gentle.copy(ratio = 1f, postGainDb = 6f))
        assertEquals(5f, ProcessingSettings().overshootDb(range), 0.01f)

        // 16 dB above the threshold after 1 dB of margin and the 3 dB from peak to RMS, so 8 dB less.
        val held = range(60, 150, gentle.copy(postGainDb = 12f))
        assertEquals(12 - 8 - 1f, ProcessingSettings().overshootDb(held), 0.05f)
    }

    @Test
    fun `a slow attack lets the start of a sound through`() {
        val slow = range(60, 150, gentle.copy(attackMs = 80f, postGainDb = 6f))

        assertEquals(5f, ProcessingSettings().overshootDb(slow), 0.01f)
    }

    @Test
    fun `an equalizer that lowers the range leaves room for its post-gain`() {
        val range = range(2_200, 7_000, gentle.copy(ratio = 1f, postGainDb = 6f))
        val lowered = List(10) { if (GraphicEqSettings.CENTERS_HZ[it] == 4_000f) -12f else 0f }
        val everywhere = ProcessingSettings(graphicEq = GraphicEqSettings(gainsDb = List(10) { -12f }))

        assertEquals(0f, everywhere.overshootDb(range))
        // Its edges are lowered less than its middle, and the loudest place counts.
        assertTrue(ProcessingSettings(graphicEq = GraphicEqSettings(gainsDb = lowered)).overshootDb(range) in 2f..4f)
    }

    @Test
    fun `a range that is off cannot clip`() {
        val loud = range(60, 150, RangeDynamics(-10f, 1f, 1f, 100f, postGainDb = 6f))
        assertTrue(ProcessingSettings(bandDynamics = dynamicsOf(loud)).overshootDb(loud) > 0)
        val off = loud.copy(isOn = false)
        assertEquals(0f, ProcessingSettings(bandDynamics = dynamicsOf(off)).overshootDb(off))
    }

    @Test
    fun `a range turns nothing down below its knee, and by its whole ratio above it`() {
        val dynamics = RangeDynamics(-20f, 4f, 1f, 100f, kneeDb = 6f)
        assertEquals(-23f to -17f, dynamics.kneeStartDb to dynamics.kneeEndDb)
        assertEquals(0f, dynamics.changeAtDb(dynamics.kneeStartDb))
        assertTrue(dynamics.changeAtDb(dynamics.kneeStartDb + 0.5f) < 0)
        assertEquals(-0.75f * 3, dynamics.changeAtDb(dynamics.kneeEndDb), 1e-4f)
        val hard = dynamics.copy(kneeDb = 0f)
        assertEquals(hard.thresholdDb to hard.thresholdDb, hard.kneeStartDb to hard.kneeEndDb)
    }
}
