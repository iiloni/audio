package org.iloni.audio.data

import org.iloni.audio.dsp.ProcessingSettings
import org.iloni.audio.routing.Connection

/** What a backup file has, checked: profiles go by their names in it, and every name that is used is there. */
data class Backup(
    val profiles: List<BackupProfile>,
    val bindings: List<BackupBinding> = emptyList(),
    /** Null for a profile that is shared alone. */
    val settings: BackupSettings? = null,
) {
    init {
        val names = profiles.mapTo(mutableSetOf()) { it.name }
        require(names.size == profiles.size) { "Two profiles with the same name" }
        require(names.all(Profile::isValidName)) { "A profile's name is empty, too long or has unusual characters" }
        val used = bindings.map { it.profile } + settings?.defaultProfile
        require(used.all { it == null || it in names }) { "A profile is used but missing" }
        require(bindings.distinctBy { it.connection.key }.size == bindings.size) { "A connection is bound twice" }
    }

    companion object {
        /** Everything but the profiles that cannot be read, with the Bluetooth addresses of all bound devices. */
        fun of(
            library: ProfileLibrary,
            settings: AppSettings,
        ): Backup {
            val readable =
                library.bindings.filter {
                    it.profileId == ProfileId.BYPASS ||
                        library.profile(it.profileId) != null
                }
            return Backup(
                profiles = library.profiles.map { BackupProfile(it.name, it.settings) },
                bindings = readable.map { BackupBinding(it.connection, library.profile(it.profileId)?.name) },
                settings = BackupSettings(library.profile(library.defaultId)?.name, settings),
            )
        }

        /** One profile to share. It has nothing about the user's devices, whose names are personal too. */
        fun of(profile: Profile) = Backup(listOf(BackupProfile(profile.name, profile.settings)))
    }
}

data class BackupProfile(
    val name: String,
    val settings: ProcessingSettings,
)

data class BackupBinding(
    val connection: Connection,
    /** A name in the same backup, or null for Bypass. */
    val profile: String?,
)

data class BackupSettings(
    /** Like [BackupBinding.profile]. */
    val defaultProfile: String?,
    val app: AppSettings,
)

/**
 * What an import may take the place of. Each needs the user's word. Without it, a profile whose name is taken is added
 * under a name with a number, and a connection that is bound already stays as it is.
 */
data class ImportChoices(
    val replaceProfiles: Boolean = false,
    val replaceBindings: Boolean = false,
    /** Takes the app's settings and the default profile from the backup. */
    val replaceSettings: Boolean = false,
)

/** What to show before an import. Nothing in it prevents one. */
data class ImportPreview(
    val backup: Backup,
    /** Names that the user has too, for a profile with other settings. */
    val conflictingProfiles: List<String>,
    /** What the user has bound to another profile. */
    val conflictingBindings: List<Connection>,
    /** Bindings to devices that are not paired here, or null if this app cannot tell. */
    val unpaired: List<Connection>?,
) {
    companion object {
        fun of(
            backup: Backup,
            library: ProfileLibrary,
            /** Null if unknown. */
            paired: Collection<Connection.Bluetooth>?,
        ): ImportPreview {
            val mine = library.profiles.associate { it.name to it.settings }
            val conflictingProfiles =
                backup.profiles
                    .filter {
                        it.name in library.unreadable ||
                            mine[it.name].let { my -> my != null && my != it.settings }
                    }.map { it.name }
            val bound = library.bindings.associate { it.connection.key to library.profile(it.profileId)?.name }
            return ImportPreview(
                backup = backup,
                conflictingProfiles = conflictingProfiles,
                conflictingBindings =
                    backup.bindings
                        .filter { (connection, profile) ->
                            connection.key in bound &&
                                (bound[connection.key] != profile || profile in conflictingProfiles)
                        }.map { it.connection },
                unpaired =
                    paired?.let {
                        backup.bindings.map(BackupBinding::connection).filterNot { c ->
                            c.isPaired(it)
                        }
                    },
            )
        }

        private fun Connection.isPaired(devices: Collection<Connection.Bluetooth>) =
            when (this) {
                is Connection.AndroidAuto -> {
                    devices.any { it.address == car }
                }

                is Connection.Bluetooth -> {
                    devices.any {
                        if (address !=
                            null
                        ) {
                            it.address == address
                        } else {
                            it.name == name
                        }
                    }
                }

                Connection.Speaker, Connection.Wired -> {
                    true
                }
            }
    }
}
