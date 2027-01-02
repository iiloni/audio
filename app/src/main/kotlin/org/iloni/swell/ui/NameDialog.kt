package org.iloni.swell.ui

import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import org.iloni.swell.R
import org.iloni.swell.dsp.isPlainName

/**
 * Asks for a name, and takes only one that is valid and not among [taken].
 *
 * @param withoutName what it is called without a name, if it can do without one. An empty field then is an answer too.
 */
@Composable
internal fun NameDialog(
    title: String,
    confirm: String,
    initial: String,
    maxLength: Int,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
    taken: Set<String> = emptySet(),
    withoutName: String? = null,
) {
    var field by rememberSaveable(stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(initial, TextRange(0, initial.length)))
    }
    val name = field.text.trim()
    val error =
        when {
            name in taken -> R.string.name_taken
            name.length > maxLength -> R.string.name_too_long
            name.isNotEmpty() && !isPlainName(name, maxLength) -> R.string.name_invalid
            else -> null
        }
    val isValid = error == null && (name.isNotEmpty() || withoutName != null)
    val focus = remember { FocusRequester() }
    LaunchedEffect(focus) { focus.requestFocus() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = field,
                onValueChange = { field = it },
                modifier = Modifier.focusRequester(focus),
                label = { Text(stringResource(R.string.name)) },
                placeholder = withoutName?.let { { Text(it) } },
                supportingText = error?.let { { Text(stringResource(it, maxLength)) } },
                isError = error != null,
                keyboardOptions =
                    KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { if (isValid) onConfirm(name) }),
                singleLine = true,
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(name) }, enabled = isValid) { Text(confirm) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
