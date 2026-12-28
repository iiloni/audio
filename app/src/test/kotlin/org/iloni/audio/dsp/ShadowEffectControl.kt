package org.iloni.audio.dsp

import android.media.audiofx.AudioEffect
import android.media.audiofx.AudioEffect.ERROR_INVALID_OPERATION
import android.media.audiofx.DynamicsProcessing
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowAudioEffect
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Optional

/**
 * Robolectric's effects never have control, as if another app held every session. With this one they do, until one does. Use
 * it together with [ShadowDynamicsControl]: Robolectric wants an effect's shadow to be one of its base class too.
 */
@Implements(AudioEffect::class)
open class ShadowEffectControl : ShadowAudioEffect() {
    /** Robolectric finds it by the platform's name. */
    @Suppress("ktlint:standard:function-naming", "FunctionName")
    @Implementation
    fun native_hasControl(): Boolean = !isHeldByOther

    /** As on a device, where whoever has no control can still read. */
    @Implementation
    override fun native_setEnabled(enabled: Boolean): Int =
        if (isHeldByOther) ERROR_INVALID_OPERATION else super.native_setEnabled(enabled)

    @Implementation
    override fun native_setParameter(
        psize: Int,
        param: ByteArray,
        vsize: Int,
        value: ByteArray,
    ): Int = if (isHeldByOther) ERROR_INVALID_OPERATION else super.native_setParameter(psize, param, vsize, value)

    companion object {
        var isHeldByOther = false
    }
}

@Implements(DynamicsProcessing::class)
open class ShadowDynamicsControl : ShadowEffectControl() {
    /** Two channels, like Robolectric's own. */
    override fun getDefaultParameter(parameter: ByteBuffer): Optional<ByteBuffer> =
        if (parameter == bytesOf(CHANNEL_COUNT)) Optional.of(bytesOf(2)) else Optional.empty()

    private fun bytesOf(value: Int): ByteBuffer =
        ByteBuffer
            .allocate(Int.SIZE_BYTES)
            .order(ByteOrder.nativeOrder())
            .putInt(value)
            .rewind() as ByteBuffer

    private companion object {
        /** `DynamicsProcessing.PARAM_GET_CHANNEL_COUNT`. */
        const val CHANNEL_COUNT = 0x10
    }
}
