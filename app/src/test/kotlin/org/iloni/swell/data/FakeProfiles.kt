package org.iloni.swell.data

import android.database.sqlite.SQLiteFullException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.update
import org.iloni.swell.dsp.GraphicEqSettings
import org.iloni.swell.dsp.ProcessingSettings
import org.iloni.swell.routing.Connection
import java.io.IOException

/** Profiles in memory, which behave like the stored ones. [onUpdate] can hold a change back, as a busy disk does, or fail. */
class FakeProfiles(
    vararg profiles: Profile,
    activeId: ProfileId = profiles.firstOrNull()?.id ?: ProfileId.BYPASS,
) : ProfileRepository {
    /** Flat ones, of which the first is active and the default. */
    constructor(vararg names: String) : this(
        *Array(names.size) { Profile(ProfileId(it + 1L), names[it], ProcessingSettings()) },
    )

    val state = MutableStateFlow<ProfileLibrary?>(ProfileLibrary(profiles.toList(), emptyList(), activeId, activeId))
    val updates = mutableListOf<Pair<ProfileId, ProcessingSettings>>()
    val sharedEqUpdates = mutableListOf<GraphicEqSettings>()
    var onUpdate: suspend () -> Unit = {}

    /** Refuses every change of what is selected, bound or there. */
    var isFull = false

    /** The names of all that were selected, by whomever. */
    val selected = mutableListOf<String>()

    override val library: Flow<ProfileLibrary> = state.filterNotNull()

    val active get() = nameOf(state.value!!.activeId)

    fun settings(id: ProfileId) = state.value?.profile(id)?.settings

    fun id(name: String) = if (name == BYPASS) ProfileId.BYPASS else profiles().single { it.name == name }.id

    private fun profiles() = state.value!!.profiles

    private fun nameOf(id: ProfileId) = state.value?.profile(id)?.name ?: BYPASS

    fun fail(): suspend () -> Unit = { throw IOException("The disk is full") }

    /** As when it comes from a later version of the app. */
    fun makeUnreadable(name: String) {
        val id = id(name)
        change { old ->
            old.copy(profiles = old.profiles.filterNot { it.id == id }, unreadableIds = old.unreadableIds + id)
        }
    }

    private fun change(change: (ProfileLibrary) -> ProfileLibrary) {
        if (isFull) throw SQLiteFullException("full")
        state.update { it?.let(change) }
    }

    override suspend fun update(
        id: ProfileId,
        settings: ProcessingSettings,
    ) {
        onUpdate()
        updates += id to settings
        state.update { library ->
            library
                ?.copy(profiles = library.profiles.map { if (it.id == id) it.copy(settings = settings) else it })
                ?.withSharedEq(library.sharedEq)
        }
    }

    override suspend fun updateSharedEq(values: GraphicEqSettings) {
        onUpdate()
        sharedEqUpdates += values
        state.update { it?.withSharedEq(values) }
    }

    suspend fun select(name: String) = select(id(name))

    override suspend fun select(id: ProfileId) {
        change { it.copy(activeId = id) }
        selected += nameOf(id)
    }

    override suspend fun setDefault(id: ProfileId) = change { it.copy(defaultId = id) }

    suspend fun bind(
        connection: Connection,
        name: String,
    ) = bind(connection, id(name))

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
            old.copy(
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
    ): ProfileId = unused()

    override suspend fun rename(
        id: ProfileId,
        name: String,
    ): Boolean = unused()

    override suspend fun duplicate(id: ProfileId): ProfileId? = unused()

    override suspend fun import(
        backup: Backup,
        choices: ImportChoices,
    ) = unused()

    private fun unused(): Nothing = throw UnsupportedOperationException()

    companion object {
        const val BYPASS = "Bypass"
    }
}
