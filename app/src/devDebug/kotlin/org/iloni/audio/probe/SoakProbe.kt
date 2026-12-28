package org.iloni.audio.probe

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.Instant
import kotlin.math.abs

private const val CHANNEL = "probes"

/** Android wants a channel and an icon; the text says which test runs. */
fun Service.probeNotification(text: String): Notification {
    val manager = getSystemService(NotificationManager::class.java)
    manager.createNotificationChannel(NotificationChannel(CHANNEL, "Audio probes", NotificationManager.IMPORTANCE_LOW))
    return Notification
        .Builder(this, CHANNEL)
        .setSmallIcon(android.R.drawable.ic_media_play)
        .setContentTitle("Audio probes")
        .setContentText(text)
        .setOngoing(true)
        .build()
}

/** Probe E: starts or stops [SoakService], or shows how far it is. */
suspend fun ProbeRun.foregroundService() {
    when (val action = args.text("action", "status")) {
        "start" -> {
            step("start") {
                val session =
                    when (val wanted = args.text("session", "own")) {
                        "own" -> {
                            SoakService.OWN_SESSION
                        }

                        "last" -> {
                            val events = ProbeStore(context).sessionEvents()
                            requireNotNull(lastOpenSession(events, SPOTIFY, bootCount(context))) { "No session" }
                        }

                        else -> {
                            requireNotNull(wanted.toIntOrNull()) { "session must be own, last or a number" }
                        }
                    }
                val service =
                    Intent(context, SoakService::class.java)
                        .putExtra(SoakService.TYPE, args.text("type", SoakService.MEDIA_PLAYBACK))
                        .putExtra(SoakService.SESSION, session)
                        .putExtra(SoakService.MINUTES, args.float("minutes", 10f))
                        .putExtra(SoakService.EVERY_SECONDS, args.float("every", 10f))
                // Refused here if the app may not start one from the background.
                put("started", context.startForegroundService(service)?.shortClassName)
            }
        }

        "stop" -> {
            step("stop") { put("stopped", SoakService.stop(context)) }
        }

        "status" -> {}

        else -> {
            error("Unknown action: $action")
        }
    }
    step("status") { put("service", SoakService.status) }
}

/**
 * Keeps an effect on a session from a foreground service and changes it at every tick, and creates it anew now and then.
 * With its own quiet tone it also measures that the changes arrive. Each tick goes to logcat; the result has them all.
 */
