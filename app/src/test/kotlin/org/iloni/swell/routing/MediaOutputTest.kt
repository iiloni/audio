package org.iloni.swell.routing

import android.app.Application
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.collect.ImmutableList
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.AudioDeviceInfoBuilder

@RunWith(AndroidJUnit4::class)
class MediaOutputTest {
    private val audio =
        ApplicationProvider.getApplicationContext<Application>().getSystemService(AudioManager::class.java)

    private fun device(type: Int): AudioDeviceInfo = AudioDeviceInfoBuilder.newBuilder().setType(type).build()

    private fun kindOf(type: Int) = listOf(device(type)).toMediaOutput()?.kind

    @Test
    fun `devices are told apart by their kind`() {
        assertEquals(MediaOutput.Kind.SPEAKER, kindOf(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER))
        assertEquals(MediaOutput.Kind.WIRED, kindOf(AudioDeviceInfo.TYPE_WIRED_HEADPHONES))
        assertEquals(MediaOutput.Kind.WIRED, kindOf(AudioDeviceInfo.TYPE_USB_HEADSET))
        assertEquals(MediaOutput.Kind.BLUETOOTH, kindOf(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP))
        assertEquals(MediaOutput.Kind.BLUETOOTH, kindOf(AudioDeviceInfo.TYPE_BLE_HEADSET))
        assertEquals(MediaOutput.Kind.OTHER, kindOf(AudioDeviceInfo.TYPE_HDMI))
    }

    @Test
    fun `of several at once, the cable counts before Bluetooth, and both before the speaker`() {
        val speaker = device(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER)
        val headphones = device(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP)
        val cable = device(AudioDeviceInfo.TYPE_USB_HEADSET)
        val screen = device(AudioDeviceInfo.TYPE_HDMI)

        assertEquals(MediaOutput.Kind.WIRED, listOf(speaker, headphones, cable).toMediaOutput()?.kind)
        assertEquals(MediaOutput.Kind.BLUETOOTH, listOf(speaker, headphones).toMediaOutput()?.kind)
        assertEquals(MediaOutput.Kind.SPEAKER, listOf(screen, speaker).toMediaOutput()?.kind)
    }

    @Test
    fun `if Android names none for media, the same order goes for what is connected`() {
        val media = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build()
        val speaker = device(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER)
        val headphones = device(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP)
        val phoneLine = device(AudioDeviceInfo.TYPE_TELEPHONY)

        shadowOf(audio).setOutputDevices(listOf(phoneLine, speaker, headphones))
        assertEquals(MediaOutput.Kind.BLUETOOTH, audio.mediaOutput(media)?.kind)
        shadowOf(audio).setOutputDevices(listOf(phoneLine, speaker))
        assertEquals(MediaOutput.Kind.SPEAKER, audio.mediaOutput(media)?.kind)
        shadowOf(audio).setAudioDevicesForAttributes(media, ImmutableList.of(headphones))
        assertEquals("What it names counts", MediaOutput.Kind.BLUETOOTH, audio.mediaOutput(media)?.kind)
    }

    @Test
    fun `without a device there is no output, and the phone's model is no name`() {
        assertNull(emptyList<AudioDeviceInfo>().toMediaOutput())
        assertNull(listOf(device(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER)).toMediaOutput()?.name)
        val headphones = device(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP)
        val expected = headphones.productName?.toString()?.takeIf { it.isNotBlank() && it != Build.MODEL }
        assertEquals(expected, listOf(headphones).toMediaOutput()?.name)
    }

    @Test
    fun `it asks the system for the devices of media`() {
        val media = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build()
        val headphones = device(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP)
        shadowOf(audio).setAudioDevicesForAttributes(media, ImmutableList.of(headphones))

        val first = runBlocking { withTimeout(10_000) { audio.playback().first() } }
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(MediaOutput.Kind.BLUETOOTH, first.output?.kind)
        assertEquals(0, first.outputChanges)
    }
}
