package org.iloni.audio.probe

import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.math.abs

/** The tool's own tone and the meter that hears it, set up for one probe. */
class Bench(
    private val run: ProbeRun,
    largestBoostDb: Float,
) : AutoCloseable {
    val tone = ToneSource(run.audioManager)
    val session = tone.sessionId
    val levelDb = safeLevelDb(run.args.float("level", DEFAULT_LEVEL_DB), largestBoostDb)
    val meter = LevelMeter(run.audioManager, session, run.useMic, run.settleMs)

    /** Where the effect was seen to work, or null when it was seen nowhere. */
    var tap: Tap? = null
        private set

    suspend fun read(hz: Double): Reading {
        tone.play(Signal.tone(hz, levelDb))
        return meter.read(hz)
    }

    /**
     * Finds out which tap comes after the effect, with an input gain of [CALIBRATION_DB]: the simplest thing it does.
     * Every later result is measured there. Without one, the numbers say nothing about the effect.
     */
    suspend fun calibrate() =
        run.step("calibrate") {
            put("toneLevelDb", levelDb)
            put("trackRate", tone.sampleRate)
            put("trackBufferFrames", tone.bufferFrames)
            tone.play(Signal.Silence)
            val silence = meter.read(CALIBRATION_HZ)
            put("silence", silence.toJson())
            val plain = read(CALIBRATION_HZ)
            put("withoutEffect", plain.toJson())
            put("mixRate", meter.mixRateHz)
            tone.routedDevice?.let { put("routedTo", deviceTypeName(it.type)) }
            meter.micSource?.let { put("micSource", it) }
            meter.errors.forEach { (name, error) -> put("${name}Error", error) }
            val cutoffs = bandCutoffsHz(CALIBRATION_BANDS)
            withEffect(session, bandConfig(BandStage.PRE, cutoffs, emptyMap(), run.frameMs)) { effect ->
                val neutral = read(CALIBRATION_HZ)
                effect.setInputGainAllChannelsTo(CALIBRATION_DB)
                val quieter = read(CALIBRATION_HZ)
                effect.setInputGainAllChannelsTo(DEEP_DB)
                val deep = read(CALIBRATION_HZ)
                put("neutral", neutral.toJson())
                put("inputGain", quieter.toJson())
                val seen =
                    Tap.entries.filter { tap ->
                        val change = changeDb(quieter[tap], neutral[tap])
                        change != null && abs(change - CALIBRATION_DB) < CALIBRATION_TOLERANCE_DB
                    }
                tap = seen.firstOrNull()
                put("tapsAfterTheEffect", seen.joinToString())
                put("method", tap?.description ?: "none: no tap saw the effect")
                // The volume decides how far a level can fall before it is lost, so measure that instead of guessing.
                val fell = changeDb(deep[tap], neutral[tap])
                put("deepInputGain", deep.toJson())
                put("deepAskedDb", DEEP_DB)
                put("deepChangeDb", fell?.let(::round2))
                val trusted = fell != null && abs(fell - DEEP_DB) < DEEP_TOLERANCE_DB
                put("trustworthy", trusted)
                if (!trusted) put("warning", "Levels are lost at this volume: raise the media volume and run it again")
            }
        }

    fun changeDb(
        now: Double?,
        before: Double?,
    ): Double? = if (now == null || before == null) null else now - before

    fun change(
        now: Reading,
        before: Reading,
    ): Double? = changeDb(now[tap], before[tap])

    fun JsonObjectBuilder.putChange(
        name: String,
        now: Reading,
        before: Reading,
        expectedDb: Double? = null,
    ) = put(
        name,
        buildJsonObject {
            now.hz?.let { put("hz", round2(it)) }
            put("changeDb", change(now, before)?.let(::round2))
            expectedDb?.let { put("expectedDb", round2(it)) }
            put("before", before.toJson())
            put("now", now.toJson())
        },
    )

    override fun close() {
        // The tone first: without its effect, a compressed or limited one would come back at full level.
        tone.close()
        meter.close()
    }

    companion object {
        const val DEFAULT_LEVEL_DB = -24f
        private const val CALIBRATION_HZ = 1000.0
        private const val CALIBRATION_DB = -20f
        private const val CALIBRATION_TOLERANCE_DB = 2.0
        private const val CALIBRATION_BANDS = 10

        /** Further down than anything the probes expect to measure. */
        private const val DEEP_DB = -40f
        private const val DEEP_TOLERANCE_DB = 1.0
    }
}
