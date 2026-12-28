package org.iloni.audio.dsp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class EqCurveTest {
    private val curve = EqCurve(listOf(EqPoint(100f, -6f), EqPoint(400f, 2f), EqPoint(1_000f, 0f)))

    @Test
    fun `points are joined by straight lines over the logarithm of the frequency`() {
        assertEquals(-6.0, curve.gainAtDb(100.0), 1e-6)
        assertEquals("one of two octaves up", -2.0, curve.gainAtDb(200.0), 1e-6)
        assertEquals(2.0, curve.gainAtDb(400.0), 1e-6)
        assertEquals(0.0, curve.gainAtDb(1_000.0), 1e-6)
    }

    @Test
    fun `the curve is level beyond both ends`() {
        assertEquals(-6.0, curve.gainAtDb(0.0), 0.0)
        assertEquals(-6.0, curve.gainAtDb(20.0), 0.0)
        assertEquals(0.0, curve.gainAtDb(24_000.0), 0.0)
        assertEquals(3.0, EqCurve(listOf(EqPoint(1_000f, 3f))).gainAtDb(50.0), 0.0)
    }

    @Test
    fun `points must be numbers and rise`() {
        val refused =
            listOf<() -> Any>(
                { EqCurve(emptyList()) },
                { EqCurve(listOf(EqPoint(200f, 0f), EqPoint(100f, 0f))) },
                { EqCurve(listOf(EqPoint(100f, 0f), EqPoint(100f, 1f))) },
                { EqPoint(0f, 0f) },
                { EqPoint(Float.NaN, 0f) },
                { EqPoint(Float.POSITIVE_INFINITY, 0f) },
                { EqPoint(100f, Float.NaN) },
                { EqPoint(100f, 100f) },
            )
        for (create in refused) assertThrows(IllegalArgumentException::class.java) { create() }
    }

    @Test
    fun `127 bands follow an AutoEq curve closely`() {
        val wavy = autoEqCurve { (6 * Math.sin(it / 9.0)).toFloat() }
        val bins = FftBins.of(certain48)
        val bands = bins.eqBands(PRE_EQ_BANDS, wavy::gainAtDb)

        assertEquals(PRE_EQ_BANDS, bands.size)
        for (bin in 1..bins.lastUpTo(19_000.0)) {
            val hz = bins.centerHz(bin)
            val band = bands.first { hz <= it.cutoffHz }
            assertEquals("$hz Hz", wavy.gainAtDb(hz), band.gainDb.toDouble(), 0.5)
        }
    }

    @Test
    fun `fewer bands take the mean of what they cover instead of a single point`() {
        // A spike one point wide must not decide a whole band of a third of an octave.
        val spike = autoEqCurve { if (it == 100) 12f else 0f }
        val bands = FftBins.of(certain48).eqBands(32, spike::gainAtDb)

        assertEquals(32, bands.size)
        val highest = bands.maxOf { it.gainDb }
        assertTrue("$highest dB", highest in 1f..6f)
    }

    @Test
    fun `few bands still cover the whole spectrum`() {
        val bands = FftBins.of(certain44).eqBands(10) { -3.0 }

        assertEquals(10, bands.size)
        assertEquals(22_050f, bands.last().cutoffHz)
        assertTrue(bands.all { it.gainDb == -3f })
    }
}
