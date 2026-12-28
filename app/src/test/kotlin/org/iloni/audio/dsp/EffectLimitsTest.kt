package org.iloni.audio.dsp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EffectLimitsTest {
    private val effects = FakeEffects()

    @Test
    fun `a device that takes more is held to what the app uses, in one try`() {
        assertEquals(EffectLimits.FULL, findEffectLimits(effects))
        assertEquals(1, effects.silentSessions.size)
    }

    @Test
    fun `each stage's limit is found by itself`() {
        effects.limits = EffectLimits(preEqBands = 32, mbcBands = 5, postEqBands = 40)

        assertEquals(effects.limits, findEffectLimits(effects))
    }

    @Test
    fun `bands that are dropped without an error are noticed`() {
        effects.limits = EffectLimits(preEqBands = 32, mbcBands = 1, postEqBands = 64)
        effects.dropsBandsSilently = true

        assertEquals(effects.limits, findEffectLimits(effects))
    }

    @Test
    fun `a stage that does not work at all has a limit of 0`() {
        effects.limits = EffectLimits(preEqBands = 127, mbcBands = 0, postEqBands = 64)

        assertEquals(effects.limits, findEffectLimits(effects))
    }

    @Test
    fun `a limit on all stages together is respected`() {
        effects.mostBandsTogether = 100
        val limits = findEffectLimits(effects)!!

        assertTrue("$limits", limits.run { preEqBands + mbcBands + postEqBands } in 50..100)
        assertTrue("$limits", limits.run { minOf(preEqBands, mbcBands, postEqBands) } > 0)
    }

    @Test
    fun `a device that takes no effect now says nothing about bands`() {
        effects.refusesSilentSessions = true

        assertNull(findEffectLimits(effects))
    }

    @Test
    fun `every try is on a new session, never enabled, and released`() {
        effects.limits = EffectLimits(preEqBands = 32, mbcBands = 5, postEqBands = 40)
        findEffectLimits(effects)

        assertEquals(effects.silentSessions.size, effects.silentSessions.toSet().size)
        assertTrue(effects.created.all { it.isReleased && !it.isEnabled })
    }
}
