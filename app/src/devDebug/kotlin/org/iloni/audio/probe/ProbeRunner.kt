package org.iloni.audio.probe

import android.app.ActivityManager
import android.content.Context
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Runs one probe at a time, whether a button or adb asked for it. */
object ProbeRunner {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val turn = Mutex()
    private val idFormat = DateTimeFormatter.ofPattern("MMdd-HHmmss-SSS").withZone(ZoneId.systemDefault())
    private val mutableStatus = MutableStateFlow("Idle")
    val status: StateFlow<String> = mutableStatus

    /** [inForeground] waits for the tool's screen: Android gives a background app neither microphone nor playback. */
    fun submit(
        context: Context,
        probe: String,
        args: Args,
        inForeground: Boolean,
        fromBroadcast: Boolean = false,
    ): Job {
        val app = context.applicationContext
        if (probe == "stop") {
            scope.coroutineContext[Job]?.children?.forEach { it.cancel() }
            SoakService.stop(app)
            AttachedEffects.releaseAll()
            Log.i(LOG_TAG, "STOPPED")
            return Job().apply { complete() }
        }
        return scope.launch { turn.withLock { run(app, probe, args, inForeground, fromBroadcast) } }
    }

    private suspend fun run(
        context: Context,
        probe: String,
        args: Args,
        inForeground: Boolean,
        fromBroadcast: Boolean,
    ) {
        val store = ProbeStore(context)
        val id = "${idFormat.format(Instant.now())}-$probe"
        mutableStatus.value = "Running $probe"
        Log.i(LOG_TAG, "START $id")
        val foreground = !inForeground || awaitForeground()
        var failure: Throwable? = null
        var probeRun: ProbeRun? = null
        try {
            val run = ProbeRun(context, args).also { probeRun = it }
            if (measures(probe, args)) {
                // In the background the system would freeze it halfway, with its effect left on.
                check(!fromBroadcast) { "This probe needs the tool's screen: start ProbeCommandActivity instead" }
                check(!SoakService.running) { "Probe E is running, and both would measure each other: stop it first" }
            }
            when (probe) {
                "a" -> run.bandLimits()
                "b" -> run.dynamics()
                "c" -> run.implementation()
                "d" -> run.sessions()
                "e" -> run.foregroundService()
                "f" -> run.visualizer()
                "g" -> run.connections()
                "path" -> run.path()
                "rate" -> run.rateChange()
                "listen" -> run.listen()
                "other" -> run.otherApp()
                "report" -> store.report()
                "clear" -> store.clear()
                else -> throw IllegalArgumentException("Unknown probe: $probe")
            }
        } catch (e: CancellationException) {
            failure = e
            throw e
        } catch (
            // A probe must never take the tool down with it: what went wrong is the result.
            @Suppress("TooGenericExceptionCaught") e: Throwable,
        ) {
            failure = e
            Log.w(LOG_TAG, "$probe failed", e)
        } finally {
            val result =
                buildJsonObject {
                    put("run", id)
                    put("probe", probe)
                    put("asked", args.toJson())
                    if (!foreground) put("warning", "The tool's screen did not come to the foreground")
                    probeRun?.let {
                        put("device", it.deviceJson())
                        put("output", it.outputJson())
                        put("steps", JsonArray(it.steps))
                    }
                    failure?.let { put("error", it.toString()) }
                }
            if (probe != "report" && probe != "clear") store.save(id, result)
            Log.i(LOG_TAG, "DONE $id")
            mutableStatus.value = "Finished $probe\n\n$result"
        }
    }

    /** Whether a probe plays or measures for a while, instead of only looking or switching something. */
    fun measures(
        probe: String,
        args: Args,
    ): Boolean =
        probe in listOf("a", "b", "f", "path", "rate", "listen", "other") ||
            (probe == "d" && args.text("action") == "measure")

    private suspend fun awaitForeground(): Boolean {
        val state = ActivityManager.RunningAppProcessInfo()
        repeat(FOREGROUND_POLLS) {
            ActivityManager.getMyMemoryState(state)
            if (state.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND) return true
            delay(FOREGROUND_POLL_MS)
        }
        return false
    }

    private const val FOREGROUND_POLLS = 30
    private const val FOREGROUND_POLL_MS = 100L
}
