package org.iloni.swell.ui.tune

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.iloni.swell.R
import org.iloni.swell.dsp.AutoEqSettings
import org.iloni.swell.dsp.BassTunerSettings
import org.iloni.swell.dsp.GraphicEqPreset
import org.iloni.swell.dsp.GraphicEqSettings
import org.iloni.swell.ui.WrappingRow
import kotlin.math.roundToInt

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
    // Null unless the device takes only part of the curve.
    val fitted = state.plan.autoEq?.takeIf { it.isCapped && it.bands > 0 }
    val sharedEq =
        rememberBandEditing(
            settings = state.settings.sharedEq,
            onChange = { change -> actions.onChange { it.copy(sharedEq = change(it.sharedEq)) } },
            onDone = actions.onDone,
        )
    ModuleCard(
        title = stringResource(R.string.autoeq_title),
        state =
            when {
                // Also while it is off, as nothing else in the card says which curve it has.
                fold.isOpen && name != null -> {
                    listOfNotNull(name, settings.reference?.source).joinToString()
                }

                !settings.isOn -> {
                    stringResource(R.string.module_off)
                }

                name == null -> {
                    stringResource(R.string.autoeq_none)
                }

                // The open card has both at their controls.
                else -> {
                    val strength = settings.strengthPercent
                    val isFull = strength == AutoEqSettings.FULL_STRENGTH_PERCENT
                    val curveName = if (isFull) name else stringResource(R.string.autoeq_at_strength, name, strength)
                    if (state.settings.sharedEq.isFlat || strength == 0) {
                        curveName
                    } else {
                        stringResource(R.string.autoeq_with_shared_eq, curveName)
                    }
                }
            },
        fold = fold,
        help = {
            HelpText(R.string.autoeq_help)
            HelpItem(R.string.autoeq_strength, R.string.autoeq_strength_help)
            HelpItem(R.string.autoeq_import, R.string.autoeq_import_help)
            HelpItem(R.string.shared_eq_title, R.string.shared_eq_help)
            BandHelp()
            if (curve != null && fitted != null) {
                HelpItem(
                    name = stringResource(R.string.autoeq_bands, fitted.bands),
                    text = stringResource(R.string.autoeq_bands_help, fitted.bands, curve.points.size),
                )
            }
        },
        modifier = modifier,
        openStateLines = Int.MAX_VALUE,
        switch =
            ModuleSwitch(settings.isOn) { on -> actions.set { it.copy(autoEq = it.autoEq.copy(isOn = on)) } },
        warning = state.importError ?: autoEqWarning(state),
    ) {
        // Without space between the bands, of which there are many. All else brings its own.
        ControlColumns(spacing = 0.dp) {
            if (curve != null && fitted != null) {
                Box(
                    Modifier.wholeLine().padding(bottom = 8.dp),
                ) { Tag(stringResource(R.string.autoeq_bands, fitted.bands)) }
            }
            WrappingRow(Modifier.wholeLine().padding(bottom = 8.dp)) {
                val isEnabled = !fold.isBypassed
                // Material's narrower padding, with which all three fit in a line on most phones.
                val padding = ButtonDefaults.contentPaddingFor(ButtonDefaults.MinHeight)
                Button(onClick = actions.onChooseHeadphones, enabled = isEnabled, contentPadding = padding) {
                    Text(stringResource(if (curve == null) R.string.autoeq_choose else R.string.autoeq_change))
                }
                OutlinedButton(onClick = actions.onImportCurve, enabled = isEnabled, contentPadding = padding) {
                    Text(stringResource(R.string.autoeq_import))
                }
                if (curve != null) {
                    TextButton(
                        onClick = { actions.set { it.copy(autoEq = AutoEqSettings(isOn = it.autoEq.isOn)) } },
                        enabled = isEnabled,
                    ) {
                        Text(stringResource(R.string.autoeq_remove))
                    }
                }
            }
            ValueSlider(
                label = stringResource(R.string.autoeq_strength),
                value = settings.strengthPercent.toFloat(),
                spec = ValueSpec.Strength,
                onChange = { percent ->
                    actions.onChange { it.copy(autoEq = it.autoEq.copy(strengthPercent = percent.roundToInt())) }
                },
                onDone = actions.onDone,
                modifier = Modifier.wholeLine(),
                enabled = settings.isInUse && !fold.isBypassed,
            )
            SharedEqHeading(hasCurve = curve != null, state.sharedEqProfiles, Modifier.wholeLine())
            BandControls(sharedEq, isEnabled = settings.isInUse && !fold.isBypassed, fold.area.width)
        }
    }
}

