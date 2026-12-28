package org.iloni.audio.routing

import android.media.AudioDeviceInfo
import android.os.Build

/** Where media plays now, as far as the audio system tells. It does not know cars, or which profile belongs to it. */
data class MediaOutput(
    val kind: Kind,
    /** What the device calls itself, or null if it has no name of its own, like the speaker. */
    val name: String? = null,
    /** The system's numbers for the devices. They are new after each connection, so they tell a change and no identity. */
    val deviceIds: Set<Int> = emptySet(),
) {
    enum class Kind { SPEAKER, WIRED, BLUETOOTH, OTHER }
}

/** The output these devices are together, or null if there are none. The first one gives it its name. */
internal fun List<AudioDeviceInfo>.toMediaOutput(): MediaOutput? {
    val main = firstOrNull() ?: return null
    val kind = main.kind
    val canHaveName = kind == MediaOutput.Kind.BLUETOOTH || main.type in USB_TYPES
    return MediaOutput(
        kind = kind,
        // The platform gives the phone's model to a device without a name.
        name = main.productName?.toString()?.takeIf { canHaveName && it.isNotBlank() && it != Build.MODEL },
        deviceIds = mapTo(LinkedHashSet()) { it.id },
    )
}

private val AudioDeviceInfo.kind: MediaOutput.Kind
    get() =
        when (type) {
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER,
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER_SAFE,
            AudioDeviceInfo.TYPE_BUILTIN_EARPIECE,
            -> MediaOutput.Kind.SPEAKER

            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_LINE_ANALOG,
            AudioDeviceInfo.TYPE_LINE_DIGITAL,
            AudioDeviceInfo.TYPE_AUX_LINE,
            in USB_TYPES,
            -> MediaOutput.Kind.WIRED

            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
            AudioDeviceInfo.TYPE_BLE_HEADSET,
            AudioDeviceInfo.TYPE_BLE_SPEAKER,
            AudioDeviceInfo.TYPE_BLE_BROADCAST,
            AudioDeviceInfo.TYPE_HEARING_AID,
            -> MediaOutput.Kind.BLUETOOTH

            else -> MediaOutput.Kind.OTHER
        }

private val USB_TYPES =
    setOf(AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_ACCESSORY)
