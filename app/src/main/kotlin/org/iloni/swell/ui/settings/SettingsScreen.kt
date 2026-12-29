package org.iloni.swell.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import org.iloni.swell.R
import org.iloni.swell.data.Appearance
import org.iloni.swell.data.ThemeMode
import org.iloni.swell.diagnostics.AppInfo
import org.iloni.swell.diagnostics.BatteryUse
import org.iloni.swell.diagnostics.Conflict
import org.iloni.swell.service.EnhancedDetection
import org.iloni.swell.ui.ActionRow
import org.iloni.swell.ui.Destination
import org.iloni.swell.ui.PageScaffold
import org.iloni.swell.ui.RowGroup
import org.iloni.swell.ui.ScrollingColumn
import org.iloni.swell.ui.SwitchRow
import org.iloni.swell.ui.SystemScreens
import org.iloni.swell.ui.banners.ConflictBanner
import org.iloni.swell.ui.banners.MainSwitch
import org.iloni.swell.ui.banners.text
import org.iloni.swell.ui.updates.summary
import org.iloni.swell.updates.UpdateState

/** What Settings shows. */
@Immutable
data class SettingsState(
    val main: MainSwitch,
    /** Whether the active profile is Bypass, or acts like it. */
    val isBypassed: Boolean = false,
    val conflicts: List<Conflict> = emptyList(),
    val battery: BatteryUse = BatteryUse.Unrestricted,
    val showsNotifications: Boolean = true,
    val appearance: Appearance = Appearance(),
    val legacyMode: Boolean = false,
    val detection: EnhancedDetection = EnhancedDetection.Waiting,
    val isSpectrumNormalized: Boolean = false,
    val canReadBluetooth: Boolean = true,
    val update: UpdateState = UpdateState.Idle,
)

/** What Settings can ask for. */
@Immutable
data class SettingsActions(
    val onMain: (isOn: Boolean) -> Unit,
    val onDismiss: (Conflict) -> Unit,
    val onThemeMode: (ThemeMode) -> Unit,
    val onDynamicColor: (isOn: Boolean) -> Unit,
    val onLegacyMode: (isOn: Boolean) -> Unit,
    val onSpectrumNormalized: (isOn: Boolean) -> Unit,
    val onAllowBluetooth: () -> Unit,
    val onSaveBackup: () -> Unit,
    val onImport: () -> Unit,
    val onOpenDetection: () -> Unit,
    val onOpenUpdates: () -> Unit,
    val onOpenDiagnostics: () -> Unit,
)

