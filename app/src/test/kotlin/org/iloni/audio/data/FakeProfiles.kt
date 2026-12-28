package org.iloni.audio.data

import android.database.sqlite.SQLiteFullException
import kotlinx.coroutines.flow.MutableStateFlow
import org.iloni.audio.dsp.ProcessingSettings
import org.iloni.audio.routing.Connection

/** Profiles in memory, which behave like the stored ones as far as routing is concerned. */
class FakeProfiles(
    vararg names: String,
    default: String = names.first(),
) : ProfileRepository {
    override val library =
        MutableStateFlow(
            names.mapIndexed { i, name -> Profile(ProfileId(i + 1L), name, ProcessingSettings()) }.let { profiles ->
                val id = profiles.single { it.name == default }.id
                ProfileLibrary(profiles, emptyList(), defaultId = id, activeId = id)
            },
        )
    var isFull = false

    /** The names of all that were selected, by whomever. */
    val selected = mutableListOf<String>()

    val active get() = nameOf(library.value.activeId)

    fun id(name: String) =
        if (name ==
            BYPASS
        ) {
            ProfileId.BYPASS
        } else {
            library.value.profiles
                .single { it.name == name }
                .id
        }

    private fun nameOf(id: ProfileId) = library.value.profile(id)?.name ?: BYPASS

    suspend fun select(name: String) = select(id(name))

    suspend fun bind(
        connection: Connection,
        name: String,
    ) = bind(connection, id(name))

    /** As when it comes from a later version of the app. */
    fun makeUnreadable(name: String) {
        val id = id(name)
        library.value =
            library.value.let { old ->
                old.copy(profiles = old.profiles.filterNot { it.id == id }, unreadableIds = old.unreadableIds + id)
            }
    }

    private fun change(change: (ProfileLibrary) -> ProfileLibrary) {
        if (isFull) throw SQLiteFullException("full")
        library.value = change(library.value)
    }

    override suspend fun select(id: ProfileId) {
        change { it.copy(activeId = id) }
        selected += nameOf(id)
    }

    override suspend fun setDefault(id: ProfileId) = change { it.copy(defaultId = id) }

    override suspend fun bind(
        connection: Connection,
        id: ProfileId,
    ) = change { old ->
        val others = old.bindings.filterNot { it.connection.key == connection.key }
        old.copy(bindings = others + Binding(connection, id))
    }

    override suspend fun unbind(connection: Connection) =
        change { old -> old.copy(bindings = old.bindings.filterNot { it.connection.matches(connection) }) }

    override suspend fun delete(id: ProfileId) =
        change { old ->
            val default = if (old.defaultId == id) ProfileId.BYPASS else old.defaultId
            ProfileLibrary(
                profiles = old.profiles.filterNot { it.id == id },
                bindings = old.bindings.filterNot { it.profileId == id },
                defaultId = default,
                activeId = if (old.activeId == id) default else old.activeId,
            )
        }

    override suspend fun create(
        name: String,
        settings: ProcessingSettings,
        connection: Connection?,
    ) = error("unused")

    override suspend fun rename(
        id: ProfileId,
        name: String,
    ) = error("unused")

    override suspend fun duplicate(id: ProfileId) = error("unused")

    override suspend fun update(
        id: ProfileId,
        settings: ProcessingSettings,
    ) = error("unused")

    override suspend fun import(
        backup: Backup,
        choices: ImportChoices,
    ) = error("unused")

    companion object {
        const val BYPASS = "Bypass"
    }
}
