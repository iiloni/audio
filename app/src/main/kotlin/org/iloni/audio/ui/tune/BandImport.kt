package org.iloni.audio.ui.tune

import android.content.res.Resources
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.iloni.audio.R
import org.iloni.audio.autoeq.BandList
import org.iloni.audio.autoeq.BandListError
import org.iloni.audio.autoeq.BandListParser
import org.iloni.audio.autoeq.BandListResult
import org.iloni.audio.autoeq.isTen
import org.iloni.audio.autoeq.toTenBands
import org.iloni.audio.dsp.BandSpread
import org.iloni.audio.dsp.GraphicEqSettings
import org.iloni.audio.dsp.TenBands
import org.iloni.audio.ui.WrappingRow
import org.iloni.audio.ui.autoeq.message

/**
 * Takes a list of band values for the graphic equalizer, and shows what becomes of it before [onImport] gets the ten gains.
 *
 * @param customDb the user's own gains that the import replaces, or null if there are none yet
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BandImportSheet(
    customDb: List<Float>?,
    onImport: (gainsDb: List<Float>) -> Unit,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))
    val scope = rememberCoroutineScope()
    // While the sheet closes, the import is in Custom already. It must neither look like the next one nor become that.
    val hadCustom = remember { customDb != null }
    var isDone by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = onDismissRequest, modifier = modifier, sheetState = sheetState) {
        BandImport(
            replacesCustom = hadCustom,
            onImport = { gainsDb ->
                if (isDone) return@BandImport
                isDone = true
                onImport(gainsDb)
                scope.launch { sheetState.hide() }.invokeOnCompletion { if (!sheetState.isVisible) onDismissRequest() }
            },
        )
    }
}

/** The sheet's content. */
@Composable
internal fun BandImport(
    replacesCustom: Boolean,
    onImport: (gainsDb: List<Float>) -> Unit,
    modifier: Modifier = Modifier,
) {
    var text by rememberSaveable { mutableStateOf("") }
    var areCommasSeparators by rememberSaveable { mutableStateOf(false) }
    // Why the text could not become what the user wanted. It is still what it was.
    var refusal by rememberSaveable { mutableStateOf<String?>(null) }
    val result = remember(text, areCommasSeparators) { BandListParser.parse(text, areCommasSeparators) }
    val read = result as? BandListResult.Success
    val error = (result as? BandListResult.Failure)?.error
    val count = (read?.list as? BandList.Gains)?.gainsDb?.size ?: 0
    // The user's own range is for one number of bands.
    var lowestHz by rememberSaveable(count) { mutableStateOf<Float?>(null) }
    var highestHz by rememberSaveable(count) { mutableStateOf<Float?>(null) }
    val assumed = remember(count) { BandSpread.assumedFor(count.coerceAtLeast(2)) }
    val spread = BandSpread(lowestHz ?: assumed.lowestHz, highestHz ?: assumed.highestHz)
    val bands = remember(read, spread) { read?.list?.toTenBands(spread) }

    val resources = LocalResources.current

    fun change(to: String) {
        val isTooLong = to.length > BandListParser.MAX_LENGTH
        refusal =
            if (isTooLong) resources.getString(R.string.band_import_too_long, BandListParser.MAX_LENGTH) else null
        if (isTooLong) return
        if (to.isBlank()) areCommasSeparators = false
        text = to
    }

    val save =
        @Composable {
            Button(
                onClick = { bands?.let { onImport(it.gainsDb) } },
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                enabled = bands != null,
            ) {
                Text(stringResource(if (replacesCustom) R.string.custom_replace else R.string.band_import_save))
            }
        }
    // It stays in sight above the keyboard, unless that would leave nothing for the rest.
    val staysInSight = LocalWindowInfo.current.containerDpSize.height >= BUTTON_STAYS_FROM
    Column(modifier = modifier.fillMaxWidth().imePadding().padding(horizontal = 16.dp)) {
        Column(
            modifier = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(R.string.band_import_title),
                modifier = Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleLarge,
            )
            ListField(
                text = text,
                onTextChange = ::change,
                onNothingToPaste = { refusal = resources.getString(R.string.band_import_no_text) },
                status =
                    if (error == BandListError.TooFew && text.isNotBlank()) {
                        error.message(resources)
                    } else {
                        statusOf(read?.list, isAssumed = lowestHz == null && highestHz == null)
                    },
                error = refusal ?: error?.takeUnless { it.isUnfinished(text) }?.message(resources),
            )
            if (read != null && bands != null) {
                read.unclearComma?.let { UnclearComma(it, areCommasSeparators) { areCommasSeparators = it } }
                if ((read.list as? BandList.Gains)?.isTen == false) {
                    SpreadChips(spread, onLowestChange = { lowestHz = it }, onHighestChange = { highestHz = it })
                }
                Result(bands, isConverted = (read.list as? BandList.Gains)?.isTen != true)
            }
            if (!staysInSight) save()
        }
        if (staysInSight) save()
    }
}

