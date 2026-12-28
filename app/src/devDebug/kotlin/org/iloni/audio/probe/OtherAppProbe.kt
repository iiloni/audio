package org.iloni.audio.probe

import android.media.AudioManager
import android.media.audiofx.DynamicsProcessing
import android.media.audiofx.LoudnessEnhancer
import android.media.audiofx.Visualizer
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.iloni.audio.data.AudioSession
import org.iloni.audio.dsp.DynamicsProcessingEffects
import org.iloni.audio.dsp.EffectController
import org.iloni.audio.dsp.ProcessingSettings
import org.iloni.audio.routing.playback
import org.iloni.audio.service.ActiveProcessing
import org.iloni.audio.service.ActiveProfile
import org.iloni.audio.service.EffectTargets
import org.iloni.audio.service.Processor
import java.util.concurrent.atomic.AtomicInteger

/**
 * Another equalizer on the same session, before, during and after: is the player ever louder than the volume gives?
 *
 * `cases=raw` does what the platform allows, `cases=app` lets the app's own [Processor] deal with the same. The other app
 * lowers the sound by 6 dB and ours by 1 dB, so the level shows whose effect is heard.
 */
suspend fun ProbeRun.otherApp() {
    val music = AudioManager.STREAM_MUSIC
    val before = audioManager.getStreamVolume(music)
    audioManager.setStreamVolume(music, args.int("volume") ?: DEFAULT_VOLUME, 0)
    try {
        val all = if (args.text("cases", "raw") == "app") appCases else rawCases
        val only = args.text("only")
        for ((name, case) in all.filterKeys { only in it }) {
            step(name) {
                Scene(this@otherApp).use { scene ->
                    scene.phase("tone alone") {}
                    scene.case()
                    put("phases", JsonArray(scene.phases))
                }
            }
        }
    } finally {
        audioManager.setStreamVolume(music, before, 0)
    }
}

private const val DEFAULT_VOLUME = 5
private const val OTHER_DB = -6f
private const val HIGHEST = Int.MAX_VALUE

private val rawCases: Map<String, suspend Scene.() -> Unit> =
    mapOf(
        "refused left behind, released, created" to {
            phase("other on") { other().attach(session, HIGHEST, OTHER_DB) }
            phase("refused") { refused(collect = false) }
            phase("other released") { other().release() }
            phase("created") { createAsBefore() }
        },
        "refused left behind, killed, created" to {
            phase("other on") { other().attach(session, HIGHEST, OTHER_DB) }
            phase("refused") { refused(collect = false) }
            phase("other killed") { killOther() }
            phase("created") { createAsBefore() }
        },
        "refused left behind, other replaces its effect" to {
            phase("other on") { other().attach(session, HIGHEST, OTHER_DB) }
            phase("refused") { refused(collect = false) }
            phase("other replaced") { other().attach(session, HIGHEST, OTHER_DB) }
        },
        "refused and collected, other replaces its effect" to {
            phase("other on") { other().attach(session, HIGHEST, OTHER_DB) }
            phase("refused") { refused(collect = true) }
            phase("other replaced") { other().attach(session, HIGHEST, OTHER_DB) }
            phase("other released") { other().release() }
            phase("created") { createAsBefore() }
        },
        "not tried, killed, created" to {
            phase("other on") { other().attach(session, HIGHEST, OTHER_DB) }
            phase("other killed") { killOther() }
            phase("created") { createAsBefore() }
        },
        "not tried, released, created" to {
            phase("other on") { other().attach(session, HIGHEST, OTHER_DB) }
            phase("other released") { other().release() }
            phase("created") { createAsBefore() }
        },
        "other with the same priority, created" to {
            phase("other on") { other().attach(session, 0, OTHER_DB) }
            phase("created") { createAsBefore() }
        },
        "ours taken over, then an effect starts" to {
            phase("ours on") { createAsBefore() }
            phase("other on") { other().attach(session, HIGHEST, OTHER_DB) }
            phase("another effect started") { startAnother() }
            phase("ours released") { releaseOurs() }
            phase("other released") { other().release() }
        },
        // Whether the looks report the collision that makes the player loud, and whether that can be undone.
        "replaced during looks, then restored" to {
            val reports = AtomicInteger()
            phase("other on") { other().attach(session, HIGHEST, OTHER_DB) }
            phase("replaced") { replaceWhile { looks.isHeldByOther(session) { reports.incrementAndGet() } } }
            phase("after, ${reports.get()} reports") {}
            phase("restored") { if (reports.get() > 0) looks.restoreVolume(setOf(session)) }
        },
    )

