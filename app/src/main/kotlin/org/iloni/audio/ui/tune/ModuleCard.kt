package org.iloni.audio.ui.tune

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import org.iloni.audio.R

/** Whether a card's controls are shown, and what changes that. */
@Immutable
data class Fold(
    val isOpen: Boolean,
    val onChange: (isOpen: Boolean) -> Unit,
)

/** The switch of a module, for those that have one. */
@Immutable
data class ModuleSwitch(
    val isOn: Boolean,
    val onChange: (isOn: Boolean) -> Unit,
)

/**
 * One module: what it is, what it is set to and its switch, with its controls in a part that folds away. A [warning] is
 * shown in either state.
 */
@Composable
fun ModuleCard(
    title: String,
    summary: String,
    fold: Fold,
    modifier: Modifier = Modifier,
    switch: ModuleSwitch? = null,
    warning: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Heading(title, summary, fold, Modifier.weight(1f))
                if (switch != null) {
                    val description = stringResource(R.string.module_switch, title)
                    Switch(
                        checked = switch.isOn,
                        onCheckedChange = switch.onChange,
                        modifier = Modifier.semantics { contentDescription = description },
                    )
                }
            }
            if (warning != null) Notice(warning, Modifier.padding(vertical = 8.dp))
            AnimatedVisibility(visible = fold.isOpen) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    content = content,
                )
            }
        }
    }
}

@Composable
private fun Heading(
    title: String,
    summary: String,
    fold: Fold,
    modifier: Modifier = Modifier,
) {
    val state = stringResource(if (fold.isOpen) R.string.module_is_open else R.string.module_is_closed)
    Row(
        modifier =
            modifier
                .clip(MaterialTheme.shapes.medium)
                .clickable(
                    onClickLabel =
                        stringResource(if (fold.isOpen) R.string.module_close else R.string.module_open),
                    role = Role.Button,
                ) { fold.onChange(!fold.isOpen) }
                .semantics { stateDescription = state }
                .heightIn(min = 56.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val turn by animateFloatAsState(if (fold.isOpen) 0f else 180f, MaterialTheme.motionScheme.fastSpatialSpec())
        Icon(
            painter = painterResource(R.drawable.ic_expand),
            contentDescription = null,
            modifier = Modifier.graphicsLayer { rotationZ = turn },
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Column(modifier = Modifier.padding(vertical = 4.dp)) {
            Text(title, modifier = Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
            Text(
                text = summary,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

/** Something the user should know, with a sign that does not depend on its color. */
@Composable
fun Notice(
    text: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(painterResource(R.drawable.ic_warning), contentDescription = null)
            Text(text, style = MaterialTheme.typography.bodyMedium)
        }
    }
}
