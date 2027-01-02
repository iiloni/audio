package org.iloni.swell.ui.tune

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.iloni.swell.R
import org.iloni.swell.dsp.BandDynamicsSettings
import org.iloni.swell.dsp.DynamicsPreset
import org.iloni.swell.dsp.DynamicsRange
import org.iloni.swell.dsp.HeadroomSettings
import org.iloni.swell.dsp.RangeDynamics
import org.iloni.swell.dsp.overshootDb
import org.iloni.swell.ui.NameDialog
import org.iloni.swell.ui.WrappingRow

@Composable
fun BandDynamicsCard(
    state: TuneState.Editable,
    actions: TuneActions,
    fold: Fold,
    modifier: Modifier = Modifier,
) {
    val settings = state.settings.bandDynamics
    val count = settings.ranges.size
    val isAvailable = state.limits.mbcBands > 0
    // In the list, what is wrong in a range has to show from outside.
    val risky = settings.ranges.indices.firstNotNullOfOrNull { rangeWarning(state, it) }
    val general =
        when {
            !isAvailable -> stringResource(R.string.dynamics_unavailable)
            state.plan.omittedRanges > 0 -> omittedWarning(state.plan.omittedRanges)
            else -> null
        }
    val isEnabled = settings.isOn && !fold.isBypassed

    // By number, which stays with a range. A single one is open: there is nothing to choose from.
    var open by rememberSaveable { mutableStateOf(setOfNotNull(settings.ranges.singleOrNull()?.number)) }
    var advanced by rememberSaveable { mutableStateOf(emptySet<Int>()) }

    fun changed(change: (BandDynamicsSettings) -> BandDynamicsSettings) =
        actions.onChange { it.copy(bandDynamics = change(it.bandDynamics)) }

    val countOn = settings.ranges.count { it.isOn }

    ModuleCard(
        title = stringResource(R.string.dynamics_title),
        state =
            when {
                !settings.isOn -> stringResource(R.string.module_off)
                count == 0 -> stringResource(R.string.dynamics_no_ranges)
                countOn < count -> pluralStringResource(R.plurals.dynamics_ranges_on, count, countOn, count)
                else -> pluralStringResource(R.plurals.dynamics_ranges, count, count)
            },
        fold = fold,
        help = { BandDynamicsHelp() },
        modifier = modifier,
        switch =
            ModuleSwitch(settings.isOn) { on ->
                changed { it.copy(isOn = on) }
                actions.onDone()
            },
        warning = general,
        listWarning = risky.takeIf { general == null },
    ) {
        ControlColumns {
            // On its own, so that it has as many columns as the width allows: no range changes its column when another unfolds.
            ControlColumns(Modifier.wholeLine()) {
                settings.ranges.forEachIndexed { index, range ->
                    key(range.number) {
                        RangeEditor(
                            range = range,
                            settings = settings,
                            warning = rangeWarning(state, index),
                            isModuleOn = isEnabled,
                            isBypassed = fold.isBypassed,
                            isOpen = range.number in open,
                            onOpenChange = { open = open.with(range.number, it) },
                            isAdvancedShown = range.number in advanced,
                            onAdvancedChange = { advanced = advanced.with(range.number, it) },
                            onChange = ::changed,
                            onDone = actions.onDone,
                            onRemove = {
                                // The next one to be added can get its number.
                                open = open - range.number
                                advanced = advanced - range.number
                                changed { it.without(range.number) }
                                actions.onDone()
                            },
                        )
                    }
                }
            }
            val withNew = settings.withNewRange(state.limits)
            // In a box, as it would be as wide as the card otherwise.
            Box(Modifier.wholeLine()) {
                FilledTonalButton(
                    onClick = {
                        withNew?.ranges?.find { settings.range(it.number) == null }?.let { open = open + it.number }
                        changed { it.withNewRange(state.limits) ?: it }
                        actions.onDone()
                    },
                    enabled = isEnabled && withNew != null,
                ) {
                    Text(stringResource(R.string.range_add))
                }
            }
        }
    }
}

