package org.iloni.audio.dsp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class FftBinsTest {
    @Test
    fun `40 ms make blocks of 2048 samples at both common rates`() {
        assertEquals(2_048, FftBins.blockSize(48_000))
        assertEquals(2_048, FftBins.blockSize(44_100))
        assertEquals(4_096, FftBins.blockSize(96_000))
        assertEquals(1_024, FftBins.blockSize(16_000))
        // Exactly a power of two is not raised.
        assertEquals(2_048, FftBins.blockSize(51_200))
        assertEquals(16_384, FftBins.blockSize(768_000))
    }

    @Test
    fun `a certain rate gives the effect's own bins up to half of it`() {
        assertEquals(FftBins(23.4375, 1_024), FftBins.of(certain48))
        assertEquals(FftBins(21.533203125, 1_024), FftBins.of(certain44))
        assertEquals(24_000f, FftBins.of(certain48).cutoffHz(1_024))
        assertEquals(22_050f, FftBins.of(certain44).cutoffHz(1_024))
    }

    @Test
    fun `no cutoff is above 24 kHz, as an effect can still be set up for 48 kHz`() {
        for (rate in listOf(88_200, 96_000, 192_000)) {
            val bins = FftBins.of(OutputRate(rate, isCertain = true))
            assertTrue("$rate Hz", bins.cutoffHz(bins.last) in 23_950f..24_000f)
        }
    }

    @Test
    fun `an edge ends the lower band with the last bin whose center is below it`() {
        val bins = FftBins.of(certain48)

        assertEquals(2, bins.lastUpTo(60.0))
        assertEquals(6, bins.lastUpTo(150.0))
        assertEquals(4, bins.lastUpTo(93.75))
        assertEquals(0, bins.lastUpTo(20.0))
        assertEquals(1_024, bins.lastUpTo(30_000.0))
    }

    @Test
    fun `the effect finds the same bin for every cutoff at a certain rate`() {
        for (rate in listOf(8_000, 16_000, 32_000, 44_100, 48_000, 88_200, 96_000, 192_000)) {
            val bins = FftBins.of(OutputRate(rate, isCertain = true))
            val found = engineBins((0..bins.last).map(bins::cutoffHz), rate)
            assertEquals("$rate Hz", (0..bins.last).map { it..it }, found)
        }
    }

    @Test
    fun `at an uncertain rate every bin exists at either rate, and none is above half of it`() {
        for (guess in listOf(guessed48, guessed44)) {
            val bins = FftBins.of(guess)
            for (actual in listOf(44_100, 48_000)) {
                val found = engineBins((0..bins.last).map(bins::cutoffHz), actual)
                assertTrue("$actual Hz", found.all { !it.isEmpty() })
                assertTrue("$actual Hz", found.last().last <= 1_024)
            }
        }
    }

    @Test
    fun `an uncertain rate moves an edge by less than a bin and a half, and never by the ratio of the rates`() {
        val bins = FftBins.of(guessed48)
        for (edgeHz in 100..20_000 step 7) {
            val cutoffHz = bins.cutoffHz(bins.lastUpTo(edgeHz.toDouble()))
            for (actual in listOf(44_100, 48_000)) {
                val widthHz = actual / 2_048.0
                val lastBin = engineBins(listOf(cutoffHz), actual).single().last
                val borderHz = (lastBin + 0.5) * widthHz
                assertEquals("$edgeHz Hz at $actual Hz", edgeHz.toDouble(), borderHz, 1.5 * widthHz)
            }
        }
    }

    @Test
    fun `bands spread over all bins, rising and as many as asked for`() {
        val bins = FftBins.of(certain48)
        for (count in listOf(1, 2, 10, 32, 64, 127, 1_024)) {
            val last = bins.spread(count)
            assertEquals(count, last.size)
            assertEquals(1_024, last.last())
            assertTrue("$count bands", last.first() >= 1 && last.zipWithNext().all { (a, b) -> a < b })
        }
        assertEquals(emptyList<Int>(), bins.spread(0))
        assertEquals("no more than there are bins", 1_024, bins.spread(5_000).size)
    }

    @Test
    fun `where bins allow it, bands are evenly spaced by ear`() {
        val last = FftBins.of(certain48).spread(POST_EQ_BANDS)
        val ratios = last.filter { it > 100 }.zipWithNext { a, b -> b.toDouble() / a }

        assertTrue("$ratios", ratios.all { it in 1.06..1.12 })
        assertEquals("one bin each up to about 200 Hz", (1..8).toList(), last.take(8))
    }

    @Test
    fun `a rate in the wrong unit is refused`() {
        assertThrows(IllegalArgumentException::class.java) { OutputRate(48_000_000, isCertain = true) }
        assertThrows(IllegalArgumentException::class.java) { OutputRate(0, isCertain = false) }
    }
}