private val appCases: Map<String, suspend Scene.() -> Unit> =
    mapOf(
        "held, then released" to {
            phase("other on") { other().attach(session, HIGHEST, OTHER_DB) }
            phase("app on", APP_MS) { startApp() }
            phase("other released", LONG_MS) { other().release() }
        },
        "held, then killed" to {
            phase("other on") { other().attach(session, HIGHEST, OTHER_DB) }
            phase("app on", APP_MS) { startApp() }
            phase("other killed", LONG_MS) { killOther() }
        },
        "held, off, then released" to {
            phase("other on") { other().attach(session, HIGHEST, OTHER_DB) }
            phase("app on", APP_MS) { startApp() }
            phase("other off", LONG_MS) { other().setEnabled(false) }
            phase("other released", LONG_MS) { other().release() }
        },
        "held, replaced again and again" to {
            phase("other on") { other().attach(session, HIGHEST, OTHER_DB) }
            phase("app on", APP_MS) { startApp() }
            repeat(REPLACEMENTS) {
                phase("other replaced") {
                    other().release()
                    delay(it * REPLACE_STEP_MS)
                    other().attach(session, HIGHEST, OTHER_DB)
                }
            }
        },
        "held with the same priority, then released" to {
            phase("other on") { other().attach(session, 0, OTHER_DB) }
            phase("app on", APP_MS) { startApp() }
            phase("other released", LONG_MS) { other().release() }
        },
        "taken over, then released" to {
            phase("app on", APP_MS) { startApp() }
            phase("other on", LONG_MS) { other().attach(session, HIGHEST, OTHER_DB) }
            phase("other replaced", LONG_MS) { other().attach(session, HIGHEST, OTHER_DB) }
            phase("other released", LONG_MS) { other().release() }
        },
        "taken over while paused" to {
            phase("app on", APP_MS) { startApp() }
            phase("paused") { setPaused(true) }
            phase("other on") { other().attach(session, HIGHEST, OTHER_DB) }
            phase("played") { setPaused(false) }
            phase("paused again") { setPaused(true) }
            phase("played again") { setPaused(false) }
        },
        "taken over, then killed" to {
            phase("app on", APP_MS) { startApp() }
            phase("other on", LONG_MS) { other().attach(session, HIGHEST, OTHER_DB) }
            phase("other killed", LONG_MS) { killOther() }
        },
        // Far more often than the app looks. It never finds the session free twice, so ours stays off.
        "replaced during looks" to {
            phase("other on") { other().attach(session, HIGHEST, OTHER_DB) }
            phase("app on", APP_MS) { startApp() }
            phase("replaced") { replaceWhile { controller?.lookAgain(isFirst = true) } }
            phase("after", LONG_MS) {}
        },
        "both create at the same time" to {
            startApp(isFollowing = false)
            phase("app waits", APP_MS) {}
            repeat(RACES) {
                phase("race $it", APP_MS) {
                    coroutineScope {
                        launch(Dispatchers.IO) { isFollowed.value = true }
                        delay(it * RACE_STEP_MS)
                        other().attach(session, 0, OTHER_DB)
                    }
                }
                phase("both off") {
                    isFollowed.value = false
                    other().release()
                }
            }
        },
    )

private const val RACES = 10
private const val RACE_STEP_MS = 3L

/** How often the other app replaces its effect at most, until that collides with one of our looks. */
private const val COLLISIONS = 1500
private const val LOOK_EVERY_MS = 2L
private const val PHASE_MS = 1300L

/** Long enough for the app to have looked twice, and to be measured after. */
private const val LONG_MS = 5800L

/** For the app to find out what the device takes, and to attach. */
private const val APP_MS = 2500L
private const val REPLACEMENTS = 6
private const val REPLACE_STEP_MS = 40L

