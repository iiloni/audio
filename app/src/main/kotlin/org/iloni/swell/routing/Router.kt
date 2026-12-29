package org.iloni.swell.routing

import android.database.sqlite.SQLiteException
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.flow.stateIn
import org.iloni.swell.data.LastOutputRepository
import org.iloni.swell.data.ProfileId
import org.iloni.swell.data.ProfileLibrary
import org.iloni.swell.data.ProfileRepository
import org.iloni.swell.data.SettingsRepository
import org.iloni.swell.diagnostics.EventLog
import org.iloni.swell.diagnostics.LogEvent
import org.iloni.swell.diagnostics.LogEvent.ProfileKept.Reason
import java.io.IOException
import kotlin.time.Duration.Companion.seconds

/**
 * Selects the profile that belongs to the output, whenever that changes.
 *
 * The active profile in [ProfileRepository] is the only one there is: this selects it just like the user does by hand. So a
 * profile that is not the one the output would get is one the user picked, and it stays until the connection changes.
 */
class Router(
    private val detections: Flow<Detection>,
    private val profiles: ProfileRepository,
    private val settings: SettingsRepository,
    private val lastOutput: LastOutputRepository,
    private val log: EventLog,
    scope: CoroutineScope,
) {
    /**
     * The current output, or null as long as it is unknown. **Routing works while anyone collects this,** which the service
     * does while it processes, and the app while it is on the screen. Nothing is followed otherwise.
     */
    val output: StateFlow<DetectedOutput?> =
        follow()
            .retryWhen { cause, _ ->
                // Whatever it is, the app should go on, and the sound with the profile it has.
                if (cause !is Exception) return@retryWhen false
                Log.w(TAG, "The output could not be followed", cause)
                emit(null)
                delay(RETRY_AFTER)
                true
            }.stateIn(
                scope,
                // Unknown again afterwards: an old output must not count as the present one.
                SharingStarted.WhileSubscribed(KEEPS_ON_FOR.inWholeMilliseconds, replayExpirationMillis = 0),
                null,
            )

    private fun follow(): Flow<DetectedOutput?> =
        flow {
            val steps = Steps()
            // Settings that cannot be read say nothing about what the user wants, so nothing is switched meanwhile.
            val isOn = settings.settings.map { if (it.isRead) it.isAutoSwitchOn else null }.distinctUntilChanged()
            val refusals = MutableStateFlow(0)
            // Nothing tells that storage has room again.
            val tryAgain = refusals.map { if (it > 0) delay(RETRY_AFTER) }
            combine(detections, profiles.library, isOn, tryAgain) { detection, _, isOn, _ ->
                detection to isOn
            }.collect { (detection, isOn) ->
                emit(detection.output)
                // As it is now: what came with this is from before the last selection, if that was only just made.
                steps.next(detection, profiles.library.first(), isOn)
                if (steps.isOwed) refusals.value++
            }
        }.distinctUntilChanged()

    /** What the connection asks for. */
    private data class Target(
        val id: ProfileId,
        val isBound: Boolean,
    )

    private class Route(
        val output: DetectedOutput,
        val target: Target,
        val activeId: ProfileId,
    )

    private inner class Steps {
        private var last: Route? = null
        private var wasOn: Boolean? = null

        /** What was active when another output was first seen, or what this has selected since. */
        private var activeBefore: ProfileId? = null

        private var remembered: String? = null

        /** Storage has refused the last selection. It is still to be made, unless the user picks something else. */
        var isOwed = false
            private set

        suspend fun next(
            detection: Detection,
            library: ProfileLibrary,
            isOn: Boolean?,
        ) {
            if (detection.isChanging && activeBefore == null) activeBefore = library.activeId
            val output = detection.output ?: return
            if (isOn == null) return

            val target = library.targetFor(output)
            val switches = decide(output, target, library, isOn)
            val isSelected = switches && select(target, library)
            val isRefused = switches && !isSelected
            if (isRefused && !isOwed) log.add(LogEvent.ProfileNotStored)
            isOwed = isRefused
            // Not while it is owed, so that the app makes up for it if it has to start again.
            if (!isOwed && output.key != remembered) {
                remember(output)
                remembered = output.key
            }
            last = Route(output, target, if (isSelected) target.id else library.activeId)
            when {
                !detection.isChanging -> activeBefore = null
                isSelected -> activeBefore = target.id
            }
            wasOn = isOn
        }

        private suspend fun decide(
            output: DetectedOutput,
            target: Target,
            library: ProfileLibrary,
            isOn: Boolean,
        ): Boolean {
            val last = last
            val isNew = last == null || !output.isSameAs(last.output)
            if (wasOn != null && wasOn != isOn) log.add(LogEvent.AutoSwitchChanged(isOn))
            return when {
                !isOn -> {
                    if (isNew) keep(Reason.AUTO_SWITCH_OFF)
                    false
                }

                isOwed && library.activeId == last?.activeId -> {
                    true
                }

                // Turning it on is asking for it.
                wasOn == false -> {
                    true
                }

                last == null && isSameAsBeforeStart(output) -> {
                    keep(Reason.SAME_AS_BEFORE_START)
                    false
                }

                isNew -> {
                    // A profile that was picked while the output was changing was picked for the new one.
                    val isPicked = activeBefore != null && activeBefore != library.activeId
                    if (isPicked) keep(Reason.PICKED_BY_HAND)
                    !isPicked
                }

                // The picked profile was deleted, and the default has taken its place.
                library.activeId != last.activeId && library.activeId == library.defaultId &&
                    !library.isThere(last.activeId) -> {
                    true
                }

                target == last.target -> {
                    false
                }

                // The user has just bound this very output, which says more than what they picked before.
                target.isBound && output.key == last.output.key -> {
                    true
                }

                // The binding, the default or what is known about the output has changed.
                else -> {
                    val isPicked = library.activeId != last.target.id
                    if (isPicked) keep(Reason.PICKED_BY_HAND)
                    !isPicked
                }
            }
        }

        private fun keep(reason: Reason) = log.add(LogEvent.ProfileKept(reason))
    }

    private fun ProfileLibrary.targetFor(output: DetectedOutput): Target {
        val bound = output.connection?.let(::boundTo)
        return Target(bound ?: defaultId, isBound = bound != null)
    }

    /** False if storage refused it. */
    private suspend fun select(
        target: Target,
        library: ProfileLibrary,
    ): Boolean =
        try {
            if (library.activeId != target.id) profiles.select(target.id)
            log.add(LogEvent.ProfileChosen(library.profile(target.id)?.name, target.isBound))
            true
        } catch (e: SQLiteException) {
            Log.w(TAG, "The profile was not selected", e)
            false
        }

    private suspend fun isSameAsBeforeStart(output: DetectedOutput): Boolean =
        try {
            lastOutput.load() == output.key
        } catch (e: IOException) {
            Log.w(TAG, "The last output could not be read", e)
            false
        }

    private suspend fun remember(output: DetectedOutput) =
        try {
            lastOutput.save(output.key)
        } catch (e: IOException) {
            Log.w(TAG, "The last output was not stored", e)
        }

    private companion object {
        const val TAG = "Router"

        /** Long enough for the activity to be created again. */
        val KEEPS_ON_FOR = 5.seconds
        val RETRY_AFTER = 5.seconds
    }
}

/** The cars that are bound to a profile, which [CarSearch] looks for first. */
internal val ProfileLibrary.boundCars: Set<BluetoothAddress>
    get() = bindings.mapNotNullTo(HashSet()) { (it.connection as? Connection.AndroidAuto)?.car }
