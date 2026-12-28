package org.iloni.audio.ui.profiles

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.iloni.audio.R

/** Switches the profile in one tap, and offers what an output that isn't recognized needs. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileSwitcherSheet(
    state: ProfileSwitcherState,
    actions: ProfileSwitcherActions,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))
    val scope = rememberCoroutineScope()
    ModalBottomSheet(onDismissRequest = onDismissRequest, modifier = modifier, sheetState = sheetState) {
        ProfileSwitcher(
            state = state,
            actions = actions,
            onDone = {
                scope.launch { sheetState.hide() }.invokeOnCompletion { if (!sheetState.isVisible) onDismissRequest() }
            },
        )
    }
}

/** The sheet's content. [onDone] follows every choice that leaves nothing more to do here. */
@Composable
internal fun ProfileSwitcher(
    state: ProfileSwitcherState,
    actions: ProfileSwitcherActions,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val newOutput = state.newOutput
    // Starts over with another output, so that a tap can never bind one that has just connected.
    var isBinding by rememberSaveable(newOutput?.id) { mutableStateOf(false) }
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (newOutput != null && isBinding) {
            Title(stringResource(R.string.bind_title, newOutput.name))
            ProfileList(state.profiles) { profile, index ->
                ProfileRow(profile, index, state.profiles.size, onClick = {
                    actions.onBindOutput(newOutput.id, profile.id)
                    onDone()
                })
            }
            TextButton(onClick = { isBinding = false }, modifier = Modifier.align(Alignment.End)) {
                Text(stringResource(R.string.cancel))
            }
        } else {
            Title(
                text = stringResource(R.string.switcher_title),
                supportingText = stringResource(R.string.switcher_output, state.outputName()),
            )
            if (newOutput != null) {
                NewOutputCard(
                    output = newOutput,
                    canBind = state.profiles.isNotEmpty(),
                    onBind = { isBinding = true },
                    onCreateProfile = {
                        actions.onCreateProfile(newOutput.id)
                        onDone()
                    },
                )
            }
            state.hint?.let { HintCard(it, onAllowBluetooth = actions.onAllowBluetooth) }
            AutoSwitchRow(
                isOn = state.isAutoSwitchOn,
                onChange = actions.onAutoSwitchChange,
                enabled = state.profiles.isNotEmpty(),
            )
            if (state.profiles.isEmpty()) {
                Text(
                    text = stringResource(R.string.switcher_empty),
                    modifier = Modifier.padding(horizontal = 16.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyLarge,
                )
            } else {
                ProfileList(state.profiles, Modifier.selectableGroup()) { profile, index ->
                    SelectableProfileRow(
                        profile = profile,
                        index = index,
                        count = state.profiles.size,
                        isActive = profile.id == state.activeProfileId,
                        onClick = {
                            actions.onSelectProfile(profile.id)
                            onDone()
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun Title(
    text: String,
    supportingText: String? = null,
) {
    Column(modifier = Modifier.padding(horizontal = 16.dp)) {
        Text(text, modifier = Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
        if (supportingText != null) {
            Text(
                text = supportingText,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
private fun NewOutputCard(
    output: OutputItem,
    canBind: Boolean,
    onBind: () -> Unit,
    onCreateProfile: () -> Unit,
) {
    Card(
        colors =
            CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
            ),
        shape = MaterialTheme.shapes.large,
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = stringResource(R.string.new_output_title, output.name),
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                text =
                    stringResource(if (canBind) R.string.new_output_text else R.string.new_output_text_no_profiles),
                style = MaterialTheme.typography.bodyMedium,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (canBind) {
                    Button(onClick = onBind) { Text(stringResource(R.string.bind_output)) }
                }
                // The default outline is lost on this container.
                val color = MaterialTheme.colorScheme.onTertiaryContainer
                OutlinedButton(
                    onClick = onCreateProfile,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = color),
                    border = BorderStroke(1.dp, color),
                ) {
                    Text(stringResource(R.string.create_profile))
                }
            }
        }
    }
}

/** What would help to recognize the output. */
@Composable
private fun HintCard(
    hint: OutputHint,
    onAllowBluetooth: () -> Unit,
) {
    Card(shape = MaterialTheme.shapes.large) {
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(hint.title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(hint.text), style = MaterialTheme.typography.bodyMedium)
            if (hint.asksForBluetooth) {
                Button(onClick = onAllowBluetooth) { Text(stringResource(R.string.allow_bluetooth)) }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun AutoSwitchRow(
    isOn: Boolean,
    onChange: (Boolean) -> Unit,
    enabled: Boolean,
) {
    val explanation =
        when {
            !enabled -> R.string.auto_switch_unavailable
            isOn -> R.string.auto_switch_on
            else -> R.string.auto_switch_off
        }
    SegmentedListItem(
        checked = isOn,
        onCheckedChange = onChange,
        shapes = ListItemDefaults.segmentedShapes(index = 0, count = 1),
        enabled = enabled,
        verticalAlignment = Alignment.CenterVertically,
        // The switch shows the state. In a selected row's color it would look like the active profile.
        colors =
            ListItemDefaults.segmentedColors(
                selectedContainerColor = MaterialTheme.colorScheme.surface,
                selectedContentColor = MaterialTheme.colorScheme.onSurface,
                selectedSupportingContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            ),
        supportingContent = { Text(stringResource(explanation)) },
        // The row is the control.
        trailingContent = { Switch(checked = isOn, onCheckedChange = null, enabled = enabled) },
    ) {
        Text(stringResource(R.string.auto_switch))
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ProfileList(
    profiles: List<ProfileItem>,
    modifier: Modifier = Modifier,
    row: @Composable ColumnScope.(profile: ProfileItem, index: Int) -> Unit,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
        profiles.forEachIndexed { index, profile -> row(profile, index) }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SelectableProfileRow(
    profile: ProfileItem,
    index: Int,
    count: Int,
    isActive: Boolean,
    onClick: () -> Unit,
) {
    SegmentedListItem(
        selected = isActive,
        onClick = onClick,
        shapes = ListItemDefaults.segmentedShapes(index, count),
        trailingContent = {
            if (isActive) Icon(painterResource(R.drawable.ic_check), contentDescription = null)
        },
    ) {
        Text(profile.name)
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ProfileRow(
    profile: ProfileItem,
    index: Int,
    count: Int,
    onClick: () -> Unit,
) {
    SegmentedListItem(onClick = onClick, shapes = ListItemDefaults.segmentedShapes(index, count)) {
        Text(profile.name)
    }
}
