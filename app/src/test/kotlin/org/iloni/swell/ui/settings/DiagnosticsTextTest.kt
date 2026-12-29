package org.iloni.swell.ui.settings

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.iloni.swell.SwellApplication
import org.iloni.swell.data.buds
import org.iloni.swell.data.carScreen
import org.iloni.swell.diagnostics.AppInfo
import org.iloni.swell.diagnostics.CaptureFacts
import org.iloni.swell.diagnostics.DeviceFacts
import org.iloni.swell.diagnostics.DiagnosticsReport
import org.iloni.swell.diagnostics.LogEntry
import org.iloni.swell.diagnostics.LogEvent
import org.iloni.swell.diagnostics.LogEvent.ProfileKept
import org.iloni.swell.diagnostics.RealNames
import org.iloni.swell.diagnostics.Surroundings
import org.iloni.swell.dsp.ControllerState
import org.iloni.swell.dsp.DeviceEffects
import org.iloni.swell.dsp.EffectLimits
import org.iloni.swell.dsp.EffectSystem
import org.iloni.swell.dsp.SessionState
import org.iloni.swell.routing.BluetoothReading
import org.iloni.swell.routing.CarEvidence
import org.iloni.swell.routing.CarLink
import org.iloni.swell.routing.ConnectedDevice
import org.iloni.swell.routing.Connection
import org.iloni.swell.routing.DetectedOutput
import org.iloni.swell.routing.MediaOutput
import org.iloni.swell.service.EnhancedAccess
import org.iloni.swell.service.EnhancedDetection
import org.iloni.swell.service.ProcessedSession
import org.iloni.swell.service.ProcessingState
import org.iloni.swell.service.ProcessingStatus
import org.iloni.swell.service.ServiceFailure
import org.iloni.swell.service.ShizukuState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant
import java.time.ZoneOffset
import kotlin.time.Duration.Companion.milliseconds

private const val PLAYER = "com.example.secretplayer"
private const val PROFILE = "Therapy"

@RunWith(AndroidJUnit4::class)
class DiagnosticsTextTest {
    private val resources = ApplicationProvider.getApplicationContext<SwellApplication>().resources

    private val inCar = DetectedOutput.Known(carScreen)
    private val onBuds = DetectedOutput.Known(buds)
    private val candidates =
        BluetoothReading.Devices(
            listOf(
                ConnectedDevice(carScreen.car, carScreen.name, 0x408, isForCalls = true, isForMedia = false),
                ConnectedDevice(buds.address!!, buds.name, null, isForCalls = false, isForMedia = true),
            ),
        )

    /** One of every kind at least, and every value that says something of its own. */
    private val events: List<LogEvent> =
        listOf(
            LogEvent.OutputSeen(null),
            LogEvent.OutputSeen(MediaOutput(MediaOutput.Kind.BLUETOOTH, buds.name, setOf(7), buds.address)),
            LogEvent.CarCandidatesSeen(
                candidates,
                listOf(CarEvidence.HANDS_FREE, CarEvidence.NOT_A_CAR),
                2_540.milliseconds,
            ),
            LogEvent.CarCandidatesSeen(BluetoothReading.Devices(emptyList()), emptyList(), 0.milliseconds),
            LogEvent.CarCandidatesSeen(BluetoothReading.NoPermission, emptyList(), 0.milliseconds),
            LogEvent.CarCandidatesSeen(BluetoothReading.Off, emptyList(), 0.milliseconds),
            LogEvent.CarCandidatesSeen(BluetoothReading.NoAnswer, emptyList(), 0.milliseconds),
            LogEvent.ConnectionChanged(null, DetectedOutput.Known(Connection.Speaker)),
            LogEvent.ConnectionChanged(onBuds, inCar),
            LogEvent.ConnectionChanged(DetectedOutput.UnknownBluetooth, DetectedOutput.Other),
            LogEvent.ConnectionChanged(
                DetectedOutput.Known(Connection.Wired),
                DetectedOutput.Known(Connection.Bluetooth(null, "Kitchen radio")),
            ),
            LogEvent.AutoSwitchChanged(true),
            LogEvent.AutoSwitchChanged(false),
            LogEvent.ProfileChosen(PROFILE, isBound = true),
            LogEvent.ProfileChosen(null, isBound = false),
            LogEvent.ProfileNotStored,
            LogEvent.ServiceChanged(ProcessingStatus.Off),
            LogEvent.ServiceChanged(ProcessingStatus.Running),
            LogEvent.ServiceChanged(ProcessingStatus.Bypassed),
            LogEvent.ServiceChanged(
                ProcessingStatus.Failed(ServiceFailure.ERROR, "No answer from ${buds.address!!.value.lowercase()}"),
            ),
            LogEvent.SessionAdded(41, PLAYER),
            LogEvent.SessionAdded(0, null),
            LogEvent.SessionRemoved(41),
            LogEvent.EffectChanged(41, SessionState.Processing()),
            LogEvent.EffectChanged(41, SessionState.Bypassed),
            LogEvent.EffectChanged(41, SessionState.Failed("error -3")),
            LogEvent.EffectChanged(41, SessionState.HeldByOther("no control")),
        ) +
            CarLink.entries.map { LogEvent.CarLinkSeen(it) } +
            CarEvidence.entries.map { LogEvent.CarDecided(inCar, it, 900.milliseconds) } +
            DetectedOutput.UnknownCar.Reason.entries.map {
                LogEvent.CarDecided(DetectedOutput.UnknownCar(it), null, 20_000.milliseconds)
            } +
            ProfileKept.Reason.entries.map { ProfileKept(it) }

