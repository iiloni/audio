package org.iloni.swell.probe

import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.audiofx.AudioEffect
import android.net.Uri
import android.provider.Settings
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.Instant

private val soundWords =
    Regex(
        "dolby|atmos|sound|audio|upscal|uhq|equali[sz]|(^|_)eq(_|$)|volume|music|spatial|effect",
        RegexOption.IGNORE_CASE,
    )
private val plainNumber = Regex("-?[0-9]{1,6}(\\.[0-9]{1,4})?")

/** A setting's value as a report may show it: small numbers as they are, and anything else only as what it was like. */
fun safeSetting(
    value: String?,
    redaction: Redaction,
): String =
    when {
        value == null -> "null"
        value.isEmpty() -> "empty"
        value.matches(plainNumber) || value == "true" || value == "false" -> value
        else -> redaction.label("text", value).orEmpty()
    }

private val address = Regex("(?<![0-9a-f])[0-9a-f]{2}([:_-]?[0-9a-f]{2}){5}(?![0-9a-f])", RegexOption.IGNORE_CASE)

/** A setting's name, in which Android puts the Bluetooth address when it keeps the setting for one device. */
fun safeSettingName(
    name: String,
    redaction: Redaction,
): String = name.replace(address) { redaction.label("address", it.value).orEmpty() }

/** What changed between two snapshots, as `before -> after` by name. */
fun differences(
    before: Map<String, String>,
    after: Map<String, String>,
): Map<String, String> =
    (before.keys + after.keys)
        .sorted()
        .filter { before[it] != after[it] }
        .associateWith { "${before[it] ?: "absent"} -> ${after[it] ?: "absent"}" }

/**
 * Everything about the device's own sound effects that an app without permissions can read, by name. Taken before and
 * after the owner switches one, two of these show what gives it away.
 */
fun soundState(context: Context): Map<String, String> {
    val redaction = Redaction.of(context)
    val state = sortedMapOf<String, String>()
    val tables =
        mapOf(
            "system" to Settings.System.CONTENT_URI,
            "secure" to Settings.Secure.CONTENT_URI,
            "global" to Settings.Global.CONTENT_URI,
        )
    for ((table, uri) in tables) {
        runCatching { settingsOf(context, uri) }
            .onSuccess { all ->
                all.forEach { (name, value) ->
                    state["$table/${safeSettingName(name, redaction)}"] = safeSetting(value, redaction)
                }
            }.onFailure { state["$table (error)"] = it.toString() }
    }
    val audio = context.getSystemService(AudioManager::class.java)
    AudioEffect.queryEffects().orEmpty().forEach { state["effect/${it.uuid}"] = "${it.name}, ${it.implementor}" }
    val spatializer = audio.spatializer
    val media = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build()
    val surround =
        AudioFormat
            .Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(48_000)
            .setChannelMask(AudioFormat.CHANNEL_OUT_5POINT1)
            .build()
    state["spatializer/available"] = spatializer.isAvailable.toString()
    state["spatializer/enabled"] = spatializer.isEnabled.toString()
    state["spatializer/level"] = spatializer.immersiveAudioLevel.toString()
    state["spatializer/surround"] = spatializer.canBeSpatialized(media, surround).toString()
    for (name in listOf(
        "com.sec.android.app.soundalive",
        "com.samsung.android.soundassistant",
        "com.sec.hearingadjust",
    )) {
        state["package/$name"] =
            try {
                val info = context.packageManager.getPackageInfo(name, 0)
                "${info.versionName}, " + if (info.applicationInfo?.enabled == true) "enabled" else "disabled"
            } catch (_: PackageManager.NameNotFoundException) {
                "not installed"
            }
    }
    return state
}

private fun settingsOf(
    context: Context,
    table: Uri,
): Map<String, String?> =
    buildMap {
        context.contentResolver.query(table, arrayOf("name", "value"), null, null, null)?.use { rows ->
            while (rows.moveToNext()) rows.getString(0)?.let { put(it, rows.getString(1)) }
        }
    }

/** Saves a snapshot and reports what is about sound in it, and everything that changed since the one before. */
suspend fun ProbeRun.soundSnapshot() =
    step("snapshot") {
        val store = ProbeStore(context)
        val name = args.text("name", "unnamed").take(40)
        val before = store.snapshots().lastOrNull()
        val state = soundState(context)
        store.addSnapshot(
            buildJsonObject {
                put("at", Instant.now().toString())
                put("name", name)
                put("state", state.toJson())
            },
        )
        put("name", name)
        put("aboutSound", state.filterKeys { soundWords.containsMatchIn(it) || "/" !in it }.toJson())
        put("readable", state.size)
        if (before != null) {
            val old = (before["state"] as JsonObject).mapValues { (it.value as JsonPrimitive).content }
            put("comparedWith", before["name"] ?: JsonPrimitive("unnamed"))
            put("changed", differences(old, state).toJson())
        }
    }

private fun Map<String, String>.toJson() = JsonObject(mapValues { JsonPrimitive(it.value) })

/** All snapshots' names and times, without their content. */
fun snapshotNames(store: ProbeStore) =
    JsonArray(store.snapshots().map { JsonObject(it.filterKeys { key -> key != "state" }) })
