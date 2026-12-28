package org.iloni.audio.probe

import android.media.audiofx.DynamicsProcessing
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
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

/** Probe B: the compressor with neutral bands around it, live changes, a disabled band, the limiter and input gain. */
suspend fun ProbeRun.dynamics() {
    Bench(this, 0f).use { bench ->
        bench.calibrate()
        compressor(bench)
        limiterStage(bench)
        inputGain(bench)
    }
}

private fun middleBand(
    thresholdDb: Float = 0f,
    ratio: Float = 1f,
    edgeHz: Double = MIDDLE_EDGE_HZ,
    enabled: Boolean = true,
    postGainDb: Float = 0f,
) = mbcBand(edgeHz, enabled = enabled, thresholdDb = thresholdDb, ratio = ratio, postGainDb = postGainDb)

private suspend fun ProbeRun.compressor(bench: Bench) {
    val tones = listOf(LOW_HZ, MIDDLE_HZ, HIGH_HZ)
    // RMS of the tone at the effect's input, which is what AOSP's detector compares with the threshold.
    val inputDb = bench.levelDb + ToneSource.SINE_RMS_DB
    val plain = mutableMapOf<Double, Reading>()
    step("no effect") {
        for (hz in tones) plain[hz] = bench.read(hz).also { put("${hz.toInt()}Hz", it.toJson()) }
    }
    val bands = listOf(mbcBand(LOW_EDGE_HZ), middleBand(), mbcBand(TOP_HZ))
    step("MBC") {
        withEffect(bench.session, mbcConfig(bands, frameMs)) { effect ->
            put("state", effect.stateJson())
            putMbcBand("neutralBandReadBack", effect.getMbcBandByChannelIndex(0, 0))
            compressorSteps(bench, effect, plain, inputDb)
        }
    }
}

private suspend fun ProbeRun.compressorSteps(
    bench: Bench,
    effect: DynamicsProcessing,
    plain: Map<Double, Reading>,
    inputDb: Double,
) {
    val neutral = mutableMapOf<Double, Reading>()
    step("neutral bands pass sound unchanged") {
        for ((hz, before) in plain) {
            val now = bench.read(hz)
            neutral[hz] = now
            with(bench) { putChange("${hz.toInt()}Hz", now, before, 0.0) }
        }
        neutral[ABOVE_HZ] = bench.read(ABOVE_HZ)
    }
    val before = neutral.getValue(MIDDLE_HZ)

    step("threshold lowered live") {
        put("ratio", RATIO)
        put("inputRmsDb", round2(inputDb))
        val readings = mutableListOf<JsonObject>()
        for (threshold in listOf(-20f, -30f, -40f, -50f, -60f)) {
            effect.setMbcBandAllChannelsTo(MIDDLE, middleBand(threshold, RATIO))
            val now = bench.read(MIDDLE_HZ)
            readings +=
                buildJsonObject {
                    put("thresholdDb", threshold)
                    put("changeDb", bench.change(now, before)?.let(::round2))
                    put("expectedDb", round2(-compressionDb(inputDb, threshold.toDouble(), RATIO.toDouble())))
                    put("now", now.toJson())
                }
        }
        put("thresholds", JsonArray(readings))
        putMbcBand("readBack", effect.getMbcBandByChannelIndex(0, MIDDLE))
    }

    step("outer bands while the middle one compresses") {
        for (hz in listOf(LOW_HZ, HIGH_HZ)) {
            with(bench) { putChange("${hz.toInt()}Hz", read(hz), neutral.getValue(hz), 0.0) }
        }
    }

    step("ratio changed live") {
        effect.setMbcBandAllChannelsTo(MIDDLE, middleBand(-40f, 2f))
        with(bench) { putChange("ratio2", read(MIDDLE_HZ), before, -compressionDb(inputDb, -40.0, 2.0)) }
    }

    step("cutoff changed live") {
        val above = neutral.getValue(ABOVE_HZ)
        effect.setMbcBandAllChannelsTo(MIDDLE, middleBand(-40f, RATIO))
        with(bench) { putChange("edgeAt500", read(ABOVE_HZ), above, 0.0) }
        effect.setMbcBandAllChannelsTo(MIDDLE, middleBand(-40f, RATIO, MOVED_EDGE_HZ))
        val expected = -compressionDb(inputDb, -40.0, RATIO.toDouble())
        with(bench) { putChange("edgeAt1000", read(ABOVE_HZ), above, expected) }
    }

    // The spec expects silence. AOSP's DPFrequency.cpp never looks at `enabled` for an MBC band, so there both of these
    // do what the band says: nothing at first, and then a post-gain of -12 dB.
    step("middle band disabled") {
        effect.setMbcBandAllChannelsTo(MIDDLE, middleBand(enabled = false))
        with(bench) { putChange("neutral", read(MIDDLE_HZ), before) }
        effect.setMbcBandAllChannelsTo(MIDDLE, middleBand(enabled = false, postGainDb = -12f))
        with(bench) { putChange("withPostGainMinus12", read(MIDDLE_HZ), before) }
        putMbcBand("readBack", effect.getMbcBandByChannelIndex(0, MIDDLE))
        with(bench) { putChange("nextBand", read(HIGH_HZ), neutral.getValue(HIGH_HZ), 0.0) }
        effect.setMbcBandAllChannelsTo(MIDDLE, middleBand())
        with(bench) { putChange("enabledAgain", read(MIDDLE_HZ), before, 0.0) }
    }

    step("effect turned off and on") {
        put("disableStatus", effect.setEnabled(false))
        with(bench) { putChange("off", read(MIDDLE_HZ), before, 0.0) }
        put("enableStatus", effect.setEnabled(true))
        with(bench) { putChange("on", read(MIDDLE_HZ), before, 0.0) }
    }
}

