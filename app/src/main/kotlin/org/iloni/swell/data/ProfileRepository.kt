package org.iloni.swell.data

import kotlinx.coroutines.flow.Flow
import org.iloni.swell.dsp.GraphicEqSettings
import org.iloni.swell.dsp.ProcessingSettings
import org.iloni.swell.routing.Connection

@JvmInline
value class ProfileId(
    val value: Long,
) {
    companion object {
        /** "Bypass / Off": it processes nothing, is always there, and is not among [ProfileLibrary.profiles]. */
        val BYPASS = ProfileId(0)
    }
}

/** Nothing in [settings] is inherited from another profile. What the Shared EQ is set to is the same in all of them. */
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
    val unreadableIds: Set<ProfileId> = emptySet(),
    /** What the Shared EQ is set to, which the settings of all [profiles] have too. */
    val sharedEq: GraphicEqSettings = GraphicEqSettings(),
    /** What is stored of it cannot be read by this version, so [sharedEq] is flat in its place. */
    val isSharedEqUnreadable: Boolean = false,
) {
    /** Null for Bypass. */
    val activeSettings: ProcessingSettings? get() = profile(activeId)?.settings

    /** How many profiles a change of the Shared EQ is heard in. */
    val sharedEqProfiles: Int get() = profiles.count { it.settings.autoEq.isInUse }

    /** With [values] for the Shared EQ of all profiles. */
    fun withSharedEq(values: GraphicEqSettings): ProfileLibrary =
        copy(
            profiles = profiles.map { it.copy(settings = it.settings.copy(sharedEq = values)) },
            sharedEq = values,
        )

    /**
     * Whether [values] would take the place of what the user has set, or change how one of their profiles sounds, also of those
     * whose AutoEq is off just now.
     */
    fun hasOtherSharedEq(values: GraphicEqSettings): Boolean =
        when {
            isSharedEqUnreadable -> true
            values == sharedEq -> false
            sharedEq != GraphicEqSettings() -> true
            else -> !values.isFlat && profiles.any { it.settings.autoEq.curve != null }
        }

    /** Null for Bypass too. */
    fun profile(id: ProfileId): Profile? = profiles.find { it.id == id }

    /** Whether it can be active, as Bypass can and a profile that cannot be read. A deleted one cannot. */
    fun isThere(id: ProfileId): Boolean = id == ProfileId.BYPASS || id in unreadableIds || profile(id) != null

    /**
     * What [connection] is bound to, or null if it is unknown and gets [defaultId]. A Bluetooth device that is found only by
     * its name is unknown too if that fits devices with different profiles.
     */
    fun boundTo(connection: Connection): ProfileId? {
        bindings.find { it.connection.key == connection.key }?.let { return it.profileId }
        return bindings
            .filter { it.connection.matches(connection) }
            .distinctBy { it.profileId }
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

    /** Its name gets a number if [name] is taken. With a [connection] it is bound to that, or not created either. */
    suspend fun create(
        name: String,
        settings: ProcessingSettings = ProcessingSettings(),
        connection: Connection? = null,
    ): ProfileId

    /** False if another profile has this name, and then nothing has changed. */
    suspend fun rename(
        id: ProfileId,
        name: String,
    ): Boolean

    /** A copy under the same name with a number, without the bindings. Null if the profile is gone. */
    suspend fun duplicate(id: ProfileId): ProfileId?

    /** Stores what is the profile's [own][ProcessingSettings.own], and not what the Shared EQ is set to. */
    suspend fun update(
        id: ProfileId,
        settings: ProcessingSettings,
    )

    /** Sets the Shared EQ to [values], for all profiles. */
    suspend fun updateSharedEq(values: GraphicEqSettings)

    /**
     * Its connections become unknown again. If it was the default, Bypass takes its place, and if it was active, the
     * default does.
     */
    suspend fun delete(id: ProfileId)

    suspend fun select(id: ProfileId)

    suspend fun setDefault(id: ProfileId)

    /**
     * Takes the place of what [connection] was bound to, also of a binding that has only the name of this device, from when
     * its address was not known.
     */
    suspend fun bind(
        connection: Connection,
        id: ProfileId,
    )

    /** Removes all that [Connection.matches] it, so that it is unknown afterwards. */
    suspend fun unbind(connection: Connection)

    /** Adds all of [backup], or nothing if this throws. What is already there stays, except for what [choices] give up. */
    suspend fun import(
        backup: Backup,
        choices: ImportChoices = ImportChoices(),
    )
}
