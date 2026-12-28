package org.iloni.audio.probe

import android.media.audiofx.DynamicsProcessing
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.math.abs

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
    // Two bands apart at least, so that each has a neighbor that must not change.
    val boosted = listOf(0, count / 2, count - 1).distinct()
    val untouched = (count / 4).takeIf { count > SMALLEST_WITH_NEIGHBOR && it !in boosted }
    val tones = boosted + listOfNotNull(untouched)
    val before = mutableMapOf<Int, Reading>()
    var liveChange: Double? = null

    bench.tone.play(Signal.Silence)
    withEffect(bench.session, bandConfig(stage, cutoffs, emptyMap(), frameMs)) { effect ->
        put("constructs", true)
        put("state", effect.stateJson())
        val middle = count / 2
        val atMiddle = bench.read(bandCenterHz(cutoffs, middle))
        for (band in tones) {
            // A Visualizer hears every frequency alike, so one neutral level does for all. A speaker does not.
            val alike = band == middle || bench.tap != Tap.MIC
            before[band] = if (alike) atMiddle else bench.read(bandCenterHz(cutoffs, band))
        }
        effect.setBandGain(stage, middle, cutoffs[middle])
        val now = bench.read(bandCenterHz(cutoffs, middle))
        liveChange = bench.change(now, before.getValue(middle))
        with(bench) { putChange("setLive", now, before.getValue(middle), BOOST_DB.toDouble()) }
        bench.tone.play(Signal.Silence)
        delay(FADE_MS)
    }

    withEffect(bench.session, bandConfig(stage, cutoffs, boosted.associateWith { BOOST_DB }, frameMs)) { effect ->
        val measured =
            tones.map { band ->
                val now = bench.read(bandCenterHz(cutoffs, band))
                Triple(band, now, bench.change(now, before.getValue(band)))
            }
        put(
            "measured",
            JsonArray(
                measured.map { (band, now, change) ->
                    buildJsonObject {
                        put("band", band)
                        put("cutoffHz", round2(cutoffs[band]))
                        put("expectedDb", if (band in boosted) BOOST_DB else 0f)
                        put("changeDb", change?.let(::round2))
                        put("now", now.toJson())
                    }
                },
            ),
        )
        put("readBack", effect.bandsJson(stage, tones))
        val works = measured.filter { it.first in boosted }.all { (_, _, change) -> change != null && isBoost(change) }
        val leaks =
            measured.filter { it.first == untouched }.any { (_, _, change) ->
                change == null || isBoost(change)
            }
        put("processes", works && !leaks)
        put("processesLiveChange", liveChange?.let(::isBoost))
        bench.tone.play(Signal.Silence)
        delay(FADE_MS)
    }
}

/** A tone spreads over a few bins, so a narrow band gives it a little less than its whole gain. */
private fun isBoost(changeDb: Double) = abs(changeDb - BOOST_DB) < BOOST_DB / 3

private fun DynamicsProcessing.setBandGain(
    stage: BandStage,
    band: Int,
    cutoffHz: Double,
) = when (stage) {
    BandStage.PRE -> setPreEqBandAllChannelsTo(band, eqBand(cutoffHz, BOOST_DB))
    BandStage.POST -> setPostEqBandAllChannelsTo(band, eqBand(cutoffHz, BOOST_DB))
    BandStage.MBC -> setMbcBandAllChannelsTo(band, mbcBand(cutoffHz, postGainDb = BOOST_DB))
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
