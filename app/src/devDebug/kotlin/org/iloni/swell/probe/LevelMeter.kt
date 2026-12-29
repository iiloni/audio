package org.iloni.swell.probe

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.Visualizer
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.concurrent.thread

/** Where a level was read. */
enum class Tap(
    val description: String,
) {
    /** All sessions mixed, which runs after the effects of single sessions. */
    MIX("Visualizer RMS on session 0"),

    /** In AOSP the Visualizer claims the first place in a session's chain, so this is before the effect. */
    SESSION("Visualizer RMS on the effect's own session"),

    MIC("Microphone, level of the tone alone"),
}

class Reading(
    val hz: Double?,
    private val levels: Map<Tap, Double>,
    private val micRmsDb: Double?,
    private val steady: Boolean,
    private val mixPeakDb: Double? = null,
) {
    operator fun get(tap: Tap?): Double? = levels[tap]

    fun toJson(): JsonObject =
        buildJsonObject {
            hz?.let { put("hz", round2(it)) }
            levels[Tap.MIX]?.let { put("mixDb", round2(it)) }
            mixPeakDb?.let { put("mixPeakDb", round2(it)) }
            levels[Tap.SESSION]?.let { put("sessionDb", round2(it)) }
            levels[Tap.MIC]?.let { put("micDb", round2(it)) }
            micRmsDb?.let { put("micRmsDb", round2(it)) }
            if (!steady) put("steady", false)
        }
}

/** Reads levels at every [Tap] there is. One that cannot be opened is left out and says why in [errors]. */
class LevelMeter(
    private val audioManager: AudioManager,
    sessionId: Int,
    useMic: Boolean,
    private val settleMs: Long,
) : AutoCloseable {
    val errors = mutableMapOf<String, String>()

    private val visualizers =
        buildMap {
            open("mixVisualizer") { visualizer(0) }?.let { put(Tap.MIX, it) }
            if (sessionId != 0) open("sessionVisualizer") { visualizer(sessionId) }?.let { put(Tap.SESSION, it) }
        }
    private val mic = if (useMic) open("microphone") { Microphone(audioManager) } else null
    val micSource: String? get() = mic?.source

    /** The rate the output really runs at, and so its effects too. It changes with the route. */
    val mixRateHz: Int? get() = visualizers[Tap.MIX]?.let { it.samplingRate / MILLIHERTZ_PER_HZ }

    private fun <T> open(
        name: String,
        create: () -> T,
    ): T? =
        runCatching(create)
            .onFailure { errors[name] = it.toString() }
            .getOrNull()

    private fun visualizer(session: Int) =
        Visualizer(session).apply {
            try {
                enabled = false
                captureSize = Visualizer.getCaptureSizeRange()[1]
                measurementMode = Visualizer.MEASUREMENT_MODE_PEAK_RMS
                check(setEnabled(true) == Visualizer.SUCCESS) { "Visualizer did not turn on for session $session" }
            } catch (e: IllegalStateException) {
                release()
                throw e
            }
        }

    /**
     * The levels now that the last change has had time to arrive: AOSP's Visualizer averages its last 25 buffers, about
     * half a second, so this waits [settleMs] and then until they stop moving.
     */
    suspend fun read(hz: Double? = null): Reading {
        delay(settleMs)
        var recent = listOf(visualizerLevels())
        var polls = 0
        while (!isSteady(recent) && polls++ < MAX_POLLS) {
            delay(POLL_MS)
            recent = (recent + visualizerLevels()).takeLast(STEADY_COUNT)
        }
        val heard = mic?.latest()
        val levels = recent.last().toMutableMap()
        if (hz != null && heard != null) levels[Tap.MIC] = toneLevelDb(heard, hz, mic.sampleRate)
        return Reading(hz, levels, heard?.let(::rmsDb), isSteady(recent), mixPeakDb())
    }

    private fun isSteady(recent: List<Map<Tap, Double>>): Boolean =
        recent.size == STEADY_COUNT &&
            recent.first().keys.all { tap ->
                val values = recent.mapNotNull { it[tap] }
                values.max() - values.min() < STEADY_DB
            }

    private fun visualizerLevels(): Map<Tap, Double> =
        visualizers
            .mapNotNull { (tap, visualizer) ->
                val measured = Visualizer.MeasurementPeakRms()
                val status = visualizer.getMeasurementPeakRms(measured)
                if (status == Visualizer.SUCCESS) tap to measured.mRms / MILLIBELS_PER_DB else null
            }.toMap()

    private fun mixPeakDb(): Double? {
        val measured = Visualizer.MeasurementPeakRms()
        val status = visualizers[Tap.MIX]?.getMeasurementPeakRms(measured)
        return if (status == Visualizer.SUCCESS) measured.mPeak / MILLIBELS_PER_DB else null
    }

    /** The RMS of the mix from its waveform: a second opinion on the Visualizer's own measurement, in 8 bits only. */
    suspend fun mixWaveformDb(): Double? {
        val visualizer = visualizers[Tap.MIX] ?: return null
        val scaling = visualizer.scalingMode
        visualizer.scalingMode = Visualizer.SCALING_MODE_AS_PLAYED
        try {
            val wave = ByteArray(visualizer.captureSize)
            // What it captured before still has the other scaling.
            delay(SCALING_MS)
            val powers =
                List(WAVEFORMS) {
                    delay(POLL_MS)
                    if (visualizer.getWaveForm(wave) != Visualizer.SUCCESS) return null
                    // Unsigned, with silence in the middle.
                    dbToAmplitude(rmsDb(FloatArray(wave.size) { ((wave[it].toInt() and 0xff) - 128) / 128f }))
                }
            return amplitudeToDb(powers.average())
        } finally {
            visualizer.scalingMode = scaling
        }
    }

    /** Magnitudes of one capture of the mix, bin by bin, or null without that Visualizer. */
    fun mixSpectrum(): FloatArray? {
        val visualizer = visualizers[Tap.MIX] ?: return null
        val fft = ByteArray(visualizer.captureSize)
        if (visualizer.getFft(fft) != Visualizer.SUCCESS) return null
        return FloatArray(fft.size / 2) { bin ->
            if (bin == 0) {
                0f
            } else {
                kotlin.math.hypot(fft[bin * 2].toFloat(), fft[bin * 2 + 1].toFloat())
            }
        }
    }

    override fun close() {
        visualizers.values.forEach { it.release() }
        mic?.close()
    }

    companion object {
        private const val MILLIBELS_PER_DB = 100.0
        private const val MILLIHERTZ_PER_HZ = 1000
        private const val STEADY_COUNT = 3
        private const val STEADY_DB = 0.15
        private const val POLL_MS = 100L
        private const val MAX_POLLS = 15
        private const val WAVEFORMS = 5
        private const val SCALING_MS = 500L
    }
}

