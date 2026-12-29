package org.iloni.audio.ui.tune

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import org.iloni.audio.R
import org.iloni.audio.dsp.AutoEqSettings
import org.iloni.audio.dsp.BassTunerSettings
import org.iloni.audio.dsp.GraphicEqPreset
import org.iloni.audio.dsp.GraphicEqSettings

@Composable
fun AutoEqCard(
    state: TuneState.Editable,
    actions: TuneActions,
    fold: Fold,
    modifier: Modifier = Modifier,
) {
    val settings = state.settings.autoEq
    val curve = settings.curve
    val name = curve?.let { settings.reference?.name ?: stringResource(R.string.autoeq_unnamed) }
    ModuleCard(
        title = stringResource(R.string.autoeq_title),
        summary =
            when {
                name == null -> stringResource(R.string.autoeq_summary)
                fold.isOpen -> listOfNotNull(name, settings.reference?.source).joinToString()
                settings.isOn -> name
                else -> stringResource(R.string.module_off)
            },
        fold = fold,
        modifier = modifier,
        switch =
            ModuleSwitch(settings.isOn) { on -> actions.set { it.copy(autoEq = it.autoEq.copy(isOn = on)) } },
        warning = state.importError ?: autoEqWarning(state),
    ) {
        if (curve == null) {
            Text(stringResource(R.string.autoeq_text), style = MaterialTheme.typography.bodyMedium)
        } else {
            state.plan.autoEq?.takeIf { it.isCapped && it.bands > 0 }?.let { fitted ->
                Tag(stringResource(R.string.autoeq_bands, fitted.bands))
                Text(
                    text = stringResource(R.string.autoeq_bands_text, fitted.bands, curve.points.size),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            // Material's narrower padding, with which all three fit in a line on most phones.
            val padding = ButtonDefaults.contentPaddingFor(ButtonDefaults.MinHeight)
            Button(onClick = actions.onChooseHeadphones, contentPadding = padding) {
                Text(stringResource(if (curve == null) R.string.autoeq_choose else R.string.autoeq_change))
            }
            OutlinedButton(onClick = actions.onImportCurve, contentPadding = padding) {
                Text(stringResource(R.string.autoeq_import))
            }
            if (curve != null) {
                TextButton(onClick = { actions.set { it.copy(autoEq = AutoEqSettings(isOn = it.autoEq.isOn)) } }) {
                    Text(stringResource(R.string.autoeq_remove))
                }
            }
        }
    }
}

@Composable
private fun autoEqWarning(state: TuneState.Editable): String? =
    if (state.plan.autoEq?.bands == 0) stringResource(R.string.autoeq_no_bands) else null

/** A small sign of a state, such as "32-band mode". */
@Composable
private fun Tag(text: String) {
    Surface(
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            style = MaterialTheme.typography.labelMedium,
        )
    }
}

@Composable
fun GraphicEqCard(
    settings: GraphicEqSettings,
    actions: TuneActions,
    fold: Fold,
    modifier: Modifier = Modifier,
) {
    var areBandsShown by rememberSaveable { mutableStateOf(false) }
    val preset = settings.preset

    fun changed(change: (GraphicEqSettings) -> GraphicEqSettings) =
        actions.onChange { it.copy(graphicEq = change(it.graphicEq)) }

    ModuleCard(
        title = stringResource(R.string.graphic_eq_title),
        summary =
            when {
                fold.isOpen -> stringResource(R.string.graphic_eq_summary)
                !settings.isOn -> stringResource(R.string.module_off)
                preset == GraphicEqPreset.FLAT -> stringResource(R.string.graphic_eq_summary)
                else -> stringResource(preset?.label ?: R.string.preset_custom)
            },
        fold = fold,
        modifier = modifier,
        switch =
            ModuleSwitch(settings.isOn) { on ->
                changed { it.copy(isOn = on) }
                actions.onDone()
            },
    ) {
        Choices(
            options = GraphicEqPreset.entries,
            selected = preset,
            label = { stringResource(it.label) },
            enabled = settings.isOn,
            onSelect = { chosen ->
                changed { it.copy(gainsDb = chosen.gainsDb) }
                actions.onDone()
            },
        ) {
            TextButton(onClick = { areBandsShown = !areBandsShown }) {
                val label = if (areBandsShown) R.string.graphic_eq_bands_hide else R.string.graphic_eq_bands_show
                Text(stringResource(label))
            }
        }
        AnimatedVisibility(visible = areBandsShown) {
            Column {
                GraphicEqSettings.CENTERS_HZ.forEachIndexed { band, centerHz ->
                    ValueSliderRow(
                        label = ValueUnit.Frequency.format(centerHz),
                        value = settings.gainsDb[band],
                        spec = ValueSpec.EqBand,
                        onChange = { gainDb -> changed { it.withBand(band, gainDb) } },
                        onDone = actions.onDone,
                        enabled = settings.isOn,
                    )
                }
            }
        }
    }
}

internal fun GraphicEqSettings.withBand(
    band: Int,
    gainDb: Float,
): GraphicEqSettings =
    copy(gainsDb = gainsDb.mapIndexed { i, old -> if (i == band) gainDb.coerceIn(ValueSpec.EqBand.range) else old })

@get:StringRes
private val GraphicEqPreset.label: Int
    get() =
        when (this) {
            GraphicEqPreset.FLAT -> R.string.preset_flat
            GraphicEqPreset.BASS_BOOST -> R.string.preset_bass_boost
            GraphicEqPreset.TREBLE_BOOST -> R.string.preset_treble_boost
            GraphicEqPreset.VOCAL_BOOST -> R.string.preset_vocal_boost
            GraphicEqPreset.CLEAR -> R.string.preset_clear
        }

/** One of several presets, or none of them once a value was changed. The chosen one has a check, not only a color. */
@Composable
internal fun <T> Choices(
    options: List<T>,
    selected: T?,
    label: @Composable (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    /** Follows the options, in their last line if there is room. */
    after: @Composable () -> Unit = {},
) {
    FlowRow(
        modifier = modifier.fillMaxWidth().selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        options.forEach { option ->
            FilterChip(
                selected = option == selected,
                onClick = { onSelect(option) },
                label = { Text(label(option)) },
                modifier = Modifier.semantics { role = Role.RadioButton },
                enabled = enabled,
                leadingIcon =
                    if (option == selected) {
                        { Icon(painterResource(R.drawable.ic_check), contentDescription = null) }
                    } else {
                        null
                    },
            )
        }
        after()
    }
}

@Composable
fun BassTunerCard(
    settings: BassTunerSettings,
    actions: TuneActions,
    fold: Fold,
    modifier: Modifier = Modifier,
) {
    fun changed(change: (BassTunerSettings) -> BassTunerSettings) =
        actions.onChange { it.copy(bassTuner = change(it.bassTuner)) }

    ModuleCard(
        title = stringResource(R.string.bass_title),
        summary =
            when {
                fold.isOpen || (settings.isOn && settings.gainDb == 0f) -> {
                    stringResource(R.string.bass_summary)
                }

                !settings.isOn -> {
                    stringResource(R.string.module_off)
                }

                else -> {
                    stringResource(
                        R.string.bass_value,
                        ValueUnit.Gain.format(settings.gainDb),
                        ValueUnit.Frequency.format(settings.cutoffHz),
                    )
                }
            },
        fold = fold,
        modifier = modifier,
        switch =
            ModuleSwitch(settings.isOn) { on ->
                changed { it.copy(isOn = on) }
                actions.onDone()
            },
    ) {
        ValueSlider(
            label = stringResource(R.string.bass_gain),
            value = settings.gainDb,
            spec = ValueSpec.BassGain,
            onChange = { gainDb -> changed { it.copy(gainDb = gainDb) } },
            onDone = actions.onDone,
            enabled = settings.isOn,
        )
        ValueSlider(
            label = stringResource(R.string.bass_cutoff),
            value = settings.cutoffHz,
            spec = ValueSpec.BassCutoff,
            onChange = { cutoffHz -> changed { it.copy(cutoffHz = cutoffHz) } },
            onDone = actions.onDone,
            supportingText = stringResource(R.string.bass_cutoff_text),
            enabled = settings.isOn,
        )
    }
}
