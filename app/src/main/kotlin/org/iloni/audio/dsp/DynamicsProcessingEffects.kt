package org.iloni.audio.dsp

import android.media.AudioManager
import android.media.AudioTrack
import android.media.audiofx.AudioEffect
import android.media.audiofx.DynamicsProcessing

/** The real effects, Android's `DynamicsProcessing`. Only [EffectController] uses it. */
class DynamicsProcessingEffects(
    private val audioManager: AudioManager,
) : SessionEffects {
    override fun create(
        sessionId: Int,
        spec: EffectSpec,
    ): SessionEffect {
        val created = DynamicsProcessingEffect(createNew(sessionId, spec.toConfig()))
        val effect = created.effect
        try {
            // Channels beyond the two in the config are copies of the right one, with its balance.
            if (refusable("count channels") { effect.channelCount } != CHANNELS) created.write(spec.inputGain)
        } catch (e: EffectException) {
            created.release()
            throw e
        }
        return created
    }

    /**
     * When Android ends this app, its effect stays on the player's session, and the first one created there afterwards is that
     * same one again, still on. Setting it up anew makes it forget the volume, which it applies itself, and nobody tells it
     * again until the volume changes: the player is at full volume until then (measured on Android 16's emulator). Releasing
     * it takes it off the session, so that the next one is really new.
     */
    private fun createNew(
        sessionId: Int,
        config: DynamicsProcessing.Config,
    ): DynamicsProcessing {
        // If this throws, the native effect is released only by the garbage collector: there is no object to call.
        val first = refusable("create") { DynamicsProcessing(PRIORITY, sessionId, config) }
        // A new one is off until it is enabled.
        val isLeftOver =
            try {
                first.enabled
            } catch (_: IllegalStateException) {
                false
            }
        if (!isLeftOver) return first
        first.release()
        return refusable("create again") { DynamicsProcessing(PRIORITY, sessionId, config) }
    }

    override fun newSilentSession(): Int = audioManager.generateAudioSessionId()

    /**
     * The rate of an output on the devices that media goes to now (AOSP: `AudioPolicyManager::getOutput`). There can be
     * several such outputs, and a player's own may be another one. `PROPERTY_OUTPUT_SAMPLE_RATE` is always that of the
     * primary output instead, so it does not change with headphones.
     */
    override fun reportedRateHz(): Int? =
        AudioTrack.getNativeOutputSampleRate(AudioManager.STREAM_MUSIC).takeIf { it > 0 }

    private companion object {
        /** The normal one. The newest effect of equal priority has control. */
        const val PRIORITY = 0
    }
}

internal class DynamicsProcessingEffect(
    val effect: DynamicsProcessing,
) : SessionEffect {
    @Volatile
    private var wasTaken = false

    init {
        effect.setControlStatusListener { _, isGranted -> if (!isGranted) wasTaken = true }
    }

    override val hasControl: Boolean
        get() =
            try {
                !wasTaken && effect.hasControl()
            } catch (_: IllegalStateException) {
                false
            }

    override fun enable() {
        val status = refusable("enable") { effect.setEnabled(true) }
        if (status != AudioEffect.SUCCESS) throw EffectException("Could not enable the effect: status $status")
    }

    override fun write(parameter: EffectParameter) =
        refusable("set $parameter") {
            when (parameter) {
                is EffectParameter.InputGain -> {
                    val channels = effect.channelCount
                    repeat(channels) { effect.setInputGainbyChannel(it, parameter.forChannel(it, channels)) }
                }

                is EffectParameter.PreEqBand -> {
                    effect.setPreEqBandAllChannelsTo(parameter.index, parameter.band.toPlatform())
                }

                is EffectParameter.MbcBand -> {
                    effect.setMbcBandAllChannelsTo(parameter.index, parameter.band.toPlatform())
                }

                is EffectParameter.PostEqBand -> {
                    effect.setPostEqBandAllChannelsTo(parameter.index, parameter.band.toPlatform())
                }

                is EffectParameter.Limiter -> {
                    effect.setLimiterAllChannelsTo(parameter.limiter.toPlatform())
                }
            }
        }

    /** From the left channel, as all but the input gain are the same on every one. */
    override fun read(parameter: EffectParameter): EffectParameter =
        refusable("read $parameter") {
            when (parameter) {
                is EffectParameter.InputGain -> {
                    EffectParameter.InputGain(
                        leftDb = effect.getInputGainByChannelIndex(0),
                        rightDb = effect.getInputGainByChannelIndex(effect.channelCount.coerceAtMost(CHANNELS) - 1),
                    )
                }

                is EffectParameter.PreEqBand -> {
                    parameter.copy(band = effect.getPreEqBandByChannelIndex(0, parameter.index).toSpec())
                }

                is EffectParameter.MbcBand -> {
                    parameter.copy(band = effect.getMbcBandByChannelIndex(0, parameter.index).toSpec())
                }

                is EffectParameter.PostEqBand -> {
                    parameter.copy(band = effect.getPostEqBandByChannelIndex(0, parameter.index).toSpec())
                }

                is EffectParameter.Limiter -> {
                    EffectParameter.Limiter(effect.getLimiterByChannelIndex(0).toSpec())
                }
            }
        }

    override fun release() = effect.release()
}

