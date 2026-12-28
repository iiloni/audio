package org.iloni.audio.routing

import android.bluetooth.BluetoothClass.Device
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.iloni.audio.diagnostics.EventLog
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalCoroutinesApi::class)
class CarSearchTest {
    private val carAudio = device("01", "Car", Device.AUDIO_VIDEO_CAR_AUDIO)
    private val adapter = device("02", "Adapter", Device.AUDIO_VIDEO_HANDSFREE)
    private val unclear = device("03", "Something", null)

    private val readings = MutableStateFlow<BluetoothReading>(BluetoothReading.NoAnswer)
    private val bound = MutableStateFlow(emptySet<BluetoothAddress>())

    /** When, in seconds, and the name of the car, or why there is none. */
    private val results = mutableListOf<Pair<Long, String?>>()

    private fun device(
        end: String,
        name: String,
        deviceClass: Int?,
    ) = ConnectedDevice(BluetoothAddress.parse("AA:BB:CC:00:00:$end")!!, name, deviceClass, true, false)

    private fun TestScope.search() {
        backgroundScope.launch {
            CarSearch(readings, bound, EventLog(), testScheduler.timeSource).results().collect {
                val result =
                    when (it) {
                        is DetectedOutput.UnknownCar -> it.reason.name
                        else -> (it?.connection as Connection.AndroidAuto?)?.name
                    }
                results += currentTime / 1_000 to result
            }
        }
        runCurrent()
    }

    private fun TestScope.passSeconds(count: Int) {
        advanceTimeBy(count.seconds)
        runCurrent()
    }

    private fun connect(vararg devices: ConnectedDevice) {
        readings.value = BluetoothReading.Devices(devices.toList())
    }

    @Test
    fun `a car with a profile is taken as soon as projection has lasted a second`() =
        runTest {
            bound.value = setOf(adapter.address)
            connect(carAudio, adapter)
            search()
            passSeconds(10)

            assertEquals(listOf(0L to null, 1L to "Adapter"), results)
        }

    @Test
    fun `others are waited for, as the car with a profile may still come`() =
        runTest {
            bound.value = setOf(unclear.address)
            connect(carAudio)
            search()
            passSeconds(3)
            connect(carAudio, unclear)
            passSeconds(10)

            assertEquals(listOf(0L to null, 3L to "Something"), results)
        }

    @Test
    fun `at the end of the search the best one is taken, and later only a better one`() =
        runTest {
            connect(unclear)
            search()
            passSeconds(6)
            connect(unclear, adapter)
            passSeconds(1)
            connect(adapter, unclear)
            passSeconds(1)
            connect(unclear)
            passSeconds(1)
            connect(unclear, carAudio)
            passSeconds(1)

            assertEquals(listOf(0L to null, 5L to "Something", 6L to "Adapter", 9L to "Car"), results)
        }

    @Test
    fun `one that turns out to be a headset is dropped`() =
        runTest {
            connect(unclear)
            search()
            passSeconds(6)
            connect(unclear.copy(deviceClass = Device.AUDIO_VIDEO_WEARABLE_HEADSET))
            passSeconds(1)

            assertEquals(listOf(0L to null, 5L to "Something", 6L to "NO_CAR_AMONG_DEVICES"), results)
        }

    @Test
    fun `binding the car that was found changes nothing about which one it is`() =
        runTest {
            connect(carAudio)
            search()
            passSeconds(6)
            bound.value = setOf(carAudio.address)
            passSeconds(1)

            assertEquals(listOf(0L to null, 5L to "Car"), results)
        }

    @Test
    fun `it says why there is no car`() =
        runTest {
            search()
            passSeconds(5)
            readings.value = BluetoothReading.Off
            passSeconds(1)
            connect()
            passSeconds(1)

            val reasons = listOf(0L to null, 5L to "NO_ANSWER", 5L to "BLUETOOTH_OFF", 6L to "NOTHING_CONNECTED")
            assertEquals(reasons, results)
        }

    @Test
    fun `a car link that does not answer holds nothing up`() =
        runTest {
            val link = MutableSharedFlow<CarLink>()
            val seen = mutableListOf<Pair<Long, CarLink>>()
            backgroundScope.launch { link.answeringInTime().collect { seen += currentTime / 1_000 to it } }
            passSeconds(4)
            link.emit(CarLink.PROJECTION)
            runCurrent()
            assertEquals(listOf(2L to CarLink.NO_ANSWER, 4L to CarLink.PROJECTION), seen)

            seen.clear()
            val quick = flow { emit(CarLink.NONE) }
            backgroundScope.launch { quick.answeringInTime().collect { seen += 0L to it } }
            passSeconds(4)
            assertEquals(listOf(0L to CarLink.NONE), seen)
        }
}
