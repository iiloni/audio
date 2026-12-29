package org.iloni.swell.probe

import android.media.audiofx.DynamicsProcessing
import kotlinx.serialization.json.put

private const val LOW_HZ = 50.0
private const val MIDDLE_HZ = 250.0
private const val HIGH_HZ = 2000.0

/** Above the middle band until its upper edge moves there. */
private const val ABOVE_HZ = 750.0
private const val LOW_EDGE_HZ = 100.0
private const val MIDDLE_EDGE_HZ = 500.0
private const val MOVED_EDGE_HZ = 1000.0
private const val TOP_HZ = 20_000.0
private const val RATIO = 4f
private const val MIDDLE = 1

/**
 * Probe B: the compressor with neutral bands around it, live changes, a disabled band, the limiter and input gain.
 * All of it takes over a minute, so `part` can name one.
 */
suspend fun ProbeRun.dynamics() {
    val part = args.text("part", "all")
    require(part in listOf("all", "mbc", "limiter", "gain")) { "Unknown part: $part" }
    Bench(this, 0f).use { bench ->
        bench.calibrate()
        if (part == "all" || part == "mbc") compressor(bench)
        if (part == "all" || part == "limiter") limiterStage(bench)
        if (part == "all" || part == "gain") inputGain(bench)
    }
}

private fun middleBand(
    thresholdDb: Float = 0f,
    ratio: Float = 1f,
    edgeHz: Double = MIDDLE_EDGE_HZ,
    enabled: Boolean = true,
    postGainDb: Float = 0f,
) = mbcBand(edgeHz, enabled = enabled, thresholdDb = thresholdDb, ratio = ratio, postGainDb = postGainDb)

/** What AOSP's detector compares with a threshold: the RMS of the tone at the effect's input. */
private val Bench.inputDb: Double get() = levelDb + ToneSource.SINE_RMS_DB

private fun Bench.expected(
    thresholdDb: Float,
    ratio: Float,
) = -compressionDb(inputDb, thresholdDb.toDouble(), ratio.toDouble()).toFloat()

private suspend fun ProbeRun.compressor(bench: Bench) =
    step("MBC") {
        val bands = listOf(mbcBand(LOW_EDGE_HZ), middleBand(), mbcBand(TOP_HZ))
        withEffect(bench.session, mbcConfig(bands, frameMs)) { effect ->
            put("state", effect.stateJson())
            put("inputRmsDb", round2(bench.inputDb))
            putMbcBand("neutralBandReadBack", effect.getMbcBandByChannelIndex(0, 0))
            compressorSteps(bench, effect)
        }
    }

