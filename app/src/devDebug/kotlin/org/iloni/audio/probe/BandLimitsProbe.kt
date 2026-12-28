package org.iloni.audio.probe

import android.media.audiofx.DynamicsProcessing
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

private const val BOOST_DB = 12f
private val eqCounts = listOf(10, 32, 64, 127)
private val mbcCounts = listOf(3, 5, 8, 16, 32)

/** Probe A: how many bands each stage takes, and how many it really applies. */
suspend fun ProbeRun.bandLimits() {
    val stages =
        when (val stage = args.text("stage", "all")) {
            "all" -> BandStage.entries
            else -> listOf(BandStage.valueOf(stage.uppercase()))
        }
    val onlyCount = args.int("bands")
    Bench(this, BOOST_DB).use { bench ->
        bench.calibrate()
        for (stage in stages) {
            val counts = onlyCount?.let(::listOf) ?: if (stage == BandStage.MBC) mbcCounts else eqCounts
            for (count in counts) bandCount(bench, stage, count)
        }
    }
}

private suspend fun ProbeRun.bandCount(
    bench: Bench,
    stage: BandStage,
    count: Int,
) = step("$stage $count bands") {
    put("stage", stage.name)
    put("bands", count)
    put("constructs", false)
    val cutoffs = bandCutoffsHz(count)
    val boosted = listOf(0, count / 2, count - 1).distinct()
    // In the middle between two boosted bands, so that it would show if a gain landed in the wrong place.
    val untouched = (count / 4).takeIf { count > SMALLEST_WITH_NEIGHBOR && it !in boosted }
    val tones = boosted + listOfNotNull(untouched)

    withEffect(bench.session, bandConfig(stage, cutoffs, boosted.associateWith { BOOST_DB }, frameMs)) { effect ->
        put("constructs", true)
        put("state", effect.stateJson())
        put("readBack", effect.bandsJson(stage, tones))
        // First as it was created, before any live change.
        val created = tones.associateWith { bench.read(bandCenterHz(cutoffs, it)) }
        val results =
            tones.map { band ->
                val hz = bandCenterHz(cutoffs, band)
                for (each in boosted) effect.setBandGain(stage, each, cutoffs[each], 0f)
                val flat = bench.read(hz)
                for (each in boosted) effect.setBandGain(stage, each, cutoffs[each], BOOST_DB)
                val live = bench.read(hz)
                BandResult(
                    band = band,
                    boosted = band in boosted,
                    createdDb = changeDb(created.getValue(band)[bench.tap], flat[bench.tap]),
                    liveDb = changeDb(live[bench.tap], flat[bench.tap]),
                    json =
                        buildJsonObject {
                            put("created", created.getValue(band).toJson())
                            put("flat", flat.toJson())
                            put("live", live.toJson())
                        },
                )
            }
        put("measured", JsonArray(results.map { it.toJson(cutoffs) }))
        put("processes", verdict(results) { it.createdDb })
        put("processesLiveChange", verdict(results) { it.liveDb })
        bench.tone.play(Signal.Silence)
        delay(FADE_MS)
    }
}

/** One band's level against the same tone with every band flat, a second apart. */
private class BandResult(
    val band: Int,
    val boosted: Boolean,
    val createdDb: Double?,
    val liveDb: Double?,
    val json: JsonObject,
) {
    fun toJson(cutoffsHz: List<Double>) =
        buildJsonObject {
            put("band", band)
            put("cutoffHz", round2(cutoffsHz[band]))
            put("expectedDb", if (boosted) BOOST_DB else 0f)
            put("changeDb", createdDb?.let(::round2))
            put("changeLiveDb", liveDb?.let(::round2))
            put("levels", json)
        }
}

/** Whether every band did what it was told, or null if any could not be measured: that is no fault of the effect. */
private fun verdict(
    results: List<BandResult>,
    changeDb: (BandResult) -> Double?,
): Boolean? {
    val changes = results.map { it.boosted to (changeDb(it) ?: return null) }
    return changes.all { (boosted, change) -> isBoost(change) == boosted }
}

/** Nearer to the whole gain than to none. A narrow band gives a tone less, and the path may drift by a few dB. */
private fun isBoost(changeDb: Double) = changeDb > BOOST_DB / 2

private fun DynamicsProcessing.setBandGain(
    stage: BandStage,
    band: Int,
    cutoffHz: Double,
    gainDb: Float,
) = when (stage) {
    BandStage.PRE -> setPreEqBandAllChannelsTo(band, eqBand(cutoffHz, gainDb))
    BandStage.POST -> setPostEqBandAllChannelsTo(band, eqBand(cutoffHz, gainDb))
    BandStage.MBC -> setMbcBandAllChannelsTo(band, mbcBand(cutoffHz, postGainDb = gainDb))
}

private fun DynamicsProcessing.bandsJson(
    stage: BandStage,
    bands: List<Int>,
) = buildJsonArray {
    for (band in bands) {
        addJsonObject {
            put("band", band)
            if (stage == BandStage.MBC) {
                putMbcBand("mbc", getMbcBandByChannelIndex(0, band))
            } else {
                val eq =
                    if (stage == BandStage.PRE) {
                        getPreEqBandByChannelIndex(0, band)
                    } else {
                        getPostEqBandByChannelIndex(0, band)
                    }
                put("enabled", eq.isEnabled)
                put("cutoffHz", eq.cutoffFrequency)
                put("gainDb", eq.gain)
            }
        }
    }
}

private const val FADE_MS = 150L
private const val SMALLEST_WITH_NEIGHBOR = 7