class SoakService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val ticks = mutableListOf<JsonObject>()
    private var started: JsonObject? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        if (intent == null || started != null) return START_NOT_STICKY
        val typeName = intent.getStringExtra(TYPE) ?: MEDIA_PLAYBACK
        val type =
            if (typeName == SPECIAL_USE) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            } else {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            }
        val session = intent.getIntExtra(SESSION, OWN_SESSION)
        val minutes = intent.getFloatExtra(MINUTES, 10f)
        val everyMs = (intent.getFloatExtra(EVERY_SECONDS, 10f) * 1000).toLong().coerceAtLeast(MIN_TICK_MS)
        val asked =
            buildJsonObject {
                put("at", Instant.now().toString())
                put("type", typeName)
                put("session", if (session == OWN_SESSION) "own" else session.toString())
                put("minutes", minutes)
            }
        started = asked
        running = true
        try {
            startForeground(NOTIFICATION, probeNotification("Foreground service test, $typeName"), type)
        } catch (
            // The kinds of refusal are what this probe is about, and they share no type.
            @Suppress("TooGenericExceptionCaught") e: RuntimeException,
        ) {
            finish("startForeground refused: $e")
            return START_NOT_STICKY
        }
        scope.launch {
            val end =
                try {
                    soak(session, SystemClock.elapsedRealtime() + (minutes * 60_000).toLong(), everyMs)
                    "ran its whole time"
                } catch (e: CancellationException) {
                    throw e
                } catch (
                    @Suppress("TooGenericExceptionCaught") e: Exception,
                ) {
                    "failed: $e"
                }
            finish(end)
        }
        return START_NOT_STICKY
    }

    private suspend fun soak(
        wanted: Int,
        until: Long,
        everyMs: Long,
    ) {
        val audio = getSystemService(AudioManager::class.java)
        val tone = if (wanted == OWN_SESSION) ToneSource(audio) else null
        val session = tone?.sessionId ?: wanted
        try {
            tone?.play(Signal.tone(TONE_HZ, Bench.DEFAULT_LEVEL_DB))
            // The Visualizer needs the microphone permission, which the system may withhold in the background. The
            // microphone itself is left alone.
            LevelMeter(audio, session, useMic = false, settleMs = SETTLE_MS).use { meter ->
                var before: Double? = null
                var tick = 0
                while (SystemClock.elapsedRealtime() < until) {
                    val curve = if (tick % 2 == 0) Curve.FLAT else Curve.QUIET
                    val begun = SystemClock.elapsedRealtime()
                    var level: Double? = null
                    val entry =
                        buildJsonObject {
                            put("tick", tick)
                            put("at", Instant.now().toString())
                            put("screenOn", getSystemService(PowerManager::class.java).isInteractive)
                            put("curve", curve.name)
                            try {
                                if (tick % RECREATE_EVERY == 0) {
                                    AttachedEffects.attach(this@SoakService, session, curve)
                                    put("created", true)
                                } else {
                                    AttachedEffects.setCurve(session, curve)
                                }
                                level = check(meter, session, curve, before.takeIf { curve == Curve.QUIET })
                            } catch (e: CancellationException) {
                                throw e
                            } catch (
                                @Suppress("TooGenericExceptionCaught") e: Exception,
                            ) {
                                put("error", e.toString())
                            }
                            tone?.let { put("underruns", it.underruns) }
                        }
                    before = level
                    ticks += entry
                    status = entry
                    Log.i(LOG_TAG, "SOAK $entry")
                    tick++
                    delay((everyMs - (SystemClock.elapsedRealtime() - begun)).coerceAtLeast(0))
                }
            }
        } finally {
            tone?.close()
            // Also when stopped early: another app must not stay quieter for it.
            AttachedEffects.release(session)
        }
    }

    /** Puts what the effect reads back and what the mix measures in the tick, and returns the level. */
    private suspend fun JsonObjectBuilder.check(
        meter: LevelMeter,
        session: Int,
        curve: Curve,
        flatDb: Double?,
    ): Double? {
        val state = AttachedEffects.check(session)
        put("hasControl", state.hasControl)
        put("enabled", state.enabled)
        put("readBackGainDb", state.gainDb)
        val now = meter.read()
        put("levels", now.toJson())
        meter.errors.forEach { (name, error) -> put("${name}Error", error) }
        val level = now[Tap.MIX]
        if (level != null && flatDb != null) {
            val change = level - flatDb
            put("changeDb", round2(change))
            put("arrived", abs(change - curve.gainDb(TONE_HZ)) < TOLERANCE_DB)
        }
        return level
    }

    private fun finish(end: String) {
        val asked = started ?: return
        started = null
        running = false
        val gaps = ticks.count { it.containsKey("error") }
        val result =
            buildJsonObject {
                put("run", "e")
                put("probe", "e")
                put("asked", asked)
                put("end", end)
                put("ticks", ticks.size)
                put("ticksWithErrors", gaps)
                val measured = ticks.filter { it.containsKey("arrived") }
                put("measured", measured.size)
                put("arrived", measured.count { it["arrived"].toString() == "true" })
                val run = ProbeRun(this@SoakService, Args.of())
                put("device", run.deviceJson())
                put("output", run.outputJson())
                put("steps", JsonArray(ticks))
            }
        ProbeStore(this).save("${asked["at"].toString().filter(Char::isDigit).take(RUN_DIGITS)}-e", result)
        status = JsonObject(result.filterKeys { it != "steps" })
        Log.i(LOG_TAG, "DONE e: $end")
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        finish("stopped before its time")
        super.onDestroy()
    }

    companion object {
        const val TYPE = "type"
        const val SESSION = "session"
        const val MINUTES = "minutes"
        const val EVERY_SECONDS = "every"
        const val MEDIA_PLAYBACK = "mediaPlayback"
        const val SPECIAL_USE = "specialUse"
        const val OWN_SESSION = -1
        private const val NOTIFICATION = 1
        private const val MIN_TICK_MS = 3000L
        private const val SETTLE_MS = 900L
        private const val RECREATE_EVERY = 6
        private const val TONE_HZ = 1000.0
        private const val TOLERANCE_DB = 3.0
        private const val RUN_DIGITS = 14

        /** While it runs, its sound and its effect would spoil any other measurement. */
        @Volatile var running = false
            private set

        /** The last tick, or the result of the last run. */
        @Volatile var status: JsonObject = JsonObject(emptyMap())
            private set

        fun stop(context: Context): Boolean = context.stopService(Intent(context, SoakService::class.java))
    }
}