/** Keeps the last [WINDOW_SECONDS] heard, with as little processing as the device offers. */
class Microphone(
    audioManager: AudioManager,
) : AutoCloseable {
    val sampleRate = 48_000
    private val unprocessed =
        audioManager.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED)?.toBoolean() == true
    val source = if (unprocessed) "UNPROCESSED" else "VOICE_RECOGNITION"

    private val record: AudioRecord
    private val ring = FloatArray((sampleRate * WINDOW_SECONDS).toInt())
    private var position = 0

    @Volatile private var running = true
    private val reader: Thread

    init {
        record = createRecord()
        check(record.state == AudioRecord.STATE_INITIALIZED) { "The microphone could not be opened" }
        record.startRecording()
        reader = thread(name = "probe-mic", block = ::readAll)
    }

    // Without the permission the constructor fails, and LevelMeter reports that.
    @SuppressLint("MissingPermission")
    private fun createRecord(): AudioRecord {
        val channel = AudioFormat.CHANNEL_IN_MONO
        val encoding = AudioFormat.ENCODING_PCM_FLOAT
        return AudioRecord
            .Builder()
            .setAudioSource(
                if (unprocessed) MediaRecorder.AudioSource.UNPROCESSED else MediaRecorder.AudioSource.VOICE_RECOGNITION,
            ).setAudioFormat(
                AudioFormat
                    .Builder()
                    .setSampleRate(sampleRate)
                    .setChannelMask(channel)
                    .setEncoding(encoding)
                    .build(),
            ).setBufferSizeInBytes(2 * AudioRecord.getMinBufferSize(sampleRate, channel, encoding))
            .build()
    }

    private fun readAll() {
        val chunk = FloatArray(CHUNK)
        while (running) {
            val count = record.read(chunk, 0, chunk.size, AudioRecord.READ_BLOCKING)
            if (count < 0) return
            synchronized(ring) {
                for (index in 0 until count) {
                    ring[position] = chunk[index]
                    position = (position + 1) % ring.size
                }
            }
        }
    }

    fun latest(): FloatArray = synchronized(ring) { FloatArray(ring.size) { ring[(position + it) % ring.size] } }

    override fun close() {
        running = false
        record.stop()
        reader.join(JOIN_MS)
        record.release()
    }

    companion object {
        private const val WINDOW_SECONDS = 0.4
        private const val CHUNK = 960
        private const val JOIN_MS = 1000L
    }
}
