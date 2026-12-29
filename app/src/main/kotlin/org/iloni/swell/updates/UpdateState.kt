package org.iloni.swell.updates

import kotlinx.serialization.Serializable
import java.io.File

@Serializable
data class AvailableUpdate(
    val release: Release,
    /** Null if GitHub did not give them. */
    val notes: ReleaseNotes? = null,
)

/** How far the updater has got. */
sealed interface UpdateState {
    /** The release it is about. */
    val update: AvailableUpdate? get() = null

    /** Audio Dev, which is never published. */
    data object Unsupported : UpdateState

    /** Not checked since the app was started. */
    data object Idle : UpdateState

    data object Checking : UpdateState

    data object UpToDate : UpdateState

    data class Available(
        override val update: AvailableUpdate,
    ) : UpdateState

    data class Downloading(
        override val update: AvailableUpdate,
        val bytes: Long,
    ) : UpdateState

    data class Verifying(
        override val update: AvailableUpdate,
    ) : UpdateState

    /** [apk] has passed every check, and waits for the user to install it. */
    data class Ready(
        override val update: AvailableUpdate,
        val apk: File,
        /** Whether Android's installer did not open at the last try. */
        val isRefused: Boolean = false,
    ) : UpdateState

    /** With the [update] if there is one to download, or to download again. */
    data class Failed(
        val problem: UpdateProblem,
        override val update: AvailableUpdate? = null,
        /** Whether it was found, but could not be downloaded. */
        val isDownload: Boolean = false,
    ) : UpdateState
}