private fun Set<Int>.with(
    number: Int,
    isIn: Boolean,
) = if (isIn) this + number else this - number

@Composable
private fun BandDynamicsHelp() {
    HelpText(R.string.dynamics_help)
    HelpItem(R.string.range_presets, R.string.range_presets_help)
    HelpItem(R.string.range_edges, R.string.range_edges_help)
    HelpItem(R.string.threshold, R.string.threshold_help)
    HelpItem(R.string.ratio, R.string.ratio_help)
    HelpItem(R.string.attack, R.string.attack_help)
    HelpItem(R.string.release, R.string.release_help)
    HelpItem(R.string.knee, R.string.knee_help)
    HelpItem(R.string.pre_gain, R.string.pre_gain_help)
    HelpItem(R.string.post_gain, R.string.range_post_gain_help)
    HelpItem(R.string.range_move, R.string.range_move_help)
}

@Composable
private fun omittedWarning(count: Int) = pluralStringResource(R.plurals.dynamics_omitted, count, count)

@Composable
private fun rangeWarning(
    state: TuneState.Editable,
    index: Int,
): String? {
    val dynamics = state.settings.bandDynamics
    // The device has no room for the highest ones, which the card says.
    if (!dynamics.isOn || index >= dynamics.ranges.size - state.plan.omittedRanges) return null
    val range = dynamics.ranges[index]
    // Only what the range itself adds: that the headroom is too little for the curves is said in its card.
    if (!range.isOn || range.dynamics.postGainDb <= 0) return null
    val overshootDb = state.plan.overshootDb(range)
    if (overshootDb < LEAST_OVERSHOOT_DB) return null
    val canRaiseMargin =
        state.settings.headroom.isAutomatic &&
            state.settings.headroom.safetyMarginDb < HeadroomSettings.SAFETY_MARGIN_RANGE_DB.endInclusive
    return if (canRaiseMargin) {
        stringResource(R.string.range_can_clip, ValueUnit.Level.format(overshootDb))
    } else {
        stringResource(R.string.range_can_clip_most)
    }
}

/** What a range is called: its name, or "Range 2". */
@Composable
private fun DynamicsRange.title() = name ?: stringResource(R.string.range_title, number)

/** "60 Hz to 150 Hz". */
@Composable
internal fun DynamicsRange.edges() =
    stringResource(
        R.string.graph_range_value,
        ValueUnit.Frequency.format(lowHz),
        ValueUnit.Frequency.format(highHz),
    )

@Composable
private fun RangeEditor(
    range: DynamicsRange,
    settings: BandDynamicsSettings,
    warning: String?,
    isModuleOn: Boolean,
    isBypassed: Boolean,
    isOpen: Boolean,
    onOpenChange: (Boolean) -> Unit,
    isAdvancedShown: Boolean,
    onAdvancedChange: (Boolean) -> Unit,
    onChange: ((BandDynamicsSettings) -> BandDynamicsSettings) -> Unit,
    onDone: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val number = range.number
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
            RangeHeading(
                range = range,
                isOpen = isOpen,
                onOpenChange = onOpenChange,
                isSwitchEnabled = isModuleOn,
                onSwitch = { on ->
                    onChange { it.withRangeOn(number, on) }
                    onDone()
                },
            )
            steady(warning)?.let { Notice(it, Modifier.padding(vertical = 4.dp)) }
            AnimatedVisibility(visible = isOpen) {
                Column(
                    modifier = Modifier.padding(bottom = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    RangeControls(
                        range = range,
                        enabled = isModuleOn && range.isOn,
                        isAdvancedShown = isAdvancedShown,
                        onAdvancedChange = onAdvancedChange,
                        onChange = onChange,
                        onDone = onDone,
                    )
                    RangeActions(
                        range = range,
                        settings = settings,
                        canMove = isModuleOn && range.isOn,
                        // Also while the module is off, but not in Bypass.
                        canEdit = !isBypassed,
                        onChange = onChange,
                        onDone = onDone,
                        onRemove = onRemove,
                    )
                }
            }
        }
    }
}

