package org.iloni.audio.probe

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * What happens to the tool's sound between its session and the mix without any effect of ours: by level, frequency,
 * channel and time. On plain Android all of these differ by the volume alone. A gain that depends on the level is some
 * leveling, one that depends on the frequency an equalizer, and one that depends on the channels something spatial.
 */
suspend fun ProbeRun.path() {
    Bench(this, 0f).use { bench ->
        suspend fun measure(signals: Map<String, Signal>) =
            JsonArray(
                signals.map { (name, signal) ->
                    val reading = bench.read(signal)
                    buildJsonObject {
                        put("signal", name)
                        put("mixOverSessionDb", changeDb(reading[Tap.MIX], reading[Tap.SESSION])?.let(::round2))
                        put("mixWaveformDb", bench.meter.mixWaveformDb()?.let(::round2))
                        put("levels", reading.toJson())
                    }
                },
            )

        val tone = bench.toneOf(1000.0)
        step("path by time") {
            put("mixRate", bench.meter.mixRateHz)
            bench.meter.errors.forEach { (name, error) -> put("${name}Error", error) }
            put("readings", measure((1..REPEATS).associate { "1 kHz, #$it" to tone }))
        }
        step("path by level") {
            val levels = listOf(0f, -10f, -20f, 0f)
            val signals = levels.withIndex().associate { (index, down) -> "$down dB, #$index" to down }
            put("readings", measure(signals.mapValues { tone.copy(levelDb = bench.levelDb + it.value) }))
        }
        step("path by frequency") {
            val tones = listOf(50.0, 250.0, 1000.0, 4000.0, 12_000.0)
            put("readings", measure(tones.associate { "$it Hz" to bench.toneOf(it) }))
        }
        step("path by channel") {
            put(
                "readings",
                measure(
                    mapOf(
                        "both" to tone,
                        "left" to tone.copy(right = false),
                        "right" to tone.copy(left = false),
                        "opposite" to tone.copy(invertRight = true),
                        "both again" to tone,
                    ),
                ),
            )
        }
    }
}

private const val REPEATS = 6
