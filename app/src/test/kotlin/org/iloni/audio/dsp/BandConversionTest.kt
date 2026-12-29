package org.iloni.audio.dsp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.sqrt

class BandConversionTest {
    private val heard = List(2_001) { 20 * 1_000.0.pow(it / 2_000.0) }

    private fun convert(gainsDb: List<Float>) = BandSpread.assumedFor(gainsDb.size).curve(gainsDb).toTenBands()

    /** The largest and the mean error of [gainsDb] against this curve. */
    private fun EqCurve.errorsOf(gainsDb: List<Float>): Pair<Double, Double> {
        val ten = EqCurve(GraphicEqSettings.CENTERS_HZ.zip(gainsDb, ::EqPoint))
        val errors = heard.map { abs(ten.gainAtDb(it) - gainAtDb(it)) }
        return errors.max() to sqrt(errors.sumOf { it * it } / errors.size)
    }

    private fun spreadOf(
        count: Int,
        shape: (octavesFrom1k: Double) -> Double,
    ): EqCurve {
        val spread = BandSpread.assumedFor(count)
        val places = spread.curve(List(count) { 0f }).points
        return spread.curve(places.map { shape(log2(it.frequencyHz / 1_000.0)).toFloat() })
    }

    @Test
    fun `usual numbers of bands get their usual layout, and others share what can be heard`() {
        val expected =
            mapOf(
                5 to BandSpread(63f, 16_000f),
                9 to BandSpread(63f, 16_000f),
                15 to BandSpread(25f, 16_000f),
                30 to BandSpread(25f, 20_000f),
                31 to BandSpread(20f, 20_000f),
                2 to BandSpread(110f, 3_600f),
                3 to BandSpread(63f, 6_300f),
                20 to BandSpread(24f, 17_000f),
                10_000 to BandSpread(20f, 20_000f),
            )
        for ((count, spread) in expected) assertEquals("$count", spread, BandSpread.assumedFor(count))
    }

    @Test
    fun `the standard layouts are where ISO 266 has them`() {
        val twoThirds =
            listOf(25, 40, 63, 100, 160, 250, 400, 630, 1_000, 1_600, 2_500, 4_000, 6_300, 10_000, 16_000)
        val octaves = listOf(63, 125, 250, 500, 1_000, 2_000, 4_000, 8_000, 16_000)
        for (standard in listOf(twoThirds, octaves, listOf(63, 250, 1_000, 4_000, 16_000))) {
            val points = BandSpread.assumedFor(standard.size).curve(standard.map { 0f }).points
            standard.zip(points).forEach { (hz, point) ->
                assertEquals(1f, point.frequencyHz / hz, 0.015f)
            }
        }
    }

    @Test
    fun `a flat list stays flat, and our own bands stay as they are`() {
        assertEquals(List(10) { -3f }, convert(List(31) { -3f }).gainsDb)
        for (preset in GraphicEqPreset.entries) {
            val curve = GraphicEqSettings(gainsDb = preset.gainsDb).curve
            assertEquals(preset.gainsDb, curve.toTenBands().gainsDb)
        }
        // No -0, which a list does not take for 0.
        assertEquals(List(10) { 0f }, convert(List(7) { 0f }).gainsDb)
    }

    @Test
    fun `the lowest gain is the lowest band's`() {
        val rising = convert(List(15) { it - 7f }).gainsDb
        assertEquals(rising.sorted(), rising)
        assertTrue("$rising", rising.first() < -6 && rising.last() > 6)
    }

    @Test
    fun `smooth shapes are met closely`() {
        for (count in listOf(15, 31)) {
            val v = spreadOf(count) { abs(it) * 1.6 - 3 }
            assertTrue(
                "V of $count: ${v.errorsOf(v.toTenBands().gainsDb)}",
                v.errorsOf(v.toTenBands().gainsDb).first < 0.8,
            )
            val round = spreadOf(count) { -5 * cos(it / 5 * Math.PI) }
            assertTrue("Round V of $count", round.errorsOf(round.toTenBands().gainsDb).first < 0.5)
        }
    }

    @Test
    fun `a narrow peak between two of our bands is not lost, and no other way is closer on average`() {
        val peaks =
            (1 until 30).map { at -> BandSpread.assumedFor(31).curve(List(31) { if (it == at) 12f else 0f }) } +
                (1 until 14).map { at -> BandSpread.assumedFor(15).curve(List(15) { if (it == at) 12f else 0f }) }
        for (peak in peaks) {
            val fitted = peak.toTenBands().gainsDb
            assertTrue("$fitted", fitted.max() > 2f)
            val sampled = GraphicEqSettings.CENTERS_HZ.map { peak.gainAtDb(it.toDouble()).toFloat() }
            val averaged =
                GraphicEqSettings.CENTERS_HZ.map { center ->
                    heard
                        .filter { abs(log2(it / center)) <= 0.5 }
                        .map(peak::gainAtDb)
                        .average()
                        .toFloat()
                }
            val (largest, mean) = peak.errorsOf(fitted)
            assertTrue("$largest", largest < 10)
            for (other in listOf(sampled, averaged)) {
                assertTrue(
                    "$fitted, $other",
                    mean <= peak.errorsOf(other).second + 0.01,
                )
            }
        }
    }

    @Test
    fun `gains beyond the range are limited, and named`() {
        val ten = TenBands(listOf(15f, 12f, 0f, 0f, 0f, 0f, 0f, 0f, -12.5f, -12f))

        assertEquals(listOf(12f, 12f, 0f, 0f, 0f, 0f, 0f, 0f, -12f, -12f), ten.gainsDb)
        assertEquals(listOf(0, 8), ten.limited)
        assertEquals((0..9).toList(), convert(List(15) { 20f }).limited)
    }

    @Test
    fun `impossible bands are refused`() {
        val refused =
            listOf<() -> Any>(
                { BandSpread(100f, 100f) },
                { BandSpread(0f, 100f) },
                { BandSpread(20f, 100f).curve(listOf(1f)) },
                { TenBands(listOf(1f)) },
            )
        for (create in refused) assertThrows(IllegalArgumentException::class.java) { create() }
    }
}
