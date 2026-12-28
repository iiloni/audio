package org.iloni.audio.updates

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.io.IOException

data class UpdateMemory(
    /** Whether to look once a day without being asked. */
    val isDaily: Boolean = true,
    /** When GitHub last answered, in the system's milliseconds. */
    val checkedAt: Long? = null,
    /** The highest version code that the user has been told about. */
    val announcedCode: Long = 0,
)

/** What the updater remembers. It is about this device, so backups do not have it. Changes throw an [IOException] if refused. */
class UpdateStore(
    private val store: DataStore<Preferences>,
) {
    /** While it cannot be read the app does not go online by itself, as the user may have turned that off. */
    val memory: Flow<UpdateMemory> =
        store.data
            .map { UpdateMemory(it[IS_DAILY] ?: true, it[CHECKED_AT], it[ANNOUNCED_CODE] ?: 0) }
            .catch { if (it is IOException) emit(UpdateMemory(isDaily = false)) else throw it }
            .distinctUntilChanged()

    suspend fun setDaily(isDaily: Boolean) {
        store.edit { it[IS_DAILY] = isDaily }
    }

    suspend fun checked(at: Long) {
        store.edit { it[CHECKED_AT] = at }
    }

    suspend fun announced(versionCode: Long) {
        store.edit { it[ANNOUNCED_CODE] = maxOf(it[ANNOUNCED_CODE] ?: 0, versionCode) }
    }

    private companion object {
        val IS_DAILY = booleanPreferencesKey("daily")
        val CHECKED_AT = longPreferencesKey("checked_at")
        val ANNOUNCED_CODE = longPreferencesKey("announced_code")
    }
}
