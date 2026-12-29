package org.iloni.swell.visualizer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GlidingLevelsTest {
    private val levels = GlidingLevels()

    private fun at(db: Float) = levels.jumpTo(floatArrayOf(db))

    private fun aimAt(db: Float) = levels.aimAt(floatArrayOf(db))

    private fun after(ms: Double): Float {
        levels.advance(ms)
        return levels.shownDb.single()
    }

    @Test
    fun `it goes up quickly and down gently, and never past its goal`() {
        at(-40f)
        aimAt(-20f)
        val up = List(4) { after(PICTURE_MS) }
        assertTrue("$up", up[0] in -30f..-25f && up[3] in -20.5f..-20f)
        assertEquals(up.sorted(), up)

        at(-20f)
        aimAt(-40f)
        val down = List(4) { after(PICTURE_MS) }
        assertTrue("$down", down[0] in -26f..-23f && down[3] in -36f..-32f)
        assertEquals(down.sortedDescending(), down)
    }

    @Test
    fun `it arrives, and says so`() {
        at(-40f)
        aimAt(-20f)
        assertTrue(levels.advance(PICTURE_MS))
        var pictures = 0
        while (levels.advance(PICTURE_MS)) pictures++

        assertTrue("$pictures", pictures < 10)
        assertEquals(-20f, levels.shownDb.single(), 0f)
        assertFalse(levels.advance(PICTURE_MS))
    }

    @Test
    fun `a rise that the next capture ends early still counts in full`() {
        at(-60f)
        aimAt(-10f)
        after(PICTURE_MS)
        aimAt(-11f)

        assertTrue(after(PICTURE_MS) in -10.5f..-10f)
    }

    @Test
    fun `sound after silence is seen with the first picture`() {
        at(SILENCE_DB)
        aimAt(-10f)

        assertTrue(after(PICTURE_MS) > -45f)
    }

    @Test
    fun `what is too low to be seen does not move`() {
        at(-95f)
        aimAt(SILENCE_DB)

        assertFalse(levels.advance(PICTURE_MS))
    }

    @Test
    fun `a change of gain is there at once, also on the way`() {
        at(-40f)
        aimAt(-20f)
        val before = after(PICTURE_MS)
        levels.shiftTo(floatArrayOf(-14f))

        assertEquals(before + 6, levels.shownDb.single(), 0.01f)
    }

    private companion object {
        const val PICTURE_MS = 1_000 / 120.0
    }
}
