package org.iloni.audio.visualizer

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.produceIn
import kotlinx.coroutines.selects.onTimeout
import kotlinx.coroutines.selects.select

/**
 * The same frames, each [delayMs] after its capture, as headphones play the sound later than Android knows.
 *
 * It goes by when a frame was captured and not by when it came, so the pace of the captures stays what it was. Neither this nor
 * [delayMs] may end by itself. Nothing runs while no frame is held.
 *
 * - **A shorter delay** goes on with the latest frame that is due, and leaves out those before it.
 * - **A longer one** keeps the picture until the next frame is due. Nothing is shown twice.
 */
@OptIn(ExperimentalCoroutinesApi::class)
fun Flow<SpectrumFrame?>.heldBack(
    delayMs: Flow<Int>,
    nowMs: () -> Long = ::monotonicMs,
): Flow<SpectrumFrame?> =
    flow {
        coroutineScope {
            val delays = delayMs.produceIn(this)
            val frames = this@heldBack.produceIn(this)
            var delay = delays.receive()
            val held = ArrayDeque<Held>()
            while (true) {
                val now = nowMs()
                var due: Held? = null
                while (held.isNotEmpty() && held.first().fromMs + delay <= now) due = held.removeFirst()
                if (due != null) emit(due.frame)
                select {
                    delays.onReceive { delay = it }
                    // The end of a picture has no time of its own, and comes after all of it.
                    frames.onReceive { held += Held(it, it?.capturedAtMs ?: nowMs()) }
                    held.firstOrNull()?.let { next -> onTimeout(next.fromMs + delay - nowMs()) {} }
                }
            }
        }
    }

private class Held(
    val frame: SpectrumFrame?,
    val fromMs: Long,
)

/** Only good for telling how long something took. */
internal fun monotonicMs(): Long = System.nanoTime() / 1_000_000
