package org.iloni.swell.visualizer

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StageLevelsTest {
    private fun frameOf(
        waveform: ByteArray,
        tap: SpectrumTap = SpectrumTap.Player,
        atMs: Long = 0,
    ) = SpectrumFrame(
        SpectrumSmoother().add(powersOf(waveform), 2_000.0),
        tap,
        SpectrumScaling.AsPlayed,
        capturedAtMs = atMs,
    )

    private fun StageLevels.parts(frame: SpectrumFrame): List<Float> =
        of(frame).mapIndexed { index, db -> StageRange.entries[index].part(db) }

    @Test
    fun `silence is 0 in every range, wherever it is captured`() {
        SpectrumTap.entries.forEach { tap ->
            assertEquals("$tap", listOf(0f, 0f, 0f), StageLevels().parts(frameOf(silence, tap)))
        }
        assertArrayEquals(StageLevels.SILENCE, StageLevels().of(frameOf(silence)), 0f)
    }

    @Test
    fun `a tone at full scale fills its own range and no other`() {
        listOf(60.0, 1_000.0, 8_000.0).forEachIndexed { index, hz ->
            val parts = StageLevels().parts(frameOf(tone(hz, 0.0)))
            assertEquals("$hz Hz: $parts", 1f, parts[index], 0f)
            assertTrue("$hz Hz: $parts", parts.filterIndexed { range, _ -> range != index }.all { it < 0.1f })
        }
    }

    @Test
    fun `nothing is above 1, not even noise at full scale`() {
        val parts = StageLevels().parts(frameOf(wave { if (it * 7_919 % 13 < 6) 1.0 else -1.0 }, SpectrumTap.Output))

        assertTrue("$parts", parts.all { it in 0f..1f })
    }

    @Test
    fun `a player's sound is shown as loud as it is`() {
        val levels = StageLevels()
        val loud = levels.parts(frameOf(tone(1_000.0, -12.0)))[1]
        val quiet = levels.parts(frameOf(tone(1_000.0, -32.0)))[1]

        assertEquals(20 / 34f, loud - quiet, 0.02f)
    }

    @Test
    fun `what follows the volume looks the same when that is low`() {
        listOf(SpectrumTap.Output, SpectrumTap.MixBeforeEffect).forEach { tap ->
            val atFull = StageLevels().parts(frameOf(tone(1_000.0, -10.0), tap))[1]
            val atLow = StageLevels().parts(frameOf(tone(1_000.0, -28.0), tap))[1]

            assertEquals("$tap", atFull, atLow, 0.03f)
            assertTrue("$tap $atFull", atFull > 0.8f)
        }
    }

    @Test
    fun `a quiet moment of it stays quiet`() {
        val levels = StageLevels()
        val loud = levels.parts(frameOf(tone(1_000.0, -20.0), SpectrumTap.Output, atMs = 0))[1]
        val quiet = levels.parts(frameOf(tone(1_000.0, -35.0), SpectrumTap.Output, atMs = 500))[1]

        assertTrue("$loud $quiet", quiet < loud - 0.35f)
    }
}
