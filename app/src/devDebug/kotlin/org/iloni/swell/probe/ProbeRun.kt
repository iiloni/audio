package org.iloni.swell.probe

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** A command's parameters. `am` types its extras, so all are taken as text, whichever flag was used. */
class Args(
    private val values: Map<String, String>,
) {
    fun text(
        name: String,
        default: String = "",
    ): String = values[name] ?: default

    fun int(name: String): Int? =
        values[name]?.let { requireNotNull(it.toIntOrNull()) { "$name must be a number: $it" } }

    fun float(
        name: String,
        default: Float,
    ): Float = values[name]?.let { requireNotNull(it.toFloatOrNull()) { "$name must be a number: $it" } } ?: default

    fun toJson() = JsonObject(values.mapValues { JsonPrimitive(it.value) })

    companion object {
        fun of(vararg values: Pair<String, String>) = Args(values.toMap())

        @Suppress("DEPRECATION")
        fun of(extras: Bundle?) = Args(extras?.keySet().orEmpty().associateWith { extras?.get(it).toString() })
    }
}

/** What one probe run has at hand, and the steps it has finished. */
class ProbeRun(
    val context: Context,
    val args: Args,
) {
    val audioManager: AudioManager = context.getSystemService(AudioManager::class.java)
    val steps = mutableListOf<JsonObject>()
    val frameMs = args.float("frameMs", DEFAULT_FRAME_MS)
    val settleMs = args.float("settleMs", 900f).toLong()

    /** Whether to listen too: only on the device's own speaker, where a microphone hears it. */
    val useMic: Boolean
        get() =
            when (args.text("mic", "auto")) {
                "on" -> true
                "off" -> false
                else -> mediaOutput() == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
            }

    fun mediaOutput(): Int? = mediaOutputs().firstOrNull()?.type

    fun mediaOutputs(): List<AudioDeviceInfo> =
        audioManager.getAudioDevicesForAttributes(
            AudioAttributes
                .Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .build(),
        )

    /** Records what [block] finds, and its exception in place of the rest if it fails. The next step runs regardless. */
    suspend fun step(
        name: String,
        block: suspend JsonObjectBuilder.() -> Unit,
    ) {
        Log.i(LOG_TAG, "STEP $name")
        steps +=
            buildJsonObject {
                put("step", name)
                try {
                    block()
                } catch (e: CancellationException) {
                    throw e
                } catch (
                    @Suppress("TooGenericExceptionCaught") e: Throwable,
                ) {
                    put("error", e.toString())
                    e.stackTrace.firstOrNull { "audiofx" in it.className }?.let { put("errorAt", it.toString()) }
                    Log.w(LOG_TAG, "$name failed", e)
                }
            }
    }

    fun deviceJson() =
        buildJsonObject {
            put("model", Build.MODEL)
            put("manufacturer", Build.MANUFACTURER)
            put("api", Build.VERSION.SDK_INT)
            put("release", Build.VERSION.RELEASE)
            put("build", Build.DISPLAY)
        }

    fun outputJson() =
        buildJsonObject {
            val stream = AudioManager.STREAM_MUSIC
            val volume = audioManager.getStreamVolume(stream)
            put("types", JsonArray(mediaOutputs().map { JsonPrimitive(deviceTypeName(it.type)) }))
            put("volume", volume)
            put("maxVolume", audioManager.getStreamMaxVolume(stream))
            mediaOutput()?.let { type ->
                runCatching { put("volumeDb", audioManager.getStreamVolumeDb(stream, volume, type)) }
            }
            put("primarySampleRate", audioManager.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE))
            put("primaryFramesPerBuffer", audioManager.getProperty(AudioManager.PROPERTY_OUTPUT_FRAMES_PER_BUFFER))
            put("otherMusicPlaying", audioManager.isMusicActive)
        }
}

private val deviceTypeNames: Map<Int, String> by lazy {
    AudioDeviceInfo::class.java.fields
        .filter { it.name.startsWith("TYPE_") && it.type == Int::class.javaPrimitiveType }
        .associate { it.getInt(null) to it.name.removePrefix("TYPE_") }
}

/** The name of the constant, such as `BLUETOOTH_A2DP`. */
fun deviceTypeName(type: Int): String = deviceTypeNames[type] ?: "type $type"
