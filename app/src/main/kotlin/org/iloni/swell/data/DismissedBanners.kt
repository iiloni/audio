package org.iloni.swell.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringSetPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import org.iloni.swell.diagnostics.Conflict
import java.io.IOException

/** What the user does not want to be told again. It is about this device, so backups do not have it. */
class DismissedBanners(
    private val store: DataStore<Preferences>,
) {
    /** The present ones and every change. If they cannot be read there are none: a banner too many does no harm. */
    val dismissed: Flow<Set<Conflict>> =
        store.data
            .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
            .map { stored -> Conflict.entries.filterTo(mutableSetOf()) { it.name in stored[DISMISSED].orEmpty() } }
            .distinctUntilChanged()

    /** For good. Throws an [IOException] if that could not be stored. */
    suspend fun dismiss(conflict: Conflict) {
        store.edit { it[DISMISSED] = it[DISMISSED].orEmpty() + conflict.name }
    }

    private companion object {
        val DISMISSED = stringSetPreferencesKey("dismissed")
    }
}
