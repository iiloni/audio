package org.iloni.swell.diagnostics

import org.iloni.swell.dsp.SessionState
import org.iloni.swell.routing.BluetoothReading
import org.iloni.swell.routing.CarEvidence
import org.iloni.swell.routing.CarLink
import org.iloni.swell.routing.DetectedOutput
import org.iloni.swell.routing.MediaOutput
import org.iloni.swell.service.ProcessingStatus
import kotlin.time.Duration

/**
 * Something for the [EventLog].
 *
 * **Personal** are every `BluetoothAddress`, every name of a device or profile, and the `packageName` of a session.
 */
sealed interface LogEvent {
    /** What was seen, what was made of it, and which profile that chose. */
    sealed interface Routing : LogEvent

    /** The service, and the players it processes. */
    sealed interface Session : LogEvent

    /** Android names another output for media. Only a [ConnectionChanged] says that it lasted. */
    data class OutputSeen(
        val output: MediaOutput?,
    ) : Routing

    /** What `CarConnection` says, before anything is made of it. */
    data class CarLinkSeen(
        val link: CarLink,
    ) : Routing

    /** What was connected over Bluetooth while a car was looked for. Only when that is news. */
    data class CarCandidatesSeen(
        val reading: BluetoothReading,
        /** What each device of [reading] was taken for, in the same order. */
        val evidence: List<CarEvidence>,
        val sinceProjection: Duration,
    ) : Routing

    /** The end of the search: which car it is, or why that is unknown. Another one follows if something better turns up. */
    data class CarDecided(
        val car: DetectedOutput,
        /** Null for an unknown car. */
        val evidence: CarEvidence?,
        val sinceProjection: Duration,
    ) : Routing

    data class ConnectionChanged(
        /** Null at the start. */
        val from: DetectedOutput?,
        val to: DetectedOutput,
    ) : Routing

    data class AutoSwitchChanged(
        val isOn: Boolean,
    ) : Routing

    data class ProfileChosen(
        /** Null for Bypass, and for a profile that cannot be read. */
        val profileName: String?,
        /** False for the default, which connections without a binding get. */
        val isBound: Boolean,
    ) : Routing

    /** The connection would have chosen a profile, and the active one stays. */
    data class ProfileKept(
        val reason: Reason,
    ) : Routing {
        enum class Reason {
            /** The user chose the active one, and that holds until the connection changes. */
            PICKED_BY_HAND,
            AUTO_SWITCH_OFF,

            /** The app started again, and the output is still the one it was. */
            SAME_AS_BEFORE_START,
        }
    }

    /** Storage refused it, as when it is full. */
    data object ProfileNotStored : Routing

    data class ServiceChanged(
        val status: ProcessingStatus,
    ) : Session

    data class SessionAdded(
        /** 0 is the global mix of Legacy Mode. */
        val id: Int,
        /** Only what the player said about itself. */
        val packageName: String?,
    ) : Session

    data class SessionRemoved(
        val id: Int,
    ) : Session

    /** Not for every change of its settings, but when the effect starts, ends or fails. */
    data class EffectChanged(
        val sessionId: Int,
        val state: SessionState,
    ) : Session
}
