package org.iloni.swell.data

import androidx.datastore.core.IOException
import androidx.room.withTransaction
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import org.iloni.swell.dsp.GraphicEqSettings
import org.iloni.swell.dsp.ProcessingSettings
import org.iloni.swell.routing.BluetoothAddress
import org.iloni.swell.routing.Connection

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
                    .createFlow("profiles", "bindings", "selection", "shared_eq")
                    .conflate()
                    .map { db.withTransaction { rows() } }
                    .map { it.toLibrary() },
            )
        }.distinctUntilChanged().flowOn(default)

    private suspend fun rows() = Rows(dao.profiles(), dao.bindings(), dao.selection(), dao.sharedEq())

    override suspend fun create(
        name: String,
        settings: ProcessingSettings,
        connection: Connection?,
    ): ProfileId {
        requireValid(name)
        return change {
            val row = insert(freeName(name), settings)
            if (connection != null) bindRow(connection, row)
            ProfileId(row)
        }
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

    override suspend fun updateSharedEq(values: GraphicEqSettings) = change { setSharedEq(values) }

    private suspend fun setSharedEq(values: GraphicEqSettings) =
        dao.setSharedEq(SharedEqRow(settingsVersion = format.version, settings = format.encodeSharedEq(values)))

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
    ) = changeIfThere(id) { bindRow(connection, it) }

    private suspend fun bindRow(
        connection: Connection,
        profile: Long?,
    ) {
        dao.bindings().filter { it.address == null && it.toConnection().matches(connection) }.forEach {
            dao.unbind(it.connection)
        }
        dao.bind(connection.toRow(profile))
    }

    override suspend fun unbind(connection: Connection) = change { unbind(connection, dao.bindings()) }

    private suspend fun unbind(
        connection: Connection,
        from: List<BindingRow>,
    ) = from.filter { it.toConnection().matches(connection) }.forEach { dao.unbind(it.connection) }

    override suspend fun import(
        backup: Backup,
        choices: ImportChoices,
    ) {
        val newSettings = backup.settings?.takeIf { choices.replaceSettings }
        val oldSettings = settings.settings.first()
        var isReplaced = false
        // The settings are stored elsewhere, which goes on writing when this is cancelled. So from here on it is not.
        withContext(NonCancellable) {
            try {
                change {
                    backup.sharedEq?.let {
                        if (choices.replaceSharedEq || !rows().toLibrary().hasOtherSharedEq(it)) setSharedEq(it)
                    }
                    val ids = importProfiles(backup.profiles, choices.replaceProfiles)
                    importBindings(backup.bindings, ids, choices.replaceBindings)
                    if (newSettings != null) {
                        dao.setDefault(newSettings.defaultProfile?.let(ids::getValue))
                        // Last, so that nothing of the above is kept if it fails.
                        settings.replaceAll(newSettings.app)
                        isReplaced = true
                    }
                }
            } catch (e: Exception) {
                if (isReplaced) {
                    try {
                        settings.replaceAll(oldSettings)
                    } catch (second: IOException) {
                        e.addSuppressed(second)
                    }
                }
                throw e
            }
        }
    }

    /** The id that each name in the backup has here. */
    private suspend fun importProfiles(
        profiles: List<BackupProfile>,
        replace: Boolean,
    ): Map<String, Long> {
        val mine = dao.profiles().associateBy { it.name }
        val read = mine.mapValues { (_, row) -> row.settingsOrNull() }
        val names = importedNames(profiles, read, replace)
        return profiles.associate { (name, settings) ->
            val here = names.getValue(name)
            val old = mine[here]
            if (old != null && read[here] != settings) dao.update(old.id, format.version, format.encode(settings))
            name to (old?.id ?: insert(here, settings))
        }
    }

    private suspend fun importBindings(
        bindings: List<BackupBinding>,
        ids: Map<String, Long>,
        replace: Boolean,
    ) {
        // Only what the user had: a backup can have a device by its address and another by the same name.
        val mine = dao.bindings()
        for ((connection, profile) in bindings) {
            val isBound = mine.any { it.toConnection().matches(connection) }
            if (isBound && !replace) continue
            unbind(connection, mine)
            dao.bind(connection.toRow(profile?.let(ids::getValue)))
        }
    }

    private suspend fun insert(
        name: String,
        settings: ProcessingSettings,
    ): Long = dao.insert(ProfileRow(name = name, settingsVersion = format.version, settings = format.encode(settings)))

    private suspend fun freeName(name: String): String {
        val taken = dao.profiles().mapTo(mutableSetOf()) { it.name }
        return numberedNames(name).first { it !in taken }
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

    private fun SharedEqRow.valuesOrNull(): GraphicEqSettings? =
        try {
            format.decodeSharedEq(settings, settingsVersion)
        } catch (_: IllegalArgumentException) {
            null
        }

    private fun Rows.toLibrary(): ProfileLibrary {
        val read = profiles.map { it to it.settingsOrNull() }
        val shared = sharedEq?.valuesOrNull()
        val unreadable = read.filter { (_, settings) -> settings == null }.map { (row, _) -> row }
        return ProfileLibrary(
            profiles =
                read
                    .mapNotNull { (row, settings) -> settings?.let { Profile(ProfileId(row.id), row.name, it) } }
                    .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER, Profile::name).thenBy(Profile::name)),
            bindings = bindings.map { Binding(it.toConnection(), it.profileId.toProfileId()) },
            defaultId = selection.defaultProfileId.toProfileId(),
            activeId = selection.activeProfileId.toProfileId(),
            unreadable = unreadable.map { it.name }.sorted(),
            unreadableIds = unreadable.mapTo(HashSet()) { ProfileId(it.id) },
            // Flat, as all else in the profiles can still be heard.
            isSharedEqUnreadable = sharedEq != null && shared == null,
        ).withSharedEq(shared ?: GraphicEqSettings())
    }

    private class Rows(
        val profiles: List<ProfileRow>,
        val bindings: List<BindingRow>,
        val selection: SelectionRow,
        /** Null until the user has changed it. */
        val sharedEq: SharedEqRow?,
    )

    private companion object {
        fun requireValid(name: String) = require(Profile.isValidName(name)) { "Not a name for a profile" }

        fun requireNotBypass(id: ProfileId) = require(id != ProfileId.BYPASS) { "Bypass cannot be changed" }

        fun Long?.toProfileId() = this?.let(::ProfileId) ?: ProfileId.BYPASS

        fun Connection.toRow(profileId: Long?) = BindingRow(key, kind, address?.value, name, profileId)

        fun BindingRow.toConnection() = connectionOf(kind, address?.let(BluetoothAddress::parse), name)
    }
}
