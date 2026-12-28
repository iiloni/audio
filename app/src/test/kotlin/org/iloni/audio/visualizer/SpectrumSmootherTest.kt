package org.iloni.audio.visualizer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpectrumSmootherTest {
    private val smoother = SpectrumSmoother()
    private val tone = powersOf(tone(1_000.0, -10.0))
    private val nothing = powersOf(silence)
    private val point = SpectrumPoints.nearest(1_000.0)

    private fun run(
        powers: BinPowers,
        ms: Int,
    ): SmoothSpectrum {
        var last: SmoothSpectrum? = null
        repeat(ms / STEP_MS) { last = smoother.add(powers, STEP_MS.toDouble()) }
        return last!!
    }

    @Test
    fun `points go from 20 Hz to 20 kHz and rise evenly by ear`() {
        val hz = SpectrumPoints.frequenciesHz

        assertEquals(20.0, hz.first(), 1e-6)
        assertEquals(20_000.0, hz.last(), 1e-6)
        assertEquals(hz[1] / hz[0], hz[100] / hz[99], 1e-9)
        assertEquals(1_000.0, hz[point], 30.0)
    }

    @Test
    fun `a sound shows its level within a few frames`() {
        assertEquals(-13f, run(tone, 100).levelsDb[point], 1f)
    }

    @Test
    fun `a level falls evenly and not at once`() {
        run(tone, 200)
        val levels = List(3) { run(nothing, 200).levelsDb[point] }

        assertTrue("$levels", levels[0] in -22f..-16f)
        assertEquals(levels[0] - levels[1], levels[1] - levels[2], 0.5f)
    }

    @Test
    fun `a peak is held for a second and then falls more slowly than the level`() {
        val top = run(tone, 200).peaksDb[point]

        assertEquals(top, run(nothing, 900).peaksDb[point], 0.01f)
        val later = run(nothing, 1_100)
        assertEquals(top - 14, later.peaksDb[point], 1f)
        assertTrue(later.levelsDb[point] < later.peaksDb[point] - 20)
    }

    @Test
    fun `a peak is never below the level`() {
        run(tone, 200)
        run(nothing, 3_000)
        val again = run(tone, 200)

        again.levelsDb.zip(again.peaksDb).forEach { (level, peak) -> assertTrue(peak >= level) }
    }

    @Test
    fun `it comes to rest only when the peaks are gone too`() {
        assertTrue(smoother.isAtRest)
        run(tone, 200)
        run(nothing, 2_000)
        assertTrue(!smoother.isAtRest)
        run(nothing, 6_000)
        assertTrue(smoother.isAtRest)
    }

    @Test
    fun `the pace does not depend on how often a capture comes`() {
        run(tone, 200)
        val often = run(nothing, 300).levelsDb[point]
        val rarely =
            SpectrumSmoother().let {
                it.add(tone, 200.0)
                it.add(nothing, 300.0).levelsDb[point]
            }

        assertEquals(often, rarely, 0.1f)
    }

    private companion object {
        const val STEP_MS = 20
    }
}
