package org.iloni.audio.routing

import android.bluetooth.BluetoothClass.Device
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CarRecognitionTest {
    private fun device(
        end: Int,
        deviceClass: Int?,
        isForCalls: Boolean = true,
    ) = ConnectedDevice(
        BluetoothAddress.parse("AA:BB:CC:00:00:%02X".format(end))!!,
        "Device $end",
        deviceClass,
        isForCalls,
        isForMedia = !isForCalls,
    )

    private fun evidence(
        deviceClass: Int?,
        isForCalls: Boolean = true,
    ) = evidenceFor(device(1, deviceClass, isForCalls), emptySet())

    @Test
    fun `a device is taken for what it says that it is`() {
        assertEquals(CarEvidence.CAR_AUDIO, evidence(Device.AUDIO_VIDEO_CAR_AUDIO))
        assertEquals(CarEvidence.HANDS_FREE, evidence(Device.AUDIO_VIDEO_HANDSFREE))
        listOf(
            Device.AUDIO_VIDEO_WEARABLE_HEADSET,
            Device.AUDIO_VIDEO_HEADPHONES,
            Device.WEARABLE_WRIST_WATCH,
            Device.WEARABLE_GLASSES,
            Device.PERIPHERAL_KEYBOARD,
            Device.HEALTH_PULSE_RATE,
        ).forEach { assertEquals("0x%x".format(it), CarEvidence.NOT_A_CAR, evidence(it)) }
    }

    @Test
    fun `one that says nothing useful can be the car if it takes calls`() {
        listOf(null, Device.Major.UNCATEGORIZED, Device.PHONE_SMART, Device.COMPUTER_UNCATEGORIZED).forEach {
            assertEquals(CarEvidence.CONNECTED_FOR_CALLS, evidence(it))
            assertEquals(CarEvidence.NOT_A_CAR, evidence(it, isForCalls = false))
        }
    }

    @Test
    fun `a car that has a profile comes first, then what says that it is one`() {
        val unclear = device(9, null)
        val handsFree = device(8, Device.AUDIO_VIDEO_HANDSFREE)
        val car = device(7, Device.AUDIO_VIDEO_CAR_AUDIO)
        val all = listOf(unclear, handsFree, car, device(6, Device.AUDIO_VIDEO_HEADPHONES))

        assertEquals(CarGuess(car, CarEvidence.CAR_AUDIO), guessCar(all, emptySet()))
        assertEquals(CarGuess(handsFree, CarEvidence.HANDS_FREE), guessCar(all - car, emptySet()))
        assertEquals(CarGuess(unclear, CarEvidence.BOUND_AS_CAR), guessCar(all, setOf(unclear.address)))
        assertNull(guessCar(listOf(all.last()), emptySet()))
        assertNull(guessCar(emptyList(), emptySet()))
    }

    @Test
    fun `between two that are alike it is always the same one`() {
        val two = listOf(device(1, Device.AUDIO_VIDEO_HANDSFREE), device(2, Device.AUDIO_VIDEO_HANDSFREE))

        assertEquals(guessCar(two, emptySet()), guessCar(two.reversed(), emptySet()))
    }
}
