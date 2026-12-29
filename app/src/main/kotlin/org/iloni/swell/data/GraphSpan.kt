package org.iloni.swell.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.io.IOException

/**
 * How many dB Tune's graph has room for, up and down. Only the user changes it, so that all curves can be compared by eye. Like
 * [GraphWidth] it is for this device alone.
 */
class GraphSpan(
    private val store: DataStore<Preferences>,
    scope: CoroutineScope,
) {
    /** One of [CHOICES_DB]. Null until it is read. */
    val db: StateFlow<Int?> =
        store.data
            .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
            .map { stored -> stored[SPAN_DB]?.takeIf { it in CHOICES_DB } ?: DEFAULT_DB }
            .stateIn(scope, SharingStarted.Eagerly, null)

    /** Throws an [IOException] if that could not be stored. */
    suspend fun set(db: Int) {
        require(db in CHOICES_DB) { "No span of the graph: $db dB" }
        store.edit { it[SPAN_DB] = db }
    }

    companion object {
        /** The graphic equalizer and Bass Tuner together reach the last. */
        val CHOICES_DB = listOf(12, 18, 24)

        /** About nine in ten of the catalog's curves fit. */
        const val DEFAULT_DB = 18

        /** The one after [db], and after the last the first. */
        fun after(db: Int): Int = CHOICES_DB[(CHOICES_DB.indexOf(db) + 1) % CHOICES_DB.size]

        private val SPAN_DB = intPreferencesKey("graphSpanDb")
    }
}
