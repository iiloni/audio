package org.iloni.audio.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.io.IOException

/**
 * Whether Tune's graph has the full width of a large window, with the cards below it. It is about this device's screen, so
 * backups do not have it.
 */
class GraphWidth(
    private val store: DataStore<Preferences>,
    scope: CoroutineScope,
) {
    /** Null until it is read. False, the default, if it cannot be. */
    val isWide: StateFlow<Boolean?> =
        store.data
            .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
            .map { it[IS_WIDE] ?: false }
            .stateIn(scope, SharingStarted.Eagerly, null)

    /** Throws an [IOException] if that could not be stored. */
    suspend fun setWide(isWide: Boolean) {
        store.edit { it[IS_WIDE] = isWide }
    }

    private companion object {
        val IS_WIDE = booleanPreferencesKey("isGraphWide")
    }
}