/** Says where a change is heard, as that is not only in this profile. */
@Composable
private fun SharedEqHeading(
    hasCurve: Boolean,
    /** How many profiles it is heard in. */
    profiles: Int,
    modifier: Modifier = Modifier,
) = Column(modifier.padding(top = 12.dp, bottom = 4.dp)) {
    Text(
        text = stringResource(R.string.shared_eq_title),
        modifier = Modifier.semantics { heading() },
        style = MaterialTheme.typography.titleSmall,
    )
    Text(
        text =
            when {
                !hasCurve -> stringResource(R.string.shared_eq_needs_curve)
                profiles == 0 -> stringResource(R.string.shared_eq_unused)
                else -> pluralStringResource(R.plurals.shared_eq_profiles, profiles, profiles)
            },
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodySmall,
    )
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
    val editing =
        rememberBandEditing(
            settings = settings,
            onChange = { change -> actions.onChange { it.copy(graphicEq = change(it.graphicEq)) } },
            onDone = actions.onDone,
        )
    val shown = editing.shown
    ModuleCard(
        title = stringResource(R.string.graphic_eq_title),
        state = if (settings.isOn) shown.preset.name(shown.isEdited) else stringResource(R.string.module_off),
        fold = fold,
        help = {
            HelpText(R.string.graphic_eq_help)
            HelpItem(R.string.graphic_eq_bands, R.string.graphic_eq_bands_help)
            BandHelp()
        },
        modifier = modifier,
        switch =
            ModuleSwitch(settings.isOn) { on -> editing.set { it.copy(isOn = on) } },
    ) {
        ControlColumns(spacing = 0.dp) {
            BandControls(editing, isEnabled = settings.isOn && !fold.isBypassed, fold.area.width)
        }
    }
}

/** What the two equalizers with ten bands have in common. */
@Composable
private fun BandHelp() {
    HelpItem(R.string.preset_custom, R.string.preset_custom_help)
    HelpItem(R.string.custom_replace, R.string.custom_replace_help)
    HelpItem(R.string.band_import, R.string.band_import_help)
}

/** Ten bands and what edits them. [BandControls] are the controls. */
@Stable
private class BandEditing(
    /** What is heard. */
    val settings: GraphicEqSettings,
    /** What chips and buttons are for: [settings], but not while a slider is dragged. */
    val shown: GraphicEqSettings,
    /** What a slider's drag began with, while there is one. */
    val began: MutableState<GraphicEqSettings?>,
    /** The last time that Custom was replaced, for as long as nothing else has changed. */
    val replaced: MutableState<ReplacedCustom?>,
    val onImport: () -> Unit,
    private val onChange: (change: (GraphicEqSettings) -> GraphicEqSettings) -> Unit,
    private val onDone: () -> Unit,
) {
    fun set(change: (GraphicEqSettings) -> GraphicEqSettings) {
        onChange(change)
        onDone()
    }

    fun drag(
        band: Int,
        gainDb: Float,
    ) {
        val start = began.value ?: settings.also { began.value = it }
        onChange { it.withBand(band, gainDb, start) }
    }

    fun endDrag() {
        began.value = null
        onDone()
    }

    fun replaceCustom(gainsDb: List<Float>) {
        replaced.value = ReplacedCustom(settings, settings.replacingCustom(gainsDb))
        set { it.replacingCustom(gainsDb) }
    }

    fun undoReplacing(before: GraphicEqSettings) {
        replaced.value = null
        set { before.copy(isOn = it.isOn) }
    }
}

/**
 * Has the sheet for the import too. It belongs to the whole card and not to the controls, which are gone while the card is in the
 * list, where the graph can change something.
 */
@Composable
private fun rememberBandEditing(
    settings: GraphicEqSettings,
    onChange: (change: (GraphicEqSettings) -> GraphicEqSettings) -> Unit,
    onDone: () -> Unit,
): BandEditing {
    val began = remember { mutableStateOf<GraphicEqSettings?>(null) }
    // Other chips and buttons can need another line, which would move the slider under the finger. So they wait for its end.
    val settled = remember { mutableStateOf(settings) }
    if (began.value == null) settled.value = settings
    val shown = settled.value
    val replaced = remember { mutableStateOf<ReplacedCustom?>(null) }
    var isImporting by rememberSaveable { mutableStateOf(false) }
    // The same one as long as nothing about the bands changes, so that all else in the card does not compose them again.
    val editing =
        remember(settings, shown, onChange, onDone) {
            BandEditing(settings, shown, began, replaced, onImport = { isImporting = true }, onChange, onDone)
        }
    ForgetReplaced(shown, replaced.value) { replaced.value = null }
    if (isImporting) {
        BandImportSheet(
            customDb = settings.customDb,
            onImport = editing::replaceCustom,
            onDismissRequest = { isImporting = false },
        )
    }
    return editing
}

