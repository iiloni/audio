package org.iloni.audio.ui.profiles

import android.bluetooth.BluetoothAdapter
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.iloni.audio.R
import org.iloni.audio.data.ProfileId
import org.iloni.audio.routing.Connection
import org.iloni.audio.routing.PairedDevices
import org.iloni.audio.ui.SystemScreens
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
        val paired = rememberPaired(sources.pairedDevices, canReadBluetooth)
        val context = LocalContext.current
        ConnectionDialog(
            choices =
                now.connectionChoices(
                    id = id,
                    paired = paired.orEmpty(),
                    bypassName = bypass,
                    unreadableName = stringResource(R.string.unreadable_profile),
                ),
            onAllowBluetooth = onAllowBluetooth.takeUnless { canReadBluetooth },
            onTurnOnBluetooth =
                { SystemScreens(context).openBluetooth() }.takeIf { canReadBluetooth && paired == null },
            onDismiss = { binding = null },
            onChoose = { choice ->
                binding = null
                storing { profiles.bind(choice.connection, id) }
            },
        )
    }
}

/** Null if Android does not say, as while Bluetooth is off. It is asked again when Bluetooth or the permission changes. */
@Composable
private fun rememberPaired(
    devices: PairedDevices,
    canReadBluetooth: Boolean,
): List<Connection.Bluetooth>? {
    val context = LocalContext.current
    var changes by remember { mutableIntStateOf(0) }
    // The quick settings, where Bluetooth is turned on, do not pause the app.
    DisposableEffect(context) {
        val receiver =
            object : BroadcastReceiver() {
                override fun onReceive(
                    context: Context,
                    intent: Intent,
                ) {
                    changes++
                }
            }
        val filter = IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED)
        // Bluetooth is an app of its own, which only reaches an exported receiver. No other app may send this.
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
        onDispose { context.unregisterReceiver(receiver) }
    }
    return rememberOnResume(canReadBluetooth to changes, devices::current)
}
