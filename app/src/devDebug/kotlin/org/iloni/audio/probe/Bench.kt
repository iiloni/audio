package org.iloni.audio.probe

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.math.abs

/** One thing to set on the effect, and what the source says it does to the level. */
class Case(
    val name: String,
    val expectedDb: Float?,
    val apply: () -> Unit,
)

fun changeDb(
    now: Double?,
    before: Double?,
): Double? = if (now == null || before == null) null else now - before

/** [now] with the case applied, between two readings without it. */
class Comparison(
    val case: Case,
    private val before: Reading,
    private val now: Reading,
    private val after: Reading,
) {
    fun changeDb(tap: Tap?): Double? {
        val first = before[tap] ?: return null
        val second = after[tap] ?: return null
        return changeDb(now[tap], (first + second) / 2)
    }

    /** How far the reference itself moved meanwhile: the change is known no better than this. */
    fun driftDb(tap: Tap?): Double? = changeDb(after[tap], before[tap])

    fun toJson(tap: Tap?) =
        buildJsonObject {
            put("case", case.name)
            now.hz?.let { put("hz", round2(it)) }
            put("changeDb", changeDb(tap)?.let(::round2))
            case.expectedDb?.let { put("expectedDb", round2(it.toDouble())) }
            put("driftDb", driftDb(tap)?.let(::round2))
            put("before", before.toJson())
            put("now", now.toJson())
            put("after", after.toJson())
        }
}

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

    suspend fun read(signal: Signal): Reading {
        tone.play(signal)
        return meter.read(signal.tonesHz.firstOrNull())
    }

    /**
     * Applies each of [cases] in turn and compares it with [neutral], measured with the same signal right before and
     * right after. On a Galaxy Z Fold 7 something between the session and the mix changes the level by itself, by
     * several dB and differently at every frequency, so a reference from another time or tone says nothing.
     */
    suspend fun series(
        signal: Signal,
        neutral: () -> Unit,
        cases: List<Case>,
    ): List<Comparison> {
        neutral()
        var before = read(signal)
        return cases.map { case ->
            case.apply()
            val now = read(signal)
            neutral()
            val after = read(signal)
            Comparison(case, before, now, after).also { before = after }
        }
    }

    fun toneOf(hz: Double) = Signal.tone(hz, levelDb)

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
            put("silence", meter.read(CALIBRATION_HZ).toJson())
            val plain = read(CALIBRATION_HZ)
            put("withoutEffect", plain.toJson())
            put("mixRate", meter.mixRateHz)
            tone.routedDevice?.let { put("routedTo", deviceTypeName(it.type)) }
            meter.micSource?.let { put("micSource", it) }
            meter.errors.forEach { (name, error) -> put("${name}Error", error) }
            // Nothing between the two may make it louder, so a gain here means that something else processes the sound.
            val pathGain = changeDb(plain[Tap.MIX], plain[Tap.SESSION])
            put("mixOverSessionDb", pathGain?.let(::round2))
            if (pathGain != null && pathGain > PATH_GAIN_DB) {
                put("pathWarning", "Something amplifies the sound between the session and the mix: run probe path")
            }
            val cutoffs = bandCutoffsHz(CALIBRATION_BANDS)
            withEffect(session, bandConfig(BandStage.PRE, cutoffs, emptyMap(), run.frameMs)) { effect ->
                val gains = listOf(CALIBRATION_DB, DEEP_DB)
                val results =
                    series(
                        toneOf(CALIBRATION_HZ),
                        neutral = { effect.setInputGainAllChannelsTo(0f) },
                        cases = gains.map { gain -> Case("$gain", gain) { effect.setInputGainAllChannelsTo(gain) } },
                    )
                val seen =
                    Tap.entries.filter { at ->
                        val change = results.first().changeDb(at)
                        change != null && abs(change - CALIBRATION_DB) < CALIBRATION_TOLERANCE_DB
                    }
                tap = seen.firstOrNull()
                put("tapsAfterTheEffect", seen.joinToString())
                put("method", tap?.description ?: "none: no tap saw the effect")
                put("inputGains", toJson(results))
                // The volume decides how far a level can fall before it is lost, so measure that instead of guessing.
                val fell = results.last().changeDb(tap)
                val trusted = fell != null && abs(fell - DEEP_DB) < CALIBRATION_TOLERANCE_DB
                put("trustworthy", trusted)
                if (!trusted) {
                    put(
                        "warning",
                        "Levels are lost or drift at this volume: raise the media volume and repeat",
                    )
                }
            }
        }

    fun toJson(results: List<Comparison>) = JsonArray(results.map { it.toJson(tap) })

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

        /** Rounding aside, the mix cannot be louder than the only session in it. */
        private const val PATH_GAIN_DB = 1.0
    }
}
