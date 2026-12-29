package org.iloni.swell.dsp

import android.app.Application
import android.media.AudioManager
import android.media.audiofx.AudioEffect
import android.media.audiofx.DynamicsProcessing
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowAudioEffect

/**
 * Robolectric's effect only stores what it is given and processes nothing. That is enough to see that every value lands in
 * its own place, where two swapped floats would otherwise go unnoticed.
 */
@RunWith(AndroidJUnit4::class)
@Config(shadows = [ShadowEffectControl::class, ShadowDynamicsControl::class])
class DynamicsProcessingEffectsTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val effects = DynamicsProcessingEffects(context.getSystemService(AudioManager::class.java))

    private val spec =
        ProcessingSettings(
            balance = ChannelBalance(leftDb = -3f),
            autoEq = AutoEqSettings(curve = autoEqCurve { it / 20f }),
            bandDynamics =
                dynamicsOf(
                    range(
                        60,
                        150,
                        RangeDynamics(
                            -33f,
                            5f,
                            attackMs = 12f,
                            releaseMs = 130f,
                            kneeDb = 4f,
                            preGainDb = 2f,
                            postGainDb = 3f,
                        ),
                    ),
                ),
            graphicEq = GraphicEqSettings(gainsDb = GraphicEqPreset.VOCAL_BOOST.gainsDb),
            limiter =
                LimiterSettings(
                    isOn = true,
                    thresholdDb = -9f,
                    ratio = 8f,
                    attackMs = 2f,
                    releaseMs = 70f,
                    postGainDb = 1f,
                ),
        ).plan(certain48).spec

    private val SessionEffect.platform get() = (this as DynamicsProcessingEffect).effect

    @Test
    fun `an effect has every value it was created with`() {
        val effect = effects.create(sessionId = 7, spec)

        for (parameter in spec.parameters) assertEquals(parameter, effect.read(parameter))
        assertFalse("not before it is asked to", effect.platform.enabled)
    }

    @Test
    fun `values are where the platform has them`() {
        val platform = effects.create(sessionId = 7, spec).platform

        val band = platform.getMbcBandByChannelIndex(1, 1)
        assertEquals(12f, band.attackTime)
        assertEquals(130f, band.releaseTime)
        assertEquals(5f, band.ratio)
        assertEquals(-33f, band.threshold)
        assertEquals(4f, band.kneeWidth)
        assertEquals(-200f, band.noiseGateThreshold)
        assertEquals(1f, band.expanderRatio)
        assertEquals(2f, band.preGain)
        assertEquals(3f, band.postGain)
        assertEquals(140.625f, band.cutoffFrequency)
        val limiter = platform.getLimiterByChannelIndex(1)
        assertTrue(limiter.isEnabled)
        assertEquals(
            listOf(2f, 70f, 8f, -9f, 1f),
            limiter.run { listOf(attackTime, releaseTime, ratio, threshold, postGain) },
        )
        assertEquals("both channels in one group", 0, limiter.linkGroup)
        assertEquals(spec.inputGain.rightDb - 3f, platform.getInputGainByChannelIndex(0))
        assertEquals(spec.inputGain.rightDb, platform.getInputGainByChannelIndex(1))
    }

    @Test
    fun `the engine is set up for blocks of 40 ms and every band is enabled`() {
        val config = effects.create(sessionId = 7, spec).platform.config

        assertEquals(DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION, config.variant)
        assertEquals(40f, config.preferredFrameDuration)
        assertEquals(listOf(127, 3, 64), listOf(config.preEqBandCount, config.mbcBandCount, config.postEqBandCount))
        for (channel in 0..1) {
            assertTrue(config.getPreEqByChannelIndex(channel).isEnabled)
            assertTrue((0 until 127).all { config.getPreEqBandByChannelIndex(channel, it).isEnabled })
            assertTrue((0 until 3).all { config.getMbcBandByChannelIndex(channel, it).isEnabled })
            assertTrue((0 until 64).all { config.getPostEqBandByChannelIndex(channel, it).isEnabled })
        }
    }

    @Test
    fun `written values replace the old ones on both channels`() {
        val effect = effects.create(sessionId = 7, spec)
        val next =
            ProcessingSettings(balance = ChannelBalance(rightDb = -5f), bandDynamics = dynamicsOf(range(200, 900)))
                .plan(certain48)
                .spec
        val changes = spec.changesTo(next)
        changes.forEach(effect::write)

        assertTrue(changes.size > 100)
        for (parameter in next.parameters) assertEquals(parameter, effect.read(parameter))
        assertEquals(-6f, effect.platform.getInputGainByChannelIndex(1))
        assertEquals(next.mbc[1].cutoffHz, effect.platform.getMbcBandByChannelIndex(1, 1).cutoffFrequency)
    }

    @Test
    fun `a stage without bands is not in use`() {
        val effect = effects.create(sessionId = 7, ProcessingSettings().plan(certain48).spec)

        assertFalse(effect.platform.config.isMbcInUse)
        effect.enable()
        assertTrue(effect.platform.enabled)
    }

    @Test
    fun `what the platform refuses is an effect exception`() {
        val effect = effects.create(sessionId = 7, spec)
        val shadow = Shadow.extract<ShadowAudioEffect>(effect.platform)
        val codes =
            listOf(AudioEffect.ERROR_BAD_VALUE, AudioEffect.ERROR_INVALID_OPERATION, AudioEffect.ERROR_DEAD_OBJECT)
        for (code in codes) {
            shadow.setErrorCode(code)
            assertThrows("$code", EffectException::class.java) { effect.write(spec.inputGain) }
            assertThrows("$code", EffectException::class.java) { effect.read(spec.inputGain) }
            assertThrows("$code", EffectException::class.java) { effect.enable() }
        }
    }

    @Test
    fun `a released effect has no control and refuses the rest`() {
        val effect = effects.create(sessionId = 7, spec)
        effect.release()

        assertFalse(effect.hasControl)
        assertThrows(EffectException::class.java) { effect.enable() }
    }

    @Test
    @Config(shadows = [ShadowLeftOverEffect::class])
    fun `an effect left over from before the app was ended is replaced by a new one`() {
        ShadowLeftOverEffect.isLeft = true
        val effect = effects.create(sessionId = 7, spec)

        assertFalse("the old one is released", ShadowLeftOverEffect.isLeft)
        assertFalse("the new one is off", effect.platform.enabled)
        for (parameter in spec.parameters) assertEquals(parameter, effect.read(parameter))
        effect.enable()
        assertTrue(effect.platform.enabled)
    }

    @After
    fun letGo() {
        ShadowEffectControl.isHeldByOther = false
    }

    @Test
    fun `a session that another app holds is seen before anything is set up there`() {
        ShadowEffectControl.isHeldByOther = true
        assertEquals(true, effects.isHeldByOther(7))
        assertThrows(NoControlException::class.java) { effects.create(sessionId = 7, spec) }

        ShadowEffectControl.isHeldByOther = false
        assertEquals(false, effects.isHeldByOther(7))
        effects.create(sessionId = 7, spec).enable()
    }

    @Test
    fun `an answer that means no control is told from other refusals`() {
        val effect = effects.create(sessionId = 7, spec)

        ShadowEffectControl.isHeldByOther = true
        assertThrows(NoControlException::class.java) { effect.write(spec.inputGain) }
        assertThrows(NoControlException::class.java) { effect.enable() }

        ShadowEffectControl.isHeldByOther = false
        Shadow.extract<ShadowAudioEffect>(effect.platform).setErrorCode(AudioEffect.ERROR_BAD_VALUE)
        assertEquals(
            EffectException::class.java,
            assertThrows(EffectException::class.java) { effect.write(spec.inputGain) }.javaClass,
        )
    }

    @Test
    fun `silent sessions are new ones`() {
        assertTrue(effects.newSilentSession() != effects.newSilentSession())
    }
}

/** On a session that still has the effect of an ended process, which is on and shared until someone releases it. */
@Implements(DynamicsProcessing::class)
class ShadowLeftOverEffect : ShadowDynamicsControl() {
    @Implementation
    override fun native_getEnabled(): Boolean = isLeft || super.native_getEnabled()

    @Implementation
    override fun native_release() {
        isLeft = false
        super.native_release()
    }

    companion object {
        var isLeft = false
    }
}
