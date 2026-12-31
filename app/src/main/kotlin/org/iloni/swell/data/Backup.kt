package org.iloni.swell.data

import org.iloni.swell.dsp.GraphicEqSettings
import org.iloni.swell.dsp.ProcessingSettings
import org.iloni.swell.routing.Connection

/** What a backup file has, checked: profiles go by their names in it, and every name that is used is there. */
data class Backup(
    val profiles: List<BackupProfile>,
    val bindings: List<BackupBinding> = emptyList(),
    /** Null for a profile that is shared alone. */
    val settings: BackupSettings? = null,
    /** What the Shared EQ is set to. Null if the user has not set it, or the file is older than it. */
    val sharedEq: GraphicEqSettings? = null,
) {
    init {
        val names = profiles.mapTo(mutableSetOf()) { it.name }
        require(names.size == profiles.size) { "Duplicate profile name" }
        require(names.all(Profile::isValidName)) { "Profile name is empty, too long, or has unsupported characters" }
        val used = bindings.map { it.profile } + settings?.defaultProfile
        require(used.all { it == null || it in names }) { "Referenced profile is missing" }
        require(bindings.distinctBy { it.connection.key }.size == bindings.size) {
            "Connection is assigned more than once"
        }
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
                profiles = library.profiles.map { BackupProfile(it.name, it.settings.own) },
                bindings = readable.map { BackupBinding(it.connection, library.profile(it.profileId)?.name) },
                settings = BackupSettings(library.profile(library.defaultId)?.name, settings),
                sharedEq = library.sharedEq.takeIf { it != GraphicEqSettings() },
            )
        }

        /**
         * One profile to share, with the Shared EQ if it has a curve to go with that, as it would sound different without. It has
         * nothing about the user's devices, whose names are personal too.
         */
        fun of(profile: Profile) =
            Backup(
                profiles = listOf(BackupProfile(profile.name, profile.settings.own)),
                sharedEq =
                    profile.settings.sharedEq.takeIf {
                        profile.settings.autoEq.curve != null && it != GraphicEqSettings()
                    },
            )
    }
}

data class BackupProfile(
    val name: String,
    /** Only what is the profile's [own][ProcessingSettings.own]. */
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
    /** Changes the sound of the user's profiles that use it. Without it, imported ones use the user's. */
    val replaceSharedEq: Boolean = false,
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
    /** Whether the user has another Shared EQ, which is replaced only if they choose so. */
    val hasOtherSharedEq: Boolean = false,
) {
    companion object {
        fun of(
            backup: Backup,
            library: ProfileLibrary,
            /** Null if unknown. */
            paired: Collection<Connection.Bluetooth>?,
        ): ImportPreview {
            val mine =
                library.unreadable.associateWith { null } + library.profiles.associate { it.name to it.settings.own }
            val names = importedNames(backup.profiles, mine, replace = false)
            return ImportPreview(
                backup = backup,
                conflictingProfiles =
                    backup.profiles.filter { it.name in mine && mine[it.name] != it.settings }.map { it.name },
                conflictingBindings =
                    backup.bindings
                        .filter { (connection, profile) ->
                            val name = profile?.let(names::getValue)
                            library.bindings.any {
                                it.connection.matches(connection) && !library.isNamed(it.profileId, name)
                            }
                        }.map { it.connection },
                unpaired =
                    paired?.let { devices ->
                        backup.bindings.map { it.connection }.filterNot { it.isAmong(devices) }
                    },
                hasOtherSharedEq = backup.sharedEq?.let(library::hasOtherSharedEq) == true,
            )
        }

        /** Null is the name of Bypass. A profile that cannot be read is never the one in a backup. */
        private fun ProfileLibrary.isNamed(
            id: ProfileId,
            name: String?,
        ) = if (name == null) id == ProfileId.BYPASS else profile(id)?.name == name

        private fun Connection.isAmong(devices: Collection<Connection.Bluetooth>) =
            when (this) {
                is Connection.AndroidAuto -> devices.any { it.address == car }
                is Connection.Bluetooth -> devices.any { it.matches(this) }
                Connection.Speaker, Connection.Wired -> true
            }
    }
}
