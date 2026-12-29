package org.iloni.swell.ui.tune

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class ValueSpecTest {
    private val all =
        with(ValueSpec) {
            listOf(
                Strength,
                EqBand,
                BassCutoff,
                BassGain,
                Edge,
                Threshold,
                Ratio,
                Attack,
                Release,
                Knee,
                RangeGain,
                SafetyMargin,
                ManualHeadroom,
                Balance,
            )
        }

    @Test
    fun `both ends of a slider are the ends of the range`() =
        all.forEach {
            assertEquals("$it", it.range.start, it.valueAt(0f))
            assertEquals("$it", it.range.endInclusive, it.valueAt(1f))
            assertEquals("$it", 0f, it.fractionOf(it.range.start), 0f)
            assertEquals("$it", 1f, it.fractionOf(it.range.endInclusive), 1e-6f)
        }

    @Test
    fun `a slider rises evenly and stays where a value was put`() =
        all.forEach { spec ->
            val values = List(201) { spec.valueAt(it / 200f) }
            assertTrue("$spec", values.zipWithNext().all { (a, b) -> a <= b })
            values.forEach { assertEquals("$spec", it, spec.valueAt(spec.fractionOf(it)), it * 1e-4f + 1e-4f) }
        }

    @Test
    fun `every step of a screen reader changes the value until the end`() =
        all.forEach { spec ->
            for (isUp in listOf(true, false)) {
                val (from, to) =
                    if (isUp) {
                        spec.range.start to spec.range.endInclusive
                    } else {
                        spec.range.endInclusive to
                            spec.range.start
                    }
                var value = from
                var steps = 0
                while (value != to) {
                    val next = spec.next(value, isUp)
                    assertTrue("$spec: $value to $next", if (isUp) next > value else next < value)
                    value = next
                    steps++
                }
                assertTrue("$spec: $steps", steps in 10..240)
            }
        }

    @Test
    fun `a step of a frequency is round, too small to miss a place by ear, and undone by one back`() {
        assertEquals(105f, ValueSpec.Edge.next(100f, isUp = true))
        assertEquals(98f, ValueSpec.Edge.next(100f, isUp = false))
        assertEquals(1_050f, ValueSpec.Edge.next(1_013f, isUp = true))
        assertEquals(1_000f, ValueSpec.Edge.next(1_013f, isUp = false))
        for (spec in listOf(ValueSpec.Edge, ValueSpec.BassCutoff)) {
            generateSequence(spec.range.start) { spec.next(it, isUp = true).takeIf { next -> next != it } }
                .zipWithNext()
                .forEach { (from, to) ->
                    // A semitone is 5.9 percent.
                    assertTrue("$from to $to", to / from <= 1.0501f)
                    assertEquals("back from $to", from, spec.next(to, isUp = false))
                }
        }
    }

    @Test
    fun `values are round`() {
        assertEquals(1_000f, ValueSpec.Edge.valueAt(ValueSpec.Edge.fractionOf(1_013f)))
        assertEquals(63f, ValueSpec.Edge.valueAt(ValueSpec.Edge.fractionOf(63.3f)))
        assertEquals(3.5f, ValueSpec.EqBand.valueAt(ValueSpec.EqBand.fractionOf(3.6f)))
        assertEquals(1.5f, ValueSpec.Ratio.valueAt(ValueSpec.Ratio.fractionOf(1.52f)))
    }

    @Test
    fun `a typed value is taken as people write it`() {
        assertEquals(3.3f, ValueSpec.EqBand.parse(" 3,3 "))
        assertEquals(-3.3f, ValueSpec.EqBand.parse("\u22123.31"))
        assertEquals(1_234f, ValueSpec.Edge.parse("1234.4"))
        // A threshold is never above 0.
        assertEquals(-18f, ValueSpec.Threshold.parse("18"))
        assertEquals(0f, ValueSpec.Threshold.parse("0"))
    }

    @Test
    fun `nonsense and values out of range are refused`() =
        listOf("", "-", "abc", "12.5", "-13", "NaN", "1e9").forEach { assertNull(it, ValueSpec.EqBand.parse(it)) }

    @Test
    fun `a number that is shown can be read back`() =
        all.forEach { spec ->
            // The last four have digits of their own, and some have invisible marks at their minus.
            for (locale in listOf(
                "en-US",
                "de-DE",
                "sv-SE",
                "ar-EG",
                "fa-IR",
                "bn-BD",
                "mr-IN",
            ).map(Locale::forLanguageTag)) {
                listOf(0f, 0.3f, 0.5f, 1f).map(spec::valueAt).forEach { value ->
                    val back = spec.parse(spec.unit.number(value, locale))
                    assertEquals("$spec: $value in $locale", value, back!!, 0.051f)
                }
            }
        }

    @Test
    fun `a drag comes back to a start that is less round than its steps`() {
        assertEquals(3.3f, ValueSpec.EqBand.roundInDrag(3.4f, start = 3.3f))
        assertEquals(4f, ValueSpec.EqBand.roundInDrag(3.8f, start = 3.3f))
        assertEquals(3f, ValueSpec.EqBand.roundInDrag(3.1f, start = 3.3f))
    }

    @Test
    fun `only gains have a plus, and zero has no sign`() {
        assertEquals("+3.5", ValueUnit.Gain.number(3.5f, Locale.US))
        assertEquals("0.0", ValueUnit.Gain.number(-0.01f, Locale.US))
        assertEquals("0.0", ValueUnit.Level.number(-0.04f, Locale.US))
        assertEquals("-18,0", ValueUnit.Level.number(-18f, Locale.GERMANY))
    }
}