/** A tone in a session of its own, a meter behind all effects and the volume, and those who fight over the session. */
private class Scene(
    private val run: ProbeRun,
) : AutoCloseable {
    private val tone = ToneSource(run.audioManager)
    val session = tone.sessionId
    val phases = mutableListOf<JsonObject>()
    private val scope = CoroutineScope(Dispatchers.Default)
    private val meter = Visualizer(0)
    private var other: OtherApp? = null
    private var ours: DynamicsProcessing? = null
    val looks = DynamicsProcessingEffects(run.audioManager)
    var controller: EffectController? = null
        private set
    val isFollowed = MutableStateFlow(true)
    private var aloneDb = 0.0

    @Volatile
    private var isLoud = false

    init {
        meter.enabled = false
        meter.measurementMode = Visualizer.MEASUREMENT_MODE_PEAK_RMS
        check(meter.setEnabled(true) == Visualizer.SUCCESS) { "The meter did not turn on" }
        tone.play(Signal.tone(TONE_HZ, Bench.DEFAULT_LEVEL_DB))
    }

    /**
     * Does [action] and follows the level for [lengthMs]. The Visualizer's peak covers its last half second, so not even a short
     * burst is missed. For the same reason the first reading that counts is after that time.
     */
    suspend fun phase(
        name: String,
        lengthMs: Long = PHASE_MS,
        action: suspend () -> Unit,
    ) = coroutineScope {
        val peaks = mutableListOf<Pair<Long, Double>>()
        val started = SystemClock.elapsedRealtime()
        val measured = Visualizer.MeasurementPeakRms()
        val watch =
            launch(Dispatchers.Default) {
                while (isActive) {
                    if (meter.getMeasurementPeakRms(measured) == Visualizer.SUCCESS) {
                        val peak = measured.mPeak / 100.0
                        peaks += SystemClock.elapsedRealtime() - started to peak
                        if (phases.isNotEmpty() && peak > aloneDb + LOUDER_DB) isLoud = true
                    }
                    delay(WATCH_MS)
                }
            }
        val failure = runCatching { action() }.exceptionOrNull()
        val took = SystemClock.elapsedRealtime() - started
        delay(lengthMs)
        watch.cancelAndJoin()
        val last = peaks.last().second
        if (phases.isEmpty()) aloneDb = last
        val loudest = peaks.maxOf { it.second }
        phases +=
            buildJsonObject {
                put("phase", name)
                put("tookMs", took)
                put("endDb", round2(last - aloneDb))
                put("loudestDb", round2(loudest - aloneDb))
                if (phases.isEmpty()) put("aloneDb", round2(aloneDb))
                // How long it was louder than the volume gives. Up to half a second of it is the meter's own.
                val loud = peaks.filter { it.second > aloneDb + LOUDER_DB }.map { it.first }
                if (loud.isNotEmpty()) put("louderMs", "${loud.first()} to ${loud.last()}")
                controller?.let {
                    put(
                        "app",
                        it.state.value.sessions[session]
                            .toString(),
                    )
                }
                failure?.let { put("error", it.toString()) }
            }
    }

    suspend fun other(): OtherApp = other ?: OtherApp.start(run.context).also { other = it }

    fun killOther() {
        other?.kill()
        other = null
    }

    /** What the app did before AUD-29, and what a constructor that throws leaves behind. */
    fun refused(collect: Boolean) {
        check(isRefused()) { "It was not refused" }
        if (collect) {
            Runtime.getRuntime().gc()
            System.runFinalization()
        }
    }

    /** A function of its own, as what it has attached is in use until it returns. */
    private fun isRefused() = runCatching { DynamicsProcessing(0, session, flat()) }.isFailure

    /** As the app did before AUD-29: with one that is on already, it releases that and creates another. */
    fun createAsBefore() {
        val first = DynamicsProcessing(0, session, flat())
        val effect =
            if (first.enabled) {
                first.release()
                DynamicsProcessing(0, session, flat())
            } else {
                first
            }
        ours = effect
        effect.enabled = true
    }

    private fun flat(): DynamicsProcessing.Config {
        val cutoffs = bandCutoffsHz(10)
        return bandConfig(BandStage.PRE, cutoffs, cutoffs.indices.associateWith { -1f }, DEFAULT_FRAME_MS)
    }

    fun releaseOurs() {
        ours?.release()
        ours = null
    }

    /** Any effect that starts or stops makes AudioFlinger tell the volume again, by the source. */
    fun startAnother() {
        val effect = LoudnessEnhancer(session)
        effect.setTargetGain(0)
        effect.enabled = true
        Thread.sleep(START_MS)
        effect.release()
    }

    fun setPaused(isPaused: Boolean) = tone.setPaused(isPaused)

    /** The other app replaces its effect again and again, and [look] runs meanwhile, until the player gets loud once. */
    suspend fun replaceWhile(look: () -> Unit) =
        coroutineScope {
            val looking =
                launch(Dispatchers.IO) {
                    while (isActive) {
                        look()
                        delay(LOOK_EVERY_MS)
                    }
                }
            isLoud = false
            var replaced = 0
            while (!isLoud && replaced < COLLISIONS) {
                other().attach(session, HIGHEST, OTHER_DB)
                replaced++
            }
            looking.cancelAndJoin()
            Log.i("AudioProbe", "Replaced $replaced times, loud: $isLoud")
        }

    fun startApp(isFollowing: Boolean = true) {
        isFollowed.value = isFollowing
        val effects = EffectController(DynamicsProcessingEffects(run.audioManager)).also { controller = it }
        val profile =
            object : ActiveProfile {
                override val current = flowOf(ActiveProcessing("Probe", ProcessingSettings()))

                override suspend fun setBypassed(isBypassed: Boolean) = Unit
            }
        val targets = isFollowed.map { EffectTargets.Players(if (it) listOf(AudioSession(session)) else emptyList()) }
        val processor = Processor(effects, targets, profile, run.audioManager.playback(), flowOf(null))
        scope.launch { processor.run() }
    }

    override fun close() {
        // The tone first, so that nothing is heard of the rest.
        tone.close()
        scope.coroutineContext[kotlinx.coroutines.Job]?.cancel()
        Thread.sleep(CLOSE_MS)
        releaseOurs()
        other?.let { runCatching { it.release() } }
        other?.close()
        meter.release()
    }

    private companion object {
        const val TONE_HZ = 1000.0
        const val WATCH_MS = 40L
        const val START_MS = 100L
        const val CLOSE_MS = 300L
        const val LOUDER_DB = 0.5
    }
}