private const val CHANNELS = 2

/** The platform reports what a device refuses with several unrelated runtime exceptions. */
private inline fun <T> refusable(
    action: String,
    block: () -> T,
): T =
    try {
        block()
    } catch (e: RuntimeException) {
        throw EffectException("Could not $action: ${e.message ?: e.javaClass.simpleName}", e)
    }

private fun EffectSpec.toConfig(): DynamicsProcessing.Config {
    val builder =
        DynamicsProcessing.Config
            .Builder(
                DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION,
                CHANNELS,
                preEq.isNotEmpty(),
                preEq.size,
                mbc.isNotEmpty(),
                mbc.size,
                postEq.isNotEmpty(),
                postEq.size,
                true,
            ).setPreferredFrameDuration(FRAME_DURATION_MS)
            .setLimiterAllChannelsTo(limiter.toPlatform())
    repeat(CHANNELS) { builder.setInputGainByChannelIndex(it, inputGain.forChannel(it, CHANNELS)) }
    if (preEq.isNotEmpty()) builder.setPreEqAllChannelsTo(preEq.toPlatform())
    if (postEq.isNotEmpty()) builder.setPostEqAllChannelsTo(postEq.toPlatform())
    if (mbc.isNotEmpty()) {
        val stage = DynamicsProcessing.Mbc(true, true, mbc.size)
        mbc.forEachIndexed { index, band -> stage.setBand(index, band.toPlatform()) }
        builder.setMbcAllChannelsTo(stage)
    }
    return builder.build()
}

private fun List<EqBandSpec>.toPlatform() =
    DynamicsProcessing.Eq(true, true, size).also { stage ->
        forEachIndexed { index, band -> stage.setBand(index, band.toPlatform()) }
    }

private fun EqBandSpec.toPlatform() = DynamicsProcessing.EqBand(true, cutoffHz, gainDb)

private fun DynamicsProcessing.EqBand.toSpec() = EqBandSpec(cutoffFrequency, gain)

private fun MbcBandSpec.toPlatform() =
    DynamicsProcessing.MbcBand(
        true,
        cutoffHz,
        attackMs,
        releaseMs,
        ratio,
        thresholdDb,
        kneeDb,
        noiseGateDb,
        expanderRatio,
        preGainDb,
        postGainDb,
    )

private fun DynamicsProcessing.MbcBand.toSpec() =
    MbcBandSpec(
        cutoffHz = cutoffFrequency,
        attackMs = attackTime,
        releaseMs = releaseTime,
        ratio = ratio,
        thresholdDb = threshold,
        kneeDb = kneeWidth,
        noiseGateDb = noiseGateThreshold,
        expanderRatio = expanderRatio,
        preGainDb = preGain,
        postGainDb = postGain,
    )

/** One link group for all channels, so that the limiter turns left and right down together. */
private fun LimiterSpec.toPlatform() =
    DynamicsProcessing.Limiter(true, isEnabled, 0, attackMs, releaseMs, ratio, thresholdDb, postGainDb)

private fun DynamicsProcessing.Limiter.toSpec() =
    LimiterSpec(
        isEnabled = isEnabled,
        attackMs = attackTime,
        releaseMs = releaseTime,
        ratio = ratio,
        thresholdDb = threshold,
        postGainDb = postGain,
    )
