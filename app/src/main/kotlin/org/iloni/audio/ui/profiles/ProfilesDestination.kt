package org.iloni.audio.ui.profiles

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.iloni.audio.R
import org.iloni.audio.data.ProfileId
import org.iloni.audio.data.ProfileLibrary
import org.iloni.audio.ui.backup.BackupSources
import org.iloni.audio.ui.backup.rememberBackupActions
import org.iloni.audio.ui.rememberOnResume
import org.iloni.audio.ui.rememberStoring

/** [ProfilesScreen] on what is stored. [onUse] selects a profile and [onAllowBluetooth] asks Android, like in the switcher. */
@Composable
fun ProfilesDestination(
    sources: BackupSources,
    isDev: Boolean,
    onUse: (ProfileId) -> Unit,
    canReadBluetooth: Boolean,
    onAllowBluetooth: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val library by sources.profiles.library.collectAsStateWithLifecycle(initialValue = null)
    val storing = rememberStoring()
    val backups = rememberBackupActions(sources)
    var opened by rememberSaveable { mutableStateOf<Long?>(null) }
    var dialog by rememberSaveable { mutableStateOf(ProfileDialog.None) }
    var binding by rememberSaveable { mutableStateOf<Long?>(null) }
    val now = library ?: return
    val profiles = sources.profiles
    val bypass = stringResource(R.string.bypass)

    ProfilesScreen(
        state = now.toProfilesState(bypass),
        actions =
            ProfilesActions(
                onUse = onUse,
                onSetDefault = { id -> storing { profiles.setDefault(id) } },
                onCreate = { name -> storing { opened = profiles.create(name).value } },
                onRename = {
                    id,
                    name,
                    ->
                    storing { if (!profiles.rename(id, name)) storing.say(R.string.rename_failed) }
                },
                onDuplicate = { id -> storing { profiles.duplicate(id)?.let { opened = it.value } } },
                onDelete = { id -> storing { profiles.delete(id) } },
                onShare = { id -> now.profile(id)?.let(backups.share) },
                onImport = backups.import,
                onAddConnection = { binding = it.value },
                onRemoveConnection = { connection -> storing { profiles.unbind(connection) } },
            ),
        opened = opened?.let(::ProfileId),
        onOpen = { opened = it?.value },
        dialog = dialog,
        onDialog = { dialog = it },
        isDev = isDev,
        modifier = modifier,
    )
    // It can be deleted meanwhile, and then there is nothing to bind to.
    binding?.let(::ProfileId)?.takeIf { it == ProfileId.BYPASS || now.profile(it) != null }?.let { id ->
        val choices = rememberChoices(sources, now, id, canReadBluetooth)
        ConnectionDialog(
            choices = choices,
            onAllowBluetooth = onAllowBluetooth.takeUnless { canReadBluetooth },
            onDismiss = { binding = null },
            onChoose = { choice ->
                binding = null
                storing { profiles.bind(choice.connection, id) }
            },
        )
    }
}

/** With the devices that are paired now, also after the user has paired one in Android's settings. */
@Composable
private fun rememberChoices(
    sources: BackupSources,
    library: ProfileLibrary,
    id: ProfileId,
    canReadBluetooth: Boolean,
): List<ConnectionChoice> {
    val paired = rememberOnResume(canReadBluetooth) { sources.pairedDevices.current().orEmpty() }
    return library.connectionChoices(id, paired, stringResource(R.string.bypass))
}
