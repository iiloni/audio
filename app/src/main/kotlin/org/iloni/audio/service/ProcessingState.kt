package org.iloni.audio.service

import org.iloni.audio.dsp.SessionState
import org.iloni.audio.routing.DetectedOutput

/** What happens to the sound now, for the screens, the notification, the tile and Diagnostics. */
data class ProcessingState(
    val status: ProcessingStatus = ProcessingStatus.Off,
    /** The active profile, or null for Bypass or without the service. */
    val profileName: String? = null,
    /** Whether Resume has a profile to go back to. */
    val canResume: Boolean = false,
    /** Null while it is unknown, which it always is without the service. */
    val output: DetectedOutput? = null,
    /** The sessions the service follows, with what became of the effect on each. */
    val sessions: List<ProcessedSession> = emptyList(),
    /** Whether any player sounds now. Which one is not known. */
    val isPlaying: Boolean = false,
) {
    /** The latest player that should sound processed and does not, as another app controls it. Null while nothing plays. */
    val heldByOther: ProcessedSession?
        get() = if (isPlaying) sessions.lastOrNull { it.effect is SessionState.HeldByOther } else null
}

sealed interface ProcessingStatus {
    /** The service is not running, and nothing has gone wrong. */
    data object Off : ProcessingStatus

    data object Running : ProcessingStatus

    /** The service is running, and leaves the sound alone. */
    data object Bypassed : ProcessingStatus

    /** The user wants it, and the service is not running. */
    data class Failed(
        val failure: ServiceFailure,
        /** What the system or the error said, for Diagnostics. */
        val detail: String?,
    ) : ProcessingStatus
}

enum class ServiceFailure {
    /** Android did not let the service start, as it does with most starts from the background. */
    START_REFUSED,

    /** An error nobody expected ended it. */
    ERROR,
}

data class ProcessedSession(
    /** 0 is the global mix of Legacy Mode. */
    val id: Int,
    /** Only what the player said about itself, and null if it said nothing. */
    val packageName: String?,
    val effect: SessionState,
) {
    val isGlobalMix get() = id == 0
}
