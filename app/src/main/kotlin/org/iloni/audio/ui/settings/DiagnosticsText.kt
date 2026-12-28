package org.iloni.audio.ui.settings

import android.content.res.Resources
import androidx.compose.runtime.Immutable
import org.iloni.audio.R
import org.iloni.audio.diagnostics.BatteryUse
import org.iloni.audio.diagnostics.DiagnosticsReport
import org.iloni.audio.diagnostics.Names
import org.iloni.audio.diagnostics.NumberedNames
import org.iloni.audio.diagnostics.withoutAddresses
import org.iloni.audio.dsp.EffectLimits
import org.iloni.audio.dsp.EffectSystem
import org.iloni.audio.service.EnhancedAccess
import org.iloni.audio.service.EnhancedDetection
import org.iloni.audio.service.ProcessingStatus
import org.iloni.audio.service.ShizukuState
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Immutable
data class DiagnosticsSection(
    val title: String,
    val lines: List<DiagnosticsLine>,
)

@Immutable
data class DiagnosticsLine(
    val label: String,
    val value: String,
)

/** The report in words, for the screen and the debug bundle alike. Only [names] decides what is told about personal things. */
class DiagnosticsText(
    private val resources: Resources,
    private val names: Names,
    zone: ZoneId = ZoneId.systemDefault(),
) {
    private val words = EventText(resources, names)
    private val time = DateTimeFormatter.ofPattern("MM-dd HH:mm:ss", Locale.ROOT).withZone(zone)

    /** With the last [maxEvents] of what happened. */
    fun sections(
        report: DiagnosticsReport,
        maxEvents: Int = Int.MAX_VALUE,
    ): List<DiagnosticsSection> =
        listOf(now(report), sessions(report), device(report), access(report), events(report, maxEvents))

    private fun now(report: DiagnosticsReport) =
        section(R.string.diag_now) {
            line(R.string.diag_status, status(report))
            line(
                R.string.diag_profile,
                report.processing.profileName?.let(names::profile) ?: text(R.string.diag_none),
            )
            line(R.string.diag_output, words.output(report.output))
            line(R.string.auto_switch, onOrOff(report.isAutoSwitchOn))
            line(R.string.diag_legacy, onOrOff(report.legacyMode))
        }

    private fun status(report: DiagnosticsReport): String {
        val status = report.processing.status
        val isStarting = status == ProcessingStatus.Off && report.isProcessingOn
        return if (isStarting) text(R.string.diag_status_starting) else words.status(status)
    }

    private fun sessions(report: DiagnosticsReport) =
        section(R.string.diag_sessions) {
            report.processing.sessions.forEach {
                add(DiagnosticsLine(words.session(it.id, it.packageName), words.effect(it.effect)))
            }
            if (isEmpty()) line(R.string.diag_sessions, text(R.string.diag_none))
        }

    /** The last one first, as it is most likely what the user has just seen. */
    private fun events(
        report: DiagnosticsReport,
        max: Int,
    ) = section(R.string.diag_events) {
        report.events.takeLast(max).asReversed().forEach {
            add(DiagnosticsLine(time.format(it.at), words.of(it.event)))
        }
        if (isEmpty()) line(R.string.diag_events, text(R.string.diag_none))
    }

    private fun device(report: DiagnosticsReport) =
        section(R.string.diag_device) {
            val effects = report.effects
            line(
                R.string.diag_system,
                when {
                    effects == null -> text(R.string.diag_looking)
                    effects.system == EffectSystem.AIDL -> text(R.string.diag_system_aidl)
                    effects.system == EffectSystem.LEGACY -> text(R.string.diag_system_legacy)
                    else -> text(R.string.diag_unknown)
                },
            )
            val limits = report.controller.limits ?: effects?.limits
            val noLimits = text(if (effects == null) R.string.diag_looking else R.string.diag_unknown)
            line(R.string.diag_pre_eq, limits?.let { bands(it.preEqBands, EffectLimits.FULL.preEqBands) } ?: noLimits)
            line(R.string.diag_mbc, limits?.let { bands(it.mbcBands, EffectLimits.FULL.mbcBands) } ?: noLimits)
            line(
                R.string.diag_post_eq,
                limits?.let { bands(it.postEqBands, EffectLimits.FULL.postEqBands) } ?: noLimits,
            )
            val rate = report.controller.rate
            line(
                R.string.diag_rate,
                text(if (rate.isCertain) R.string.diag_rate_sure else R.string.diag_rate_guess, rate.hz),
            )
            val captures = report.device.captures
            line(
                R.string.diag_captures,
                if (captures == null) {
                    text(R.string.diag_unknown)
                } else {
                    text(R.string.diag_captures_value, captures.smallest, captures.largest, captures.maxRateHz)
                },
            )
            line(R.string.diag_tap, text(tap(report)))
        }

    private fun bands(
        found: Int,
        used: Int,
    ) = if (found >= used) text(R.string.diag_bands_all, used) else text(R.string.diag_bands_fewer, found, used)

    /** By measurement: before the effect on the session that has it, and after it on the mix (docs/hardware-probes.md). */
    private fun tap(report: DiagnosticsReport) =
        when {
            report.legacyMode -> R.string.diag_tap_legacy
            report.processing.sessions.isNotEmpty() -> R.string.diag_tap_player
            else -> R.string.diag_tap_mix
        }

    private fun access(report: DiagnosticsReport) =
        section(R.string.diag_access) {
            line(R.string.diag_detection, detection(report.detection))
            line(R.string.diag_dump, granted(EnhancedAccess.DUMP_PERMISSION !in report.missingAccess))
            line(R.string.diag_listener, granted(EnhancedAccess.NOTIFICATION_ACCESS !in report.missingAccess))
            line(
                R.string.diag_shizuku,
                text(
                    when (report.shizuku) {
                        ShizukuState.NOT_RUNNING -> R.string.diag_shizuku_not_running
                        ShizukuState.NOT_ALLOWED -> R.string.diag_shizuku_not_allowed
                        ShizukuState.REFUSED -> R.string.diag_shizuku_refused
                        ShizukuState.READY -> R.string.diag_shizuku_ready
                    },
                ),
            )
            line(
                R.string.battery_row,
                text(
                    when (report.surroundings.battery) {
                        BatteryUse.Unrestricted -> R.string.diag_battery_unrestricted
                        BatteryUse.Optimized -> R.string.diag_battery_optimized
                        BatteryUse.Restricted -> R.string.diag_battery_restricted
                    },
                ),
            )
            line(R.string.diag_nearby, granted(report.canReadBluetooth))
            line(R.string.diag_notifications, onOrOff(report.showsNotifications))
        }

    private fun detection(state: EnhancedDetection): String =
        when (state) {
            is EnhancedDetection.Unavailable -> {
                text(R.string.diag_detection_off)
            }

            EnhancedDetection.Waiting -> {
                text(R.string.diag_detection_waiting)
            }

            is EnhancedDetection.Working -> {
                text(R.string.diag_detection_working, state.sessions.size)
            }

            is EnhancedDetection.Failing -> {
                text(R.string.diag_detection_failing, state.problem.name, state.sessions.size)
            }
        }

    private fun onOrOff(isOn: Boolean) = text(if (isOn) R.string.diag_on else R.string.diag_off)

    private fun granted(isGranted: Boolean) = text(if (isGranted) R.string.diag_granted else R.string.diag_missing)

    private fun text(
        id: Int,
        vararg arguments: Any,
    ): String = resources.getString(id, *arguments)

    private fun section(
        title: Int,
        lines: MutableList<DiagnosticsLine>.() -> Unit,
    ) = DiagnosticsSection(text(title), buildList(lines))

    private fun MutableList<DiagnosticsLine>.line(
        label: Int,
        value: String,
    ) = add(DiagnosticsLine(text(label), value))
}

/** What the user can paste into a bug report. Everything personal has only a number, see [NumberedNames]. */
fun DiagnosticsReport.debugBundle(resources: Resources): String {
    val header =
        listOf(
            "${app.name} ${app.versionName} (${app.versionCode}), ${app.applicationId}",
            "${device.model}, Android ${device.androidVersion} (API ${device.apiLevel})",
        )
    val sections =
        DiagnosticsText(resources, NumberedNames()).sections(this).map { section ->
            (listOf("## ${section.title}") + section.lines.map { "${it.label}: ${it.value}" }).joinToString("\n")
        }
    val samsung =
        device.samsungSettings
            .takeIf { it.isNotEmpty() }
            ?.let {
                resources.getString(R.string.diag_samsung) +
                    it.entries.joinToString(prefix = "\n", separator = "\n")
            }
    return withoutAddresses(
        (listOf(header.joinToString("\n")) + sections + listOfNotNull(samsung)).joinToString("\n\n"),
    )
}