    private val report =
        DiagnosticsReport(
            app = AppInfo("Audio", "org.iloni.swell", "1.2.3", 1_300_000_007, false),
            device =
                DeviceFacts("samsung SM-X", "17", 37, CaptureFacts(128, 1_024, 20), mapOf("dolby_enable" to "1")),
            effects = DeviceEffects(EffectLimits.FULL.copy(mbcBands = 5), EffectSystem.AIDL),
            isProcessingOn = true,
            processing =
                ProcessingState(
                    status = ProcessingStatus.Running,
                    profileName = PROFILE,
                    output = inCar,
                    sessions = listOf(ProcessedSession(41, PLAYER, SessionState.Processing())),
                ),
            output = inCar,
            isAutoSwitchOn = true,
            controller = ControllerState(),
            legacyMode = false,
            detection = EnhancedDetection.Waiting,
            missingAccess = setOf(EnhancedAccess.DUMP_PERMISSION),
            shizuku = ShizukuState.NOT_RUNNING,
            surroundings = Surroundings(),
            showsNotifications = true,
            canReadBluetooth = false,
            events = events.mapIndexed { index, event -> LogEntry(Instant.ofEpochSecond(index * 60L), event) },
        )

    private fun sections(
        of: DiagnosticsReport = report,
        maxEvents: Int = Int.MAX_VALUE,
    ) = DiagnosticsText(resources, RealNames, ZoneOffset.UTC).sections(of, maxEvents)

    private fun List<DiagnosticsSection>.value(label: String) = flatMap { it.lines }.first { it.label == label }.value

    private fun words(event: LogEvent) = EventText(resources, RealNames).of(event)

    @Test
    fun `the debug bundle has nothing personal`() {
        val bundle = report.debugBundle(resources)

        val personal = listOf("AA:BB", "BB:CC", "CC:00", "Family", "Buds", "Kitchen", PLAYER, "secret", PROFILE)
        personal.forEach { assertFalse("$it in\n$bundle", bundle.contains(it, ignoreCase = true)) }
    }

    @Test
    fun `the debug bundle still tells what belongs together`() {
        val bundle = report.debugBundle(resources)

        assertTrue(bundle, "Profile: profile 1\n" in bundle)
        assertTrue(bundle, "Output: Android Auto, device 1, address 1\n" in bundle)
        assertTrue(bundle, "Session 41, app 1: Effect active\n" in bundle)
        assertTrue(
            bundle,
            "Connection: Bluetooth, device 3, address 2 to Android Auto, device 1, address 1" in bundle,
        )
        assertTrue(bundle, "Session started: Session 41, app 1\n" in bundle)
        assertTrue(bundle, "No answer from [address]" in bundle)
    }

