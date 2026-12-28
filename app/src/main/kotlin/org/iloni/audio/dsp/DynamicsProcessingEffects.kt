package org.iloni.audio.dsp

import android.media.AudioManager
import android.media.AudioTrack
import android.media.audiofx.AudioEffect
import android.media.audiofx.DynamicsProcessing
import java.util.UUID

/** The real effects, Android's `DynamicsProcessing`. Only [EffectController] uses it. */
class DynamicsProcessingEffects(
    private val audioManager: AudioManager,
) : SessionEffects {
    /** How often to look for a refused constructor's effect that can still be somewhere. */
    @Volatile
    private var collectionsLeft = 0

    override val canLook get() = bareEffect != null

    override fun create(
        sessionId: Int,
        spec: EffectSpec,
        onControlLost: () -> Unit,
    ): SessionEffect {
        val created = DynamicsProcessingEffect(createNew(sessionId, spec.toConfig(), onControlLost), onControlLost)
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
     * **Only ever sets up an engine that is off.** All effects of this kind on a session share one, and setting it up anew makes
     * it forget the volume, which it applies itself. Nobody tells it again until the volume changes, so a player that sounds
     * would be at full volume until then (docs/dsp-reference.md).
     *
     * So this looks first. That also takes off what an app left behind that Android has ended, this one included: such an
     * effect stays on the player's session, still on.
     *
     * Another app can still come in between the look and the setup. Then [onTouched] is called.
     */
    private fun createNew(
        sessionId: Int,
        config: DynamicsProcessing.Config,
        onTouched: () -> Unit,
    ): DynamicsProcessing {
        if (isHeldByOther(sessionId, onTouched) ==
            true
        ) {
            throw NoControlException("Another app's DynamicsProcessing has control")
        }
        val first = construct(sessionId, config)
        // A new one is off. This is another app's that came in between, or one left behind on a device that lets nobody look.
        val wasRunning =
            try {
                first.enabled
            } catch (_: IllegalStateException) {
                false
            }
        if (!wasRunning) return first
        onTouched()
        first.release()
        if (isHeldByOther(sessionId, onTouched) ==
            true
        ) {
            throw NoControlException("Another app's DynamicsProcessing was on")
        }
        return construct(sessionId, config)
    }

    private fun construct(
        sessionId: Int,
        config: DynamicsProcessing.Config,
    ): DynamicsProcessing =
        try {
            attach(sessionId, config)
        } catch (e: EffectException) {
            collectionsLeft = COLLECTIONS
            releaseRefused()
            // Android has the same answer for other reasons, such as an effect that it cannot load.
            val isOther = e is NoControlException && isHeldByOther(sessionId) == false
            throw if (isOther) EffectException(e.message.orEmpty(), e) else e
        }

    /** A function of its own: as long as it runs, what it has attached is in use and not collected. */
    private fun attach(
        sessionId: Int,
        config: DynamicsProcessing.Config,
    ) = refusable("create") { DynamicsProcessing(PRIORITY, sessionId, config) }

    /**
     * A constructor that throws has attached its effect already, and there is no object to release it with. As long as it
     * stays, it keeps the engine of another app running after that app has gone, and only the garbage collector takes it off.
     */
    private fun releaseRefused() {
        Runtime.getRuntime().gc()
        System.runFinalization()
    }

    override fun isHeldByOther(
        sessionId: Int,
        onReplaced: () -> Unit,
    ): Boolean? {
        if (bareEffect == null) return null
        // It may have been in use still, and would look like another app's here.
        if (collectionsLeft > 0) {
            collectionsLeft--
            releaseRefused()
        }
        val handle = bareEffect(AudioEffect.EFFECT_TYPE_DYNAMICS_PROCESSING, sessionId)
        // Nobody tells a handle that it had control from the start (AOSP: `EffectBase::addHandle`), only that it has got it.
        handle.setControlStatusListener { _, isGranted -> if (isGranted) onReplaced() }
        // The lowest priority has control only if nobody else is there.
        return try {
            !handle.hasControl()
        } finally {
            handle.release()
        }
    }

    /**
     * The audio server tells a session's volume again when any effect on it starts (AOSP: `EffectChain::process_l`). So this
     * starts one for a moment that leaves the sound as it is: `LoudnessEnhancer` has a gain of 0 until it is told another. Where
     * another app uses that one too, it is left alone.
     */
    override fun restoreVolume(sessionIds: Set<Int>) {
        if (bareEffect == null) return
        val started =
            sessionIds.filter { it != GLOBAL_MIX }.mapNotNull { id ->
                try {
                    bareEffect(
                        AudioEffect.EFFECT_TYPE_LOUDNESS_ENHANCER,
                        id,
                    ).also { if (it.hasControl()) it.setEnabled(true) }
                } catch (_: EffectException) {
                    null
                }
            }
        if (started.isEmpty()) return
        // It starts with the next buffer of the mix, of which a slow output has about ten in a second.
        Thread.sleep(START_MS)
        started.forEach { it.release() }
    }

    /**
     * Attached at the lowest priority, with nothing set up. An engine that a dead app has left on refuses the first one and
     * takes the second: the audio server's two notes on whether it is on differ until then (`EffectBase::updatePolicyState`).
     */
    private fun bareEffect(
        type: UUID,
        sessionId: Int,
    ): AudioEffect {
        val constructor = checkNotNull(bareEffect)
        return try {
            constructor.newInstance(type, ANY_ENGINE, LAST, sessionId)
        } catch (_: ReflectiveOperationException) {
            try {
                constructor.newInstance(type, ANY_ENGINE, LAST, sessionId)
            } catch (e: ReflectiveOperationException) {
                val cause = e.cause ?: e
                throw EffectException("Could not look at the session: ${cause.message ?: cause}", e)
            }
        }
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

        const val LAST = Int.MIN_VALUE

        /** Its sound has the volume already. */
        const val GLOBAL_MIX = 0
        const val START_MS = 100L

        /** Right after the refusal, and at the next looks, as it can still have been in use then. */
        const val COLLECTIONS = 3

        /** `AudioEffect.EFFECT_TYPE_NULL`, which is hidden. */
        val ANY_ENGINE: UUID = UUID.fromString("ec7178ec-e5e1-4432-a3f4-4657e6795210")

        /**
         * The constructor that `DynamicsProcessing` itself calls first. It attaches and sets nothing up, which no public one
         * can. It is hidden, but marked `@UnsupportedAppUsage` without a limit, so Android lets apps call it (read in
         * `android-16.0.0_r4` and `android-17.0.0_r2`: `AudioEffect.java`). Null where that has ended.
         */
        val bareEffect =
            try {
                val int = Int::class.javaPrimitiveType
                AudioEffect::class.java.getConstructor(UUID::class.java, UUID::class.java, int, int)
            } catch (_: NoSuchMethodException) {
                null
            }
    }
}

internal class DynamicsProcessingEffect(
    val effect: DynamicsProcessing,
    onControlLost: () -> Unit = {},
) : SessionEffect {
    @Volatile
    private var wasTaken = false

    init {
        effect.setControlStatusListener { _, isGranted ->
            if (!isGranted) {
                wasTaken = true
                onControlLost()
            }
        }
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
        when (status) {
            AudioEffect.SUCCESS -> Unit
            AudioEffect.ERROR_INVALID_OPERATION -> throw NoControlException("Could not enable the effect: no control")
            else -> throw EffectException("Could not enable the effect: status $status")
        }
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

/**
 * The platform reports what a device refuses with several unrelated runtime exceptions. An [UnsupportedOperationException] is
 * its word for `ERROR_INVALID_OPERATION`, which the audio server answers to whoever sets something without control.
 */
private inline fun <T> refusable(
    action: String,
    block: () -> T,
): T =
    try {
        block()
    } catch (e: UnsupportedOperationException) {
        throw NoControlException("Could not $action: ${e.message ?: e.javaClass.simpleName}", e)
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
