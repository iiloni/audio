package org.iloni.swell.ui.profiles

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import org.iloni.swell.R
import org.iloni.swell.ui.ActionRow
import org.iloni.swell.ui.RowGroup

/** Says what goes with the profile before it is gone for good. */
@Composable
internal fun DeleteDialog(
    profile: ProfileDetails,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val consequences =
        buildList {
            add(stringResource(R.string.delete_text))
            if (profile.connections.isNotEmpty()) add(stringResource(R.string.delete_text_connections))
            if (profile.isDefault) add(stringResource(R.string.delete_text_default))
        }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.delete_title, profile.name)) },
        text = { Text(consequences.joinToString("\n\n")) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(stringResource(R.string.delete)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/**
 * Picks what else gets this profile. [onAllowBluetooth] and [onTurnOnBluetooth] are for what keeps the paired devices from
 * being read, and null if that is not it.
 */
@Composable
internal fun ConnectionDialog(
    choices: List<ConnectionChoice>,
    onAllowBluetooth: (() -> Unit)?,
    onTurnOnBluetooth: (() -> Unit)?,
    onDismiss: () -> Unit,
    onChoose: (ConnectionChoice) -> Unit,
) {
    val resources = LocalResources.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.add_connection)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                RowGroup {
                    choices.forEach { choice ->
                        row { shapes ->
                            ActionRow(
                                title = choice.connection.title(resources),
                                onClick = { onChoose(choice) },
                                shapes = shapes,
                                text = choice.takenFrom?.let { stringResource(R.string.connection_taken, it) },
                                icon = choice.connection.outputKind.icon,
                            )
                        }
                    }
                    if (onAllowBluetooth != null) {
                        row { shapes ->
                            ActionRow(
                                title = stringResource(R.string.show_bluetooth),
                                onClick = onAllowBluetooth,
                                shapes = shapes,
                                text = stringResource(R.string.show_bluetooth_text),
                                icon = R.drawable.ic_output_bluetooth,
                            )
                        }
                    }
                    if (onTurnOnBluetooth != null) {
                        row { shapes ->
                            ActionRow(
                                title = stringResource(R.string.turn_on_bluetooth),
                                onClick = onTurnOnBluetooth,
                                shapes = shapes,
                                text = stringResource(R.string.turn_on_bluetooth_text),
                                icon = R.drawable.ic_output_bluetooth,
                            )
                        }
                    }
                }
                Text(stringResource(R.string.add_connection_car))
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
