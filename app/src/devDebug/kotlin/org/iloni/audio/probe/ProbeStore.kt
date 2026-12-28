package org.iloni.audio.probe

import android.content.Context
import android.util.Log
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File

const val LOG_TAG = "AudioProbe"

/** Results in `files/probes`, which `run-as` can read, and in logcat. */
class ProbeStore(
    context: Context,
) {
    private val directory = File(context.filesDir, "probes").apply { mkdirs() }
    private val sessionsFile = File(directory, "sessions.jsonl")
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

    fun addSessionEvent(event: JsonObject) = synchronized(lock) { sessionsFile.appendText("$event\n") }

    fun sessionEvents(): List<JsonObject> =
        synchronized(lock) {
            if (!sessionsFile.exists()) return emptyList()
            sessionsFile.readLines().takeLast(MAX_EVENTS).mapNotNull {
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
        private val lock = Any()
    }
}