/** What is always there of a range. A tap on it, but for its switch, shows or hides the controls. */
@Composable
private fun RangeHeading(
    range: DynamicsRange,
    isOpen: Boolean,
    onOpenChange: (Boolean) -> Unit,
    isSwitchEnabled: Boolean,
    onSwitch: (Boolean) -> Unit,
) {
    val title = range.title()
    val edges = range.edges()
    val turn by animateFloatAsState(if (isOpen) 180f else 0f, label = "arrow")
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier =
                Modifier
                    .weight(1f)
                    .clip(MaterialTheme.shapes.medium)
                    .clickable(
                        onClickLabel = stringResource(if (isOpen) R.string.range_close else R.string.range_open),
                        role = Role.Button,
                    ) { onOpenChange(!isOpen) }
                    .heightIn(min = 56.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_expand),
                contentDescription = null,
                modifier = Modifier.graphicsLayer { rotationZ = turn },
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Column(Modifier.padding(vertical = 6.dp)) {
                Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall)
                Text(
                    text = if (range.isOn) edges else stringResource(R.string.range_state_off, edges),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    overflow = TextOverflow.Ellipsis,
                    // Another line would move a slider that is being dragged, and the controls show the same.
                    maxLines = if (isOpen) 1 else Int.MAX_VALUE,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        Switch(
            checked = range.isOn,
            onCheckedChange = onSwitch,
            modifier = Modifier.semantics { contentDescription = title },
            enabled = isSwitchEnabled,
        )
    }
}

/** What is done with a range as a whole. Moving is only offered where there is another range to go past. */
@Composable
private fun RangeActions(
    range: DynamicsRange,
    settings: BandDynamicsSettings,
    canMove: Boolean,
    canEdit: Boolean,
    onChange: ((BandDynamicsSettings) -> BandDynamicsSettings) -> Unit,
    onDone: () -> Unit,
    onRemove: () -> Unit,
) {
    val number = range.number
    val title = range.title()
    var isNaming by rememberSaveable { mutableStateOf(false) }

    @Composable
    fun Action(
        @StringRes label: Int,
        enabled: Boolean,
        onClick: () -> Unit,
    ) {
        val description = stringResource(R.string.range_field, title, stringResource(label))
        AssistChip(
            onClick = onClick,
            label = { Text(stringResource(label)) },
            modifier = Modifier.semantics { contentDescription = description },
            enabled = enabled,
        )
    }

    @Composable
    fun Move(
        @StringRes label: Int,
        isUp: Boolean,
    ) = Action(label, enabled = canMove && settings.movedPast(number, isUp) != null) {
        onChange { it.movedPast(number, isUp) ?: it }
        onDone()
    }
    WrappingRow {
        Action(R.string.rename, canEdit) { isNaming = true }
        if (settings.ranges.size > 1) {
            Move(R.string.range_move_lower, isUp = false)
            Move(R.string.range_move_higher, isUp = true)
        }
        Action(R.string.range_remove, canEdit, onRemove)
    }
    if (isNaming) {
        NameDialog(
            title = stringResource(R.string.range_rename_title),
            confirm = stringResource(R.string.rename),
            initial = range.name.orEmpty(),
            maxLength = DynamicsRange.MAX_NAME_LENGTH,
            onDismiss = { isNaming = false },
            onConfirm = { name ->
                isNaming = false
                onChange { it.withName(number, name.ifEmpty { null }) }
                onDone()
            },
            withoutName = stringResource(R.string.range_title, number),
        )
    }
}

