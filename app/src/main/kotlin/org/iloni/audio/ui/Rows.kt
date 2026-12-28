package org.iloni.audio.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemColors
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import org.iloni.audio.R

/** Collects the rows of a [RowGroup], as each one's shape depends on how many there are. */
class RowGroupScope internal constructor() {
    internal val rows = mutableListOf<@Composable (ListItemShapes) -> Unit>()

    fun row(content: @Composable (shapes: ListItemShapes) -> Unit) {
        rows += content
    }
}

/** Rows that belong together, under a heading if they have a [title]. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun RowGroup(
    modifier: Modifier = Modifier,
    title: String? = null,
    content: RowGroupScope.() -> Unit,
) {
    val rows = RowGroupScope().apply(content).rows
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (title != null) {
            Text(
                text = title,
                modifier = Modifier.padding(horizontal = 16.dp).semantics { heading() },
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.titleSmall,
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
            rows.forEachIndexed { index, row -> row(ListItemDefaults.segmentedShapes(index, rows.size)) }
        }
    }
}

/** A setting that is on or off. The whole row is the control. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SwitchRow(
    title: String,
    isOn: Boolean,
    onChange: (Boolean) -> Unit,
    shapes: ListItemShapes,
    modifier: Modifier = Modifier,
    text: String? = null,
) = SegmentedListItem(
    checked = isOn,
    onCheckedChange = onChange,
    shapes = shapes,
    modifier = modifier,
    verticalAlignment = Alignment.CenterVertically,
    colors = rowColors(),
    supportingContent = text?.let { { Text(it) } },
    trailingContent = { Switch(checked = isOn, onCheckedChange = null) },
) {
    Text(title)
}

/** Does something, or leads somewhere if it [isLink]. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ActionRow(
    title: String,
    onClick: () -> Unit,
    shapes: ListItemShapes,
    modifier: Modifier = Modifier,
    text: String? = null,
    icon: Int? = null,
    isLink: Boolean = false,
) = SegmentedListItem(
    onClick = onClick,
    shapes = shapes,
    modifier = modifier,
    verticalAlignment = Alignment.CenterVertically,
    colors = rowColors(),
    leadingContent = icon?.let { { Icon(painterResource(it), contentDescription = null) } },
    supportingContent = text?.let { { Text(it) } },
    trailingContent =
        if (isLink) {
            { Icon(painterResource(R.drawable.ic_next), contentDescription = null) }
        } else {
            null
        },
) {
    Text(title)
}

/** Only says something. A screen reader reads all of it at once. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun InfoRow(
    title: String,
    shapes: ListItemShapes,
    modifier: Modifier = Modifier,
    text: String? = null,
    icon: Int? = null,
    trailing: (@Composable () -> Unit)? = null,
) = SegmentedListItem(
    shapes = shapes,
    modifier = if (trailing == null) modifier.semantics(mergeDescendants = true) {} else modifier,
    verticalAlignment = Alignment.CenterVertically,
    colors = rowColors(),
    leadingContent = icon?.let { { Icon(painterResource(it), contentDescription = null) } },
    supportingContent = text?.let { { Text(it) } },
    trailingContent = trailing,
) {
    Text(title)
}

/** Rows lie on the background, where a sheet's color would not be seen. That a switch is on is for the switch to show. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun rowColors(): ListItemColors =
    ListItemDefaults.segmentedColors(
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        selectedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
        selectedContentColor = MaterialTheme.colorScheme.onSurface,
        selectedSupportingContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
    )
