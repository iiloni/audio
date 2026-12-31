package org.iloni.swell.data

import android.database.SQLException
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transform
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import org.iloni.swell.dsp.GraphicEqSettings
import org.iloni.swell.dsp.ProcessingSettings
import java.io.IOException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/** What there is to tune. */
sealed interface ActiveTuning {
    /** Nothing is processed, so there is nothing to change. */
    data class Bypass(
        val hasProfiles: Boolean,
    ) : ActiveTuning

    /** The active profile was stored by a newer version of the app. It acts like Bypass. */
    data object Unreadable : ActiveTuning

    data class Editable(
        val id: ProfileId,
        val settings: ProcessingSettings,
        /** How many profiles the Shared EQ is heard in, this one included if it is. */
        val sharedEqProfiles: Int,
    ) : ActiveTuning
}

/**
 * Changes the active profile while it is heard, and with it the Shared EQ, which all profiles have in common. A drag has hundreds of steps, which are all in [tuning] at once and reach the
 * effects through [library], but only the last one is stored.
 */
class ProfileEditor(
    private val profiles: ProfileRepository,
    private val scope: CoroutineScope,
) {
    private data class State(
        val library: ProfileLibrary? = null,
        /** Changes that the library does not have yet, of what is each profile's own. */
        val drafts: Map<ProfileId, ProcessingSettings> = emptyMap(),
        /** Like [drafts], for what the Shared EQ is set to. Null without a change. */
        val sharedEqDraft: GraphicEqSettings? = null,
        /** The last one that this was to store, whether that worked or not. */
        val storedSharedEq: GraphicEqSettings? = null,
    ) {
        /** Something else can have changed the Shared EQ, as an import does. A draft from before does not come back over that. */
        fun with(next: ProfileLibrary): State {
            val isReplaced =
                library != null && next.sharedEq != library.sharedEq && next.sharedEq != storedSharedEq
            return copy(library = next, sharedEqDraft = sharedEqDraft.takeUnless { isReplaced })
        }

        /** The library with every change in it. */
        val edited: ProfileLibrary? =
            library?.takeIf { drafts.isEmpty() && sharedEqDraft == null }
                ?: library?.run {
                    copy(profiles = profiles.map { it.copy(settings = drafts[it.id] ?: it.settings) })
                        .withSharedEq(sharedEqDraft ?: sharedEq)
                }

        fun tuning(): ActiveTuning? {
            val library = edited ?: return null
            val settings = library.activeSettings
            return when {
                settings != null -> ActiveTuning.Editable(library.activeId, settings, library.sharedEqProfiles)
                library.activeId == ProfileId.BYPASS -> ActiveTuning.Bypass(library.profiles.isNotEmpty())
                else -> ActiveTuning.Unreadable
            }
        }
    }

    private val state = MutableStateFlow(State())
    private val mutableTuning = MutableStateFlow<ActiveTuning?>(null)
    private val mutableIsUnsaved = MutableStateFlow(false)
    private val storing = Mutex()
    private var pending: Job? = null

    /** Null until the profiles are read. Has a [change] as soon as that returns, so that a control follows the finger. */
    val tuning: StateFlow<ActiveTuning?> = mutableTuning.asStateFlow()

    /** The last change could not be stored, as when the storage is full. It is still heard, until the app's process ends. */
    val isUnsaved: StateFlow<Boolean> = mutableIsUnsaved.asStateFlow()

    /**
     * The library with every change in it, stored or not. This is what the effects follow, and not the repository's. Each time
     * they do, they may talk to the audio server a few hundred times, so it has the latest state at once and then no more than
     * one every [APPLY_EVERY]. That is timed in [scope], as who collects this can be on the main thread.
     */
    val library: Flow<ProfileLibrary> =
        state
            .mapNotNull { it.edited }
            .atMostEvery(APPLY_EVERY)
            .stateIn(scope, SharingStarted.Eagerly, null)
            .filterNotNull()

    init {
        scope.launch { profiles.library.collect { library -> updateState { it.with(library) } } }
    }

    /**
     * Applies [change] to the profile [id], to be heard at once. Call [save] when the user is done. Does nothing if the
     * profile is not the active one any more, as the connection can switch it at any moment.
     *
     * What it changes about the Shared EQ goes for every profile.
     */
    fun change(
        id: ProfileId,
        change: (ProcessingSettings) -> ProcessingSettings,
    ) {
        updateState { state ->
            val settings = state.edited?.profile(id)?.settings
            if (settings == null || state.library?.activeId != id) {
                state
            } else {
                val changed = change(settings)
                state.copy(
                    // Each only if it was changed: nothing else has to be stored.
                    drafts =
                        if (changed.own == settings.own) state.drafts else state.drafts + (id to changed.own),
                    sharedEqDraft = changed.sharedEq.takeIf { it != settings.sharedEq } ?: state.sharedEqDraft,
                )
            }
        }
        // A drag can end without a word, as when the screen is left in the middle of it.
        storeAfter(UNFINISHED_AFTER)
    }

    /** Stores what was changed. */
    fun save() = storeAfter(Duration.ZERO)

    private fun storeAfter(wait: Duration) =
        synchronized(this) {
            pending?.cancel()
            pending =
                scope.launch {
                    delay(wait)
                    // On its own, so that the next change ends only the wait and never a store that has begun.
                    scope.launch { store() }
                }
        }

    private suspend fun store() =
        storing.withLock {
            var isUnsaved = false
            val (_, drafts, sharedEq) = state.value
            drafts.forEach { (id, settings) ->
                val isStored =
                    stored(isThere = {
                        it
                            .profile(id)
                            ?.settings
                            ?.own
                            .let { now -> now == null || now == settings }
                    }) {
                        profiles.update(id, settings)
                    }
                // A change that was made meanwhile stays, and is stored after this.
                if (isStored) {
                    updateState { if (it.drafts[id] == settings) it.copy(drafts = it.drafts - id) else it }
                } else {
                    isUnsaved = true
                }
            }
            if (sharedEq != null) {
                updateState { it.copy(storedSharedEq = sharedEq) }
                if (stored(isThere = { it.sharedEq == sharedEq }) { profiles.updateSharedEq(sharedEq) }) {
                    updateState { if (it.sharedEqDraft == sharedEq) it.copy(sharedEqDraft = null) else it }
                } else {
                    isUnsaved = true
                }
            }
            mutableIsUnsaved.value = isUnsaved
        }

    /**
     * Runs [store] and waits until the library has what it stored, as until then the draft hides what was there before. False
     * if it cannot be stored. It then stays a draft: it is still heard, and the next change tries again.
     */
    private suspend fun stored(
        isThere: (ProfileLibrary) -> Boolean,
        store: suspend () -> Unit,
    ): Boolean =
        try {
            store()
            withTimeoutOrNull(LIBRARY_WITHIN) { state.first { it.library == null || isThere(it.library) } }
            true
        } catch (e: IOException) {
            false.also { Log.w(TAG, "Not stored", e) }
        } catch (e: SQLException) {
            false.also { Log.w(TAG, "Not stored", e) }
        }

    private fun updateState(change: (State) -> State) =
        synchronized(mutableTuning) {
            state.update(change)
            mutableTuning.value = state.value.tuning()
        }

    private companion object {
        const val TAG = "ProfileEditor"
        val APPLY_EVERY = 50.milliseconds
        val UNFINISHED_AFTER = 2.seconds
        val LIBRARY_WITHIN = 1.seconds
    }
}

/** The latest value at once, and then the latest again whenever [interval] has passed. */
internal fun <T> Flow<T>.atMostEvery(interval: Duration): Flow<T> =
    conflate().transform {
        emit(it)
        delay(interval)
    }
