package org.iloni.audio.probe

import android.os.SystemClock
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

private const val EDGE_HZ = 4000.0

/** Below the edge at either rate, above it, and on both sides of it where a stale edge would be. */
private const val PASS_HZ = 3000.0
private const val STALE_IF_CUT_HZ = 3840.0
private const val STALE_IF_PASSED_HZ = 4180.0
private const val STOP_HZ = 5000.0
private const val CUT_DB = -30f

/**
 * Whether a running effect follows a change of the output's sample rate. AOSP computes the FFT bins of band edges when
 * the engine is set up and not again for a new rate, so 4000 Hz should move to 3682 Hz when 48 kHz becomes 44.1 kHz, and
 * to 4359 Hz the other way. Switch the output while this runs: it keeps one effect and looks again and again.
 */
suspend fun ProbeRun.rateChange() {
    val until = SystemClock.elapsedRealtime() + (args.float("seconds", 60f) * 1000).toLong()
    val level = safeLevelDb(args.float("level", Bench.DEFAULT_LEVEL_DB), 0f)
    ToneSource(audioManager).use { tone ->
        val cutoffs = listOf(EDGE_HZ, 20_000.0)
        step("one effect across outputs") {
            put("edgeHz", EDGE_HZ)
            put("cutAboveDb", CUT_DB)
            withEffect(tone.sessionId, bandConfig(BandStage.PRE, cutoffs, mapOf(1 to CUT_DB), frameMs)) { effect ->
                val looks = mutableListOf(look(tone, level))
                while (SystemClock.elapsedRealtime() < until) looks += look(tone, level)
                put("looks", JsonArray(looks))
                put("state", effect.stateJson())
            }
        }
        step("a new effect on the last output") {
            withEffect(tone.sessionId, bandConfig(BandStage.PRE, cutoffs, mapOf(1 to CUT_DB), frameMs)) {
                put("look", look(tone, level))
            }
        }
    }
}

/** With a meter of its own, as the last one may still sit on the output before. */
private suspend fun ProbeRun.look(
    tone: ToneSource,
    levelDb: Float,
) = LevelMeter(audioManager, tone.sessionId, useMic = false, settleMs = settleMs).use { meter ->
    buildJsonObject {
        val levels =
            listOf(PASS_HZ, STALE_IF_CUT_HZ, STALE_IF_PASSED_HZ, STOP_HZ).associateWith { hz ->
                tone.play(Signal.tone(hz, levelDb))
                meter.read(hz)[Tap.MIX]
            }
        val passes = levels.getValue(PASS_HZ)
        val stops = levels.getValue(STOP_HZ)

        fun isCut(hz: Double): Boolean? {
            val level = levels.getValue(hz) ?: return null
            if (passes == null || stops == null || passes - stops < -CUT_DB / 2) return null
            return level < (passes + stops) / 2
        }
        put("mixRate", meter.mixRateHz)
        tone.routedDevice?.let { put("routedTo", deviceTypeName(it.type)) }
        levels.forEach { (hz, level) -> put("${hz.toInt()}Hz", level?.let(::round2)) }
        put("cutAt3840", isCut(STALE_IF_CUT_HZ))
        put("cutAt4180", isCut(STALE_IF_PASSED_HZ))
        val edge =
            when (isCut(STALE_IF_CUT_HZ) to isCut(STALE_IF_PASSED_HZ)) {
                false to true -> "where it belongs"
                true to true -> "too low: left over from a higher rate"
                false to false -> "too high: left over from a lower rate"
                else -> "unclear"
            }
        put("edge", edge)
    }
}
