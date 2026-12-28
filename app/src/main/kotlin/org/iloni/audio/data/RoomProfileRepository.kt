package org.iloni.audio.data

import androidx.room.withTransaction
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import org.iloni.audio.dsp.ProcessingSettings
import org.iloni.audio.routing.BluetoothAddress
import org.iloni.audio.routing.Connection

internal class RoomProfileRepository(
    private val settings: SettingsRepository,
    private val format: StoredFormat = StoredFormat(),
    private val default: CoroutineDispatcher = Dispatchers.Default,
    open: () -> UserDatabase,
) : ProfileRepository {
    // Opened when first used, and never on the main thread.
    private val db by lazy(open)
    private val dao get() = db.dao()

    override val library: Flow<ProfileLibrary> =
        flow {
            emitAll(
                db.invalidationTracker
                    .createFlow("profiles", "bindings", "selection")
                    .conflate()
                    .map { db.withTransaction { Rows(dao.profiles(), dao.bindings(), dao.selection()) } }
                    .map { it.toLibrary() },
            )
        }.distinctUntilChanged().flowOn(default)

    override suspend fun create(
        name: String,
        settings: ProcessingSettings,
    ): ProfileId {
        requireValid(name)
        return change { ProfileId(insert(freeName(name), settings)) }
    }

    override suspend fun rename(
        id: ProfileId,
        name: String,
    ): Boolean {
        requireValid(name)
        requireNotBypass(id)
        return change {
            val isFree = dao.profiles().none { it.name == name && it.id != id.value }
            if (isFree) dao.rename(id.value, name)
            isFree
        }
    }

    override suspend fun duplicate(id: ProfileId): ProfileId? {
        requireNotBypass(id)
        return change {
            // As it is stored, so this copies one that cannot be read as well.
            dao.profile(id.value)?.let { ProfileId(dao.insert(it.copy(id = 0, name = freeName(it.name)))) }
        }
    }

    override suspend fun update(
        id: ProfileId,
        settings: ProcessingSettings,
    ) {
        requireNotBypass(id)
        change { dao.update(id.value, format.version, format.encode(settings)) }
    }

    override suspend fun delete(id: ProfileId) {
        requireNotBypass(id)
        change {
            val selection = dao.selection()
            // The database takes care of the bindings and the default.
            dao.delete(id.value)
            if (selection.activeProfileId == id.value) dao.setActive(dao.selection().defaultProfileId)
        }
    }

    override suspend fun select(id: ProfileId) = changeIfThere(id) { dao.setActive(it) }

    override suspend fun setDefault(id: ProfileId) = changeIfThere(id) { dao.setDefault(it) }

    override suspend fun bind(
        connection: Connection,
        id: ProfileId,
    ) = changeIfThere(id) { dao.bind(connection.toRow(it)) }

    override suspend fun unbind(connection: Connection) = change { dao.unbind(connection.key) }

    override suspend fun import(
        backup: Backup,
        choices: ImportChoices,
    ) = change {
        val ids = importProfiles(backup.profiles, choices.replaceProfiles)
        val bound = dao.bindings().mapTo(mutableSetOf()) { it.connection }
        backup.bindings
            .filter { choices.replaceBindings || it.connection.key !in bound }
            .forEach { dao.bind(it.connection.toRow(it.profile?.let(ids::getValue))) }
        if (choices.replaceSettings && backup.settings != null) {
            dao.setDefault(backup.settings.defaultProfile?.let(ids::getValue))
            // Last, as this is stored elsewhere: if it fails, nothing of the above is kept either.
            settings.replaceAll(backup.settings.app)
        }
    }

    /** The id that each name in the backup has here. */
    private suspend fun importProfiles(
        profiles: List<BackupProfile>,
        replace: Boolean,
    ): Map<String, Long> {
        val mine = dao.profiles().associateByTo(mutableMapOf()) { it.name }
        val inBackup = profiles.mapTo(mutableSetOf()) { it.name }
        val given = mutableSetOf<String>()
        return profiles.associate { (name, settings) ->
            // A copy that an earlier import has made is used again, rather than made twice.
            val free =
                numbered(name)
                    .filter { it == name || (it !in inBackup && it !in given) }
                    .first { it !in mine || replace || mine.getValue(it).settingsOrNull() == settings }
            val old = mine[free]
            val id =
                when {
                    old == null -> insert(free, settings)
                    old.settingsOrNull() == settings -> old.id
                    else -> old.id.also { dao.update(it, format.version, format.encode(settings)) }
                }
            given += free
            name to id
        }
    }

    private suspend fun insert(
        name: String,
        settings: ProcessingSettings,
    ): Long = dao.insert(ProfileRow(name = name, settingsVersion = format.version, settings = format.encode(settings)))

    private suspend fun freeName(name: String): String {
        val taken = dao.profiles().mapTo(mutableSetOf()) { it.name }
        return numbered(name).first { it !in taken }
    }

    private suspend fun changeIfThere(
        id: ProfileId,
        block: suspend (Long?) -> Unit,
    ) = change {
        val row = id.value.takeIf { id != ProfileId.BYPASS }
        if (row == null || dao.existing(row) != null) block(row)
    }

    private suspend fun <T> change(block: suspend () -> T): T = withContext(default) { db.withTransaction(block) }

    private fun ProfileRow.settingsOrNull(): ProcessingSettings? =
        try {
            format.decode(settings, settingsVersion)
        } catch (_: IllegalArgumentException) {
            null
        }

    private fun Rows.toLibrary(): ProfileLibrary {
        val read = profiles.map { it to it.settingsOrNull() }
        return ProfileLibrary(
            profiles =
                read
                    .mapNotNull { (row, settings) -> settings?.let { Profile(ProfileId(row.id), row.name, it) } }
                    .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER, Profile::name).thenBy(Profile::name)),
            bindings = bindings.map { Binding(it.toConnection(), it.profileId.toProfileId()) },
            defaultId = selection.defaultProfileId.toProfileId(),
            activeId = selection.activeProfileId.toProfileId(),
            unreadable = read.filter { (_, settings) -> settings == null }.map { (row, _) -> row.name }.sorted(),
        )
    }

    private class Rows(
        val profiles: List<ProfileRow>,
        val bindings: List<BindingRow>,
        val selection: SelectionRow,
    )

    private companion object {
        val number = Regex(" \\([0-9]{1,6}\\)$")

        fun requireValid(name: String) = require(Profile.isValidName(name)) { "Not a name for a profile" }

        fun requireNotBypass(id: ProfileId) = require(id != ProfileId.BYPASS) { "Bypass cannot be changed" }

        fun Long?.toProfileId() = this?.let(::ProfileId) ?: ProfileId.BYPASS

        fun Connection.toRow(profileId: Long?) = BindingRow(key, kind, address?.value, name, profileId)

        fun BindingRow.toConnection() = connectionOf(kind, address?.let(BluetoothAddress::parse), name)

        /** "Car", "Car (2)", "Car (3)" and so on, each short enough to be valid. */
        fun numbered(name: String): Sequence<String> =
            sequence {
                yield(name)
                val base = name.replace(number, "")
                for (n in 2..Int.MAX_VALUE) {
                    val suffix = " ($n)"
                    var start = base.take(Profile.MAX_NAME_LENGTH - suffix.length)
                    if (start.last().isHighSurrogate()) start = start.dropLast(1)
                    yield(start.trimEnd() + suffix)
                }
            }
    }
}