private suspend fun ProbeRun.limiterStage(bench: Bench) =
    step("limiter") {
        val inputDb = bench.levelDb + ToneSource.SINE_RMS_DB
        withEffect(bench.session, limiterConfig(limiter(), frameMs)) { effect ->
            val before = bench.read(HIGH_HZ)
            effect.setLimiterAllChannelsTo(limiter(thresholdDb = -40f, ratio = 10f))
            val limited = -compressionDb(inputDb, -40.0, 10.0)
            with(bench) { putChange("thresholdMinus40Ratio10", read(HIGH_HZ), before, limited) }
            effect.setLimiterAllChannelsTo(limiter(postGainDb = -6f))
            with(bench) { putChange("postGainMinus6", read(HIGH_HZ), before, -6.0) }
            effect.setLimiterAllChannelsTo(limiter(enabled = false, thresholdDb = -40f, ratio = 10f))
            with(bench) { putChange("disabled", read(HIGH_HZ), before, 0.0) }
            put("readBack", effect.getLimiterByChannelIndex(0).toString())
        }
    }

private suspend fun ProbeRun.inputGain(bench: Bench) =
    step("input gain by channel") {
        val cutoffs = bandCutoffsHz(10)
        withEffect(bench.session, bandConfig(BandStage.PRE, cutoffs, emptyMap(), frameMs)) { effect ->
            val left = Signal(listOf(HIGH_HZ), levelDb = bench.levelDb, right = false)
            val right = left.copy(left = false, right = true)

            suspend fun read(signal: Signal): Reading {
                bench.tone.play(signal)
                return bench.meter.read(HIGH_HZ)
            }
            val leftBefore = read(left)
            val rightBefore = read(right)
            effect.setInputGainbyChannel(0, -12f)
            with(bench) { putChange("leftAtMinus12", read(left), leftBefore, -12.0) }
            with(bench) { putChange("rightAt0", read(right), rightBefore, 0.0) }
            put("readBackLeft", effect.getInputGainByChannelIndex(0))
            put("readBackRight", effect.getInputGainByChannelIndex(1))
        }
    }
