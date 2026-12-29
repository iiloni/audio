package org.iloni.swell.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * An audio session of one player. Never session 0, which is the mix of all of them.
 *
 * [packageName] is only what the player, or someone in its place, said about itself: good for a label, and for nothing
 * that needs trust.
 */
@Serializable
data class AudioSession(
    val id: Int,
    val packageName: String? = null,
) {
    init {
        require(id > 0) { "Not a player's session: $id" }
    }
}

/** Keeps the open sessions for the next process, as players announce each only once. */
interface SessionRepository {
    /** The sessions saved since the device last started, the oldest first. */
    suspend fun load(): List<AudioSession>

    suspend fun save(sessions: List<AudioSession>)
}

/**
 * Has a [store] of its own, apart from the settings: this is state of the running system, which changes as
 * players come and go, and belongs in no backup.
 */
class DataStoreSessionRepository(
    private val store: DataStore<Preferences>,
    /** Which start of the device this is, or null if unknown. Session numbers begin anew with each. */
    private val bootCount: () -> Int?,
) : SessionRepository {
    override suspend fun load(): List<AudioSession> {
        val saved = store.data.first()
        val boot = bootCount()
        if (boot == null || saved[BOOT] != boot) return emptyList()
        // Unreadable JSON and a session that cannot be one are both an IllegalArgumentException.
        return try {
            Json.decodeFromString<List<AudioSession>>(saved[SESSIONS] ?: return emptyList())
        } catch (_: IllegalArgumentException) {
            emptyList()
        }
    }

    override suspend fun save(sessions: List<AudioSession>) {
        val boot = bootCount() ?: return
        store.edit {
            it[BOOT] = boot
            it[SESSIONS] = Json.encodeToString(sessions)
        }
    }

    private companion object {
        val BOOT = intPreferencesKey("boot")
        val SESSIONS = stringPreferencesKey("sessions")
    }
}
