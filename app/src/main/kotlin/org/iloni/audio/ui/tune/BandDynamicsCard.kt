package org.iloni.audio.ui.tune

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import org.iloni.audio.R
import org.iloni.audio.dsp.BandDynamicsSettings
import org.iloni.audio.dsp.DynamicsPreset
import org.iloni.audio.dsp.DynamicsRange
import org.iloni.audio.dsp.HeadroomSettings
import org.iloni.audio.dsp.RangeDynamics
import org.iloni.audio.dsp.overshootDb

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

    // By index, as a range has nothing else that stays the same. Kept here, where ranges come and go.
    var advanced by rememberSaveable { mutableStateOf(emptySet<Int>()) }

    fun changed(change: (BandDynamicsSettings) -> BandDynamicsSettings) =
        actions.onChange { it.copy(bandDynamics = change(it.bandDynamics)) }

    ModuleCard(
        title = stringResource(R.string.dynamics_title),
        state =
            when {
                !settings.isOn -> stringResource(R.string.module_off)
                count == 0 -> stringResource(R.string.dynamics_no_ranges)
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
            settings.ranges.forEachIndexed { index, range ->
                RangeEditor(
                    index = index,
                    range = range,
                    warning = rangeWarning(state, index),
                    enabled = isEnabled,
                    isRemovable = !fold.isBypassed,
                    isAdvancedShown = index in advanced,
                    onAdvancedChange = { isShown -> advanced = if (isShown) advanced + index else advanced - index },
                    onChange = ::changed,
                    onDone = actions.onDone,
                    onRemove = {
                        advanced = (advanced - index).mapTo(mutableSetOf()) { if (it > index) it - 1 else it }
                        changed { it.without(index) }
                        actions.onDone()
                    },
                )
            }
            val withNew = settings.withNewRange(state.limits)
            // In a box, as it would be as wide as the card otherwise.
            Box(Modifier.wholeLine()) {
                FilledTonalButton(
                    onClick = {
                        val at = withNew?.ranges?.indexOfFirst { it !in settings.ranges } ?: 0
                        advanced = advanced.mapTo(mutableSetOf()) { if (it >= at) it + 1 else it }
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
    if (range.dynamics.postGainDb <= 0) return null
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

@Composable
private fun RangeEditor(
    index: Int,
    range: DynamicsRange,
    warning: String?,
    enabled: Boolean,
    /** Also while the module is off, but not in Bypass. */
    isRemovable: Boolean,
    isAdvancedShown: Boolean,
    onAdvancedChange: (Boolean) -> Unit,
    onChange: ((BandDynamicsSettings) -> BandDynamicsSettings) -> Unit,
    onDone: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val number = index + 1

    @Composable
    fun name(
        @StringRes label: Int,
    ) = stringResource(R.string.range_field, number, stringResource(label))

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(R.string.range_title, number),
                    modifier = Modifier.weight(1f).semantics { heading() },
                    style = MaterialTheme.typography.titleSmall,
                )
                IconButton(onClick = onRemove, enabled = isRemovable) {
                    Icon(painterResource(R.drawable.ic_close), stringResource(R.string.range_remove, number))
                }
            }
            steady(warning)?.let { Notice(it) }
            Choices(
                options = DynamicsPreset.entries,
                selected = range.dynamics.preset,
                label = { stringResource(it.label) },
                enabled = enabled,
                onSelect = { preset ->
                    onChange { settings -> settings.withDynamics(index) { it.withPreset(preset) } }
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
                onChange = { new -> onChange { settings -> settings.withDynamics(index) { it.change(new) } } },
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
                    onChange = { hz -> onChange { it.withLow(index, hz) } },
                    onDone = onDone,
                    description = name(R.string.range_low),
                    enabled = enabled,
                )
                ValueSlider(
                    label = stringResource(R.string.range_high),
                    value = range.highHz,
                    spec = ValueSpec.Edge,
                    onChange = { hz -> onChange { it.withHigh(index, hz) } },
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