@Composable
private fun RangeControls(
    range: DynamicsRange,
    enabled: Boolean,
    isAdvancedShown: Boolean,
    onAdvancedChange: (Boolean) -> Unit,
    onChange: ((BandDynamicsSettings) -> BandDynamicsSettings) -> Unit,
    onDone: () -> Unit,
) {
    val number = range.number
    val title = range.title()

    @Composable
    fun name(
        @StringRes label: Int,
    ) = stringResource(R.string.range_field, title, stringResource(label))

    Choices(
        options = DynamicsPreset.entries,
        selected = range.dynamics.preset,
        label = { stringResource(it.label) },
        enabled = enabled,
        onSelect = { preset ->
            onChange { settings -> settings.withDynamics(number) { it.withPreset(preset) } }
            onDone()
        },
    )

    @Composable
    fun DynamicsSlider(
        @StringRes label: Int,
        value: Float,
        spec: ValueSpec,
        change: RangeDynamics.(Float) -> RangeDynamics,
    ) = ValueSlider(
        label = stringResource(label),
        value = value,
        spec = spec,
        onChange = { new -> onChange { settings -> settings.withDynamics(number) { it.change(new) } } },
        onDone = onDone,
        description = name(label),
        enabled = enabled,
    )

    val dynamics = range.dynamics
    // As a single range on a wide card has the width of several.
    ControlColumns(spacing = 4.dp) {
        ValueSlider(
            label = stringResource(R.string.range_low),
            value = range.lowHz,
            spec = ValueSpec.Edge,
            onChange = { hz -> onChange { it.withLow(number, hz) } },
            onDone = onDone,
            description = name(R.string.range_low),
            enabled = enabled,
        )
        ValueSlider(
            label = stringResource(R.string.range_high),
            value = range.highHz,
            spec = ValueSpec.Edge,
            onChange = { hz -> onChange { it.withHigh(number, hz) } },
            onDone = onDone,
            description = name(R.string.range_high),
            enabled = enabled,
        )
        DynamicsSlider(R.string.threshold, dynamics.thresholdDb, ValueSpec.Threshold) {
            copy(thresholdDb = it)
        }
    }
    TextButton(onClick = { onAdvancedChange(!isAdvancedShown) }) {
        Text(stringResource(if (isAdvancedShown) R.string.advanced_hide else R.string.advanced_show))
    }
    AnimatedVisibility(visible = isAdvancedShown) {
        ControlColumns(spacing = 4.dp) {
            DynamicsSlider(R.string.ratio, dynamics.ratio, ValueSpec.Ratio) {
                copy(ratio = it)
            }
            DynamicsSlider(R.string.attack, dynamics.attackMs, ValueSpec.Attack) {
                copy(attackMs = it)
            }
            DynamicsSlider(R.string.release, dynamics.releaseMs, ValueSpec.Release) {
                copy(releaseMs = it)
            }
            DynamicsSlider(R.string.knee, dynamics.kneeDb, ValueSpec.Knee) {
                copy(kneeDb = it)
            }
            DynamicsSlider(R.string.pre_gain, dynamics.preGainDb, ValueSpec.RangeGain) {
                copy(preGainDb = it)
            }
            DynamicsSlider(R.string.post_gain, dynamics.postGainDb, ValueSpec.RangeGain) {
                copy(postGainDb = it)
            }
        }
    }
}

@get:StringRes
private val DynamicsPreset.label: Int
    get() =
        when (this) {
            DynamicsPreset.HARD_LIMITER -> R.string.range_preset_hard
            DynamicsPreset.SOFT_LIMITER -> R.string.range_preset_soft
            DynamicsPreset.BASS_PUNCH -> R.string.range_preset_punch
            DynamicsPreset.BASS_RUMBLE -> R.string.range_preset_rumble
        }

/** Less than this is not worth a warning. */
private const val LEAST_OVERSHOOT_DB = 0.1f
