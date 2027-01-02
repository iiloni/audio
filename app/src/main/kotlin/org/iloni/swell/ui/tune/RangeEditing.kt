package org.iloni.swell.ui.tune

import org.iloni.swell.dsp.BandDynamicsSettings
import org.iloni.swell.dsp.DynamicsPreset
import org.iloni.swell.dsp.DynamicsRange
import org.iloni.swell.dsp.EffectLimits
import org.iloni.swell.dsp.RangeDynamics
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/*
 * Changes to the ranges of Band Dynamics, each known by its number. An edge stops at the neighbors and at the ends of the
 * spectrum, and a whole range can also go past others to where it fits, so none of these can make two overlap. A range that
 * is gone by now is left alone.
 */

/** Moves the lower edge of a range as far as it can go towards [lowHz]. */
fun BandDynamicsSettings.withLow(
    number: Int,
    lowHz: Float,
): BandDynamicsSettings =
    changed(number) { range ->
        val floorHz = gapsAround(range)[ranges.indexOf(range)].start
        range.copy(lowHz = lowHz.coerceAtMost(highestLow(range.highHz)).coerceAtLeast(floorHz))
    }

/** Moves the upper edge of a range as far as it can go towards [highHz]. */
fun BandDynamicsSettings.withHigh(
    number: Int,
    highHz: Float,
): BandDynamicsSettings =
    changed(number) { range ->
        val ceilingHz = gapsAround(range)[ranges.indexOf(range)].endInclusive
        range.copy(highHz = highHz.coerceAtLeast(lowestHigh(range.lowHz)).coerceAtMost(ceilingHz))
    }

/**
 * Moves a whole range by [factor], and keeps its width by ear. It stops at a neighbor, and goes to the other side once that is
 * clearly closer to where it is wanted. A gap that it does not fit into is passed over.
 *
 * In a drag this is what it began with, and [now] what it has come to: back at the border, the range stays on the side it is
 * on until the other is clearly closer again.
 */
fun BandDynamicsSettings.movedBy(
    number: Int,
    factor: Float,
    now: BandDynamicsSettings = this,
): BandDynamicsSettings {
    val range = range(number) ?: return this
    val gaps = gapsAround(range)
    val highestLowHz = DynamicsRange.EDGE_RANGE_HZ.endInclusive / range.widthRatio
    val wantedHz = (range.lowHz * factor).coerceAtMost(highestLowHz).coerceAtLeast(DynamicsRange.EDGE_RANGE_HZ.start)

    fun distance(gap: Int) = abs(ln(gaps[gap].lowFor(range, wantedHz) / wantedHz))

    val home = ranges.indexOf(range)
    val current = now.ranges.indexOfFirst { it.number == number }.takeIf { it in gaps.indices } ?: home
    val closest = gaps.indices.filter { it == home || gaps[it].hasRoomFor(range) }.minBy(::distance)
    val gap = if (distance(closest) < CLEARLY_CLOSER * distance(current)) closest else current
    return with(range.placedIn(gaps[gap], wantedHz))
}

/** With a range on the other side of its next neighbor up or down that has room there. Null if there is none. */
fun BandDynamicsSettings.movedPast(
    number: Int,
    isUp: Boolean,
): BandDynamicsSettings? {
    val range = range(number) ?: return null
    val gaps = gapsAround(range)
    val home = ranges.indexOf(range)
    val beyond = if (isUp) home + 1..gaps.lastIndex else home - 1 downTo 0
    val gap = beyond.firstOrNull { gaps[it].hasRoomFor(range) } ?: return null
    return with(range.placedIn(gaps[gap], range.lowHz))
}

/** Without a [name] the range goes by its number. */
fun BandDynamicsSettings.withName(
    number: Int,
    name: String?,
): BandDynamicsSettings = changed(number) { it.copy(name = name) }

fun BandDynamicsSettings.withRangeOn(
    number: Int,
    isOn: Boolean,
): BandDynamicsSettings = changed(number) { it.copy(isOn = isOn) }

fun BandDynamicsSettings.withDynamics(
    number: Int,
    change: (RangeDynamics) -> RangeDynamics,
): BandDynamicsSettings = changed(number) { it.copy(dynamics = change(it.dynamics)) }

/** A threshold that the user has moved stays, as it is set for the music and not for the preset. */
fun RangeDynamics.withPreset(preset: DynamicsPreset): RangeDynamics {
    val isUntouched = this.preset?.dynamics?.thresholdDb == thresholdDb
    return if (isUntouched) preset.dynamics else preset.dynamics.copy(thresholdDb = thresholdDb)
}

fun BandDynamicsSettings.without(number: Int): BandDynamicsSettings =
    copy(ranges = ranges.filter { it.number != number })

