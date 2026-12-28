package org.iloni.audio.ui.tune

import org.iloni.audio.dsp.BandDynamicsSettings
import org.iloni.audio.dsp.DynamicsPreset
import org.iloni.audio.dsp.DynamicsRange
import org.iloni.audio.dsp.EffectLimits
import org.iloni.audio.dsp.RangeDynamics
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/*
 * Changes to the ranges of Band Dynamics. A range stops at its neighbors and at the ends of the spectrum, so none of these
 * can make two overlap. One that is gone by now is left alone.
 */

/** Moves the lower edge of a range as far as it can go towards [lowHz]. */
fun BandDynamicsSettings.withLow(
    index: Int,
    lowHz: Float,
): BandDynamicsSettings {
    val range = ranges.getOrNull(index) ?: return this
    val floor = floorHz(index)
    return with(index, range.copy(lowHz = lowHz.coerceAtMost(highestLow(range.highHz)).coerceAtLeast(floor)))
}

/** Moves the upper edge of a range as far as it can go towards [highHz]. */
fun BandDynamicsSettings.withHigh(
    index: Int,
    highHz: Float,
): BandDynamicsSettings {
    val range = ranges.getOrNull(index) ?: return this
    val ceiling = ceilingHz(index)
    return with(index, range.copy(highHz = highHz.coerceAtLeast(lowestHigh(range.lowHz)).coerceAtMost(ceiling)))
}

/** Moves a whole range by [factor], and keeps its width by ear. */
fun BandDynamicsSettings.movedBy(
    index: Int,
    factor: Float,
): BandDynamicsSettings {
    val range = ranges.getOrNull(index) ?: return this
    val possible = factor.coerceAtMost(ceilingHz(index) / range.highHz).coerceAtLeast(floorHz(index) / range.lowHz)
    // Rounding can put an edge past a neighbor's.
    val lowHz = max(ValueSpec.Edge.round(range.lowHz * possible), floorHz(index))
    val highHz = min(ValueSpec.Edge.round(range.highHz * possible), ceilingHz(index))
    return with(index, range.copy(lowHz = lowHz, highHz = highHz))
}

fun BandDynamicsSettings.withDynamics(
    index: Int,
    change: (RangeDynamics) -> RangeDynamics,
): BandDynamicsSettings {
    val range = ranges.getOrNull(index) ?: return this
    return with(index, range.copy(dynamics = change(range.dynamics)))
}

/** A threshold that the user has moved stays, as it is set for the music and not for the preset. */
fun RangeDynamics.withPreset(preset: DynamicsPreset): RangeDynamics {
    val isUntouched = this.preset?.dynamics?.thresholdDb == thresholdDb
    return if (isUntouched) preset.dynamics else preset.dynamics.copy(thresholdDb = thresholdDb)
}

fun BandDynamicsSettings.without(index: Int): BandDynamicsSettings =
    copy(ranges = ranges.filterIndexed { i, _ -> i != index })

/** With a new range where there is most room for it: in the bass at first. Null if there is none, or no bands for it. */
fun BandDynamicsSettings.withNewRange(limits: EffectLimits): BandDynamicsSettings? {
    // Each range needs a band, and one more on either side.
    if (2 * (ranges.size + 1) + 1 > limits.mbcBands) return null
    val new = newRange() ?: return null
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

private fun BandDynamicsSettings.with(
    index: Int,
    range: DynamicsRange,
) = copy(ranges = ranges.mapIndexed { i, old -> if (i == index) range else old })

private fun BandDynamicsSettings.floorHz(index: Int) =
    if (index == 0) DynamicsRange.EDGE_RANGE_HZ.start else ranges[index - 1].highHz

private fun BandDynamicsSettings.ceilingHz(index: Int) =
    if (index == ranges.lastIndex) DynamicsRange.EDGE_RANGE_HZ.endInclusive else ranges[index + 1].lowHz

private fun lowestHigh(lowHz: Float) = max(lowHz + NARROWEST_HZ, lowHz * NARROWEST_RATIO)

private fun highestLow(highHz: Float) = min(highHz - NARROWEST_HZ, highHz / NARROWEST_RATIO)

private val FIRST_RANGE = DynamicsRange(60f, 150f)

/** About one step of the effect at 48 kHz. Whatever is narrower would do the same. */
private const val NARROWEST_HZ = 24f

/** A sixth of an octave, so that both edges of a range can be told apart in the graph. */
private val NARROWEST_RATIO = 2f.pow(1 / 6f)