@Composable
fun SettingsScreen(
    state: SettingsState,
    actions: SettingsActions,
    screens: SystemScreens,
    appInfo: AppInfo,
    modifier: Modifier = Modifier,
) = PageScaffold(stringResource(Destination.Settings.label), modifier) { insets ->
    SettingsColumn(insets) {
        MainSwitchGroup(state, actions, screens)
        state.conflicts.forEach { conflict ->
            ConflictBanner(conflict, state.battery, screens, onDismiss = { actions.onDismiss(conflict) })
        }
        Players(state, actions)
        if (!state.canReadBluetooth) {
            RowGroup(title = stringResource(R.string.connections_group)) {
                row { shapes ->
                    ActionRow(
                        title = stringResource(R.string.nearby_title),
                        onClick = actions.onAllowBluetooth,
                        shapes = shapes,
                        text = stringResource(R.string.nearby_text),
                    )
                }
            }
        }
        ThemeGroup(state.appearance, actions)
        ColorsGroup(state.appearance, actions)
        RowGroup(title = stringResource(R.string.spectrum_group)) {
            row { shapes ->
                SwitchRow(
                    title = stringResource(R.string.spectrum_fill),
                    isOn = state.isSpectrumNormalized,
                    onChange = actions.onSpectrumNormalized,
                    shapes = shapes,
                    text =
                        stringResource(
                            if (state.isSpectrumNormalized) R.string.spectrum_fill_on else R.string.spectrum_fill_off,
                        ),
                )
            }
        }
        RowGroup(title = stringResource(R.string.backup_group)) {
            row { shapes ->
                ActionRow(
                    title = stringResource(R.string.backup_save),
                    onClick = actions.onSaveBackup,
                    shapes = shapes,
                    text = stringResource(R.string.backup_save_text),
                )
            }
            row { shapes ->
                ActionRow(
                    title = stringResource(R.string.backup_restore),
                    onClick = actions.onImport,
                    shapes = shapes,
                    text = stringResource(R.string.backup_restore_text),
                )
            }
        }
        RowGroup(title = stringResource(R.string.help_group)) {
            row { shapes ->
                ActionRow(
                    title = stringResource(R.string.updates),
                    onClick = actions.onOpenUpdates,
                    shapes = shapes,
                    text = state.update.summary(),
                    isLink = true,
                )
            }
            row { shapes ->
                ActionRow(
                    title = stringResource(R.string.diagnostics),
                    onClick = actions.onOpenDiagnostics,
                    shapes = shapes,
                    text = stringResource(R.string.diagnostics_text),
                    isLink = true,
                )
            }
        }
        Text(
            text = stringResource(R.string.version, appInfo.versionName, appInfo.versionCode),
            modifier = Modifier.padding(horizontal = 16.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

/** One column that scrolls, no wider than is good to read. */
@Composable
internal fun SettingsColumn(
    insets: PaddingValues,
    content: @Composable ColumnScope.() -> Unit,
) = ScrollingColumn(
    insets = insets,
    modifier = Modifier.fillMaxSize(),
    horizontalAlignment = Alignment.CenterHorizontally,
) {
    Column(
        modifier = Modifier.widthIn(max = WIDEST),
        verticalArrangement = Arrangement.spacedBy(24.dp),
        content = content,
    )
}

private val WIDEST = 640.dp

/** The switch itself, and what the service needs from Android to keep running. */
@Composable
private fun MainSwitchGroup(
    state: SettingsState,
    actions: SettingsActions,
    screens: SystemScreens,
) = RowGroup {
    row { shapes ->
        val failure = state.main.failure
        SwitchRow(
            title = stringResource(R.string.processing),
            isOn = state.main.isOn,
            onChange = actions.onMain,
            shapes = shapes,
            text =
                stringResource(
                    when {
                        !state.main.isOn -> R.string.processing_off_text
                        failure != null -> failure.text
                        state.isBypassed -> R.string.processing_bypassed
                        else -> R.string.processing_on
                    },
                ),
        )
    }
    if (state.main.failure != null) {
        row { shapes -> ActionRow(stringResource(R.string.try_again), { actions.onMain(true) }, shapes) }
    }
    if (state.main.isOn && !state.showsNotifications) {
        row { shapes ->
            ActionRow(
                title = stringResource(R.string.notifications_off),
                onClick = screens::openNotifications,
                shapes = shapes,
                text = stringResource(R.string.notifications_off_text),
                isLink = true,
            )
        }
    }
    // Stays after its banner is dismissed, as it is what decides whether the service comes back by itself.
    row { shapes ->
        ActionRow(
            title = stringResource(R.string.battery_row),
            onClick = {
                if (state.battery == BatteryUse.Unrestricted) {
                    screens.openAppInfo()
                } else {
                    screens.openBattery(state.battery)
                }
            },
            shapes = shapes,
            text =
                stringResource(
                    when (state.battery) {
                        BatteryUse.Unrestricted -> R.string.battery_unrestricted
                        BatteryUse.Optimized -> R.string.battery_optimized
                        BatteryUse.Restricted -> R.string.battery_restricted
                    },
                ),
            isLink = true,
        )
    }
}

@Composable
private fun Players(
    state: SettingsState,
    actions: SettingsActions,
) = RowGroup(title = stringResource(R.string.players_group)) {
    row { shapes ->
        ActionRow(
            title = stringResource(R.string.detection),
            onClick = actions.onOpenDetection,
            shapes = shapes,
            text = if (state.legacyMode) stringResource(R.string.detection_legacy) else state.detection.text(),
            isLink = true,
        )
    }
    row { shapes ->
        SwitchRow(
            title = stringResource(R.string.legacy_mode),
            isOn = state.legacyMode,
            onChange = actions.onLegacyMode,
            shapes = shapes,
            text = stringResource(R.string.legacy_mode_text),
        )
    }
}

/** What enhanced detection is doing, in a line. */
@Composable
internal fun EnhancedDetection.text(): String =
    when (this) {
        is EnhancedDetection.Unavailable -> {
            stringResource(if (missing.size == 1) R.string.detection_half_set_up else R.string.detection_not_set_up)
        }

        EnhancedDetection.Waiting -> {
            stringResource(R.string.detection_waiting)
        }

        is EnhancedDetection.Working -> {
            if (sessions.isEmpty()) {
                stringResource(R.string.detection_working_none)
            } else {
                pluralStringResource(R.plurals.detection_working, sessions.size, sessions.size)
            }
        }

        is EnhancedDetection.Failing -> {
            stringResource(
                when (problem) {
                    EnhancedDetection.Problem.NOT_READ -> R.string.detection_not_read
                    EnhancedDetection.Problem.NOT_UNDERSTOOD -> R.string.detection_not_understood
                },
            )
        }
    }

@Composable
private fun ThemeGroup(
    appearance: Appearance,
    actions: SettingsActions,
) = RowGroup(modifier = Modifier.selectableGroup(), title = stringResource(R.string.theme_group)) {
    ThemeMode.entries.forEach { mode ->
        row { shapes ->
            ChoiceRow(
                title =
                    stringResource(
                        when (mode) {
                            ThemeMode.System -> R.string.theme_system
                            ThemeMode.Light -> R.string.theme_light
                            ThemeMode.Dark -> R.string.theme_dark
                        },
                    ),
                isChosen = mode == appearance.themeMode,
                onClick = { actions.onThemeMode(mode) },
                shapes = shapes,
            )
        }
    }
}

@Composable
private fun ColorsGroup(
    appearance: Appearance,
    actions: SettingsActions,
) = RowGroup(modifier = Modifier.selectableGroup(), title = stringResource(R.string.colors_group)) {
    row { shapes ->
        ChoiceRow(
            title = stringResource(R.string.colors_material_you),
            isChosen = appearance.useDynamicColor,
            onClick = { actions.onDynamicColor(true) },
            shapes = shapes,
            text = stringResource(R.string.colors_material_you_text),
        )
    }
    row { shapes ->
        ChoiceRow(
            title = stringResource(R.string.colors_swell),
            isChosen = !appearance.useDynamicColor,
            onClick = { actions.onDynamicColor(false) },
            shapes = shapes,
            text = stringResource(R.string.colors_swell_text),
        )
    }
}

/** One of several, of which one is always chosen. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ChoiceRow(
    title: String,
    isChosen: Boolean,
    onClick: () -> Unit,
    shapes: ListItemShapes,
    text: String? = null,
) = SegmentedListItem(
    selected = isChosen,
    onClick = onClick,
    shapes = shapes,
    colors = ListItemDefaults.segmentedColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    supportingContent = text?.let { { Text(it) } },
    trailingContent = { if (isChosen) Icon(painterResource(R.drawable.ic_check), contentDescription = null) },
) {
    Text(title)
}