fun BandDynamicsSettings.range(number: Int): DynamicsRange? = ranges.find { it.number == number }

/**
 * With a new range where there is most room for it: in the bass at first. It has the lowest number that is free. Null if there
 * is no room, or no bands for it.
 */
fun BandDynamicsSettings.withNewRange(limits: EffectLimits): BandDynamicsSettings? {
    // Each range needs a band, and one more on either side.
    if (2 * (ranges.size + 1) + 1 > limits.mbcBands) return null
    val free = generateSequence(1) { it + 1 }.first { range(it) == null }
    val new = newRange()?.copy(number = free) ?: return null
    return copy(ranges = (ranges + new).sortedBy { it.lowHz })
}

private fun BandDynamicsSettings.newRange(): DynamicsRange? {
    if (ranges.none { it.lowHz < FIRST_RANGE.highHz && it.highHz > FIRST_RANGE.lowHz }) return FIRST_RANGE
    val edges =
        listOf(DynamicsRange.EDGE_RANGE_HZ.start) +
            ranges.flatMap { listOf(it.lowHz, it.highHz) } +
            DynamicsRange.EDGE_RANGE_HZ.endInclusive
    val (lowHz, highHz) = edges.chunked(2) { (low, high) -> low to high }.maxBy { (low, high) -> high / low }
    if (highHz < lowestHigh(lowHz)) return null
    // An octave, or what there is, in the middle of the gap.
    val middleHz = sqrt(lowHz * highHz)
    val halfWidth = min(sqrt(2f), sqrt(highHz / lowHz))
    return DynamicsRange(max(lowHz, middleHz / halfWidth), min(highHz, middleHz * halfWidth))
}

private fun BandDynamicsSettings.changed(
    number: Int,
    change: (DynamicsRange) -> DynamicsRange,
) = range(number)?.let { with(change(it)) } ?: this

/** With [range] in place of the one that has its number, and in its place in the order. */
private fun BandDynamicsSettings.with(range: DynamicsRange) =
    copy(ranges = (ranges.filter { it.number != range.number } + range).sortedBy { it.lowHz })

/** Where there would be room without [range]: below the first of the others, between each two, and above the last. */
private fun BandDynamicsSettings.gapsAround(range: DynamicsRange): List<ClosedFloatingPointRange<Float>> {
    val others = ranges - range
    val floors = listOf(DynamicsRange.EDGE_RANGE_HZ.start) + others.map { it.highHz }
    val ceilings = others.map { it.lowHz } + DynamicsRange.EDGE_RANGE_HZ.endInclusive
    return floors.zip(ceilings) { floor, ceiling -> floor..ceiling }
}

private val DynamicsRange.widthRatio get() = highHz / lowHz

/** Also where only rounding is missing. */
private fun ClosedFloatingPointRange<Float>.hasRoomFor(range: DynamicsRange) =
    endInclusive / start >= range.widthRatio * (1 - TINY)

/** The lower edge that [range] gets in this gap if it is wanted at [wantedHz]. */
private fun ClosedFloatingPointRange<Float>.lowFor(
    range: DynamicsRange,
    wantedHz: Float,
) = wantedHz.coerceAtMost(endInclusive / range.widthRatio).coerceAtLeast(start)

private fun DynamicsRange.placedIn(
    gap: ClosedFloatingPointRange<Float>,
    wantedHz: Float,
): DynamicsRange {
    val exactHz = gap.lowFor(this, wantedHz)
    // Rounding can put an edge past a neighbor's.
    val roundLowHz = max(ValueSpec.Edge.round(exactHz), gap.start)
    val roundHighHz = min(ValueSpec.Edge.round(exactHz * widthRatio), gap.endInclusive)
    // A backup can have a range so narrow that both edges round to the same.
    if (roundLowHz < roundHighHz) return copy(lowHz = roundLowHz, highHz = roundHighHz)
    return copy(lowHz = exactHz, highHz = min(exactHz * widthRatio, gap.endInclusive))
}

private fun lowestHigh(lowHz: Float) = max(lowHz + NARROWEST_HZ, lowHz * NARROWEST_RATIO)

private fun highestLow(highHz: Float) = min(highHz - NARROWEST_HZ, highHz / NARROWEST_RATIO)

/** The other side of a neighbor has to be less than half as far away, so the way back is longer by a third of the way. */
private const val CLEARLY_CLOSER = 0.5f

private const val TINY = 1e-4f

private val FIRST_RANGE = DynamicsRange(60f, 150f)

/** About one step of the effect at 48 kHz. Whatever is narrower would do the same. */
private const val NARROWEST_HZ = 24f

/** A sixth of an octave, so that both edges of a range can be told apart in the graph. */
private val NARROWEST_RATIO = 2f.pow(1 / 6f)
