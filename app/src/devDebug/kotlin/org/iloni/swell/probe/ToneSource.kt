package org.iloni.swell.probe

import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import kotlin.concurrent.thread
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/** What to play. No tones and no noise is silence. */
data class Signal(
    val tonesHz: List<Double> = emptyList(),
    val noise: Boolean = false,
    val levelDb: Float = MAX_PEAK_DB,
    val left: Boolean = true,
    val right: Boolean = true,
    /** Turns the right channel upside down: a pure difference between the two, with no middle. */
    val invertRight: Boolean = false,
) {
    companion object {
        val Silence = Signal()

        fun tone(
            hz: Double,
            levelDb: Float,
        ) = Signal(tonesHz = listOf(hz), levelDb = levelDb)
    }
}

/** The tool's own playback, in a session of its own. It fades out and in around every change. */
class ToneSource(
    audioManager: AudioManager,
) : AutoCloseable {
    val sessionId: Int = audioManager.generateAudioSessionId()
    val sampleRate: Int =
        audioManager.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)?.toIntOrNull() ?: DEFAULT_SAMPLE_RATE

    private val track: AudioTrack

    @Volatile private var wanted = Signal.Silence

    @Volatile private var running = true

    private val writer: Thread

    init {
        val format =
            AudioFormat
                .Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                .setSampleRate(sampleRate)
                .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                .build()
        val minimum =
            AudioTrack.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_FLOAT)
        track =
            AudioTrack
                .Builder()
                .setAudioAttributes(
                    AudioAttributes
                        .Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build(),
                ).setAudioFormat(format)
                .setBufferSizeInBytes(minimum)
                .setSessionId(sessionId)
                .build()
        track.play()
        writer = thread(name = "probe-tone", block = ::write)
    }

    val routedDevice: AudioDeviceInfo? get() = track.routedDevice

    val bufferFrames: Int get() = track.bufferSizeInFrames

    /** Buffers the system had to fill with silence, which would spoil a measurement. */
    val underruns: Int get() = track.underrunCount

    fun play(signal: Signal) {
        wanted = signal.copy(levelDb = minOf(signal.levelDb, MAX_PEAK_DB))
    }

    /** As a player pauses: the track stays, and nothing is written until it goes on. */
    fun setPaused(isPaused: Boolean) = if (isPaused) track.pause() else track.play()

    private fun write() {
        val chunk = FloatArray(CHUNK_FRAMES * 2)
        val smoothing = (1 - exp(-1.0 / (FADE_SECONDS * sampleRate))).toFloat()
        var playing = Signal.Silence
        var phases = DoubleArray(0)
        var left = 0f
        var right = 0f
        while (running) {
            for (frame in 0 until CHUNK_FRAMES) {
                val next = wanted
                if (next != playing && abs(left) < FADED && abs(right) < FADED) {
                    playing = next
                    phases = DoubleArray(next.tonesHz.size)
                }
                val amplitude = if (next == playing) dbToAmplitude(playing.levelDb.toDouble()).toFloat() else 0f
                left += ((if (playing.left) amplitude else 0f) - left) * smoothing
                right += ((if (playing.right) amplitude else 0f) - right) * smoothing
                val sample = sampleOf(playing, phases)
                chunk[frame * 2] = sample * left
                chunk[frame * 2 + 1] = if (playing.invertRight) -sample * right else sample * right
            }
            // An error means the track is gone, so nothing would pace this loop anymore.
            if (track.write(chunk, 0, chunk.size, AudioTrack.WRITE_BLOCKING) < 0) return
        }
    }

    /** Never above 1, however many tones there are. */
    private fun sampleOf(
        signal: Signal,
        phases: DoubleArray,
    ): Float {
        if (signal.noise) return Random.nextFloat() * 2 - 1
        if (phases.isEmpty()) return 0f
        var sum = 0.0
        for (index in phases.indices) {
            sum += sin(phases[index])
            phases[index] = (phases[index] + 2 * PI * signal.tonesHz[index] / sampleRate) % (2 * PI)
        }
        return (sum / phases.size).toFloat()
    }

    override fun close() {
        wanted = Signal.Silence
        Thread.sleep(FADE_OUT_MS)
        running = false
        writer.join(JOIN_MS)
        track.release()
    }

    companion object {
        private const val DEFAULT_SAMPLE_RATE = 48_000
        private const val CHUNK_FRAMES = 480
        private const val FADE_SECONDS = 0.005
        private const val FADED = 1e-5f
        private const val FADE_OUT_MS = 120L
        private const val JOIN_MS = 1000L

        /** A sine's RMS lies this far below its peak. */
        val SINE_RMS_DB = amplitudeToDb(1 / sqrt(2.0))
    }
}
