package org.iloni.audio.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.update
import org.iloni.audio.dsp.ProcessingSettings
import org.iloni.audio.routing.Connection
import java.io.IOException

/** Profiles in memory. [onUpdate] can hold a change back, as a busy disk does, or fail. */
class EditedProfiles(
    vararg profiles: Profile,
    activeId: ProfileId = profiles.firstOrNull()?.id ?: ProfileId.BYPASS,
) : ProfileRepository {
    val state = MutableStateFlow<ProfileLibrary?>(ProfileLibrary(profiles.toList(), emptyList(), activeId, activeId))
    val updates = mutableListOf<Pair<ProfileId, ProcessingSettings>>()
    var onUpdate: suspend () -> Unit = {}

    override val library: Flow<ProfileLibrary> = state.filterNotNull()

    fun settings(id: ProfileId) = state.value?.profile(id)?.settings

    fun fail(): suspend () -> Unit = { throw IOException("The disk is full") }

    override suspend fun update(
        id: ProfileId,
        settings: ProcessingSettings,
    ) {
        onUpdate()
        updates += id to settings
        state.update { library ->
            library?.copy(profiles = library.profiles.map { if (it.id == id) it.copy(settings = settings) else it })
        }
    }

    override suspend fun select(id: ProfileId) = state.update { it?.copy(activeId = id) }

    override suspend fun create(
        name: String,
        settings: ProcessingSettings,
    ): ProfileId = unused()

    override suspend fun rename(
        id: ProfileId,
        name: String,
    ): Boolean = unused()

    override suspend fun duplicate(id: ProfileId): ProfileId? = unused()

    override suspend fun delete(id: ProfileId) =
        state.update { library -> library?.copy(profiles = library.profiles.filterNot { it.id == id }) }

    override suspend fun setDefault(id: ProfileId) = unused()

    override suspend fun bind(
        connection: Connection,
        id: ProfileId,
    ) = unused()

    override suspend fun unbind(connection: Connection) = unused()

    override suspend fun import(
        backup: Backup,
        choices: ImportChoices,
    ) = unused()

    private fun unused(): Nothing = throw UnsupportedOperationException()
}
