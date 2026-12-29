package org.iloni.swell.probe

import android.content.Context
import android.util.Log
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File

const val LOG_TAG = "SwellProbe"

/** Results in `files/probes`, which `run-as` can read, and in logcat. */
class ProbeStore(
    context: Context,
) {
    private val directory = File(context.filesDir, "probes").apply { mkdirs() }
    private val sessionsFile = File(directory, "sessions.jsonl")
    private val recorderFile = File(directory, "recorder.jsonl")
    private val snapshotsFile = File(directory, "snapshots.jsonl")
    private val pretty = Json { prettyPrint = true }

    fun save(
        run: String,
        result: JsonObject,
    ) {
        File(directory, "run-$run.json").writeText(pretty.encodeToString(JsonObject.serializer(), result))
        File(directory, "latest.json").writeText(pretty.encodeToString(JsonObject.serializer(), result))
        // A log entry holds about 4000 bytes, so a longer result comes in numbered parts.
        val parts = result.toString().chunked(LOG_PART)
        parts.forEachIndexed { index, part -> Log.i(LOG_TAG, "RESULT $run ${index + 1}/${parts.size} $part") }
    }

    fun addSessionEvent(event: JsonObject) = append(sessionsFile, event)

    fun sessionEvents(): List<JsonObject> = read(sessionsFile, MAX_EVENTS)

    fun addRecorderEvent(event: JsonObject) = append(recorderFile, event)

    fun recorderEvents(): List<JsonObject> = read(recorderFile, MAX_RECORDER_EVENTS)

    fun addSnapshot(snapshot: JsonObject) = append(snapshotsFile, snapshot)

    fun snapshots(): List<JsonObject> = read(snapshotsFile, MAX_EVENTS)

    private fun append(
        file: File,
        line: JsonObject,
    ) = synchronized(lock) { file.appendText("$line\n") }

    /** The newest [count] lines. One that was cut off when the process died is skipped. */
    private fun read(
        file: File,
        count: Int,
    ): List<JsonObject> =
        synchronized(lock) {
            if (!file.exists()) return emptyList()
            file.readLines().takeLast(count).mapNotNull {
                runCatching { Json.parseToJsonElement(it) as JsonObject }.getOrNull()
            }
        }

    /** Every result kept, as one document. Also written to `report.json`. */
    fun report(): String {
        val runs =
            directory
                .listFiles { file -> file.name.startsWith("run-") }
                .orEmpty()
                .sortedBy { it.name }
                .mapNotNull { file ->
                    runCatching<JsonElement> { Json.parseToJsonElement(file.readText()) }.getOrNull()
                }
        val report =
            buildJsonObject {
                put("runs", JsonArray(runs))
                put("sessionEvents", JsonArray(sessionEvents()))
                put("recorder", JsonArray(recorderEvents()))
                // Settings by name, and never by value unless it is a number: see Snapshots.kt.
                put("snapshots", JsonArray(snapshots()))
            }
        return pretty
            .encodeToString(
                JsonObject.serializer(),
                report,
            ).also { File(directory, "report.json").writeText(it) }
    }

    fun clear() = directory.listFiles().orEmpty().forEach { it.delete() }

    companion object {
        private const val LOG_PART = 3500
        private const val MAX_EVENTS = 200
        private const val MAX_RECORDER_EVENTS = 5000
        private val lock = Any()
    }
}
