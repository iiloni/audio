package org.iloni.swell.ui.backup

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import org.iloni.swell.R
import org.iloni.swell.data.ImportChoices
import org.iloni.swell.data.ImportPreview
import org.iloni.swell.ui.profiles.title

/**
 * What an import will do, before it does. It replaces nothing of the user's unless they tick that here, and it asks only
 * about what the file has.
 */
@Composable
fun ImportDialog(
    preview: ImportPreview,
    onDismiss: () -> Unit,
    onImport: (ImportChoices) -> Unit,
) {
    var replaceProfiles by rememberSaveable { mutableStateOf(false) }
    var replaceBindings by rememberSaveable { mutableStateOf(false) }
    var replaceSettings by rememberSaveable { mutableStateOf(false) }
    var replaceSharedEq by rememberSaveable { mutableStateOf(false) }
    val resources = LocalResources.current
    val backup = preview.backup
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.import_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                val profiles = backup.profiles.size
                val bindings = backup.bindings.size
                Text(
                    listOfNotNull(
                        pluralStringResource(R.plurals.import_profiles, profiles, profiles),
                        pluralStringResource(R.plurals.import_bindings, bindings, bindings).takeIf { bindings > 0 },
                        // Also where there is nothing to choose, as it is for all profiles.
                        stringResource(R.string.shared_eq_title).takeIf { backup.sharedEq?.isFlat == false },
                    ).joinToString("\n"),
                )
                if (preview.conflictingProfiles.isNotEmpty()) {
                    Choice(
                        title = stringResource(R.string.import_replace_profiles),
                        text =
                            stringResource(
                                if (replaceProfiles) {
                                    R.string.import_replace_profiles_on
                                } else {
                                    R.string.import_replace_profiles_off
                                },
                                preview.conflictingProfiles.joinToString(),
                            ),
                        isOn = replaceProfiles,
                        onChange = { replaceProfiles = it },
                    )
                }
                if (preview.hasOtherSharedEq) {
                    Choice(
                        title = stringResource(R.string.import_replace_shared_eq),
                        text =
                            stringResource(
                                if (replaceSharedEq) {
                                    R.string.import_replace_shared_eq_on
                                } else {
                                    R.string.import_replace_shared_eq_off
                                },
                            ),
                        isOn = replaceSharedEq,
                        onChange = { replaceSharedEq = it },
                    )
                }
                if (preview.conflictingBindings.isNotEmpty()) {
                    Choice(
                        title = stringResource(R.string.import_replace_bindings),
                        text =
                            stringResource(
                                if (replaceBindings) {
                                    R.string.import_replace_bindings_on
                                } else {
                                    R.string.import_replace_bindings_off
                                },
                                preview.conflictingBindings.joinToString { it.title(resources) },
                            ),
                        isOn = replaceBindings,
                        onChange = { replaceBindings = it },
                    )
                }
                if (backup.settings != null) {
                    Choice(
                        title = stringResource(R.string.import_replace_settings),
                        text = stringResource(R.string.import_replace_settings_text),
                        isOn = replaceSettings,
                        onChange = { replaceSettings = it },
                    )
                }
                val unpaired = preview.unpaired
                if (!unpaired.isNullOrEmpty()) {
                    Text(stringResource(R.string.import_unpaired, unpaired.joinToString { it.title(resources) }))
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onImport(ImportChoices(replaceProfiles, replaceBindings, replaceSettings, replaceSharedEq))
                },
            ) {
                Text(stringResource(R.string.import_action))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun Choice(
    title: String,
    text: String,
    isOn: Boolean,
    onChange: (Boolean) -> Unit,
) = Row(
    modifier =
        Modifier
            .fillMaxWidth()
            .toggleable(value = isOn, role = Role.Checkbox, onValueChange = onChange)
            .heightIn(min = 48.dp),
    horizontalArrangement = Arrangement.spacedBy(12.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Checkbox(checked = isOn, onCheckedChange = null)
    Column {
        Text(title, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyLarge)
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}
