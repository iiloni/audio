package org.iloni.audio.diagnostics

import org.iloni.audio.dsp.ControllerState
import org.iloni.audio.dsp.DeviceEffects
import org.iloni.audio.routing.DetectedOutput
import org.iloni.audio.service.EnhancedAccess
import org.iloni.audio.service.EnhancedDetection
import org.iloni.audio.service.ProcessingState
import org.iloni.audio.service.ShizukuState

/** Everything that Diagnostics knows at one moment. It has personal data, which only [Names] may put into words. */
data class DiagnosticsReport(
    val app: AppInfo,
    val device: DeviceFacts,
    /** Null while that is still being found out. */
    val effects: DeviceEffects?,
    val isProcessingOn: Boolean,
    val processing: ProcessingState,
    /** What the sound goes to, which is known without the service too while the app is on the screen. */
    val output: DetectedOutput?,
    val isAutoSwitchOn: Boolean,
    val controller: ControllerState,
    val legacyMode: Boolean,
    val detection: EnhancedDetection,
    val missingAccess: Set<EnhancedAccess>,
    val shizuku: ShizukuState,
    val surroundings: Surroundings,
    val showsNotifications: Boolean,
    val canReadBluetooth: Boolean,
    /** The oldest first. */
    val events: List<LogEntry>,
)
