package org.iloni.swell.ui.tune

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import org.iloni.swell.R

/** Takes one value as a number, or step by step without a keyboard. */
@Composable
internal fun ValueDialog(
    label: String,
    value: Float,
    spec: ValueSpec,
    onDismiss: () -> Unit,
    onConfirm: (Float) -> Unit,
) {
    val locale = LocalConfiguration.current.locales[0]
    var text by rememberSaveable { mutableStateOf(spec.unit.number(value, locale)) }
    val entered = spec.parse(text)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(label) },
        text = { ValueEntry(text, { text = it }, value, spec, onDone = { entered?.let(onConfirm) }) },
        confirmButton = {
            TextButton(onClick = { entered?.let(onConfirm) }, enabled = entered != null) {
                Text(stringResource(R.string.ok))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** The dialog's content. While [text] is no possible value, a step goes on from [value]. */
@Composable
internal fun ValueEntry(
    text: String,
    onTextChange: (String) -> Unit,
    value: Float,
    spec: ValueSpec,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val locale = LocalConfiguration.current.locales[0]
    val entered = spec.parse(text)

    fun step(isUp: Boolean) = onTextChange(spec.unit.number(spec.next(entered ?: value, isUp), locale))
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FilledTonalIconButton(onClick = { step(isUp = false) }) {
            Icon(painterResource(R.drawable.ic_remove), stringResource(R.string.value_lower))
        }
        OutlinedTextField(
            value = text,
            onValueChange = onTextChange,
            modifier = Modifier.weight(1f),
            trailingIcon = { if (spec.hasBothSigns) SignButton { onTextChange(withOtherSign(text)) } },
            supportingText = {
                val (from, to) = spec.unit.format(spec.range.start) to spec.unit.format(spec.range.endInclusive)
                val id = if (entered == null) R.string.value_invalid else R.string.value_range
                Text(stringResource(id, from, to))
            },
            isError = entered == null,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { onDone() }),
            singleLine = true,
        )
        FilledTonalIconButton(onClick = { step(isUp = true) }) {
            Icon(painterResource(R.drawable.ic_add), stringResource(R.string.value_higher))
        }
    }
}

/** Number keyboards often have no minus. */
@Composable
private fun SignButton(onClick: () -> Unit) {
    val description = stringResource(R.string.value_change_sign)
    TextButton(onClick = onClick, modifier = Modifier.semantics { contentDescription = description }) { Text("±") }
}

private val ValueSpec.hasBothSigns get() = range.start < 0 && range.endInclusive > 0

private fun withOtherSign(text: String): String {
    val plain = withoutMarks(text)
    val digits = plain.trimStart('+', '-', MINUS)
    val isNegative = plain.firstOrNull() in setOf('-', MINUS)
    return if (isNegative) digits else "-$digits"
}
