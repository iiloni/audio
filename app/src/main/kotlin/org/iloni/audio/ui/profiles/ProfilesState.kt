package org.iloni.audio.ui.profiles

import androidx.compose.runtime.Immutable
import org.iloni.audio.data.ProfileId
import org.iloni.audio.data.ProfileLibrary
import org.iloni.audio.dsp.ProcessingSettings
import org.iloni.audio.routing.Connection

/** What the screen Profiles shows. */
@Immutable
data class ProfilesState(
    /** Bypass first, then every profile by name. */
    val profiles: List<ProfileDetails>,
    /** The names of profiles that only a newer version of the app can read. */
    val unreadable: List<String> = emptyList(),
)

@Immutable
data class ProfileDetails(
    val id: ProfileId,
    val name: String,
    /** Null for Bypass. */
    val settings: ProcessingSettings?,
    /** What is bound to it. */
    val connections: List<Connection>,
    val isActive: Boolean,
    val isDefault: Boolean,
) {
    /** Built in: it cannot be renamed, copied, shared or deleted. */
    val isBypass: Boolean get() = id == ProfileId.BYPASS
}

/** What the screen can ask for. */
@Immutable
data class ProfilesActions(
    val onUse: (ProfileId) -> Unit,
    val onSetDefault: (ProfileId) -> Unit,
    /** Creates it and then shows it. */
    val onCreate: (name: String) -> Unit,
    val onRename: (id: ProfileId, name: String) -> Unit,
    val onDuplicate: (ProfileId) -> Unit,
    val onDelete: (ProfileId) -> Unit,
    val onShare: (ProfileId) -> Unit,
    /** Adds profiles from a file. */
    val onImport: () -> Unit,
    val onAddConnection: (ProfileId) -> Unit,
    val onRemoveConnection: (Connection) -> Unit,
)

fun ProfileLibrary.toProfilesState(bypassName: String): ProfilesState {
    // What cannot be read acts like Bypass, so that is what is shown.
    val active = profile(activeId)?.id ?: ProfileId.BYPASS
    val default = profile(defaultId)?.id ?: ProfileId.BYPASS

    fun detailsOf(
        id: ProfileId,
        name: String,
        settings: ProcessingSettings?,
    ) = ProfileDetails(
        id = id,
        name = name,
        settings = settings,
        connections = bindings.filter { it.profileId == id }.map { it.connection },
        isActive = id == active,
        isDefault = id == default,
    )
    return ProfilesState(
        profiles =
            listOf(detailsOf(ProfileId.BYPASS, bypassName, settings = null)) +
                profiles.map { detailsOf(it.id, it.name, it.settings) },
        unreadable = unreadable,
    )
}

/** Something a profile can be bound to, and what it is bound to now. */
@Immutable
data class ConnectionChoice(
    val connection: Connection,
    /** The name of another profile that has it, or null if none does. */
    val takenFrom: String?,
)

/**
 * What can be bound to [id] without being connected: the speaker, anything wired, and the [paired] Bluetooth devices. A car's
 * Android Auto is not among them, as only a connection to it tells which car it is.
 */
fun ProfileLibrary.connectionChoices(
    id: ProfileId,
    paired: List<Connection.Bluetooth>,
    bypassName: String,
    /** What to call a profile that this version cannot read, which can still have connections. */
    unreadableName: String,
): List<ConnectionChoice> =
    (listOf(Connection.Speaker, Connection.Wired) + paired.sortedBy { it.name?.lowercase() })
        .map { it to boundTo(it) }
        .filter { (_, holder) -> holder != id }
        .map { (connection, holder) ->
            val name =
                when (holder) {
                    null -> null
                    ProfileId.BYPASS -> bypassName
                    else -> profile(holder)?.name ?: unreadableName
                }
            ConnectionChoice(connection, name)
        }