/** What was read, or else what to enter. */
@Composable
private fun statusOf(
    list: BandList?,
    isAssumed: Boolean,
): String =
    when (list) {
        null -> {
            stringResource(R.string.band_import_hint)
        }

        is BandList.Points -> {
            val points = list.curve.points
            stringResource(
                R.string.band_import_points,
                points.size,
                ValueUnit.Frequency.format(points.first().frequencyHz),
                ValueUnit.Frequency.format(points.last().frequencyHz),
            )
        }

        is BandList.Gains -> {
            when {
                list.isTen -> stringResource(R.string.band_import_ten)
                isAssumed -> stringResource(R.string.band_import_assumed, list.gainsDb.size)
                else -> stringResource(R.string.band_import_chosen, list.gainsDb.size)
            }
        }
    }

@Composable
private fun ListField(
    text: String,
    onTextChange: (String) -> Unit,
    onNothingToPaste: () -> Unit,
    status: String,
    error: String?,
) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()

    fun paste() =
        scope.launch {
            val clip = clipboard.getClipEntry()?.clipData
            val pasted = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text
            if (pasted.isNullOrBlank()) onNothingToPaste() else onTextChange(pasted.toString())
        }
    OutlinedTextField(
        value = text,
        onValueChange = onTextChange,
        modifier = Modifier.fillMaxWidth(),
        label = { Text(stringResource(R.string.band_import_label)) },
        trailingIcon = {
            if (text.isEmpty()) {
                TextButton(onClick = { paste() }, modifier = Modifier.padding(end = 4.dp)) {
                    Text(stringResource(R.string.band_import_paste))
                }
            } else {
                IconButton(onClick = { onTextChange("") }) {
                    Icon(painterResource(R.drawable.ic_close), stringResource(R.string.band_import_clear))
                }
            }
        },
        supportingText = {
            Text(error ?: status, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        },
        isError = error != null,
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
        maxLines = 4,
    )
}

