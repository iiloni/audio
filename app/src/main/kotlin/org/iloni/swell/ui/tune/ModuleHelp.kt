package org.iloni.swell.ui.tune

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.iloni.swell.R

/** Opens the explanation of the module that is called [title]. Its icon is [iconOffset] below the middle of what can be touched. */
@Composable
internal fun HelpButton(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    iconOffset: Dp = 0.dp,
) = IconButton(onClick = onClick, modifier = modifier.size(HELP_TARGET)) {
    Icon(
        painter = painterResource(R.drawable.ic_help),
        contentDescription = stringResource(R.string.help_for, title),
        modifier = Modifier.offset(y = iconOffset).size(HELP_ICON),
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** Everything there is to explain about a module: [HelpText] for what it does, and then a [HelpItem] for each control. */
@Composable
internal fun HelpDialog(
    title: String,
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) = AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(title) },
    text = {
        Column(
            modifier = Modifier.verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content,
        )
    },
    confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.help_close)) } },
)

@Composable
internal fun HelpText(
    @StringRes text: Int,
) = Text(stringResource(text), style = MaterialTheme.typography.bodyMedium)

/** One control, by the [name] that it has on the card. */
@Composable
internal fun HelpItem(
    name: String,
    text: String,
) = Column(modifier = Modifier.semantics(mergeDescendants = true) {}) {
    Text(name, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleSmall)
    Text(text, style = MaterialTheme.typography.bodyMedium)
}

@Composable
internal fun HelpItem(
    @StringRes name: Int,
    @StringRes text: Int,
) = HelpItem(stringResource(name), stringResource(text))

internal val HELP_TARGET = 48.dp
internal val HELP_ICON = 20.dp