    @Test
    fun `the debug bundle names the build, the device and Samsung's settings`() {
        val bundle = report.debugBundle(resources)

        assertTrue(
            bundle,
            bundle.startsWith("Audio 1.2.3 (1300000007), org.iloni.swell\nsamsung SM-X, Android 17 (API 37)\n"),
        )
        assertTrue(bundle, bundle.endsWith("(meaning unconfirmed)\ndolby_enable=1"))
        val plain = report.copy(device = report.device.copy(samsungSettings = emptyMap())).debugBundle(resources)
        assertFalse(plain, "Samsung settings" in plain)
    }

    @Test
    fun `every event has words of its own`() {
        val words = events.map(::words)

        assertEquals(words.toString(), words.size, words.toSet().size)
        assertTrue(words.none { it.isBlank() || '%' in it })
    }

    @Test
    fun `how a car was looked for can be followed`() {
        assertEquals(
            "Searching for car (2.5 s): " +
                "Bluetooth, Family car, AA:BB:CC:00:00:02, class 0x0408, for calls, hands-free class; " +
                "Bluetooth, Buds, AA:BB:CC:00:00:01, for media, not a car class",
            words(events[2]),
        )
        assertEquals(
            "Car (20.0 s): Android Auto — Unknown car (Bluetooth is off)",
            words(
                LogEvent.CarDecided(
                    DetectedOutput.UnknownCar(DetectedOutput.UnknownCar.Reason.BLUETOOTH_OFF),
                    null,
                    20_000.milliseconds,
                ),
            ),
        )
    }

    @Test
    fun `the last event comes first, and the screen has only so many`() {
        val lines = sections(maxEvents = 2).last().lines

        val count = events.size
        assertEquals(events.takeLast(2).reversed().map(::words), lines.map { it.value })
        assertEquals("01-01 00:%02d:00".format(count - 1), lines.first().label)
        assertEquals(count, sections().last().lines.size)
        assertEquals(listOf("None"), sections(report.copy(events = emptyList())).last().lines.map { it.value })
    }

    @Test
    fun `the user's own screen has the real names`() {
        val sections = sections()

        assertEquals("Android Auto, Family car, AA:BB:CC:00:00:02", sections.value("Output"))
        assertEquals(PROFILE, sections.value("Profile"))
        assertEquals("Effect active", sections.value("Session 41, $PLAYER"))
        assertEquals("Missing", sections.value("Nearby devices (Bluetooth)"))
        assertEquals("Missing", sections.value("DUMP permission"))
        assertEquals("Granted", sections.value("Notification access"))
    }

    @Test
    fun `what the device takes is told, and what is not known is not claimed`() {
        val sections = sections()
        assertEquals(
            "Supports 5 of ${EffectLimits.FULL.mbcBands} used",
            sections.value("Band Dynamics bands"),
        )
        assertEquals("Supports all ${EffectLimits.FULL.preEqBands} used", sections.value("AutoEq bands"))
        assertEquals("Likely AIDL (clamps out-of-range values)", sections.value("Effect system"))
        assertEquals("128 to 1024 samples, up to 20/s", sections.value("Spectrum capture"))

        val looking = sections(report.copy(effects = null))
        assertEquals("Checking…", looking.value("Effect system"))
        assertEquals("Checking…", looking.value("Band Dynamics bands"))
        val silent = report.copy(effects = DeviceEffects(), device = report.device.copy(captures = null), output = null)
        listOf("Effect system", "Band Dynamics bands", "Spectrum capture", "Output").forEach {
            assertEquals(it, "Unknown", sections(silent).value(it))
        }
    }

    @Test
    fun `processing that is on and not running yet is not called off`() {
        val off = report.copy(processing = ProcessingState())
        assertEquals("Enabled, not running yet", sections(off).value("Processing"))
        assertEquals("Off", sections(off.copy(isProcessingOn = false)).value("Processing"))
    }

    @Test
    fun `where the spectrum taps follows from what plays`() {
        assertTrue(sections().value("Spectrum source").startsWith("Per-app session, before"))
        assertTrue(sections(report.copy(legacyMode = true)).value("Spectrum source").endsWith("after volume"))
        val idle = report.copy(processing = ProcessingState())
        assertTrue(sections(idle).value("Spectrum source").endsWith("after effects and volume"))
    }
}
