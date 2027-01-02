package org.iloni.swell.ui.tune

import org.iloni.swell.dsp.BandDynamicsSettings
import org.iloni.swell.dsp.DynamicsPreset
import org.iloni.swell.dsp.DynamicsRange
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
        assertEquals(200f to 600f, three.withLow(2, 200f).edges()[1])
        assertEquals(300f to 2_000f, three.withHigh(2, 2_000f).edges()[1])
    }

    @Test
    fun `an edge stops at the neighbor and at the end of the spectrum`() {
        assertEquals(150f to 600f, three.withLow(2, 40f).edges()[1])
        assertEquals(300f to 4_000f, three.withHigh(2, 9_000f).edges()[1])
        assertEquals(20f to 150f, three.withLow(1, 1f).edges()[0])
        assertEquals(4_000f to 20_000f, three.withHigh(3, 90_000f).edges()[2])
    }

    @Test
    fun `an edge leaves the range wide enough to do something and to be seen`() {
        val low = three.withLow(1, 149f).ranges[0]
        assertEquals(24f, low.highHz - low.lowHz, 0.01f)
        val high = three.withHigh(3, 4_001f).ranges[2]
        assertTrue(high.highHz / high.lowHz > 1.12f)
    }

    @Test
    fun `a whole range keeps its width by ear, and stops as one`() {
        assertEquals(600f to 1_200f, three.movedBy(2, 2f).edges()[1])
        assertEquals("just past the neighbor", 2_000f to 4_000f, three.movedBy(2, 8f).edges()[1])
        assertEquals(150f to 300f, three.movedBy(2, 0.4f).edges()[1])
    }

    private fun BandDynamicsSettings.numbers() = ranges.map { it.number }

    @Test
    fun `a range that is pushed far enough goes to the other side of its neighbor with all it has`() {
        val named =
            three
                .withName(
                    2,
                    "Snare",
                ).withDynamics(2) { it.copy(ratio = 7f) }
                .withDynamics(3) { it.copy(ratio = 9f) }
        val up = named.movedBy(2, 30f)

        assertEquals(listOf(1, 3, 2), up.numbers())
        assertEquals(9_000f to 18_000f, up.edges()[2])
        assertEquals(named.range(2)!!.copy(lowHz = 9_000f, highHz = 18_000f), up.range(2))
        assertEquals(named.range(3), up.range(3))
        assertEquals(listOf(2, 1, 3), named.movedBy(2, 0.01f).numbers())
        assertEquals("no further than the end", 20f to 40f, named.movedBy(2, 0.01f).edges()[0])
    }

    /** What a drag over these factors leads to, each from the start. */
    private fun BandDynamicsSettings.drag(
        number: Int,
        vararg factors: Float,
    ) = factors.runningFold(this) { now, factor -> movedBy(number, factor, now) }.drop(1)

    @Test
    fun `at the border a range stays on its side until the other is clearly closer`() {
        // Against the neighbor it is at 2 kHz, and behind it at 8 kHz: two octaves, with the middle at 4 kHz.
        val factors = floatArrayOf(12f, 13f, 14f, 18f, 14f, 13f, 12f, 11f, 10f)
        val sides = three.drag(2, *factors).map { it.numbers() == listOf(1, 3, 2) }

        assertEquals(listOf(false, false, false, true, true, true, true, true, false), sides)
        assertEquals(
            "a shaking finger",
            1,
            three
                .drag(2, 18f, 13f, 14f, 13f, 14f)
                .map { it.numbers() }
                .distinct()
                .size,
        )
        assertEquals("back again", three, three.drag(2, 18f, 5f, 1f).last())
    }

    @Test
    fun `a range without room behind its neighbor stops there, or goes on to where it fits`() {
        val noRoom = dynamicsOf(range(100, 400), range(1_000, 10_000))
        assertEquals(250f to 1_000f, noRoom.movedBy(1, 1_000f).edges()[0])
        assertNull(noRoom.movedPast(1, isUp = true))

        val further = dynamicsOf(range(100, 400), range(1_000, 2_000), range(3_000, 4_000))
        assertEquals(listOf(2, 3, 1), further.movedBy(1, 50f).numbers())
        assertEquals(4_000f to 16_000f, further.movedPast(1, isUp = true)!!.edges()[2])
    }

    @Test
    fun `a range too narrow for round edges can still be moved`() {
        val narrow = BandDynamicsSettings(ranges = listOf(DynamicsRange(5_000f, 5_010f)))
        val moved = narrow.movedBy(1, 2.011f).ranges.single()
        assertEquals(1.002f, moved.highHz / moved.lowHz, 1e-4f)
    }

    @Test
    fun `a range goes past its neighbor without a drag, and back`() {
        val up = three.movedPast(1, isUp = true)!!
        assertEquals(listOf(2, 1, 3), up.numbers())
        assertEquals(600f to 1_500f, up.edges()[1])
        assertEquals(listOf(1, 2, 3), up.movedPast(1, isUp = false)!!.numbers())
        assertNull("nothing is below it", three.movedPast(1, isUp = false))
        assertNull("nothing is above it", three.movedPast(3, isUp = true))
        assertNull(three.movedPast(4, isUp = true))
    }

    @Test
    fun `a name and the switch change nothing else`() {
        assertEquals("Kick", three.withName(1, "Kick").range(1)!!.name)
        assertEquals(three, three.withName(1, "Kick").withName(1, null))
        assertEquals(three, three.withRangeOn(1, false).withRangeOn(1, true))
        assertEquals(listOf(false, true, true), three.withRangeOn(1, false).ranges.map { it.isOn })
    }

    @Test
    fun `a new range gets a number that is free, and the others keep theirs`() {
        val added = three.without(2).withNewRange(EffectLimits.FULL)!!
        assertEquals(setOf(1, 2, 3), added.numbers().toSet())
        assertEquals(three.range(3), added.range(3))
    }

    @Test
    fun `whatever is dragged, ranges never overlap`() {
        val random = Random(7)
        var settings = three
        repeat(2_000) {
            val number = random.nextInt(1, 4)
            val hz = random.nextInt(1, 30_000).toFloat()
            // An overlap or a range the wrong way round would throw.
            settings =
                when (random.nextInt(3)) {
                    0 -> settings.withLow(number, hz)
                    1 -> settings.withHigh(number, hz)
                    else -> settings.movedBy(number, hz / 1_000)
                }
        }
        assertEquals(setOf(1, 2, 3), settings.ranges.map { it.number }.toSet())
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
        assertEquals(three, three.withLow(4, 30f))
        assertEquals(three, three.withHigh(4, 30f))
        assertEquals(three, three.movedBy(4, 2f))
        assertEquals(three, three.withDynamics(4) { it.copy(ratio = 2f) })
        assertEquals(three, three.without(4))
    }
}
