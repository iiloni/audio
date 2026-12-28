package org.iloni.audio.probe

import kotlinx.coroutines.delay
import kotlinx.serialization.json.put

/** Something for the owner to hear: every [TURN_MS] the effect goes from neutral to audible, or back. */
suspend fun ProbeRun.listen() {
    val what = args.text("what", "eq")
    val turns = args.int("turns") ?: 4
    // At the same level as the measurements unless asked otherwise. Everything here only makes it quieter.
    val level = safeLevelDb(args.float("level", Bench.DEFAULT_LEVEL_DB), 0f)
    ToneSource(audioManager).use { tone ->
        step("listen to $what") {
            put("levelDb", level)
            when (what) {
                "eq" -> {
                    put("hear", "Noise: bright for 3 seconds, then dull for 3 seconds")
                    val cutoffs = bandCutoffsHz(args.int("bands") ?: 10)
                    withEffect(tone.sessionId, bandConfig(BandStage.PRE, cutoffs, emptyMap(), frameMs)) { effect ->
                        tone.play(Signal(noise = true, levelDb = level))
                        repeat(turns * 2) { turn ->
                            cutoffs.forEachIndexed { band, hz ->
                                val gain = if (turn % 2 == 1) Curve.MUFFLED.gainDb(hz) else 0f
                                effect.setPreEqBandAllChannelsTo(band, eqBand(hz, gain))
                            }
                            delay(TURN_MS)
                        }
                        tone.play(Signal.Silence)
                        delay(settleMs)
                    }
                }

                "mbc" -> {
                    put("hear", "A low and a high tone: every 3 seconds the low one nearly disappears, or comes back")
                    val bands = listOf(mbcBand(100.0), mbcBand(500.0), mbcBand(20_000.0))
                    withEffect(tone.sessionId, mbcConfig(bands, frameMs)) { effect ->
                        tone.play(Signal(tonesHz = listOf(400.0, 2000.0), levelDb = level))
                        repeat(turns * 2) { turn ->
                            val threshold = if (turn % 2 == 1) -70f else 0f
                            val ratio = if (turn % 2 == 1) 10f else 1f
                            effect.setMbcBandAllChannelsTo(1, mbcBand(500.0, thresholdDb = threshold, ratio = ratio))
                            delay(TURN_MS)
                        }
                        tone.play(Signal.Silence)
                        delay(settleMs)
                    }
                }

                else -> {
                    error("Unknown: $what. Use eq or mbc.")
                }
            }
        }
    }
}

private const val TURN_MS = 3000L
