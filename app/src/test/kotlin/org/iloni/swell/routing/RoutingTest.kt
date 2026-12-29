package org.iloni.swell.routing

import android.bluetooth.BluetoothClass.Device
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.iloni.swell.data.AppSettings
import org.iloni.swell.data.FakeProfiles
import org.iloni.swell.data.LastOutputRepository
import org.iloni.swell.diagnostics.EventLog
import org.iloni.swell.diagnostics.LogEvent
import org.iloni.swell.diagnostics.LogEvent.ProfileKept.Reason
import org.iloni.swell.service.FakeSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.IOException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/** All of routing, from what Android says to the profile that is active, with a fake clock and fake sources. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class RoutingTest {
    private val speaker = MediaOutput(MediaOutput.Kind.SPEAKER, deviceIds = setOf(2))
    private val usb = MediaOutput(MediaOutput.Kind.WIRED, "USB DAC", setOf(20))
    private val buds = MediaOutput(MediaOutput.Kind.BLUETOOTH, "Buds", setOf(30), address("01"))
    private val radio = MediaOutput(MediaOutput.Kind.BLUETOOTH, "Radio", setOf(31), address("02"))

    private val headUnit = device("0A", "Family car", Device.AUDIO_VIDEO_CAR_AUDIO)
    private val headset = device("01", "Buds", Device.AUDIO_VIDEO_WEARABLE_HEADSET)
    private val watch = device("03", "Watch", Device.WEARABLE_WRIST_WATCH)
    private val car = Connection.AndroidAuto(headUnit.address, headUnit.name)

    private val output = MutableStateFlow<MediaOutput?>(speaker)
    private val link = MutableStateFlow(CarLink.NONE)
    private val bluetooth = MutableStateFlow<BluetoothReading>(BluetoothReading.Devices(emptyList()))
    private val profiles = FakeProfiles("Default", "Phone", "Cable", "Buds", "Car", "Mine")
    private val settings = FakeSettings()
    private val lastOutput = FakeLastOutput()
    private val log = EventLog()
    private lateinit var router: Router

    private class FakeLastOutput : LastOutputRepository {
        var key: String? = null
        var isBroken = false

        override suspend fun load() = if (isBroken) throw IOException("broken") else key

        override suspend fun save(key: String) {
            if (isBroken) throw IOException("broken")
            this.key = key
        }
    }

    private fun address(end: String) = BluetoothAddress.parse("AA:BB:CC:00:00:$end")!!

    private fun device(
        end: String,
        name: String,
        deviceClass: Int?,
    ) = ConnectedDevice(address(end), name, deviceClass, isForCalls = true, isForMedia = false)

    private suspend fun bindEverything() {
        profiles.bind(Connection.Speaker, "Phone")
        profiles.bind(Connection.Wired, "Cable")
        profiles.bind(Connection.Bluetooth(buds.address, "Buds"), "Buds")
        profiles.bind(car, "Car")
    }

    /** What the app or the service does. A second call is another process. */
    private fun TestScope.start(): Job {
        val search = CarSearch(bluetooth, profiles.library.map { it.boundCars }, log, testScheduler.timeSource)
        val detector = OutputDetector(output, link, search, log)
        router = Router(detector.detections, profiles, settings, lastOutput, log, backgroundScope)
        return backgroundScope.launch { router.output.collect {} }.also { runCurrent() }
    }

    private fun TestScope.pass(time: Duration) {
        advanceTimeBy(time)
        runCurrent()
    }

    /** Longer than any wait. */
    private fun TestScope.settle() = pass(30.seconds)

    private fun connect(vararg devices: ConnectedDevice) {
        bluetooth.value = BluetoothReading.Devices(devices.toList())
    }

    private fun forgetSwitches() = profiles.selected.clear()

    private fun kept() = events<LogEvent.ProfileKept>().map { it.reason }

    private inline fun <reified T : LogEvent> events() =
        log.entries.value
            .map { it.event }
            .filterIsInstance<T>()

    // What there is, the highest first

    @Test
    fun `each output gets its own profile`() =
        runTest {
            bindEverything()
            start()
            assertEquals("Phone", profiles.active)

            for ((next, name) in listOf(buds to "Buds", usb to "Cable", speaker to "Phone")) {
                output.value = next
                settle()
                assertEquals(name, profiles.active)
            }
            assertEquals(listOf("Phone", "Buds", "Cable", "Phone"), profiles.selected)
        }

    @Test
    fun `Android Auto comes before everything else that is connected`() =
        runTest {
            bindEverything()
            connect(headUnit, headset)
            start()

            for (other in listOf(speaker, buds, usb)) {
                link.value = CarLink.NONE
                output.value = other
                settle()
                link.value = CarLink.PROJECTION
                settle()
                assertEquals("Car", profiles.active)
            }
            forgetSwitches()
            output.value = buds
            settle()
            assertEquals("Another output changes nothing in the car", emptyList<String>(), profiles.selected)
        }

    @Test
    fun `only projection is Android Auto`() =
        runTest {
            bindEverything()
            connect(headUnit)
            start()

            for (other in CarLink.entries - CarLink.PROJECTION) {
                link.value = other
                settle()
                assertEquals("$other", "Phone", profiles.active)
            }
        }

    @Test
    fun `with a cable and Bluetooth connected the one that plays counts, and moving it ends a pick by hand`() =
        runTest {
            bindEverything()
            output.value = usb
            start()
            assertEquals("Cable", profiles.active)

            // In the system's output switcher.
            profiles.select("Mine")
            output.value = buds
            pass(1.seconds)
            assertEquals("Buds", profiles.active)

            profiles.select("Mine")
            settle()
            assertEquals("Mine", profiles.active)
            output.value = usb
            pass(1.seconds)
            assertEquals("Cable", profiles.active)
        }

    @Test
    fun `an unknown output gets the default, and so does one that profiles are not for`() =
        runTest {
            bindEverything()
            start()

            val nameless = MediaOutput(MediaOutput.Kind.BLUETOOTH)
            for (unknown in listOf(radio, nameless, MediaOutput(MediaOutput.Kind.OTHER))) {
                output.value = speaker
                settle()
                assertEquals("Phone", profiles.active)
                output.value = unknown
                settle()
                assertEquals("Default", profiles.active)
            }
        }

    @Test
    fun `an output can be bound to Bypass`() =
        runTest {
            profiles.bind(Connection.Speaker, FakeProfiles.BYPASS)
            start()

            assertEquals(FakeProfiles.BYPASS, profiles.active)
        }

    // Which car it is

    @Test
    fun `a car that shows itself late is waited for, with the profile from before`() =
        runTest {
            bindEverything()
            start()
            forgetSwitches()

            link.value = CarLink.PROJECTION
            pass(2_900.milliseconds)
            assertEquals(DetectedOutput.Known(Connection.Speaker), router.output.value)
            connect(headUnit)
            runCurrent()

            assertEquals(listOf("Car"), profiles.selected)
            assertEquals(DetectedOutput.Known(car), router.output.value)
        }

    @Test
    fun `without a car the search ends, and the default is active`() =
        runTest {
            bindEverything()
            start()

            link.value = CarLink.PROJECTION
            pass(4_900.milliseconds)
            assertEquals("Phone", profiles.active)
            pass(200.milliseconds)

            assertEquals("Default", profiles.active)
            val reason = DetectedOutput.UnknownCar.Reason.NOTHING_CONNECTED
            assertEquals(DetectedOutput.UnknownCar(reason), router.output.value)
        }

    @Test
    fun `a car that shows itself after the search still gets its profile`() =
        runTest {
            bindEverything()
            start()
            link.value = CarLink.PROJECTION
            pass(40.seconds)
            assertEquals("Default", profiles.active)

            connect(headUnit)
            runCurrent()

            assertEquals("Car", profiles.active)
        }

    @Test
    fun `a profile that was picked for the unknown car stays when the car shows itself`() =
        runTest {
            bindEverything()
            start()
            link.value = CarLink.PROJECTION
            pass(6.seconds)
            profiles.select("Mine")

            connect(headUnit)
            settle()

            assertEquals("Mine", profiles.active)
            assertEquals(DetectedOutput.Known(car), router.output.value)
        }

    @Test
    fun `a headset or a watch in the car is not the car`() =
        runTest {
            bindEverything()
            connect(headset, watch)
            output.value = buds
            start()

            link.value = CarLink.PROJECTION
            settle()
            val reason = DetectedOutput.UnknownCar.Reason.NO_CAR_AMONG_DEVICES
            assertEquals(DetectedOutput.UnknownCar(reason), router.output.value)
            assertEquals("Default", profiles.active)

            connect(headset, watch, headUnit)
            runCurrent()
            assertEquals("Car", profiles.active)
        }

    @Test
    fun `a car that is not bound gets the default, and can be bound`() =
        runTest {
            profiles.bind(Connection.Speaker, "Phone")
            connect(headUnit)
            start()
            link.value = CarLink.PROJECTION
            settle()
            assertEquals("Default", profiles.active)
            assertEquals(DetectedOutput.Known(car), router.output.value)

            profiles.bind(car, "Car")
            runCurrent()

            assertEquals("Car", profiles.active)
        }

    @Test
    fun `a car whose Bluetooth drops out during the drive stays the car`() =
        runTest {
            bindEverything()
            connect(headUnit)
            start()
            link.value = CarLink.PROJECTION
            settle()
            forgetSwitches()

            connect()
            settle()
            bluetooth.value = BluetoothReading.Off
            settle()

            assertEquals(emptyList<String>(), profiles.selected)
            assertEquals(DetectedOutput.Known(car), router.output.value)
        }

    @Test
    fun `without the permission the car is unknown at once, and is found when it is given`() =
        runTest {
            bindEverything()
            bluetooth.value = BluetoothReading.NoPermission
            start()

            link.value = CarLink.PROJECTION
            pass(1.seconds)
            val reason = DetectedOutput.UnknownCar.Reason.NO_PERMISSION
            assertEquals(DetectedOutput.UnknownCar(reason), router.output.value)
            assertEquals("Default", profiles.active)

            connect(headUnit)
            runCurrent()
            assertEquals("Car", profiles.active)
        }

    // Brief losses and quick changes

    @Test
    fun `headphones count after a second, and losing them after three`() =
        runTest {
            bindEverything()
            start()

            output.value = buds
            pass(900.milliseconds)
            assertEquals("Phone", profiles.active)
            pass(100.milliseconds)
            assertEquals("Buds", profiles.active)

            output.value = speaker
            pass(2_900.milliseconds)
            assertEquals("Buds", profiles.active)
            pass(100.milliseconds)
            assertEquals("Phone", profiles.active)
        }

    @Test
    fun `a brief loss changes nothing, not even what was picked by hand`() =
        runTest {
            bindEverything()
            output.value = buds
            start()
            profiles.select("Mine")
            forgetSwitches()

            output.value = speaker
            pass(2.seconds)
            output.value = buds.copy(deviceIds = setOf(44))
            settle()

            assertEquals(emptyList<String>(), profiles.selected)
            assertEquals("Mine", profiles.active)
        }

    @Test
    fun `a connection that comes and goes again and again switches nothing until it stays`() =
        runTest {
            bindEverything()
            start()
            forgetSwitches()

            repeat(20) {
                output.value = if (output.value == speaker) buds else speaker
                pass(800.milliseconds)
            }
            assertEquals(speaker, output.value)
            assertEquals(emptyList<String>(), profiles.selected)

            output.value = buds
            settle()
            assertEquals(listOf("Buds"), profiles.selected)
        }

    @Test
    fun `from one pair to another the speaker in between is left out`() =
        runTest {
            bindEverything()
            output.value = usb
            start()
            forgetSwitches()

            output.value = speaker
            pass(2.seconds)
            output.value = buds
            settle()

            assertEquals(listOf("Buds"), profiles.selected)
        }

    @Test
    fun `Android Auto that is gone within a second was never there`() =
        runTest {
            bindEverything()
            connect(headUnit)
            start()
            forgetSwitches()

            link.value = CarLink.PROJECTION
            pass(900.milliseconds)
            link.value = CarLink.NONE
            settle()

            assertEquals(emptyList<String>(), profiles.selected)
        }

    @Test
    fun `Android Auto that comes back within five seconds is the same, even if the car's Bluetooth does not`() =
        runTest {
            bindEverything()
            connect(headUnit)
            start()
            link.value = CarLink.PROJECTION
            settle()
            profiles.select("Mine")
            forgetSwitches()

            link.value = CarLink.NONE
            connect()
            pass(4.seconds)
            link.value = CarLink.PROJECTION
            settle()

            assertEquals(emptyList<String>(), profiles.selected)
            assertEquals(DetectedOutput.Known(car), router.output.value)

            link.value = CarLink.NONE
            pass(5.seconds)
            assertEquals(listOf("Phone"), profiles.selected)
        }

    @Test
    fun `no output for a moment is no change`() =
        runTest {
            bindEverything()
            output.value = buds
            start()
            forgetSwitches()

            output.value = null
            settle()
            output.value = buds
            settle()

            assertEquals(emptyList<String>(), profiles.selected)
        }

    // By hand, and the switch

    @Test
    fun `a profile picked by hand holds until the output changes`() =
        runTest {
            bindEverything()
            start()

            profiles.select("Mine")
            settle()
            assertEquals("Mine", profiles.active)

            output.value = buds
            settle()
            assertEquals("Buds", profiles.active)
        }

    @Test
    fun `a profile picked while the output is changing is for the new one`() =
        runTest {
            bindEverything()
            start()

            link.value = CarLink.PROJECTION
            pass(3.seconds)
            profiles.select("Mine")
            connect(headUnit)
            settle()

            assertEquals("Mine", profiles.active)
            assertEquals(Reason.PICKED_BY_HAND, kept().last())
            link.value = CarLink.NONE
            settle()
            assertEquals("Phone", profiles.active)
        }

    @Test
    fun `what the router or a deletion makes active while the output is changing is no pick by hand`() =
        runTest {
            val meanwhile =
                listOf<suspend () -> Unit>(
                    { profiles.bind(Connection.Speaker, "Cable") },
                    { profiles.delete(profiles.id("Cable")) },
                    {
                        settings.setAutoSwitchOn(false)
                        runCurrent()
                        profiles.select("Mine")
                        runCurrent()
                        settings.setAutoSwitchOn(true)
                    },
                )
            bindEverything()
            start()
            for (change in meanwhile) {
                link.value = CarLink.PROJECTION
                pass(3.seconds)
                change()
                runCurrent()
                connect(headUnit)
                settle()
                assertEquals("Car", profiles.active)

                link.value = CarLink.NONE
                connect()
                settle()
            }
        }

    @Test
    fun `binding the current output counts more than what was picked before`() =
        runTest {
            bindEverything()
            start()
            profiles.select("Mine")
            runCurrent()

            profiles.bind(Connection.Speaker, "Cable")
            runCurrent()

            assertEquals("Cable", profiles.active)
        }

    @Test
    fun `another default is active at once on an unknown output, unless one was picked`() =
        runTest {
            output.value = radio
            start()
            profiles.setDefault(profiles.id("Car"))
            runCurrent()
            assertEquals("Car", profiles.active)

            profiles.select("Mine")
            runCurrent()
            profiles.setDefault(profiles.id("Cable"))
            settle()
            assertEquals("Mine", profiles.active)
        }

    @Test
    fun `when the picked profile is deleted, the output's own takes its place`() =
        runTest {
            bindEverything()
            start()
            profiles.select("Mine")
            runCurrent()

            profiles.delete(profiles.id("Mine"))
            runCurrent()
            assertEquals("Phone", profiles.active)

            profiles.delete(profiles.id("Phone"))
            runCurrent()
            assertEquals("Default", profiles.active)
        }

    @Test
    fun `the default can be picked in place of a profile that cannot be read`() =
        runTest {
            bindEverything()
            profiles.makeUnreadable("Phone")
            start()
            assertEquals("It acts like Bypass", FakeProfiles.BYPASS, profiles.active)

            profiles.select("Default")
            settle()

            assertEquals("Default", profiles.active)
        }

    @Test
    fun `turned off it only watches, and turned on it chooses at once`() =
        runTest {
            bindEverything()
            settings.setAutoSwitchOn(false)
            start()
            output.value = buds
            settle()
            assertEquals(emptyList<String>(), profiles.selected)
            assertEquals(
                "buds are seen",
                buds.address,
                (router.output.value?.connection as Connection.Bluetooth).address,
            )
            assertEquals(listOf(Reason.AUTO_SWITCH_OFF, Reason.AUTO_SWITCH_OFF), kept())

            settings.setAutoSwitchOn(true)
            runCurrent()

            assertEquals("Buds", profiles.active)
        }

    @Test
    fun `settings that cannot be read switch nothing`() =
        runTest {
            bindEverything()
            settings.settings.value = AppSettings(isRead = false)
            start()
            output.value = buds
            settle()
            assertEquals(emptyList<String>(), profiles.selected)

            settings.settings.value = AppSettings()
            runCurrent()
            assertEquals("Buds", profiles.active)
        }

    // Beyond one process

    @Test
    fun `the app starting again is no change of output`() =
        runTest {
            bindEverything()
            output.value = buds
            val first = start()
            profiles.select("Mine")
            runCurrent()
            first.cancel()
            settle()
            forgetSwitches()

            start()
            settle()
            assertEquals(emptyList<String>(), profiles.selected)
            assertEquals(Reason.SAME_AS_BEFORE_START, kept().last())

            output.value = usb
            settle()
            assertEquals("Cable", profiles.active)
        }

    @Test
    fun `an output that changed while the app was not running counts`() =
        runTest {
            bindEverything()
            start().cancel()
            settle()
            profiles.select("Mine")

            output.value = buds
            start()

            assertEquals("Buds", profiles.active)
        }

    @Test
    fun `headphones that were known by name are the same with their address`() =
        runTest {
            profiles.bind(Connection.Bluetooth(null, "Buds"), "Buds")
            output.value = buds.copy(address = null)
            start()
            assertEquals("Buds", profiles.active)
            profiles.select("Mine")
            forgetSwitches()

            // The permission was given.
            output.value = buds
            settle()

            assertEquals(emptyList<String>(), profiles.selected)
            assertEquals(Connection.Bluetooth(buds.address, "Buds"), router.output.value?.connection)
            assertEquals("bluetooth:AA:BB:CC:00:00:01", lastOutput.key)
        }

    @Test
    fun `nameless headphones are the same once their address is known`() =
        runTest {
            val nameless = buds.copy(name = null, address = null)
            output.value = nameless
            start()
            profiles.select("Mine")
            forgetSwitches()

            output.value = nameless.copy(address = buds.address)
            settle()
            assertEquals(emptyList<String>(), profiles.selected)
            assertEquals(Connection.Bluetooth(buds.address, null), router.output.value?.connection)

            output.value = radio
            settle()
            assertEquals("Others are not", "Default", profiles.active)
        }

    @Test
    fun `a selection that storage refuses is made as soon as there is room`() =
        runTest {
            bindEverything()
            lastOutput.isBroken = true
            start()
            profiles.isFull = true
            output.value = buds
            settle()
            assertEquals("Phone", profiles.active)
            assertEquals(1, events<LogEvent.ProfileNotStored>().size)

            profiles.isFull = false
            pass(5.seconds)
            assertEquals("Buds", profiles.active)

            profiles.select("Mine")
            settle()
            assertEquals("It does not go on trying", "Mine", profiles.active)
        }

    @Test
    fun `a selection that storage refused is given up for one by hand, or for another output`() =
        runTest {
            bindEverything()
            start()
            for ((next, name) in listOf(null to "Mine", usb to "Cable")) {
                output.value = speaker
                settle()
                profiles.isFull = true
                output.value = buds
                settle()

                profiles.isFull = false
                if (next == null) profiles.select(name) else output.value = next
                settle()

                assertEquals(name, profiles.active)
            }
        }

    @Test
    fun `a selection that storage refused is made after the app has started again`() =
        runTest {
            bindEverything()
            val first = start()
            profiles.isFull = true
            output.value = buds
            settle()
            first.cancel()
            settle()

            profiles.isFull = false
            start()

            assertEquals("Buds", profiles.active)
        }

    @Test
    fun `an output that nobody follows any more is unknown`() =
        runTest {
            output.value = buds
            val first = start()
            first.cancel()
            settle()

            assertNull(router.output.value)
        }

    @Test
    fun `whatever goes wrong while the output is followed, the app goes on and tries again`() =
        runTest {
            bindEverything()
            var isBroken = true
            val detections =
                flow {
                    emit(Detection(DetectedOutput.Known(Connection.Speaker), isChanging = false))
                    if (isBroken) error("broken")
                    emit(Detection(DetectedOutput.Known(Connection.Wired), isChanging = false))
                }
            router = Router(detections, profiles, settings, lastOutput, log, backgroundScope)
            backgroundScope.launch { router.output.collect {} }
            runCurrent()
            assertNull(router.output.value)

            isBroken = false
            pass(5.seconds)
            assertEquals("Cable", profiles.active)
        }

    @Test
    fun `nothing is followed while nobody needs it`() =
        runTest {
            val follower = start()
            assertEquals(listOf(1, 1), listOf(output, link).map { it.subscriptionCount.value })
            assertEquals("Bluetooth only matters in the car", 0, bluetooth.subscriptionCount.value)

            follower.cancel()
            settle()

            assertEquals(listOf(0, 0), listOf(output, link).map { it.subscriptionCount.value })
        }

    // One drive has to be enough to correct what is wrong

    @Test
    fun `the log says what was seen in the car, when, and why it was or was not recognized`() =
        runTest {
            bindEverything()
            connect(headset)
            start()
            link.value = CarLink.PROJECTION
            pass(6.seconds)
            pass(2.seconds)
            connect(headset, headUnit)
            runCurrent()

            val seen = events<LogEvent.CarCandidatesSeen>().filter { it.reading is BluetoothReading.Devices }
            assertEquals(listOf(CarEvidence.NOT_A_CAR), seen.first().evidence)
            assertEquals(listOf(CarEvidence.NOT_A_CAR, CarEvidence.BOUND_AS_CAR), seen.last().evidence)
            assertEquals(8.seconds, seen.last().sinceProjection)
            assertEquals(
                listOf(
                    LogEvent.CarDecided(
                        DetectedOutput.UnknownCar(DetectedOutput.UnknownCar.Reason.NO_CAR_AMONG_DEVICES),
                        evidence = null,
                        sinceProjection = 5.seconds,
                    ),
                    LogEvent.CarDecided(DetectedOutput.Known(car), CarEvidence.BOUND_AS_CAR, 8.seconds),
                ),
                events<LogEvent.CarDecided>(),
            )
            assertEquals(LogEvent.ProfileChosen("Car", isBound = true), events<LogEvent.ProfileChosen>().last())
            assertNull(events<LogEvent.ConnectionChanged>().first().from)
            assertTrue(events<LogEvent.CarLinkSeen>().last().link == CarLink.PROJECTION)
        }
}
