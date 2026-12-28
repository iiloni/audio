package org.iloni.audio.probe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class ProbeMathTest {
    private fun sine(
        hz: Double,
        amplitude: Double,
    ) = FloatArray(19_200) { (amplitude * sin(2 * PI * hz * it / 48_000)).toFloat() }

    @Test
    fun `bands rise to the top and stay wide enough to measure`() {
        for (count in listOf(1, 3, 10, 32, 64, 127)) {
            val cutoffs = bandCutoffsHz(count)

            assertEquals(count, cutoffs.size)
            assertEquals(20_000.0, cutoffs.last(), 1e-6)
            for ((low, high) in cutoffs.zipWithNext()) assertTrue("$count: $low to $high", high - low > 74.9)
        }
    }

    @Test
    fun `a tone in the middle of a band belongs to that band`() {
        val cutoffs = bandCutoffsHz(127)

        for (band in cutoffs.indices) assertEquals(band, bandIndexOf(cutoffs, bandCenterHz(cutoffs, band)))
    }

    @Test
    fun `no level and boost together pass the loudest peak allowed`() {
        assertEquals(-24f, safeLevelDb(-24f, 12f))
        assertEquals(-24f, safeLevelDb(0f, 12f))
        assertEquals(MAX_PEAK_DB, safeLevelDb(0f, -6f))
    }

    @Test
    fun `compression starts at the threshold and follows the ratio`() {
        assertEquals(0.0, compressionDb(-27.0, -20.0, 4.0), 1e-9)
        assertEquals(9.75, compressionDb(-27.0, -40.0, 4.0), 1e-9)
        assertEquals(0.0, compressionDb(-27.0, -40.0, 1.0), 1e-9)
    }

    @Test
    fun `a tone's level is found at its frequency only`() {
        val samples = sine(1000.0, dbToAmplitude(-30.0))

        assertEquals(-30.0, toneLevelDb(samples, 1000.0, 48_000), 0.05)
        assertTrue(toneLevelDb(samples, 2000.0, 48_000) < -80)
        assertEquals(-33.01, rmsDb(samples), 0.05)
    }

    @Test
    fun `silence has a level instead of minus infinity`() {
        assertEquals(SILENCE_DB, rmsDb(FloatArray(100)), 0.0)
        assertEquals(SILENCE_DB, rmsDb(FloatArray(0)), 0.0)
        assertEquals(SILENCE_DB, toneLevelDb(FloatArray(100), 1000.0, 48_000), 0.0)
    }
}
