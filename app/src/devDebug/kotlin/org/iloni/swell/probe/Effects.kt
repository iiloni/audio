package org.iloni.swell.probe

import android.media.audiofx.AudioEffect
import android.media.audiofx.DynamicsProcessing
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

enum class BandStage { PRE, POST, MBC }

const val DEFAULT_FRAME_MS = 40f
private const val CHANNELS = 2

/** Neutral as far as AOSP's code goes: over a threshold of 0 dB at a ratio of 1 nothing changes. */
fun mbcBand(
    cutoffHz: Double,
    enabled: Boolean = true,
    thresholdDb: Float = 0f,
    ratio: Float = 1f,
    noiseGateDb: Float = -200f,
    postGainDb: Float = 0f,
    preGainDb: Float = 0f,
) = DynamicsProcessing.MbcBand(
    enabled,
    cutoffHz.toFloat(),
    // attack and release, short so that a tone settles between measurements
    5f,
    50f,
    ratio,
    thresholdDb,
    // knee width
    0f,
    noiseGateDb,
    // expander ratio
    1f,
    preGainDb,
    postGainDb,
)

fun limiter(
    enabled: Boolean = true,
    thresholdDb: Float = 0f,
    ratio: Float = 1f,
    postGainDb: Float = 0f,
) = DynamicsProcessing.Limiter(true, enabled, 0, 5f, 50f, ratio, thresholdDb, postGainDb)

private fun builder(
    pre: Int = 0,
    mbc: Int = 0,
    post: Int = 0,
    limiter: Boolean = false,
    frameMs: Float,
) = DynamicsProcessing.Config
    .Builder(
        DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION,
        CHANNELS,
        pre > 0,
        pre,
        mbc > 0,
        mbc,
        post > 0,
        post,
        limiter,
    ).setPreferredFrameDuration(frameMs)

/** One stage of [cutoffsHz] bands, with [gainsDb] by band index: an equalizer's gain, or the post-gain of an MBC band. */
fun bandConfig(
    stage: BandStage,
    cutoffsHz: List<Double>,
    gainsDb: Map<Int, Float>,
    frameMs: Float,
): DynamicsProcessing.Config {
    val count = cutoffsHz.size
    if (stage == BandStage.MBC) {
        return mbcConfig(cutoffsHz.mapIndexed { i, hz -> mbcBand(hz, postGainDb = gainsDb[i] ?: 0f) }, frameMs)
    }
    val eq = DynamicsProcessing.Eq(true, true, count)
    cutoffsHz.forEachIndexed { index, hz -> eq.setBand(index, eqBand(hz, gainsDb[index] ?: 0f)) }
    return if (stage == BandStage.PRE) {
        builder(pre = count, frameMs = frameMs).setPreEqAllChannelsTo(eq).build()
    } else {
        builder(post = count, frameMs = frameMs).setPostEqAllChannelsTo(eq).build()
    }
}

fun eqBand(
    cutoffHz: Double,
    gainDb: Float,
) = DynamicsProcessing.EqBand(true, cutoffHz.toFloat(), gainDb)

fun mbcConfig(
    bands: List<DynamicsProcessing.MbcBand>,
    frameMs: Float,
): DynamicsProcessing.Config {
    val mbc = DynamicsProcessing.Mbc(true, true, bands.size)
    bands.forEachIndexed(mbc::setBand)
    return builder(mbc = bands.size, frameMs = frameMs).setMbcAllChannelsTo(mbc).build()
}

fun limiterConfig(
    limiter: DynamicsProcessing.Limiter,
    frameMs: Float,
): DynamicsProcessing.Config = builder(limiter = true, frameMs = frameMs).setLimiterAllChannelsTo(limiter).build()

/** Creates the effect, turns it on, runs [use] and always releases it. */
inline fun <T> withEffect(
    session: Int,
    config: DynamicsProcessing.Config,
    use: (DynamicsProcessing) -> T,
): T {
    val effect = DynamicsProcessing(0, session, config)
    try {
        val status = effect.setEnabled(true)
        check(status == AudioEffect.SUCCESS) { "setEnabled(true) returned $status" }
        return use(effect)
    } finally {
        effect.release()
    }
}

fun DynamicsProcessing.stateJson(): JsonObject =
    buildJsonObject {
        val now = config
        put("hasControl", hasControl())
        put("enabled", enabled)
        put("channels", channelCount)
        put("frameMs", now.preferredFrameDuration)
        put("inputGainDb", getInputGainByChannelIndex(0))
        if (now.isPreEqInUse) put("preEqBands", now.preEqBandCount)
        if (now.isMbcInUse) put("mbcBands", now.mbcBandCount)
        if (now.isPostEqInUse) put("postEqBands", now.postEqBandCount)
        put("limiterInUse", now.isLimiterInUse)
    }

fun JsonObjectBuilder.putMbcBand(
    name: String,
    band: DynamicsProcessing.MbcBand,
) = put(
    name,
    buildJsonObject {
        put("enabled", band.isEnabled)
        put("cutoffHz", band.cutoffFrequency)
        put("attackMs", band.attackTime)
        put("releaseMs", band.releaseTime)
        put("ratio", band.ratio)
        put("thresholdDb", band.threshold)
        put("kneeDb", band.kneeWidth)
        put("noiseGateDb", band.noiseGateThreshold)
        put("expanderRatio", band.expanderRatio)
        put("preGainDb", band.preGain)
        put("postGainDb", band.postGain)
    },
)
