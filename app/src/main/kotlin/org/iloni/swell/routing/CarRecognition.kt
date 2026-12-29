package org.iloni.swell.routing

import android.bluetooth.BluetoothClass.Device
import kotlin.time.Duration.Companion.seconds

/*
 * Everything this app assumes about cars. NONE OF IT HAS BEEN TESTED IN ONE YET (docs/hardware-probes.md): not with Android
 * Auto by wire, not through a wireless adapter, and not over plain Bluetooth. What a drive disproves is to be changed here, and
 * `LogEvent.CarCandidatesSeen` and `CarDecided` have what the drive showed.
 *
 * The assumptions:
 * 1. While Android Auto runs, the car's head unit is connected over Bluetooth for calls (HEADSET), maybe for media too (A2DP).
 *    `CarConnection` itself says nothing about which car it is.
 * 2. It can connect after Android Auto starts, by one to three seconds. So the search takes CAR_SEARCH.
 * 3. Its address stays the same from drive to drive.
 * 4. Its class of device says that it is a car, or hands-free equipment, or nothing useful. It does not say headset.
 * 5. Headphones and headsets say that they are, and so do watches, which connect for calls as well.
 * 6. A wireless adapter that is connected itself, besides or in place of the head unit, does for the car: its address stays
 *    the same too. If now the one and now the other is found, both can be bound to the same profile.
 * 7. Android Auto that drops out can take some seconds to come back, longer than headphones do. So its end takes CAR_LOST.
 * 8. It can take the sound a moment before `CarConnection` says that it is there. That is an output of no known kind, which
 *    counts late enough for the car to come first (`lastsAfter` in OutputDetector.kt).
 */

/** How long projection has to last before it counts, against a cable with a loose contact. */
internal val CAR_APPEARED = 1.seconds

/** How long to wait for a car that is bound to a profile, before settling for another device or for none. */
internal val CAR_SEARCH = 5.seconds

/** How long Android Auto has to be gone. Hardly anyone listens on the phone right after it has ended. */
internal val CAR_LOST = 5.seconds

/** What speaks for a device being the car, the strongest last. */
enum class CarEvidence {
    /** Its class says that it is something else, such as a headset or a watch. */
    NOT_A_CAR,

    /** It is connected for calls, and its class says nothing useful. */
    CONNECTED_FOR_CALLS,

    /** Its class is hands-free equipment, which many head units and a few headsets say. */
    HANDS_FREE,

    /** Its class is a car's audio system. */
    CAR_AUDIO,

    /** The user has bound it to a profile as a car. */
    BOUND_AS_CAR,
}

/** The device that is taken for the car, and why. */
internal data class CarGuess(
    val device: ConnectedDevice,
    val evidence: CarEvidence,
)

internal fun evidenceFor(
    device: ConnectedDevice,
    boundCars: Set<BluetoothAddress>,
): CarEvidence =
    when {
        device.address in boundCars -> CarEvidence.BOUND_AS_CAR
        device.deviceClass == Device.AUDIO_VIDEO_CAR_AUDIO -> CarEvidence.CAR_AUDIO
        device.deviceClass == Device.AUDIO_VIDEO_HANDSFREE -> CarEvidence.HANDS_FREE
        device.deviceClass in WORN_ON_THE_HEAD -> CarEvidence.NOT_A_CAR
        device.deviceClass?.let { it and MAJOR_CLASS_MASK } in OTHER_THINGS -> CarEvidence.NOT_A_CAR
        device.isForCalls -> CarEvidence.CONNECTED_FOR_CALLS
        else -> CarEvidence.NOT_A_CAR
    }

/**
 * The most likely car of these devices, or null if none can be one. Between equals it is always the same one, whatever order
 * they connected in, so that a car keeps its identity.
 */
internal fun guessCar(
    devices: List<ConnectedDevice>,
    boundCars: Set<BluetoothAddress>,
): CarGuess? =
    devices
        .map { CarGuess(it, evidenceFor(it, boundCars)) }
        .filter { it.evidence != CarEvidence.NOT_A_CAR }
        .maxWithOrNull(compareBy({ it.evidence }, { it.device.isForCalls }, { it.device.address.value }))

private val WORN_ON_THE_HEAD =
    setOf(Device.AUDIO_VIDEO_WEARABLE_HEADSET, Device.AUDIO_VIDEO_HEADPHONES, Device.AUDIO_VIDEO_MICROPHONE)

private const val MAJOR_CLASS_MASK = 0x1F00

/** Not computers and phones: a head unit that runs Android may say that it is one. */
private val OTHER_THINGS =
    setOf(Device.Major.WEARABLE, Device.Major.HEALTH, Device.Major.TOY, Device.Major.PERIPHERAL, Device.Major.IMAGING)
