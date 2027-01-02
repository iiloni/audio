package org.iloni.swell.visualizer

/**
 * What the soundstage takes from the spectrum: how loud the sound is in each of three ranges.
 *
 * Music has most of its power at the low end, so each range has levels of its own between which it goes from nothing to all.
 * None begins below -54 dB, where the rounding of a capture to 8 bits is.
 */
enum class StageRange(
    val lowHz: Double,
    val highHz: Double,
    val quietDb: Float,
    val loudDb: Float,
) {
    Low(20.0, 160.0, quietDb = -42f, loudDb = -10f),
    Mid(160.0, 2_500.0, quietDb = -46f, loudDb = -12f),
    High(2_500.0, 16_000.0, quietDb = -54f, loudDb = -22f),
    ;

    /** From 0 for [quietDb] and below to 1 for [loudDb] and above. */
    fun part(levelDb: Float): Float = ((levelDb - quietDb) / (loudDb - quietDb)).coerceIn(0f, 1f)
}

/**
 * Finds the levels of the [StageRange]s in each frame.
 *
 * Some sound is captured as quiet as the volume makes it. It is raised here to about what it would be at full volume, by the
 * loudest of the last moments, as the picture shows how the music moves and not how loud it is.
 */
class StageLevels {
    private var loudestDb = SILENCE_DB
    private var lastMs = 0L

    /** In the order of [StageRange], and never beyond the levels that a range shows. */
    fun of(frame: SpectrumFrame): FloatArray {
        val bins = frame.spectrum.bins
        val raisedDb = if (frame.tap == SpectrumTap.Player) 0f else raiseDb(bins, frame.capturedAtMs)
        return FloatArray(StageRange.entries.size) {
            val range = StageRange.entries[it]
            // Or every kick would be seen in the mids too.
            val lowHz = if (it == 0) range.lowHz else range.lowHz + SPREAD_BINS * bins.widthHz
            (bins.levelDb(lowHz, range.highHz) + raisedDb).coerceIn(range.quietDb, range.loudDb)
        }
    }

    private fun raiseDb(
        bins: BinPowers,
        nowMs: Long,
    ): Float {
        val levelDb = bins.levelDb(StageRange.Low.lowHz, StageRange.High.highHz)
        val elapsedMs = (nowMs - lastMs).coerceAtLeast(0)
        lastMs = nowMs
        loudestDb = maxOf(levelDb, loudestDb - LOUDEST_FALLS_DB_PER_S * elapsedMs / 1_000f)
        return (USUAL_DB - loudestDb).coerceIn(0f, MOST_RAISED_DB)
    }

    companion object {
        val SILENCE = FloatArray(StageRange.entries.size) { StageRange.entries[it].quietDb }

        /** How far a tone reaches beyond its own bin, which is as wide as an octave of bass. */
        private const val SPREAD_BINS = 1.5

        /** What the loud moments of music reach at full volume. */
        private const val USUAL_DB = -10f

        /** More would show what is only the rounding to 8 bits. */
        private const val MOST_RAISED_DB = 24f

        /** So slow that a quiet passage stays one. */
        private const val LOUDEST_FALLS_DB_PER_S = 2f
    }
}
