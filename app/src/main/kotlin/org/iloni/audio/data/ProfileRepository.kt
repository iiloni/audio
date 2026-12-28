package org.iloni.audio.data

import kotlinx.coroutines.flow.Flow
import org.iloni.audio.dsp.ProcessingSettings
import org.iloni.audio.routing.Connection

@JvmInline
value class ProfileId(
    val value: Long,
) {
    companion object {
        /** "Bypass / Off": it processes nothing, is always there, and is not among [ProfileLibrary.profiles]. */
        val BYPASS = ProfileId(0)
    }
}

/** A complete snapshot of [settings]. Nothing is inherited from another profile. */
data class Profile(
    val id: ProfileId,
    /** Unlike every other profile's, and one that [isValidName] accepts. */
    val name: String,
    val settings: ProcessingSettings,
) {
    companion object {
        const val MAX_NAME_LENGTH = 60

        fun isValidName(name: String): Boolean =
            name.isNotBlank() &&
                name == name.trim() &&
                name.length <= MAX_NAME_LENGTH &&
                name.none(Char::isISOControl) &&
                // Half an emoji would be stored as something else.
                name == name.encodeToByteArray().decodeToString()
    }
}

/** The profile a connection gets. */
data class Binding(
    val connection: Connection,
    val profileId: ProfileId,
)

/** Everything there is to choose from, and what is chosen, at one moment. */
data class ProfileLibrary(
    /** By name. */
    val profiles: List<Profile>,
    /** At most one for each connection, and only to profiles that exist. */
    val bindings: List<Binding>,
    /** For connections that have no binding. */
    val defaultId: ProfileId,
    /** What the sound goes through now. */
    val activeId: ProfileId,
    /** The names of stored profiles that this version cannot read. They stay stored, and act like Bypass. */
    val unreadable: List<String> = emptyList(),
) {
    /** Null for Bypass. */
    val activeSettings: ProcessingSettings? get() = profile(activeId)?.settings

    /** Null for Bypass too. */
    fun profile(id: ProfileId): Profile? = profiles.find { it.id == id }

    /**
     * What [connection] is bound to, or null if it is unknown and gets [defaultId]. A Bluetooth device goes by its address.
     * Its name counts only where one side has no address, and not if it fits devices with different profiles.
     */
    fun boundTo(connection: Connection): ProfileId? {
        bindings.find { it.connection.key == connection.key }?.let { return it.profileId }
        if (connection !is Connection.Bluetooth || connection.name == null) return null
        return bindings
            .filter {
                val other = it.connection
                other is Connection.Bluetooth &&
                    other.name == connection.name &&
                    (other.address == null || connection.address == null)
            }.distinctBy { it.profileId }
            .singleOrNull()
            ?.profileId
    }
}

/**
 * The user's profiles, and which of them each connection gets.
 *
 * What names a profile that is gone by now does nothing: it can be deleted while something still shows it. Bypass can be
 * selected, bound and made the default, and nothing else.
 */
interface ProfileRepository {
    /** The current state and every change. */
    val library: Flow<ProfileLibrary>

    /** Its name gets a number if [name] is taken. */
    suspend fun create(
        name: String,
        settings: ProcessingSettings = ProcessingSettings(),
    ): ProfileId

    /** False if another profile has this name, and then nothing has changed. */
    suspend fun rename(
        id: ProfileId,
        name: String,
    ): Boolean

    /** A copy under the same name with a number, without the bindings. Null if the profile is gone. */
    suspend fun duplicate(id: ProfileId): ProfileId?

    suspend fun update(
        id: ProfileId,
        settings: ProcessingSettings,
    )

    /**
     * Its connections become unknown again. If it was the default, Bypass takes its place, and if it was active, the
     * default does.
     */
    suspend fun delete(id: ProfileId)

    suspend fun select(id: ProfileId)

    suspend fun setDefault(id: ProfileId)

    /** Takes the place of what [connection] was bound to. */
    suspend fun bind(
        connection: Connection,
        id: ProfileId,
    )

    suspend fun unbind(connection: Connection)

    /** Adds all of [backup], or nothing if this throws. What is already there stays, except for what [choices] give up. */
    suspend fun import(
        backup: Backup,
        choices: ImportChoices = ImportChoices(),
    )
}
