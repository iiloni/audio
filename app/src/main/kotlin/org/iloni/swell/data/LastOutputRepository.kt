package org.iloni.swell.data

import androidx.datastore.core.DataStore
import androidx.datastore.core.IOException
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.first

/**
 * The output that routing last saw, by its key, so that the start of a process is not taken for a change of output. Apart
 * from the settings, as this belongs in no backup.
 */
interface LastOutputRepository {
    /** Null if there is none. Throws an [IOException] if it cannot be read. */
    suspend fun load(): String?

    /** Throws an [IOException] if it cannot be stored. */
    suspend fun save(key: String)
}

class DataStoreLastOutputRepository(
    private val store: DataStore<Preferences>,
) : LastOutputRepository {
    override suspend fun load(): String? = store.data.first()[KEY]

    override suspend fun save(key: String) {
        store.edit { it[KEY] = key }
    }

    private companion object {
        val KEY = stringPreferencesKey("last_output")
    }
}
