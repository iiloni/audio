package org.iloni.audio.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import java.io.IOException

/**
 * How much later than Android knows each output is heard, set by ear, for the spectrum to wait as long. It is about this device
 * and what is connected to it, so backups do not have it.
 *
 * Outputs go by their key, which can have a Bluetooth address: never log one.
 */
class SpectrumDelays(
    private val store: DataStore<Preferences>,
    scope: CoroutineScope,
) {
    /** What was set since the start. It counts at once, and before it is stored. */
    private val changed = MutableStateFlow(emptyMap<String, Int>())

    /** In milliseconds, by output. One that is missing has none. */
    val byOutput: StateFlow<Map<String, Int>> =
        combine(
            store.data.catch { if (it is IOException) emit(emptyPreferences()) else throw it },
            changed,
        ) { stored, changed -> stored.delays() + changed }
            .stateIn(scope, SharingStarted.Eagerly, emptyMap())

    /** Takes effect at once. [save] stores it. */
    fun change(
        output: String,
        delayMs: Int,
    ) = changed.update { it + (output to delayMs.coerceIn(RANGE_MS)) }

    /** Throws an [IOException] if that could not be stored, and then what was stored before is back. */
    suspend fun save() {
        val new = changed.value
        try {
            store.edit { stored -> new.forEach { (output, delayMs) -> stored[keyOf(output)] = delayMs } }
        } catch (e: IOException) {
            changed.update { now -> now.filter { (output, delayMs) -> new[output] != delayMs } }
            throw e
        }
    }

    private fun Preferences.delays(): Map<String, Int> =
        buildMap {
            asMap().forEach { (key, value) ->
                if (key.name.startsWith(PREFIX) && value is Int) {
                    put(key.name.removePrefix(PREFIX), value.coerceIn(RANGE_MS))
                }
            }
        }

    companion object {
        /** Headphones that are later than this would be of little use for anything on a screen. */
        val RANGE_MS = 0..500
        const val STEP_MS = 10

        private const val PREFIX = "spectrumDelay/"

        private fun keyOf(output: String) = intPreferencesKey(PREFIX + output)
    }
}
