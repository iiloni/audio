package org.iloni.swell.ui.tune

import org.iloni.swell.dsp.BandDynamicsSettings
import org.iloni.swell.dsp.DynamicsPreset
import org.iloni.swell.dsp.EffectLimits
import org.iloni.swell.dsp.dynamicsOf
import org.iloni.swell.dsp.range
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class RangeEditingTest {
    private val three = dynamicsOf(range(60, 150), range(300, 600), range(4_000, 8_000))

    private fun BandDynamicsSettings.edges() = ranges.map { it.lowHz to it.highHz }

    @Test
    fun `an edge goes where it is dragged`() {
        assertEquals(200f to 600f, three.withLow(1, 200f).edges()[1])
        assertEquals(300f to 2_000f, three.withHigh(1, 2_000f).edges()[1])
    }

    @Test
    fun `an edge stops at the neighbor and at the end of the spectrum`() {
        assertEquals(150f to 600f, three.withLow(1, 40f).edges()[1])
        assertEquals(300f to 4_000f, three.withHigh(1, 9_000f).edges()[1])
        assertEquals(20f to 150f, three.withLow(0, 1f).edges()[0])
        assertEquals(4_000f to 20_000f, three.withHigh(2, 90_000f).edges()[2])
    }

    @Test
    fun `an edge leaves the range wide enough to do something and to be seen`() {
        val low = three.withLow(0, 149f).ranges[0]
        assertEquals(24f, low.highHz - low.lowHz, 0.01f)
        val high = three.withHigh(2, 4_001f).ranges[2]
        assertTrue(high.highHz / high.lowHz > 1.12f)
    }

    @Test
    fun `a whole range keeps its width by ear, and stops as one`() {
        assertEquals(600f to 1_200f, three.movedBy(1, 2f).edges()[1])
        assertEquals(2_000f to 4_000f, three.movedBy(1, 100f).edges()[1])
        assertEquals(150f to 300f, three.movedBy(1, 0.01f).edges()[1])
    }

    @Test
    fun `whatever is dragged, ranges never overlap`() {
        val random = Random(7)
        var settings = three
        repeat(2_000) {
            val index = random.nextInt(3)
            val hz = random.nextInt(1, 30_000).toFloat()
            // An overlap or a range the wrong way round would throw.
            settings =
                when (random.nextInt(3)) {
                    0 -> settings.withLow(index, hz)
                    1 -> settings.withHigh(index, hz)
                    else -> settings.movedBy(index, hz / 1_000)
                }
        }
        assertEquals(3, settings.ranges.size)
    }

    @Test
    fun `the first range is in the bass, and the next are where there is most room`() {
        val one = BandDynamicsSettings().withNewRange(EffectLimits.FULL)!!
        assertEquals(listOf(60f to 150f), one.edges())

        val two = one.withNewRange(EffectLimits.FULL)!!
        val (lowHz, highHz) = two.edges()[1]
        assertTrue("$lowHz to $highHz", lowHz in 1_100f..1_300f && highHz in 2_300f..2_600f)
    }

    @Test
    fun `ranges can be added until there is no room, by the device or in the spectrum`() {
        val few = EffectLimits.FULL.copy(mbcBands = 5)
        val two = generateSequence(BandDynamicsSettings()) { it.withNewRange(few) }.last()
        assertEquals(2, two.ranges.size)
        assertNull(BandDynamicsSettings().withNewRange(EffectLimits.FULL.copy(mbcBands = 0)))

        val full = dynamicsOf(range(20, 1_000), range(1_000, 20_000))
        assertNull(full.withNewRange(EffectLimits.FULL))
    }

    @Test
    fun `a preset brings its own threshold only until the user has set one`() {
        val untouched = DynamicsPreset.SOFT_LIMITER.dynamics
        assertEquals(DynamicsPreset.BASS_RUMBLE.dynamics, untouched.withPreset(DynamicsPreset.BASS_RUMBLE))

        val set = untouched.copy(thresholdDb = -11f).withPreset(DynamicsPreset.BASS_RUMBLE)
        assertEquals(-11f, set.thresholdDb)
        assertEquals(DynamicsPreset.BASS_RUMBLE, set.preset)
    }

    @Test
    fun `a range that is gone is left alone`() {
        assertEquals(three, three.withLow(3, 30f))
        assertEquals(three, three.withHigh(3, 30f))
        assertEquals(three, three.movedBy(3, 2f))
        assertEquals(three, three.withDynamics(3) { it.copy(ratio = 2f) })
        assertEquals(three, three.without(3))
    }
}
