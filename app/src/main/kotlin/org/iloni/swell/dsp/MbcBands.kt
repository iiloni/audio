package org.iloni.swell.dsp

/** The bands of the MBC stage, and how many of the user's ranges found no room in them. */
internal data class MbcBands(
    val bands: List<MbcBandSpec>,
    val omittedRanges: Int,
)

/** Bins [first] to [last] with the user's [dynamics], or as a neutral filler without. */
private data class Segment(
    val first: Int,
    val last: Int,
    val dynamics: RangeDynamics?,
    /** A range that is off keeps its band, neutral, so that switching it needs no new effect. */
    val isOn: Boolean = true,
) {
    val size get() = last - first + 1
}

/**
 * Bands for [settings] over all of these bins: one for each range, and neutral fillers for the rest.
 *
 * With more ranges than [limit] allows, the highest are left out. There are always two bands for each range and one more, by
 * splitting fillers in two, as far as [limit] and the ranges allow. That way a range can be moved against another or
 * the end of the spectrum, where it needs a filler less, without a new effect and the gap that makes.
 */
internal fun FftBins.mbcBands(
    settings: BandDynamicsSettings,
    limit: Int,
): MbcBands {
    val halfRateHz = centerHz(last)
    val audible = settings.ranges.filter { it.lowHz < halfRateHz }
    if (audible.isEmpty()) return MbcBands(emptyList(), omittedRanges = 0)

    val kept = (audible.size downTo 1).firstOrNull { cover(audible.take(it)).size <= limit } ?: 0
    if (kept == 0) return MbcBands(emptyList(), omittedRanges = audible.size)

    var segments = cover(audible.take(kept))
    while (segments.size < minOf(2 * kept + 1, limit)) segments = segments.withFillerSplit() ?: break
    val bands =
        segments.map { segment ->
            val cutoffHz = cutoffHz(segment.last)
            val dynamics = segment.dynamics?.takeIf { settings.isOn && segment.isOn }
            if (dynamics == null) MbcBandSpec.neutral(cutoffHz) else MbcBandSpec.of(cutoffHz, dynamics)
        }
    return MbcBands(bands, omittedRanges = audible.size - kept)
}

/** Ranges on their bins with fillers between them, from bin 0 through the last. */
private fun FftBins.cover(ranges: List<DynamicsRange>): List<Segment> =
    buildList {
        var next = 0
        for (range in snap(ranges)) {
            if (range.first > next) add(Segment(next, range.first - 1, dynamics = null))
            add(range)
            next = range.last + 1
        }
        if (next <= last) add(Segment(next, last, dynamics = null))
    }

/** Each range on the bins whose centers it has, or on the nearest one if it has none, so that it always does something. */
private fun FftBins.snap(ranges: List<DynamicsRange>): List<Segment> {
    var next = 0
    val rising =
        ranges.map { range ->
            var first = lastUpTo(range.lowHz.toDouble()) + 1
            var last = lastUpTo(range.highHz.toDouble())
            if (last < first) {
                first = nearest((range.lowHz.toDouble() + range.highHz) / 2).coerceAtLeast(1)
                last = first
            }
            // A filler for bin 0 alone would be wasted: it is no sound but a constant offset.
            if (first <= 1) first = 0
            first = maxOf(first, next)
            last = maxOf(last, first)
            next = last + 1
            Segment(first, last, range.dynamics, range.isOn)
        }
    // Narrow ranges side by side may have pushed each other over the end.
    var end = last
    return rising
        .asReversed()
        .map { segment ->
            val last = minOf(segment.last, end)
            val first = minOf(segment.first, last)
            end = first - 1
            segment.copy(first = first, last = last)
        }.asReversed()
}

/** With the widest filler as two bands, which sounds the same. Null if there is none to split. */
private fun List<Segment>.withFillerSplit(): List<Segment>? {
    // Bin 0 is not worth a band of its own, whose cutoff would be 0 Hz.
    val widest = filter { it.dynamics == null && it.last > maxOf(it.first, 1) }.maxByOrNull { it.size } ?: return null
    val middle = (widest.first + widest.last) / 2
    return flatMap { segment ->
        if (segment == widest) {
            listOf(widest.copy(last = middle), widest.copy(first = middle + 1))
        } else {
            listOf(segment)
        }
    }
}
