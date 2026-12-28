package org.iloni.audio.ui.settings

import android.content.res.Resources
import org.iloni.audio.R
import org.iloni.audio.diagnostics.LogEvent
import org.iloni.audio.diagnostics.LogEvent.ProfileKept
import org.iloni.audio.diagnostics.Names
import org.iloni.audio.dsp.SessionState
import org.iloni.audio.routing.BluetoothAddress
import org.iloni.audio.routing.BluetoothReading
import org.iloni.audio.routing.CarEvidence
import org.iloni.audio.routing.CarLink
import org.iloni.audio.routing.ConnectedDevice
import org.iloni.audio.routing.Connection
import org.iloni.audio.routing.DetectedOutput
import org.iloni.audio.routing.DetectedOutput.UnknownCar
import org.iloni.audio.routing.MediaOutput
import org.iloni.audio.service.ProcessingStatus
import kotlin.time.Duration
import kotlin.time.DurationUnit

/** What happened, and what it happened to, in words. Only [names] decides what is told about personal things. */
internal class EventText(
    private val resources: Resources,
    private val names: Names,
) {
    fun of(event: LogEvent): String =
        when (event) {
            is LogEvent.OutputSeen -> {
                text(R.string.event_output, media(event.output))
            }

            is LogEvent.CarLinkSeen -> {
                text(
                    when (event.link) {
                        CarLink.NONE -> R.string.event_link_none
                        CarLink.PROJECTION -> R.string.event_link_projection
                        CarLink.NATIVE -> R.string.event_link_native
                        CarLink.OTHER -> R.string.event_link_other
                        CarLink.NO_ANSWER -> R.string.event_link_no_answer
                    },
                )
            }

            is LogEvent.CarCandidatesSeen -> {
                text(R.string.event_candidates, seconds(event.sinceProjection), candidates(event))
            }

            is LogEvent.CarDecided -> {
                val car = listOfNotNull(output(event.car), event.evidence?.let(::evidence)).joinToString(", ")
                text(R.string.event_car, seconds(event.sinceProjection), car)
            }

            is LogEvent.ConnectionChanged -> {
                val from = event.from
                if (from == null) {
                    text(R.string.event_connection_first, output(event.to))
                } else {
                    text(R.string.event_connection, output(from), output(event.to))
                }
            }

            is LogEvent.AutoSwitchChanged -> {
                text(if (event.isOn) R.string.event_auto_switch_on else R.string.event_auto_switch_off)
            }

            is LogEvent.ProfileChosen -> {
                text(
                    if (event.isBound) R.string.event_chosen_bound else R.string.event_chosen_default,
                    event.profileName?.let(names::profile) ?: text(R.string.event_chosen_nameless),
                )
            }

            is LogEvent.ProfileKept -> {
                text(
                    when (event.reason) {
                        ProfileKept.Reason.PICKED_BY_HAND -> R.string.event_kept_picked
                        ProfileKept.Reason.AUTO_SWITCH_OFF -> R.string.event_kept_off
                        ProfileKept.Reason.SAME_AS_BEFORE_START -> R.string.event_kept_same
                    },
                )
            }

            LogEvent.ProfileNotStored -> {
                text(R.string.event_not_stored)
            }

            is LogEvent.ServiceChanged -> {
                text(R.string.event_service, status(event.status))
            }

            is LogEvent.SessionAdded -> {
                text(R.string.event_session_added, session(event.id, event.packageName))
            }

            is LogEvent.SessionRemoved -> {
                text(R.string.event_session_removed, session(event.id, packageName = null))
            }

            is LogEvent.EffectChanged -> {
                text(R.string.event_effect, session(event.sessionId, packageName = null), effect(event.state))
            }
        }

    fun output(output: DetectedOutput?): String =
        when (output) {
            null -> text(R.string.diag_unknown)
            is DetectedOutput.Known -> connection(output.connection)
            is UnknownCar -> "${text(R.string.output_unknown_car)} (${unknownCar(output.reason)})"
            DetectedOutput.UnknownBluetooth -> text(R.string.event_unknown_bluetooth)
            DetectedOutput.Other -> text(R.string.output_other)
        }

    fun session(
        id: Int,
        packageName: String?,
    ): String =
        if (id == 0) {
            text(R.string.diag_session_mix)
        } else {
            listOfNotNull(text(R.string.diag_session, id), packageName?.let(names::app)).joinToString(", ")
        }

    fun status(status: ProcessingStatus): String =
        when (status) {
            ProcessingStatus.Off -> {
                text(R.string.diag_status_off)
            }

            ProcessingStatus.Running -> {
                text(R.string.diag_status_running)
            }

            ProcessingStatus.Bypassed -> {
                text(R.string.diag_status_bypassed)
            }

            is ProcessingStatus.Failed -> {
                text(R.string.diag_failed, listOfNotNull(status.failure.name, status.detail).joinToString(": "))
            }
        }

    fun effect(state: SessionState): String =
        when (state) {
            SessionState.Bypassed -> {
                text(R.string.diag_effect_none)
            }

            is SessionState.Processing -> {
                val changed = state.adjustments.size
                if (changed == 0) {
                    text(R.string.diag_effect_on)
                } else {
                    resources.getQuantityString(R.plurals.diag_effect_adjusted, changed, changed)
                }
            }

            is SessionState.HeldByOther -> {
                text(R.string.diag_effect_held, state.reason)
            }

            is SessionState.Failed -> {
                text(R.string.diag_failed, state.reason)
            }
        }

    private fun media(output: MediaOutput?): String {
        val kind =
            when (output?.kind) {
                null -> R.string.diag_none
                MediaOutput.Kind.SPEAKER -> R.string.output_speaker
                MediaOutput.Kind.WIRED -> R.string.output_wired
                MediaOutput.Kind.BLUETOOTH -> R.string.output_bluetooth
                MediaOutput.Kind.OTHER -> R.string.output_other
            }
        return identified(text(kind), output?.name, output?.address)
    }

    private fun connection(connection: Connection): String =
        when (connection) {
            is Connection.AndroidAuto -> {
                identified(text(R.string.output_android_auto), connection.name, connection.car)
            }

            is Connection.Bluetooth -> {
                identified(text(R.string.output_bluetooth), connection.name, connection.address)
            }

            Connection.Wired -> {
                text(R.string.output_wired)
            }

            Connection.Speaker -> {
                text(R.string.output_speaker)
            }
        }

    private fun candidates(event: LogEvent.CarCandidatesSeen): String =
        when (val reading = event.reading) {
            BluetoothReading.NoPermission -> {
                text(R.string.event_no_permission)
            }

            BluetoothReading.Off -> {
                text(R.string.event_bluetooth_off)
            }

            BluetoothReading.NoAnswer -> {
                text(R.string.event_no_answer)
            }

            is BluetoothReading.Devices -> {
                reading.devices
                    .mapIndexed { index, device -> candidate(device, event.evidence.getOrNull(index)) }
                    .joinToString("; ")
                    .ifEmpty { text(R.string.event_nothing_connected) }
            }
        }

    /** The class is what tells a car from headphones, and says nothing about whose it is. */
    private fun candidate(
        device: ConnectedDevice,
        evidence: CarEvidence?,
    ): String =
        listOfNotNull(
            identified(text(R.string.output_bluetooth), device.name, device.address),
            device.deviceClass?.let { text(R.string.event_class, it) },
            text(R.string.event_for_calls).takeIf { device.isForCalls },
            text(R.string.event_for_media).takeIf { device.isForMedia },
            evidence?.let(::evidence),
        ).joinToString(", ")

    private fun evidence(evidence: CarEvidence) =
        text(
            when (evidence) {
                CarEvidence.NOT_A_CAR -> R.string.evidence_not_a_car
                CarEvidence.CONNECTED_FOR_CALLS -> R.string.evidence_calls
                CarEvidence.HANDS_FREE -> R.string.evidence_hands_free
                CarEvidence.CAR_AUDIO -> R.string.evidence_car_audio
                CarEvidence.BOUND_AS_CAR -> R.string.evidence_bound
            },
        )

    private fun unknownCar(reason: UnknownCar.Reason) =
        text(
            when (reason) {
                UnknownCar.Reason.NO_PERMISSION -> R.string.event_no_permission
                UnknownCar.Reason.BLUETOOTH_OFF -> R.string.event_bluetooth_off
                UnknownCar.Reason.NO_ANSWER -> R.string.event_no_answer
                UnknownCar.Reason.NOTHING_CONNECTED -> R.string.event_nothing_connected
                UnknownCar.Reason.NO_CAR_AMONG_DEVICES -> R.string.event_no_car
            },
        )

    private fun identified(
        kind: String,
        name: String?,
        address: BluetoothAddress?,
    ) = listOfNotNull(kind, name?.let(names::device), address?.let(names::address)).joinToString(", ")

    private fun seconds(duration: Duration) = text(R.string.event_seconds, duration.toDouble(DurationUnit.SECONDS))

    private fun text(
        id: Int,
        vararg arguments: Any,
    ): String = resources.getString(id, *arguments)
}
