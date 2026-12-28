package org.iloni.audio.dsp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EffectSystemTest {
    private val effects = FakeEffects()

    private fun holdGainAt(db: Float) {
        effects.clamp = { parameter ->
            if (parameter is EffectParameter.PreEqBand && parameter.band.gainDb < db) {
                parameter.copy(band = parameter.band.copy(gainDb = db))
            } else {
                parameter
            }
        }
    }

    @Test
    fun `a device that holds a gain at -200 dB runs AIDL effects`() {
        holdGainAt(-200f)

        assertEquals(EffectSystem.AIDL, findEffectSystem(effects))
    }

    @Test
    fun `a device that keeps any gain runs the older effects`() {
        assertEquals(EffectSystem.LEGACY, findEffectSystem(effects))
    }

    @Test
    fun `anything else is unknown`() {
        holdGainAt(-96f)
        assertNull(findEffectSystem(effects))

        effects.refusesSilentSessions = true
        assertNull(findEffectSystem(effects))
    }

    @Test
    fun `describing the device touches no player's effect and leaves nothing behind`() {
        val controller = EffectController(effects)
        controller.setSessions(setOf(7))
        controller.apply(ProcessingSettings())
        val before = effects.log.toList()
        effects.limits = EffectLimits(preEqBands = 128, mbcBands = 128, postEqBands = 128)

        assertEquals(DeviceEffects(EffectLimits.FULL, EffectSystem.LEGACY), controller.describeDevice())

        assertEquals(before, effects.log)
        assertEquals(listOf(7), effects.alive.map { it.sessionId })
        assertTrue(effects.created.filter { it.sessionId != 7 }.all { it.isReleased && !it.isEnabled })
    }

    @Test
    fun `a device can be described before any player has an effect`() {
        effects.limits = EffectLimits(preEqBands = 32, mbcBands = 5, postEqBands = 40)

        assertEquals(effects.limits, EffectController(effects).describeDevice().limits)
    }
}
