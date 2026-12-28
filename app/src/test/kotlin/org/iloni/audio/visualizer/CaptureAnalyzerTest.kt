package org.iloni.audio.visualizer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class CaptureAnalyzerTest {
    /** Between the frequencies that an octave around [hz] has. */
    private fun octaveDb(
        waveform: ByteArray,
        hz: Double,
    ) = powersOf(waveform).levelDb(hz / 1.42, hz * 1.42)

    @Test
    fun `a tone reads its RMS level, as the thresholds go by`() {
        // docs/dsp-reference.md, "MBC": a sine at a peak of -24 dBFS reads -27.
        for (hz in listOf(200.0, 1_000.0, 8_000.0)) {
            // An octave in the bass is only a few bins wide, and a little of the tone is outside it.
            assertEquals(-27f, octaveDb(tone(hz, -24.0), hz), 0.3f)
        }
    }

    @Test
    fun `loud tones keep their differences, which getFft loses`() {
        val levels = listOf(0.0, -3.0, -6.0, -12.0, -18.0).map { octaveDb(tone(1_000.0, it), 1_000.0) }

        listOf(
            -3f,
            -6f,
            -9f,
            -15f,
            -21f,
        ).zip(levels).forEach { (expected, level) -> assertEquals(expected, level, 0.2f) }
    }

    @Test
    fun `a tone reads the same between two bins as on one, at every phase`() {
        for (bin in listOf(21.0, 21.25, 21.5)) {
            for (phase in listOf(0.0, 1.0, 2.0)) {
                assertEquals(-13f, octaveDb(tone(bin * BIN_HZ, -10.0, phase), bin * BIN_HZ), 0.2f)
            }
        }
    }

    @Test
    fun `a tone stays out of the other octaves`() {
        val powers = powersOf(tone(1_000.0, 0.0))

        assertTrue(powers.levelDb(100.0, 200.0) < -45)
        assertTrue(powers.levelDb(4_000.0, 8_000.0) < -45)
    }

    @Test
    fun `two halves of a range add up to all of it`() {
        val random = Random(1)
        val powers = powersOf(wave { random.nextDouble(-0.5, 0.5) })

        val halves = listOf(1_000.0 to 1_700.0, 1_700.0 to 2_400.0).map { (low, high) -> powers.levelDb(low, high) }
        assertEquals(sumDb(halves), powers.levelDb(1_000.0, 2_400.0), 0.01f)
    }

    @Test
    fun `the gain in front of a range counts for each frequency`() {
        val powers = powersOf(tone(1_000.0, -20.0))

        assertEquals(-29f, powers.levelDb(700.0, 1_400.0) { hz -> if (hz < 3_000) -6f else 30f }, 0.2f)
    }

    @Test
    fun `ranges narrower than a bin have a level too`() {
        val powers = powersOf(tone(2 * BIN_HZ, -10.0))

        assertEquals(-13f, powers.levelDb(1.99 * BIN_HZ, 2.01 * BIN_HZ), 0.2f)
        // Below the first bin with sound in it, and above the last.
        assertTrue(powers.levelDb(5.0, 6.0).isFinite())
        assertTrue(powers.levelDb(23_990.0, 30_000.0).isFinite())
    }

    @Test
    fun `silence is the lowest level, and a constant offset is no sound`() {
        assertEquals(SILENCE_DB, powersOf(silence).levelDb(20.0, 20_000.0))
        assertEquals(SILENCE_DB, powersOf(wave { 0.25 }).levelDb(20.0, 20_000.0), 1f)
    }

    @Test
    fun `the last of the 8 bits alone is silence`() {
        assertTrue(isSilent(silence))
        assertTrue(isSilent(wave { if (it % 2 == 0) 1 / 127.5 else 0.0 }))
        assertFalse(isSilent(tone(100.0, -30.0)))
    }

    private fun sumDb(levels: List<Float>) = (10 * Math.log10(levels.sumOf { Math.pow(10.0, it / 10.0) })).toFloat()
}
