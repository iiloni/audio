package org.iloni.audio.visualizer

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.transformLatest

/** The spectrum of what plays now. */
interface SpectrumSource {
    /**
     * Listens for as long as this is collected, which needs the microphone permission, and releases everything as soon as it
     * is not. Has no value while there is nothing to see.
     */
    val frames: Flow<SpectrumFrame>
}

class SpectrumFrame(
    val spectrum: SmoothSpectrum,
    val tap: SpectrumTap,
    val scaling: SpectrumScaling,
) {
    /** The levels are those that thresholds are compared with, once the gain in front of them is added. */
    val isComparable: Boolean get() = tap != SpectrumTap.Output && scaling == SpectrumScaling.AsPlayed
}

/** Where in the chain the spectrum is taken (docs/spec.md, 3.6). */
enum class SpectrumTap {
    /** A player's own sound, before the effect and at full scale at every volume. */
    Player,

    /** The mix that the effect of Legacy Mode is on: before the effect, but with the volume in it, like its thresholds. */
    MixBeforeEffect,

    /** The mix as it is played: after the effects, and lowered by the volume. */
    Output,
}

enum class SpectrumScaling {
    /** Shows the real level. */
    AsPlayed,

    /** Raises quiet sound to a full picture, so it shows the shape and not the level. */
    Normalized,
}

/** What there is to listen to. */
data class SpectrumTargets(
    /** The sessions of players, the latest first. */
    val players: List<Int> = emptyList(),
    /** The effect is on the mix itself, and players' sessions have none. */
    val isEffectOnMix: Boolean = false,
)

/** Opens captures. The tests have one without Android. */
fun interface Captures {
    /** Null if the device refuses. */
    fun open(
        sessionId: Int,
        scaling: SpectrumScaling,
    ): Capture?
}

interface Capture {
    /** How many samples it reads at once. */
    val size: Int
    val rateHz: Double

    /** The latest [size] samples, unsigned and in 8 bits. False if it does not work any more. */
    fun read(into: ByteArray): Boolean

    fun release()
}

/**
 * Shows the player's own sound where it can, as that is what thresholds are compared with, and what is played otherwise.
 *
 * Which session plays is not known: players leave some open that they no longer use, and some players announce none. So it
 * listens to the latest few and to the mix at the same time, and shows the first that has sound.
 */
class VisualizerSpectrum(
    private val captures: Captures,
    targets: Flow<SpectrumTargets>,
    scaling: Flow<SpectrumScaling> = flowOf(SpectrumScaling.AsPlayed),
    /** Everything here blocks for a moment, so this is never the main thread. */
    worker: CoroutineDispatcher = Dispatchers.Default,
    private val nowMs: () -> Long = { System.nanoTime() / 1_000_000 },
) : SpectrumSource {
    @OptIn(ExperimentalCoroutinesApi::class)
    override val frames: Flow<SpectrumFrame> =
        combine(targets, scaling, ::Pair)
            .distinctUntilChanged()
            .transformLatest { (targets, scaling) ->
                while (true) {
                    listen(targets, scaling)
                    delay(REOPEN_MS)
                }
            }.conflate()
            .flowOn(worker)

    /** Until it is cancelled or nothing can be read any more, as after a restart of the audio server. */
    private suspend fun FlowCollector<SpectrumFrame>.listen(
        targets: SpectrumTargets,
        scaling: SpectrumScaling,
    ) {
        val open = mutableListOf<Tapped>()
        try {
            if (!targets.isEffectOnMix) {
                targets.players.take(MOST_PLAYERS).forEach { id ->
                    captures.open(id, scaling)?.let { open += Tapped(it, SpectrumTap.Player) }
                }
            }
            val mix = if (targets.isEffectOnMix) SpectrumTap.MixBeforeEffect else SpectrumTap.Output
            captures.open(MIX_SESSION, scaling)?.let { open += Tapped(it, mix) }
            show(open, scaling)
        } finally {
            open.forEach { it.capture.release() }
        }
    }

    private suspend fun FlowCollector<SpectrumFrame>.show(
        open: List<Tapped>,
        scaling: SpectrumScaling,
    ) {
        var shown = open.lastOrNull() ?: return
        var smoother = SpectrumSmoother()
        var lastHeardMs = nowMs()
        var lastMs = nowMs()
        while (true) {
            open.forEach { it.read() }
            if (open.none { it.isWorking }) return
            val now = nowMs()
            if (shown.hasSound) lastHeardMs = now
            val first = open.firstOrNull { it.hasSound }
            // A player that starts takes over at once. The other way round it may only be a pause in its music.
            if (first != null &&
                first !== shown &&
                (open.indexOf(first) < open.indexOf(shown) || now - lastHeardMs > PAUSE_MS)
            ) {
                shown = first
                smoother = SpectrumSmoother()
                lastHeardMs = now
            }
            val wasAtRest = smoother.isAtRest
            val spectrum = smoother.add(shown.spectrum(), (now - lastMs).coerceAtLeast(1).toDouble())
            lastMs = now
            if (!smoother.isAtRest || !wasAtRest) emit(SpectrumFrame(spectrum, shown.tap, scaling))
            delay(if (smoother.isAtRest) IDLE_MS else FRAME_MS)
        }
    }

    private class Tapped(
        val capture: Capture,
        val tap: SpectrumTap,
    ) {
        private val analyzer = CaptureAnalyzer(capture.size)
        private val waveform = ByteArray(capture.size)

        var isWorking = true
            private set
        var hasSound = false
            private set

        fun read() {
            isWorking = capture.read(waveform)
            if (!isWorking) waveform.fill(SILENT_SAMPLE)
            hasSound = !isSilent(waveform)
        }

        fun spectrum(): BinPowers = analyzer.analyze(waveform, capture.rateHz)
    }

    companion object {
        private const val MIX_SESSION = 0

        /** Each costs a little on every frame, and older sessions are hardly ever the ones that play. */
        private const val MOST_PLAYERS = 3
        private const val FRAME_MS = 33L

        /** While nothing plays, only often enough to notice when something does. */
        private const val IDLE_MS = 200L
        private const val PAUSE_MS = 1_000L
        private const val REOPEN_MS = 1_000L
        private const val SILENT_SAMPLE = 128.toByte()
    }
}
