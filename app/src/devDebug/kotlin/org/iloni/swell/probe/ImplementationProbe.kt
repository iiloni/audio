package org.iloni.swell.probe

import android.media.audiofx.AudioEffect
import android.media.audiofx.DynamicsProcessing
import android.media.audiofx.Visualizer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File

/**
 * Probe C: what an app can tell about the implementation in use. The descriptor cannot tell, as AOSP's AIDL and legacy
 * effects share one UUID. On the way to an AIDL effect, values out of its declared range are clamped or refused, though,
 * and the legacy one takes them as they are. Seen on a Galaxy Z Fold 7 (API 37, AIDL) and a Tab S8+ (API 36, legacy).
 */
suspend fun ProbeRun.implementation() {
    step("effects") {
        val effects = AudioEffect.queryEffects().orEmpty()
        put(
            "descriptors",
            JsonArray(
                effects.map {
                    buildJsonObject {
                        put("name", it.name)
                        put("implementor", it.implementor)
                        put("connectMode", it.connectMode)
                        put("type", it.type.toString())
                        put("uuid", it.uuid.toString())
                    }
                },
            ),
        )
        put("dynamicsProcessing", effects.count { it.type == AudioEffect.EFFECT_TYPE_DYNAMICS_PROCESSING })
    }

    step("visualizer") {
        put("captureSizeRange", Visualizer.getCaptureSizeRange().joinToString("-"))
        put("maxCaptureRateMilliHz", Visualizer.getMaxCaptureRate())
    }

    step("range checks") {
        // Never enabled and in a session that nothing plays in, so none of this can be heard.
        val session = audioManager.generateAudioSessionId()
        val cutoffs = bandCutoffsHz(10)
        val gain =
            attempt(session, bandConfig(BandStage.PRE, cutoffs, emptyMap(), frameMs)) { effect ->
                effect.setPreEqBandAllChannelsTo(0, eqBand(cutoffs[0], -250f))
                effect.getPreEqBandByChannelIndex(0, 0).gain.toString()
            }
        val ratio =
            attempt(session, mbcConfig(cutoffs.map { mbcBand(it) }, frameMs)) { effect ->
                effect.setMbcBandAllChannelsTo(0, mbcBand(cutoffs[0], ratio = 0.5f))
                effect.getMbcBandByChannelIndex(0, 0).ratio.toString()
            }
        val many = bandCutoffsHz(200, minWidthHz = 50.0)
        val bands =
            attempt(
                session,
                bandConfig(BandStage.PRE, many, emptyMap(), frameMs),
            ) { it.config.preEqBandCount.toString() }
        put("gainMinus250", gain)
        put("ratioHalf", ratio)
        put("bands200", bands)
        put(
            "suggests",
            when {
                gain.endsWith(
                    "-250.0",
                ) && ratio.endsWith("0.5") -> "legacy: it keeps values out of the AIDL effect's range"

                gain.endsWith(
                    "-200.0",
                ) || gain.startsWith(REFUSED) -> "AIDL: values out of its range are clamped or refused"

                else -> "unclear"
            },
        )
    }

    step("files") {
        for (path in listOf(
            "/vendor/etc/audio_effects_config.xml",
            "/vendor/etc/audio_effects.xml",
            "/odm/etc/audio_effects.xml",
            "/vendor/lib64/soundfx/libdynproc.so",
            "/vendor/lib64/soundfx/libdynamicsprocessingaidl.so",
        )) {
            val file = File(path)
            put(path, if (file.canRead()) "readable, ${file.length()} bytes" else "not visible to an app")
        }
    }
}

private const val REFUSED = "refused: "

private inline fun attempt(
    session: Int,
    config: DynamicsProcessing.Config,
    use: (DynamicsProcessing) -> String,
): String =
    runCatching {
        val effect = DynamicsProcessing(0, session, config)
        try {
            "took it, reads back " + use(effect)
        } finally {
            effect.release()
        }
    }.getOrElse { REFUSED + it }
