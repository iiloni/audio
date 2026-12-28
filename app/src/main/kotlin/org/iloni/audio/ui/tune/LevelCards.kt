package org.iloni.audio.ui.tune

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import org.iloni.audio.R
import org.iloni.audio.dsp.ChannelBalance
import org.iloni.audio.dsp.HeadroomPlan
import org.iloni.audio.dsp.HeadroomSettings
import org.iloni.audio.dsp.LimiterSettings

@Composable
fun LimiterCard(
    settings: LimiterSettings,
    actions: TuneActions,
    fold: Fold,
    modifier: Modifier = Modifier,
) {
    fun changed(change: (LimiterSettings) -> LimiterSettings) =
        actions.onChange { it.copy(limiter = change(it.limiter)) }

    @Composable
    fun LimiterSlider(
        @StringRes label: Int,
        @StringRes text: Int,
        value: Float,
        spec: ValueSpec,
        change: LimiterSettings.(Float) -> LimiterSettings,
    ) = ValueSlider(
        label = stringResource(label),
        value = value,
        spec = spec,
        onChange = { new -> changed { it.change(new) } },
        onDone = actions.onDone,
        supportingText = stringResource(text),
        enabled = settings.isOn,
    )

    ModuleCard(
        title = stringResource(R.string.limiter_title),
        summary =
            if (fold.isOpen || !settings.isOn) {
                stringResource(R.string.limiter_summary)
            } else {
                stringResource(R.string.limiter_value, ValueUnit.Level.format(settings.thresholdDb))
            },
        fold = fold,
        modifier = modifier,
        switch =
            ModuleSwitch(settings.isOn) { on ->
                changed { it.copy(isOn = on) }
                actions.onDone()
            },
    ) {
        Text(
            text = stringResource(R.string.limiter_note),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
        LimiterSlider(R.string.threshold, R.string.threshold_text, settings.thresholdDb, ValueSpec.Threshold) {
            copy(thresholdDb = it)
        }
        LimiterSlider(R.string.ratio, R.string.ratio_text, settings.ratio, ValueSpec.Ratio) { copy(ratio = it) }
        LimiterSlider(R.string.attack, R.string.attack_text, settings.attackMs, ValueSpec.Attack) {
            copy(attackMs = it)
        }
        LimiterSlider(R.string.release, R.string.release_text, settings.releaseMs, ValueSpec.Release) {
            copy(releaseMs = it)
        }
        LimiterSlider(
            R.string.post_gain,
            R.string.limiter_post_gain_text,
            settings.postGainDb,
            ValueSpec.RangeGain,
        ) {
            copy(postGainDb = it)
        }
    }
}

@Composable
fun HeadroomCard(
    settings: HeadroomSettings,
    plan: HeadroomPlan,
    actions: TuneActions,
    fold: Fold,
    modifier: Modifier = Modifier,
) {
    fun changed(change: (HeadroomSettings) -> HeadroomSettings) =
        actions.onChange { it.copy(headroom = change(it.headroom)) }

    ModuleCard(
        title = stringResource(R.string.headroom_title),
        summary = if (fold.isOpen) stringResource(R.string.headroom_summary) else ValueUnit.Level.format(plan.gainDb),
        fold = fold,
        modifier = modifier,
        warning =
            if (plan.isTooLittle) {
                stringResource(
                    R.string.headroom_too_little,
                    ValueUnit.Level.format(plan.maxPositiveGainDb),
                    ValueUnit.Level.format(-plan.maxPositiveGainDb),
                )
            } else {
                null
            },
    ) {
        AutomaticRow(settings.isAutomatic) { isAutomatic ->
            changed {
                // By hand it goes on from where it was, so that nothing suddenly gets louder.
                val gainDb = if (isAutomatic) it.manualGainDb else plan.gainDb
                it.copy(
                    isAutomatic = isAutomatic,
                    manualGainDb = gainDb.coerceIn(HeadroomSettings.MANUAL_GAIN_RANGE_DB),
                )
            }
            actions.onDone()
        }
        if (settings.isAutomatic) {
            ValueSlider(
                label = stringResource(R.string.headroom_margin),
                value = settings.safetyMarginDb,
                spec = ValueSpec.SafetyMargin,
                onChange = { marginDb -> changed { it.copy(safetyMarginDb = marginDb) } },
                onDone = actions.onDone,
                supportingText =
                    stringResource(
                        R.string.headroom_now,
                        ValueUnit.Level.format(plan.gainDb),
                        ValueUnit.Level.format(plan.maxPositiveGainDb),
                        ValueUnit.Level.format(settings.safetyMarginDb),
                    ),
            )
        } else {
            ValueSlider(
                label = stringResource(R.string.headroom_manual),
                value = settings.manualGainDb,
                spec = ValueSpec.ManualHeadroom,
                onChange = { gainDb -> changed { it.copy(manualGainDb = gainDb) } },
                onDone = actions.onDone,
                supportingText = stringResource(R.string.headroom_manual_text),
            )
        }
    }
}

@Composable
private fun AutomaticRow(
    isOn: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .toggleable(value = isOn, role = Role.Switch, onValueChange = onChange)
                .heightIn(min = 56.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(stringResource(R.string.headroom_automatic), style = MaterialTheme.typography.bodyLarge)
            Text(
                text = stringResource(R.string.headroom_automatic_text),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        // The row is the control.
        Switch(checked = isOn, onCheckedChange = null)
    }
}

@Composable
fun BalanceCard(
    settings: ChannelBalance,
    actions: TuneActions,
    fold: Fold,
    modifier: Modifier = Modifier,
) {
    fun changed(change: (ChannelBalance) -> ChannelBalance) = actions.onChange { it.copy(balance = change(it.balance)) }

    ModuleCard(
        title = stringResource(R.string.balance_title),
        summary =
            if (fold.isOpen || settings == ChannelBalance()) {
                stringResource(R.string.balance_summary)
            } else {
                stringResource(
                    R.string.balance_value,
                    ValueUnit.Level.format(settings.leftDb),
                    ValueUnit.Level.format(settings.rightDb),
                )
            },
        fold = fold,
        modifier = modifier,
    ) {
        ValueSlider(
            label = stringResource(R.string.balance_left),
            value = settings.leftDb,
            spec = ValueSpec.Balance,
            onChange = { leftDb -> changed { it.copy(leftDb = leftDb) } },
            onDone = actions.onDone,
        )
        ValueSlider(
            label = stringResource(R.string.balance_right),
            value = settings.rightDb,
            spec = ValueSpec.Balance,
            onChange = { rightDb -> changed { it.copy(rightDb = rightDb) } },
            onDone = actions.onDone,
        )
    }
}