/** The presets and a slider for each band, for [ControlColumns] without space between them. */
@Composable
private fun BandControls(
    editing: BandEditing,
    isEnabled: Boolean,
    /** How wide the open card is. */
    width: Dp,
) {
    val shown = editing.shown
    Presets(
        settings = shown,
        replaced = editing.replaced.value,
        isEnabled = isEnabled,
        isWide = width >= ALL_PRESETS_FROM * LocalDensity.current.fontScale,
        onSelect = { chosen -> editing.set { if (chosen == null) it.withCustom() else it.withPreset(chosen) } },
        onImport = editing.onImport,
        onReplace = { editing.replaceCustom(shown.gainsDb) },
        onUndo = editing::undoReplacing,
        modifier = Modifier.wholeLine(),
    )
    GraphicEqSettings.CENTERS_HZ.forEachIndexed { band, centerHz ->
        ValueSliderRow(
            label = ValueUnit.Frequency.format(centerHz),
            value = editing.settings.gainsDb[band],
            spec = ValueSpec.EqBand,
            onChange = { gainDb -> editing.drag(band, gainDb) },
            onDone = editing::endDrag,
            enabled = isEnabled,
        )
    }
    DisposableEffect(Unit) { onDispose { editing.began.value = null } }
}

/** What the bands were [before] Custom was replaced, and right [after]. */
private data class ReplacedCustom(
    val before: GraphicEqSettings,
    val after: GraphicEqSettings,
)

/** Whether [settings] still are what the replacing made of them. */
private fun ReplacedCustom.canUndo(settings: GraphicEqSettings) =
    settings != before.copy(isOn = settings.isOn) && settings == after.copy(isOn = settings.isOn)

/** Calls [onOver] once something else has changed since Custom was replaced. */
@Composable
private fun ForgetReplaced(
    settings: GraphicEqSettings,
    replaced: ReplacedCustom?,
    onOver: () -> Unit,
) {
    // The tap is not in the settings yet while they are still those from before.
    val isOver =
        replaced != null && !replaced.canUndo(settings) && settings != replaced.before.copy(isOn = settings.isOn)
    val currentOnOver by rememberUpdatedState(onOver)
    LaunchedEffect(isOver) { if (isOver) currentOnOver() }
}

/**
 * Saves the edited gains of a preset as Custom. There only while that would replace something, and then in the same place to
 * take it back, until something else is changed. An import is taken back here too.
 */
@Composable
private fun ReplaceCustom(
    settings: GraphicEqSettings,
    replaced: ReplacedCustom?,
    isEnabled: Boolean,
    onReplace: () -> Unit,
    onUndo: (before: GraphicEqSettings) -> Unit,
) {
    val before = replaced?.takeIf { it.canUndo(settings) }?.before
    if (before == null && !settings.canReplaceCustom) return
    FilledTonalButton(
        onClick = { if (before != null) onUndo(before) else onReplace() },
        modifier = Modifier.heightIn(min = FilterChipDefaults.Height),
        enabled = isEnabled,
        contentPadding = AS_HIGH_AS_CHIP,
    ) {
        Text(stringResource(if (before != null) R.string.custom_replace_undo else R.string.custom_replace))
    }
}

/**
 * The presets, what replaces Custom, and the import. If not [isWide], the presets are in a single line that scrolls and the
 * import is only an icon after it, as every line of them would take the place of a band.
 */
@Composable
private fun Presets(
    settings: GraphicEqSettings,
    replaced: ReplacedCustom?,
    isEnabled: Boolean,
    isWide: Boolean,
    onSelect: (GraphicEqPreset?) -> Unit,
    onImport: () -> Unit,
    onReplace: () -> Unit,
    onUndo: (before: GraphicEqSettings) -> Unit,
    modifier: Modifier = Modifier,
) {
    @Composable
    fun ReplaceButton() = ReplaceCustom(settings, replaced, isEnabled, onReplace, onUndo)

    if (isWide) {
        PresetChoices(settings, isEnabled, isLine = false, onSelect, modifier) {
            TextButton(
                onClick = onImport,
                modifier = Modifier.heightIn(min = FilterChipDefaults.Height),
                enabled = isEnabled,
                contentPadding = AS_HIGH_AS_CHIP,
            ) {
                Text(stringResource(R.string.band_import))
            }
            ReplaceButton()
        }
    } else {
        Row(modifier, Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
            PresetChoices(settings, isEnabled, isLine = true, onSelect, Modifier.weight(1f))
            ReplaceButton()
            IconButton(onClick = onImport, enabled = isEnabled) {
                Icon(painterResource(R.drawable.ic_paste), stringResource(R.string.band_import))
            }
        }
    }
}

