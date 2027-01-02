package org.iloni.swell.dsp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MbcBandsTest {
    private val bins = FftBins.of(certain48)
    private val limit = EffectLimits.FULL.mbcBands

    /** The bins of each band as the engine takes them, at the rate that ours are for. */
    private fun bandsOf(
        settings: BandDynamicsSettings,
        limit: Int = this.limit,
    ): List<Pair<IntRange, MbcBandSpec>> {
        val bands = bins.mbcBands(settings, limit).bands
        return engineBins(bands.map { it.cutoffHz }, 48_000).zip(bands)
    }

    private fun List<Pair<IntRange, MbcBandSpec>>.active() = filterNot { (_, band) -> band.isNeutral }.map { it.first }

    private val MbcBandSpec.isNeutral get() = this == MbcBandSpec.neutral(cutoffHz)

    @Test
    fun `a range gets neutral bands below and above it, up to half the sample rate`() {
        val bands = bandsOf(dynamicsOf(range(60, 150)))

        assertEquals(listOf(0..2, 3..6, 7..1_024), bands.map { it.first })
        assertEquals(listOf(true, false, true), bands.map { it.second.isNeutral })
        assertEquals(24_000f, bands.last().second.cutoffHz)
    }

    @Test
    fun `a range keeps the user's values and a filler changes nothing`() {
        val dynamics =
            RangeDynamics(
                thresholdDb = -33f,
                ratio = 5f,
                attackMs = 12f,
                releaseMs = 130f,
                kneeDb = 4f,
                preGainDb = 2f,
                postGainDb = 3f,
            )
        val (filler, active) = bins.mbcBands(dynamicsOf(range(60, 150, dynamics)), limit).bands

        assertEquals(
            MbcBandSpec(140.625f, 12f, 130f, 5f, -33f, 4f, -200f, 1f, 2f, 3f),
            active,
        )
        assertEquals(
            "ratio, expander ratio and post-gain",
            Triple(1f, 1f, 0f),
            filler.run {
                Triple(ratio, expanderRatio, postGainDb)
            },
        )
        assertEquals(
            "knee, threshold, gate and pre-gain",
            listOf(0f, 0f, -200f, 0f),
            filler.run {
                listOf(kneeDb, thresholdDb, noiseGateDb, preGainDb)
            },
        )
    }

    @Test
    fun `without ranges the stage has no bands`() {
        assertEquals(MbcBands(emptyList(), omittedRanges = 0), bins.mbcBands(BandDynamicsSettings(), limit))
    }

    @Test
    fun `switched off, every band is neutral and the bands stay the same`() {
        val settings = dynamicsOf(range(60, 150), range(2_000, 4_000))
        val on = bandsOf(settings)
        val off = bandsOf(settings.copy(isOn = false))

        assertEquals(on.map { it.first }, off.map { it.first })
        assertTrue(off.all { (_, band) -> band.isNeutral })
    }

    @Test
    fun `a range that is off is neutral, and the bands stay the same`() {
        val settings = dynamicsOf(range(60, 150), range(150, 400), range(2_000, 4_000))
        val off = settings.copy(ranges = settings.ranges.map { if (it.number == 2) it.copy(isOn = false) else it })

        assertEquals(bandsOf(settings).map { it.first }, bandsOf(off).map { it.first })
        assertEquals(listOf(bandsOf(settings).active()[0], bandsOf(settings).active()[2]), bandsOf(off).active())
    }

    @Test
    fun `ranges that touch share an edge without gap or overlap`() {
        val active = bandsOf(dynamicsOf(range(60, 150), range(150, 400), range(400, 1_000))).active()

        assertEquals(listOf(3..6, 7..17, 18..42), active)
    }

    @Test
    fun `moving a range against another or the end of the spectrum keeps the number of bands`() {
        val apart = bandsOf(dynamicsOf(range(60, 150), range(400, 1_000)))
        val touching = bandsOf(dynamicsOf(range(60, 400), range(400, 1_000)))
        val atTheBottom = bandsOf(dynamicsOf(range(20, 150), range(150, 1_000)))

        assertEquals(5, apart.size)
        assertEquals(5, touching.size)
        assertEquals(5, atTheBottom.size)
        assertEquals("the split filler is neutral too", listOf(0..6, 7..42), atTheBottom.active())
    }

    @Test
    fun `without a filler wide enough to split there are fewer bands, and none for 0 Hz alone`() {
        val everything = dynamicsOf(range(20, 20_000))
        assertEquals("what is above 20 kHz can be split", 3, bandsOf(everything).size)

        // Half of this rate is below 20 kHz, and only the bins at 0 and 15.6 Hz are left.
        val low = FftBins.of(OutputRate(32_000, isCertain = true)).mbcBands(everything, limit)
        assertEquals(listOf(15.625f, 16_000f), low.bands.map { it.cutoffHz })
    }

    @Test
    fun `a range from 20 Hz takes the bin for 0 Hz too`() {
        assertEquals(0..6, bandsOf(dynamicsOf(range(20, 150))).first().first)
    }

    @Test
    fun `a range narrower than a bin gets the nearest one`() {
        assertEquals(listOf(4..4), bandsOf(dynamicsOf(range(100, 110))).active())
        assertEquals(listOf(5..5), bandsOf(dynamicsOf(range(107, 116))).active())
        assertEquals(listOf(0..1), bandsOf(dynamicsOf(range(20, 21))).active())
        assertEquals(listOf(853..853), bandsOf(dynamicsOf(range(19_999, 20_000))).active())
    }

    @Test
    fun `narrow ranges side by side each get a bin of their own`() {
        val settings = dynamicsOf(range(100, 104), range(104, 108), range(108, 112), range(112, 400))

        assertEquals(listOf(4..4, 5..5, 6..6, 7..17), bandsOf(settings).active())
    }

    @Test
    fun `narrow ranges at the top push each other down, not over the end`() {
        val rate = OutputRate(32_000, isCertain = true)
        val top = FftBins.of(rate)
        val settings = dynamicsOf(range(15_990, 15_993), range(15_993, 15_996), range(15_996, 15_999))
        val bands = top.mbcBands(settings, limit).bands
        val found = engineBins(bands.map { it.cutoffHz }, rate.hz).zip(bands).active()

        assertEquals(listOf(1_022..1_022, 1_023..1_023, 1_024..1_024), found)
    }

    @Test
    fun `ranges above half the sample rate are left out`() {
        val bins = FftBins.of(OutputRate(16_000, isCertain = true))
        val bands = bins.mbcBands(dynamicsOf(range(60, 150), range(9_000, 12_000)), limit)

        assertEquals(1, bands.bands.count { !it.isNeutral })
        assertEquals(8_000f, bands.bands.last().cutoffHz)
        assertEquals("that is no fault of the device", 0, bands.omittedRanges)
    }

    @Test
    fun `the highest ranges are left out if the device has too few bands`() {
        val settings = dynamicsOf(range(60, 150), range(400, 1_000), range(2_000, 4_000))

        val five = bins.mbcBands(settings, limit = 5)
        assertEquals(1, five.omittedRanges)
        assertEquals(5, five.bands.size)
        assertEquals(listOf(3..6, 18..42), bandsOf(settings, limit = 5).active())

        assertEquals(2, bins.mbcBands(settings, limit = 4).omittedRanges)
        assertEquals(
            "a device without MBC",
            MbcBands(emptyList(), omittedRanges = 3),
            bins.mbcBands(settings, limit = 0),
        )
    }

    @Test
    fun `touching ranges need fewer bands, so more of them fit`() {
        val touching = dynamicsOf(range(60, 150), range(150, 400), range(400, 1_000))
        val bands = bins.mbcBands(touching, limit = 5)

        assertEquals(0, bands.omittedRanges)
        assertEquals(5, bands.bands.size)
    }

    @Test
    fun `as many ranges as fit all have bins`() {
        val ranges = List(15) { range(100 + it * 1_000, 600 + it * 1_000) }
        val bands = bandsOf(dynamicsOf(*ranges.toTypedArray()))

        assertEquals(31, bands.size)
        assertEquals(15, bands.active().size)
        assertFalse(bands.any { (bins, _) -> bins.isEmpty() })
    }

    @Test
    fun `at an uncertain rate every range works at either rate`() {
        val settings = dynamicsOf(range(60, 65), range(65, 70), range(100, 200), range(200, 210), range(19_000, 20_000))
        for (guess in listOf(guessed48, guessed44)) {
            val bands =
                settings
                    .let { ProcessingSettings(bandDynamics = it) }
                    .plan(guess)
                    .spec.mbc
            for (actual in listOf(44_100, 48_000)) {
                val found = engineBins(bands.map { it.cutoffHz }, actual)
                assertTrue("$guess, really $actual Hz: $found", found.none { it.isEmpty() })
                assertTrue("$guess, really $actual Hz", found.last().last <= 1_024)
                assertEquals(5, bands.count { !it.isNeutral })
            }
        }
    }

    @Test
    fun `no band goes above half of a low rate, even if that is only a guess`() {
        val plan =
            ProcessingSettings(
                bandDynamics = dynamicsOf(range(60, 150)),
            ).plan(OutputRate(16_000, isCertain = false))

        assertTrue("${plan.spec.mbc}", plan.spec.mbc.all { it.cutoffHz <= 8_000f })
        assertTrue(
            "the equalizers still cover a higher one",
            plan.spec.preEq
                .last()
                .cutoffHz > 22_000f,
        )
    }
}