/** Says how a comma was read that can mean two things, and changes that for all of them. */
@Composable
private fun UnclearComma(
    example: String,
    isSeparator: Boolean,
    onChange: (isSeparator: Boolean) -> Unit,
) = Row(verticalAlignment = Alignment.CenterVertically) {
    val (text, action) =
        if (isSeparator) {
            R.string.band_import_comma_separator to R.string.band_import_comma_as_decimal
        } else {
            R.string.band_import_comma_decimal to R.string.band_import_comma_as_separator
        }
    Text(stringResource(text, example), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
    TextButton(onClick = { onChange(!isSeparator) }) { Text(stringResource(action)) }
}

/** The range that the list is spread over, for the user to correct. */
@Composable
private fun SpreadChips(
    spread: BandSpread,
    onLowestChange: (Float) -> Unit,
    onHighestChange: (Float) -> Unit,
) = WrappingRow {
    val (from, to) = ValueSpec.Edge.range.start to ValueSpec.Edge.range.endInclusive
    // At least an octave.
    EdgeChip(
        label = R.string.band_import_lowest,
        title = R.string.band_import_lowest_title,
        hz = spread.lowestHz,
        spec = ValueSpec.Edge.copy(range = from..spread.highestHz / 2),
        onChange = onLowestChange,
    )
    EdgeChip(
        label = R.string.band_import_highest,
        title = R.string.band_import_highest_title,
        hz = spread.highestHz,
        spec = ValueSpec.Edge.copy(range = spread.lowestHz * 2..to),
        onChange = onHighestChange,
    )
}

@Composable
private fun EdgeChip(
    label: Int,
    title: Int,
    hz: Float,
    spec: ValueSpec,
    onChange: (Float) -> Unit,
) {
    var isTyping by rememberSaveable { mutableStateOf(false) }
    AssistChip(
        onClick = { isTyping = true },
        label = { Text(stringResource(label, ValueUnit.Frequency.format(hz))) },
        trailingIcon = {
            Icon(
                painter = painterResource(R.drawable.ic_edit),
                contentDescription = null,
                modifier = Modifier.padding(2.dp),
                tint = AssistChipDefaults.assistChipColors().leadingIconContentColor,
            )
        },
    )
    if (isTyping) {
        ValueDialog(stringResource(title), hz, spec, onDismiss = { isTyping = false }) {
            isTyping = false
            onChange(it)
        }
    }
}

@Composable
private fun Result(
    bands: TenBands,
    isConverted: Boolean,
) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Text(
        text = stringResource(if (isConverted) R.string.band_import_converted else R.string.band_import_result),
        modifier = Modifier.semantics { heading() },
        style = MaterialTheme.typography.titleSmall,
    )
    // Above the gains, as it can be out of sight below them.
    if (bands.limited.isNotEmpty()) {
        val limited =
            bands.limited.map {
                stringResource(
                    R.string.band_import_limited_band,
                    ValueUnit.Frequency.format(GraphicEqSettings.CENTERS_HZ[it]),
                    ValueUnit.Gain.format(bands.wantedDb[it]),
                )
            }
        val limit = GraphicEqSettings.GAIN_RANGE_DB.endInclusive.toInt()
        Notice(stringResource(R.string.band_import_limited, limit, limited.joinToString()))
    }
    val columns = if (LocalDensity.current.fontScale <= FIVE_COLUMNS_UP_TO) 5 else 2
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        GraphicEqSettings.CENTERS_HZ.zip(bands.gainsDb).chunked(columns).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                row.forEach { (centerHz, gainDb) -> BandGain(centerHz, gainDb, Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun BandGain(
    centerHz: Float,
    gainDb: Float,
    modifier: Modifier = Modifier,
) {
    val band = ValueUnit.Frequency.format(centerHz)
    val spoken = stringResource(R.string.band_import_band, band, ValueUnit.Gain.format(gainDb))
    Surface(
        modifier = modifier.clearAndSetSemantics { contentDescription = spoken },
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(modifier = Modifier.padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = band,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.labelMedium,
            )
            Text(
                text = ValueUnit.Gain.number(gainDb, LocalConfiguration.current.locales[0]),
                style = MaterialTheme.typography.titleMedium,
            )
        }
    }
}

/** Whether [text] is only not finished yet, which is no mistake: there is nothing, one value, or a sign that a number can follow. */
private fun BandListError.isUnfinished(text: String): Boolean =
    this == BandListError.TooFew ||
        (this is BandListError.NotANumber && this.text in setOf("-", "+") && text.last() in setOf('-', '+', MINUS))

private fun BandListError.message(resources: Resources): String =
    when (this) {
        BandListError.TooFew -> {
            resources.getString(R.string.band_import_too_few)
        }

        is BandListError.NotANumber -> {
            resources.getString(R.string.band_import_not_a_number, number, text)
        }

        is BandListError.Missing -> {
            resources.getString(R.string.band_import_missing, number)
        }

        is BandListError.OutOfRange -> {
            resources.getString(
                R.string.band_import_out_of_range,
                number,
                text,
                BandListParser.GAINS_DB.start.toInt(),
                BandListParser.GAINS_DB.endInclusive.toInt(),
            )
        }

        is BandListError.InPoints -> {
            error.message(resources)
        }
    }

private val BUTTON_STAYS_FROM = 480.dp

/** With larger text, five would not fit beside each other at 360 dp. */
private const val FIVE_COLUMNS_UP_TO = 1.5f