@Composable
private fun PresetChoices(
    settings: GraphicEqSettings,
    isEnabled: Boolean,
    isLine: Boolean,
    onSelect: (GraphicEqPreset?) -> Unit,
    modifier: Modifier = Modifier,
    after: @Composable () -> Unit = {},
) {
    Choices(
        // Null is Custom, as in the settings.
        options = GraphicEqPreset.entries + null,
        selected = settings.preset,
        label = { it.name() },
        onSelect = onSelect,
        modifier = modifier,
        enabled = isEnabled,
        editedLabel = if (settings.isEdited) settings.preset.name(isEdited = true) else null,
        isLine = isLine,
        after = after,
    )
}

/** With this width for an open card, all presets and the import are in one line. For text of the usual size. */
private val ALL_PRESETS_FROM = 720.dp

/** For a button in a line of chips, which it would push apart if it were higher, also with large text. */
private val AS_HIGH_AS_CHIP = PaddingValues(horizontal = 12.dp)

/** What the user knows it by. Null is Custom. */
@Composable
private fun GraphicEqPreset?.name(isEdited: Boolean = false): String {
    val name =
        when (this) {
            GraphicEqPreset.FLAT -> R.string.preset_flat
            GraphicEqPreset.BASS_BOOST -> R.string.preset_bass_boost
            GraphicEqPreset.TREBLE_BOOST -> R.string.preset_treble_boost
            GraphicEqPreset.VOCAL_BOOST -> R.string.preset_vocal_boost
            GraphicEqPreset.CLEAR -> R.string.preset_clear
            null -> R.string.preset_custom
        }.let { stringResource(it) }
    return if (isEdited) stringResource(R.string.preset_edited, name) else name
}

/**
 * One of several presets, or none of them if [selected] is not in [options]. The chosen one has a check, not only a color, or a
 * pencil with an [editedLabel], which screen readers then hear in place of its label.
 */
@Composable
internal fun <T> Choices(
    options: List<T>,
    selected: T?,
    label: @Composable (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    editedLabel: String? = null,
    /** Whether they are in a single line, which scrolls if they do not fit. It then begins with the chosen one in view. */
    isLine: Boolean = false,
    /** Follows the options, in their last line if there is room. No higher than a chip. */
    after: @Composable () -> Unit = {},
) {
    val chips = @Composable {
        options.forEach { option ->
            val isSelected = option == selected
            val inView = remember { BringIntoViewRequester() }
            if (isLine && isSelected) {
                LaunchedEffect(Unit) {
                    // It has no place yet before the first frame.
                    withFrameNanos {}
                    inView.bringIntoView()
                }
            }
            FilterChip(
                selected = isSelected,
                onClick = { onSelect(option) },
                label = { Text(label(option), maxLines = 1) },
                modifier =
                    Modifier.bringIntoViewRequester(inView).semantics {
                        role = Role.RadioButton
                        if (isSelected && editedLabel != null) contentDescription = editedLabel
                    },
                enabled = enabled,
                leadingIcon =
                    if (isSelected) {
                        val icon = if (editedLabel == null) R.drawable.ic_check else R.drawable.ic_edit
                        { Icon(painterResource(icon), contentDescription = null) }
                    } else {
                        null
                    },
            )
        }
        after()
    }
    if (isLine) {
        Row(
            modifier = modifier.horizontalScroll(rememberScrollState()).selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            chips()
        }
    } else {
        WrappingRow(modifier.fillMaxWidth().selectableGroup()) { chips() }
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
        state =
            when {
                !settings.isOn -> {
                    stringResource(R.string.module_off)
                }

                settings.gainDb == 0f -> {
                    stringResource(R.string.preset_flat)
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
        help = {
            HelpText(R.string.bass_help)
            HelpItem(R.string.bass_gain, R.string.bass_gain_help)
            HelpItem(R.string.bass_cutoff, R.string.bass_cutoff_help)
        },
        modifier = modifier,
        switch =
            ModuleSwitch(settings.isOn) { on ->
                changed { it.copy(isOn = on) }
                actions.onDone()
            },
    ) {
        ControlColumns {
            ValueSlider(
                label = stringResource(R.string.bass_gain),
                value = settings.gainDb,
                spec = ValueSpec.BassGain,
                onChange = { gainDb -> changed { it.copy(gainDb = gainDb) } },
                onDone = actions.onDone,
                enabled = settings.isOn && !fold.isBypassed,
            )
            ValueSlider(
                label = stringResource(R.string.bass_cutoff),
                value = settings.cutoffHz,
                spec = ValueSpec.BassCutoff,
                onChange = { cutoffHz -> changed { it.copy(cutoffHz = cutoffHz) } },
                onDone = actions.onDone,
                enabled = settings.isOn && !fold.isBypassed,
            )
        }
    }
}
