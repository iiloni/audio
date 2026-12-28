package org.iloni.audio.dsp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EffectLimitsTest {
    private val effects = FakeEffects()

    @Test
    fun `a device that takes more is held to what was measured, in one try`() {
        assertEquals(EffectLimits.MEASURED, findEffectLimits(effects))
        assertEquals(1, effects.silentSessions.size)
    }

    @Test
    fun `each stage's limit is found by itself`() {
        effects.limits = EffectLimits(preEqBands = 32, mbcBands = 5, postEqBands = 100)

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
        effects.limits = EffectLimits(preEqBands = 127, mbcBands = 0, postEqBands = 127)

        assertEquals(effects.limits, findEffectLimits(effects))
    }

    @Test
    fun `a device that takes no effect now says nothing about bands`() {
        effects.refusesSilentSessions = true

        assertNull(findEffectLimits(effects))
    }

    @Test
    fun `every try is on a new session, never enabled, and released`() {
        effects.limits = EffectLimits(preEqBands = 32, mbcBands = 5, postEqBands = 100)
        findEffectLimits(effects)

        assertEquals(effects.silentSessions.size, effects.silentSessions.toSet().size)
        assertTrue(effects.created.all { it.isReleased && !it.isEnabled })
    }
}
