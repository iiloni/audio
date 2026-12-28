package org.iloni.audio.probe

import android.media.audiofx.Visualizer
import android.os.SystemClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.put
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.hypot

private const val TONE_HZ = 1000.0
private const val BOOST_DB = 12f
private const val RATE_MS = 2000L

/** Probe F: what the Visualizer offers, and whether its spectrum shows the sound before or after the effect. */
suspend fun ProbeRun.visualizer() {
    // Another app's session, for how it captures there. The tone below always plays in the tool's own.
    val other = args.int("session")
    Bench(this, BOOST_DB).use { bench ->
        step("offers") {
            put("captureSizeRange", Visualizer.getCaptureSizeRange().joinToString("-"))
            put("maxCaptureRateMilliHz", Visualizer.getMaxCaptureRate())
        }
        bench.calibrate()
        bench.tone.play(Signal.tone(TONE_HZ, bench.levelDb))
        val sessions = listOfNotNull(0, bench.session, other).distinct()
        for (session in sessions) {
            val name = sessionName(session, bench)
            step("capture rate, $name") { captureRate(session) }
        }
    }
    // With no other Visualizer open: a second one in a session is only another handle to the first, wherever that sits.
    val level = safeLevelDb(args.float("level", Bench.DEFAULT_LEVEL_DB), BOOST_DB)
    ToneSource(audioManager).use { tone ->
        tone.play(Signal.tone(TONE_HZ, level))
        for (effectFirst in listOf(false, true)) {
            for (session in listOf(0, tone.sessionId)) {
                val order = if (effectFirst) "effect first" else "visualizer first"
                val where = if (session == 0) "session 0" else "own session"
                step("tap, $where, $order") { tapOf(tone.sessionId, session, effectFirst) }
            }
        }
    }
}

private fun sessionName(
    session: Int,
    bench: Bench,
) = when (session) {
    0 -> "session 0"
    bench.session -> "own session"
    else -> "session $session"
}

private suspend fun JsonObjectBuilder.captureRate(session: Int) {
    val waves = AtomicInteger()
    val spectra = AtomicInteger()
    val visualizer = onMain { Visualizer(session) }
    try {
        visualizer.enabled = false
        val size = Visualizer.getCaptureSizeRange()[1]
        put("setCaptureSize", visualizer.setCaptureSize(size))
        put("captureSize", visualizer.captureSize)
        put("samplingRateMilliHz", visualizer.samplingRate)
        put(
            "defaultScalingMode",
            if (visualizer.scalingMode ==
                Visualizer.SCALING_MODE_AS_PLAYED
            ) {
                "AS_PLAYED"
            } else {
                "NORMALIZED"
            },
        )
        val listener =
            object : Visualizer.OnDataCaptureListener {
                override fun onWaveFormDataCapture(
                    visualizer: Visualizer,
                    waveform: ByteArray,
                    samplingRate: Int,
                ) {
                    waves.incrementAndGet()
                }

                override fun onFftDataCapture(
                    visualizer: Visualizer,
                    fft: ByteArray,
                    samplingRate: Int,
                ) {
                    spectra.incrementAndGet()
                }
            }
        put("setListener", visualizer.setDataCaptureListener(listener, Visualizer.getMaxCaptureRate(), true, true))
        put("enable", visualizer.setEnabled(true))
        delay(RATE_MS)
        put("waveformsPerSecond", waves.get() * 1000.0 / RATE_MS)
        put("spectraPerSecond", spectra.get() * 1000.0 / RATE_MS)

        // Without the listener's limit: how often a new capture is really there.
        var different = 0
        var last = 0
        val until = SystemClock.elapsedRealtime() + RATE_MS
        val wave = ByteArray(visualizer.captureSize)
        while (SystemClock.elapsedRealtime() < until) {
            if (visualizer.getWaveForm(wave) == Visualizer.SUCCESS) {
                val hash = wave.contentHashCode()
                if (hash != last) different++
                last = hash
            }
            delay(POLL_MS)
        }
        put("newCapturesPerSecondWhenPolled", different * 1000.0 / RATE_MS)
    } finally {
        visualizer.release()
    }
}

/** Its callbacks come on the thread that created it, which needs a looper. */
private suspend fun <T> onMain(create: () -> T): T = withContext(Dispatchers.Main) { create() }

private suspend fun JsonObjectBuilder.tapOf(
    playing: Int,
    session: Int,
    effectFirst: Boolean,
) {
    val frameMs = DEFAULT_FRAME_MS
    val cutoffs = bandCutoffsHz(10)
    val band = bandIndexOf(cutoffs, TONE_HZ)
    var visualizer: Visualizer? = null

    fun open() =
        Visualizer(session).apply {
            enabled = false
            captureSize = Visualizer.getCaptureSizeRange()[1]
            scalingMode = Visualizer.SCALING_MODE_AS_PLAYED
            enabled = true
        }
    try {
        if (!effectFirst) visualizer = open()
        withEffect(playing, bandConfig(BandStage.PRE, cutoffs, emptyMap(), frameMs)) { effect ->
            val capture = visualizer ?: open().also { visualizer = it }
            delay(CAPTURE_SETTLE_MS)
            val flat = capture.toneMagnitude()
            effect.setPreEqBandAllChannelsTo(band, eqBand(cutoffs[band], BOOST_DB))
            delay(CAPTURE_SETTLE_MS)
            val boosted = capture.toneMagnitude()
            put("flatDb", round2(amplitudeToDb(flat)))
            put("boostedDb", round2(amplitudeToDb(boosted)))
            val change = amplitudeToDb(boosted) - amplitudeToDb(flat)
            put("changeDb", round2(change))
            put("boostDb", BOOST_DB)
            put(
                "taps",
                when {
                    flat <= 0 -> "unknown: too quiet for its 8 bits, see calibrate or raise the volume"
                    change > BOOST_DB * 2 / 3 -> "after the effect"
                    change < BOOST_DB / 3 -> "before the effect"
                    else -> "unclear"
                },
            )
        }
    } finally {
        visualizer?.release()
    }
}

/** The tone's strength in the spectrum, its neighboring bins included, averaged over captures. 1 is full scale. */
private suspend fun Visualizer.toneMagnitude(): Double {
    val fft = ByteArray(captureSize)
    val bin = (TONE_HZ * captureSize / (samplingRate / 1000.0)).toInt()
    val magnitudes =
        List(CAPTURES) {
            delay(CAPTURE_MS)
            if (getFft(fft) != Visualizer.SUCCESS) {
                0.0
            } else {
                (bin - 2..bin + 2).sumOf { k ->
                    val magnitude = hypot(fft[2 * k].toDouble(), fft[2 * k + 1].toDouble())
                    magnitude * magnitude
                }
            }
        }
    return kotlin.math.sqrt(magnitudes.average()) / FFT_FULL_SCALE
}

private const val CAPTURES = 10
private const val CAPTURE_MS = 50L
private const val CAPTURE_SETTLE_MS = 600L
private const val POLL_MS = 5L
private const val FFT_FULL_SCALE = 128.0
