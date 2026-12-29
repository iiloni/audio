package org.iloni.swell.dsp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProcessingPlanTest {
    private fun flatCurve(gainDb: Float) = autoEqCurve { gainDb }

    private fun graphicEq(gainDb: Float) = GraphicEqSettings(gainsDb = List(10) { gainDb })

    private fun ProcessingSettings.headroom() = plan(certain48).headroom

    @Test
    fun `flat settings only leave the safety margin`() {
        val plan = ProcessingSettings().plan(certain48)

        assertEquals(HeadroomPlan(maxPositiveGainDb = 0f, gainDb = -1f), plan.headroom)
        assertEquals(EffectParameter.InputGain(-1f, -1f), plan.spec.inputGain)
        assertTrue((plan.spec.preEq + plan.spec.postEq).all { it.gainDb == 0f })
        assertTrue(plan.spec.mbc.isEmpty())
        assertNull(plan.autoEq)
    }

    @Test
    fun `the pre-EQ covers everything without a curve too, as the input gain goes with it`() {
        val plan = ProcessingSettings().plan(certain48)

        assertEquals(PRE_EQ_BANDS, plan.spec.preEq.size)
        assertEquals(
            24_000f,
            plan.spec.preEq
                .last()
                .cutoffHz,
        )
        assertEquals(
            24_000f,
            plan.spec.postEq
                .last()
                .cutoffHz,
        )
    }

    @Test
    fun `headroom is the highest sum of all equalizers and the margin`() {
        val settings =
            ProcessingSettings(
                headroom = HeadroomSettings(safetyMarginDb = 2f),
                autoEq = AutoEqSettings(curve = flatCurve(4f)),
                graphicEq = graphicEq(3f),
                bassTuner = BassTunerSettings(cutoffHz = 300f, gainDb = 6f),
            )
        val headroom = settings.headroom()

        assertEquals("nearly all of the shelf is there at the lowest bin", 13f, headroom.maxPositiveGainDb, 0.05f)
        assertEquals(-15f, headroom.gainDb, 0.05f)
    }

    @Test
    fun `a boost where another module cuts needs less`() {
        val settings =
            ProcessingSettings(autoEq = AutoEqSettings(curve = flatCurve(-5f)), graphicEq = graphicEq(6f))

        assertEquals(1f, settings.headroom().maxPositiveGainDb, 0.001f)
    }

    @Test
    fun `curves that only cut need no more than the margin`() {
        assertEquals(-1f, ProcessingSettings(autoEq = AutoEqSettings(curve = flatCurve(-8f))).headroom().gainDb, 0f)
    }

    @Test
    fun `less strength scales every gain in dB, and the headroom with it`() {
        fun planAt(percent: Int) =
            ProcessingSettings(
                autoEq = AutoEqSettings(curve = autoEqCurve { (it % 13) - 6f }, strengthPercent = percent),
            ).plan(certain48)
        val full = planAt(100)
        val half = planAt(50)

        full.spec.preEq.zip(half.spec.preEq).forEach { (all, part) ->
            assertEquals(all.cutoffHz, part.cutoffHz, 0f)
            assertEquals(all.gainDb / 2, part.gainDb, 1e-4f)
        }
        assertTrue(full.headroom.maxPositiveGainDb > 1)
        assertEquals(full.headroom.maxPositiveGainDb / 2, half.headroom.maxPositiveGainDb, 1e-4f)
        assertEquals("the bands are as many as before", full.autoEq, half.autoEq)
        assertEquals("none of it is flat", ProcessingSettings().plan(certain48).spec, planAt(0).spec)
    }

    @Test
    fun `less strength needs less of a headroom that is set by hand`() {
        fun isTooLittle(percent: Int) =
            ProcessingSettings(
                headroom = HeadroomSettings(isAutomatic = false, manualGainDb = -3f),
                autoEq = AutoEqSettings(curve = flatCurve(6f), strengthPercent = percent),
            ).headroom().isTooLittle

        assertTrue(isTooLittle(100))
        assertFalse(isTooLittle(50))
    }

    @Test
    fun `a module that is off takes no part`() {
        val settings =
            ProcessingSettings(
                autoEq = AutoEqSettings(isOn = false, curve = flatCurve(4f)),
                graphicEq = graphicEq(3f).copy(isOn = false),
                bassTuner = BassTunerSettings(isOn = false, gainDb = 6f),
            )
        val plan = settings.plan(certain48)

        assertEquals(0f, plan.headroom.maxPositiveGainDb, 0f)
        assertTrue((plan.spec.preEq + plan.spec.postEq).all { it.gainDb == 0f })
    }

    @Test
    fun `the gain set by hand replaces the automatic one, and is reported if it is too little`() {
        fun manual(gainDb: Float) =
            ProcessingSettings(
                headroom = HeadroomSettings(isAutomatic = false, manualGainDb = gainDb),
                graphicEq = graphicEq(6f),
            ).headroom()

        assertEquals(-4f, manual(-4f).gainDb, 0f)
        assertTrue(manual(-4f).isTooLittle)
        assertFalse("just what the curve needs", manual(-6f).isTooLittle)
        assertFalse(manual(-9f).isTooLittle)
        assertFalse(ProcessingSettings(graphicEq = graphicEq(12f)).headroom().isTooLittle)
    }

    @Test
    fun `balance turns each channel down on top of the headroom`() {
        val settings = ProcessingSettings(balance = ChannelBalance(rightDb = -12f), graphicEq = graphicEq(6f))

        assertEquals(EffectParameter.InputGain(-7f, -19f), settings.plan(certain48).spec.inputGain)
        assertEquals("the same for both", -7f, settings.headroom().gainDb, 0f)
    }

    @Test
    fun `a curve gets as many bands as the device takes, and says when that is too few`() {
        val settings = ProcessingSettings(autoEq = AutoEqSettings(curve = autoEqCurve()))
        val few = EffectLimits(preEqBands = 32, mbcBands = 32, postEqBands = 32)

        assertEquals(AutoEqPlan(bands = 127, isCapped = false), settings.plan(certain48).autoEq)
        assertEquals(AutoEqPlan(bands = 32, isCapped = true), settings.plan(certain48, few).autoEq)
        assertEquals(
            32,
            settings
                .plan(certain48, few)
                .spec.preEq.size,
        )
        assertEquals(
            "the graphic equalizer too",
            32,
            settings
                .plan(certain48, few)
                .spec.postEq.size,
        )
        val none = few.copy(preEqBands = 0)
        assertEquals(
            "a device without pre-EQ",
            AutoEqPlan(bands = 0, isCapped = true),
            settings.plan(certain48, none).autoEq,
        )
    }

    @Test
    fun `a short curve is not capped by fewer bands than 127`() {
        val curve = EqCurve(listOf(EqPoint(100f, 3f), EqPoint(1_000f, 0f)))
        val plan =
            ProcessingSettings(autoEq = AutoEqSettings(curve = curve))
                .plan(certain48, EffectLimits(preEqBands = 32, mbcBands = 32, postEqBands = 32))

        assertEquals(AutoEqPlan(bands = 32, isCapped = false), plan.autoEq)
    }

    @Test
    fun `the graphic equalizer and the shelf are added in the post-EQ`() {
        val settings =
            ProcessingSettings(
                graphicEq = GraphicEqSettings(gainsDb = GraphicEqPreset.TREBLE_BOOST.gainsDb),
                bassTuner = BassTunerSettings(cutoffHz = 90f, gainDb = 8f),
            )
        val postEq = settings.plan(certain48).spec.postEq

        fun gainAtDb(hz: Float) = postEq.first { hz <= it.cutoffHz }.gainDb

        assertEquals("half of the shelf at its cutoff", 4f, gainAtDb(90f), 0.4f)
        assertEquals("little of either in between", 0f, gainAtDb(800f), 0.15f)
        assertEquals(5f, gainAtDb(8_000f), 0.2f)
        assertEquals("level above the last band", 6f, postEq.last().gainDb, 0.01f)
    }

    @Test
    fun `a new sample rate starts from the user's own edges`() {
        val settings = ProcessingSettings(bandDynamics = dynamicsOf(range(60, 150)))
        val before = settings.plan(certain48)

        settings.plan(certain44)
        assertEquals(before, settings.plan(certain48))
        assertEquals(dynamicsOf(range(60, 150)), settings.bandDynamics)
    }

    @Test
    fun `a limiter that is off is neutral as well`() {
        val limiter = LimiterSettings(isOn = false, thresholdDb = -20f, postGainDb = 6f)

        val off = ProcessingSettings(limiter = limiter).plan(certain48).spec.limiter
        assertEquals(Triple(false, 1f, 0f), Triple(off.isEnabled, off.ratio, off.postGainDb))
        val on = ProcessingSettings(limiter = limiter.copy(isOn = true)).plan(certain48).spec.limiter
        assertEquals(LimiterSpec(true, 1f, 60f, 10f, -20f, 6f), on)
    }
}
