package org.iloni.swell.visualizer

import android.media.audiofx.Visualizer
import android.util.Log

/** Android's [Visualizer] on a session. It refuses without the microphone permission. */
object VisualizerCaptures : Captures {
    private const val TAG = "VisualizerCaptures"

    override fun open(
        sessionId: Int,
        scaling: SpectrumScaling,
    ): Capture? =
        try {
            // Not a try-out: a Visualizer changes no sound, so one that fails half-way leaves nothing to be heard.
            val visualizer = Visualizer(sessionId)
            try {
                VisualizerCapture(visualizer, scaling)
            } catch (e: RuntimeException) {
                visualizer.release()
                throw e
            }
        } catch (e: RuntimeException) {
            // The platform throws bare RuntimeExceptions here.
            Log.w(TAG, "No spectrum of session $sessionId", e)
            null
        }
}

private class VisualizerCapture(
    private val visualizer: Visualizer,
    scaling: SpectrumScaling,
) : Capture {
    override val size: Int
    override val rateHz: Double

    init {
        // One that another app has open is shared, and may be running.
        visualizer.enabled = false
        visualizer.captureSize = Visualizer.getCaptureSizeRange()[1]
        visualizer.scalingMode =
            when (scaling) {
                SpectrumScaling.AsPlayed -> Visualizer.SCALING_MODE_AS_PLAYED
                SpectrumScaling.Normalized -> Visualizer.SCALING_MODE_NORMALIZED
            }
        size = visualizer.captureSize
        rateHz = visualizer.samplingRate / MILLIHERTZ
        check(visualizer.setEnabled(true) == Visualizer.SUCCESS) { "It does not turn on" }
    }

    override fun read(into: ByteArray): Boolean =
        try {
            visualizer.getWaveForm(into) == Visualizer.SUCCESS
        } catch (_: IllegalStateException) {
            false
        }

    override fun release() = visualizer.release()

    private companion object {
        const val MILLIHERTZ = 1_000.0
    }
}
