package org.iloni.audio.dsp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class EffectSpecTest {
    private val settings = ProcessingSettings(bandDynamics = dynamicsOf(range(60, 150)))

    private fun spec(
        rate: OutputRate = certain48,
        change: ProcessingSettings.() -> ProcessingSettings = { this },
    ) = settings.change().plan(rate).spec

    private fun boosted(gainDb: Float) =
        spec { copy(graphicEq = GraphicEqSettings(gainsDb = List(10) { if (it == 9) gainDb else 0f })) }

    @Test
    fun `values and edges change on the running effect`() {
        val live =
            mapOf(
                "a gain" to boosted(6f),
                "a curve" to spec { copy(autoEq = AutoEqSettings(curve = autoEqCurve { 3f })) },
                "an edge" to spec { copy(bandDynamics = dynamicsOf(range(60, 400))) },
                "an edge at the end of the spectrum" to spec { copy(bandDynamics = dynamicsOf(range(20, 400))) },
                "a threshold" to
                    spec {
                        copy(bandDynamics = dynamicsOf(range(60, 150, DynamicsPreset.BASS_PUNCH.dynamics)))
                    },
                "Band Dynamics off" to spec { copy(bandDynamics = bandDynamics.copy(isOn = false)) },
                "the limiter on" to spec { copy(limiter = LimiterSettings(isOn = true)) },
                "the same rate, now certain" to spec(guessed48),
            )
        for ((name, next) in live) assertFalse(name, spec().needsNewEffectFor(next))
    }

    @Test
    fun `another number of ranges or another rate needs a new effect`() {
        assertTrue(spec().needsNewEffectFor(spec { copy(bandDynamics = dynamicsOf(range(60, 150), range(400, 900))) }))
        assertTrue(spec().needsNewEffectFor(spec { copy(bandDynamics = BandDynamicsSettings()) }))
        assertTrue(spec().needsNewEffectFor(spec(certain44)))
        assertThrows(IllegalStateException::class.java) { spec().changesTo(spec(certain44)) }
    }

    @Test
    fun `only what differs is set`() {
        val next = spec { copy(bandDynamics = dynamicsOf(range(60, 400))) }

        assertEquals(emptyList<EffectParameter>(), spec().changesTo(spec()))
        assertEquals(
            listOf(EffectParameter.MbcBand(1, next.mbc[1])),
            spec().changesTo(next),
        )
    }

    @Test
    fun `changes lead to the wanted values`() {
        val next = boosted(6f)
        val changes = spec().changesTo(next)
        val result = spec().parameters.map { old -> changes.findLast { it.isInPlaceOf(old) } ?: old }

        assertEquals(next.parameters, result)
    }

    @Test
    fun `the input goes down before a band goes up, and up only after one went down`() {
        assertTrue(boosted(0f).changesTo(boosted(6f)).first() is EffectParameter.InputGain)
        assertTrue(boosted(6f).changesTo(boosted(0f)).last() is EffectParameter.InputGain)
        assertTrue(boosted(0f).changesTo(boosted(6f)).drop(1).none { it is EffectParameter.InputGain })
    }

    /** The highest gain at any frequency on each channel, after every single step. */
    private fun peaksOnTheWay(
        from: EffectSpec,
        to: EffectSpec,
    ): List<Float> {
        var now = from.parameters
        return from.changesTo(to).flatMap { change ->
            now = now.map { old -> if (change.isInPlaceOf(old)) change else old }
            val input = now.filterIsInstance<EffectParameter.InputGain>().single()
            val pre = now.filterIsInstance<EffectParameter.PreEqBand>().map { it.band }
            val post = now.filterIsInstance<EffectParameter.PostEqBand>().map { it.band }
            val highest =
                (pre + post).maxOf { edge ->
                    pre.first { edge.cutoffHz <= it.cutoffHz }.gainDb +
                        post.first { edge.cutoffHz <= it.cutoffHz }.gainDb
                }
            listOf(input.leftDb + highest, input.rightDb + highest)
        }
    }

    @Test
    fun `nothing clips on the way from one profile to another`() {
        val profiles =
            listOf(
                spec { copy(graphicEq = GraphicEqSettings(gainsDb = List(10) { 12f })) },
                spec { copy(autoEq = AutoEqSettings(curve = autoEqCurve { 12f })) },
                spec { copy(balance = ChannelBalance(leftDb = -12f), bassTuner = BassTunerSettings(gainDb = 12f)) },
                spec { copy(balance = ChannelBalance(rightDb = -12f)) },
                boosted(6f),
            )
        for (from in profiles) {
            for (to in profiles) {
                val peaks = peaksOnTheWay(from, to)
                assertTrue("${peaks.maxOrNull()} dB", peaks.all { it <= -0.99f })
            }
        }
    }

    @Test
    fun `rounding on the way is no difference, but a clamped value is`() {
        val gain = EffectParameter.InputGain(-7.3f, -19.3f)
        assertTrue(gain.isMetBy(EffectParameter.InputGain(-7.305f, -19.3f)))
        assertFalse(gain.isMetBy(EffectParameter.InputGain(-7.3f, -12f)))

        val band = EffectParameter.PreEqBand(0, EqBandSpec(22_031.25f, 3f))
        assertTrue(band.isMetBy(EffectParameter.PreEqBand(0, EqBandSpec(22_031f, 3f))))
        assertFalse(band.isMetBy(EffectParameter.PreEqBand(0, EqBandSpec(20_000f, 3f))))
    }

    @Test
    fun `channels without a side get the louder gain`() {
        val gain = EffectParameter.InputGain(leftDb = -7f, rightDb = -19f)

        assertEquals(listOf(-7f, -19f), List(2) { gain.forChannel(it, 2) })
        assertEquals(listOf(-7f), List(1) { gain.forChannel(it, 1) })
        assertEquals(listOf(-7f, -19f, -7f, -7f), List(4) { gain.forChannel(it, 4) })
    }

    private fun EffectParameter.isInPlaceOf(other: EffectParameter) =
        when (this) {
            is EffectParameter.InputGain -> other is EffectParameter.InputGain
            is EffectParameter.PreEqBand -> other is EffectParameter.PreEqBand && other.index == index
            is EffectParameter.MbcBand -> other is EffectParameter.MbcBand && other.index == index
            is EffectParameter.PostEqBand -> other is EffectParameter.PostEqBand && other.index == index
            is EffectParameter.Limiter -> other is EffectParameter.Limiter
        }
}