private suspend fun ProbeRun.compressorSteps(
    bench: Bench,
    effect: DynamicsProcessing,
) {
    fun set(band: DynamicsProcessing.MbcBand) = effect.setMbcBandAllChannelsTo(MIDDLE, band)

    val neutral = { set(middleBand()) }

    // Against the effect turned off, not against none, so that the path stays the same.
    step("neutral bands pass sound unchanged") {
        for (hz in listOf(LOW_HZ, MIDDLE_HZ, HIGH_HZ)) {
            val on = Case("effect on", 0f) { effect.setEnabled(true) }
            put(
                "${hz.toInt()}Hz",
                bench.toJson(bench.series(bench.toneOf(hz), { effect.setEnabled(false) }, listOf(on))),
            )
        }
        put("enableStatus", effect.setEnabled(true))
    }

    step("threshold lowered live") {
        val cases =
            listOf(-20f, -30f, -40f, -50f, -60f).map { threshold ->
                Case("threshold $threshold, ratio $RATIO", bench.expected(threshold, RATIO)) {
                    set(middleBand(threshold, RATIO))
                }
            } +
                Case("threshold -40, ratio 2", bench.expected(-40f, 2f)) { set(middleBand(-40f, 2f)) } +
                // In AOSP it only counts in the level the threshold is compared with, and never reaches the sound.
                Case("neutral, pre-gain -12", 0f) { set(mbcBand(MIDDLE_EDGE_HZ, preGainDb = -12f)) }
        put("changes", bench.toJson(bench.series(bench.toneOf(MIDDLE_HZ), neutral, cases)))
        set(middleBand(-60f, RATIO))
        putMbcBand("readBack", effect.getMbcBandByChannelIndex(0, MIDDLE))
    }

    step("outer bands while the middle one compresses") {
        for (hz in listOf(LOW_HZ, HIGH_HZ)) {
            val compressing = Case("middle at -60", 0f) { set(middleBand(-60f, RATIO)) }
            put("${hz.toInt()}Hz", bench.toJson(bench.series(bench.toneOf(hz), neutral, listOf(compressing))))
        }
    }

    step("cutoff changed live") {
        val cases =
            listOf(
                Case("edge at 500", 0f) { set(middleBand(-40f, RATIO)) },
                Case("edge at 1000", bench.expected(-40f, RATIO)) { set(middleBand(-40f, RATIO, MOVED_EDGE_HZ)) },
            )
        put("changes", bench.toJson(bench.series(bench.toneOf(ABOVE_HZ), neutral, cases)))
    }

    // The spec expects silence. AOSP's DPFrequency.cpp never looks at `enabled` for an MBC band, so there both of these
    // do what the band says: nothing at first, and then a post-gain of -12 dB.
    step("middle band disabled") {
        val cases =
            listOf(
                Case("disabled and neutral", 0f) { set(middleBand(enabled = false)) },
                Case("disabled, post-gain -12", -12f) { set(middleBand(enabled = false, postGainDb = -12f)) },
            )
        put("changes", bench.toJson(bench.series(bench.toneOf(MIDDLE_HZ), neutral, cases)))
        set(middleBand(enabled = false))
        putMbcBand("readBack", effect.getMbcBandByChannelIndex(0, MIDDLE))
    }
}

private suspend fun ProbeRun.limiterStage(bench: Bench) =
    step("limiter") {
        withEffect(bench.session, limiterConfig(limiter(), frameMs)) { effect ->
            val cases =
                listOf(
                    Case("threshold -40, ratio 10", bench.expected(-40f, 10f)) {
                        effect.setLimiterAllChannelsTo(limiter(thresholdDb = -40f, ratio = 10f))
                    },
                    Case("post-gain -6", -6f) { effect.setLimiterAllChannelsTo(limiter(postGainDb = -6f)) },
                    Case("disabled, threshold -40, ratio 10", 0f) {
                        effect.setLimiterAllChannelsTo(limiter(enabled = false, thresholdDb = -40f, ratio = 10f))
                    },
                )
            val neutral = { effect.setLimiterAllChannelsTo(limiter()) }
            put("changes", bench.toJson(bench.series(bench.toneOf(HIGH_HZ), neutral, cases)))
            put("readBack", effect.getLimiterByChannelIndex(0).toString())
        }
    }

/** Both channels sound throughout, as one alone reaches the mix as silence on a Galaxy Z Fold 7. */
private suspend fun ProbeRun.inputGain(bench: Bench) =
    step("input gain by channel") {
        val config = bandConfig(BandStage.PRE, bandCutoffsHz(10), emptyMap(), frameMs)
        withEffect(bench.session, config) { effect ->
            val left = Case("left at -12", null) { effect.setInputGainbyChannel(0, -12f) }
            val neutral = { effect.setInputGainAllChannelsTo(0f) }
            val both = bench.toneOf(HIGH_HZ)
            // One of two equal channels 12 dB down leaves (1 + 0.063) / 2 of the power, or -2.7 dB.
            put("bothSounding", bench.toJson(bench.series(both, neutral, listOf(left))))
            put("bothSoundingExpectedDb", -2.7)
            put("leftAlone", bench.toJson(bench.series(both.copy(right = false), neutral, listOf(left))))
            put("rightAlone", bench.toJson(bench.series(both.copy(left = false), neutral, listOf(left))))
            effect.setInputGainbyChannel(0, -12f)
            put("readBackLeft", effect.getInputGainByChannelIndex(0))
            put("readBackRight", effect.getInputGainByChannelIndex(1))
        }
    }
