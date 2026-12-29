package org.iloni.audio.ui.tune

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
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
 *
 * @param state what it is set to, in a few words, and never what the module does. That belongs in [help], like everything
 * else that explains.
 * @param openStateLines how many lines [state] may take while the card is open. Another line would move a slider that is
 * being dragged, and the controls show the same.
 * @param help the content of a [HelpDialog]
 */
@Composable
fun ModuleCard(
    title: String,
    state: String,
    fold: Fold,
    help: @Composable ColumnScope.() -> Unit,
    modifier: Modifier = Modifier,
    openStateLines: Int = 1,
    switch: ModuleSwitch? = null,
    warning: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    var isHelpOpen by rememberSaveable { mutableStateOf(false) }
    if (isHelpOpen) HelpDialog(title, onDismiss = { isHelpOpen = false }, content = help)
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        BoxWithConstraints {
            val forSwitch = if (switch == null) 0.dp else SWITCH + GAP
            val besideTitle = helpBesideTitle(title, within = maxWidth - PADDING * 2 - forSwitch)
            Column(modifier = Modifier.padding(horizontal = PADDING, vertical = CARD_TOP)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(GAP),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(modifier = Modifier.weight(1f)) {
                        Heading(title, state, fold, if (fold.isOpen) openStateLines else Int.MAX_VALUE)
                        // Over the heading and not in it, as it is a button of its own.
                        if (besideTitle != null) {
                            FadingHelpButton(
                                title = title,
                                isVisible = fold.isOpen,
                                onClick = { isHelpOpen = true },
                                // The card would cut off what is above it, and with that a part of what can be touched.
                                modifier = Modifier.offset(besideTitle.x, besideTitle.y.coerceAtLeast(-CARD_TOP)),
                                iconOffset = (besideTitle.y + CARD_TOP).coerceAtMost(0.dp),
                            )
                        }
                    }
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
                    ) {
                        if (besideTitle == null) {
                            HelpButton(title, onClick = { isHelpOpen = true }, Modifier.align(Alignment.End))
                        }
                        content()
                    }
                }
            }
        }
    }
}

@Composable
private fun FadingHelpButton(
    title: String,
    isVisible: Boolean,
    onClick: () -> Unit,
    iconOffset: Dp,
    modifier: Modifier = Modifier,
) = AnimatedVisibility(
    visible = isVisible,
    modifier = modifier,
    enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()),
    exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()),
) {
    HelpButton(title, onClick, iconOffset = iconOffset)
}

/**
 * Where the button for help is in a heading that is as wide as [within]: right after the title, which costs neither height nor
 * width. Null if there is no room for that, as in the narrowest columns or with very large text. It then has a line of its own.
 */
@Composable
private fun helpBesideTitle(
    title: String,
    within: Dp,
): DpOffset? {
    val size = rememberTextMeasurer().measure(title, MaterialTheme.typography.titleMedium, maxLines = 1).size
    return with(LocalDensity.current) {
        val icon = ARROW + GAP + size.width.toDp() + HELP_GAP
        if (icon + HELP_ICON > within) return null
        DpOffset(
            x = icon - (HELP_TARGET - HELP_ICON) / 2,
            y = HEADING_TOP + size.height.toDp() / 2 - HELP_TARGET / 2,
        )
    }
}

@Composable
private fun Heading(
    title: String,
    state: String,
    fold: Fold,
    stateLines: Int,
    modifier: Modifier = Modifier,
) {
    val foldState = stringResource(if (fold.isOpen) R.string.module_is_open else R.string.module_is_closed)
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.medium)
                .clickable(
                    onClickLabel =
                        stringResource(if (fold.isOpen) R.string.module_close else R.string.module_open),
                    role = Role.Button,
                ) { fold.onChange(!fold.isOpen) }
                .semantics { stateDescription = foldState }
                .heightIn(min = 56.dp),
        horizontalArrangement = Arrangement.spacedBy(GAP),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val turn by animateFloatAsState(if (fold.isOpen) 0f else 180f, MaterialTheme.motionScheme.fastSpatialSpec())
        Icon(
            painter = painterResource(R.drawable.ic_expand),
            contentDescription = null,
            modifier = Modifier.size(ARROW).graphicsLayer { rotationZ = turn },
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Column(modifier = Modifier.padding(vertical = HEADING_TOP)) {
            Text(title, modifier = Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
            Text(
                text = state,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                overflow = TextOverflow.Ellipsis,
                maxLines = stateLines,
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

private val PADDING = 16.dp
private val CARD_TOP = 4.dp
private val GAP = 12.dp
private val ARROW = 24.dp

/** How wide Material's is. */
private val SWITCH = 52.dp

/** With one line for the title and one for the state, this makes the 56 dp of a heading. */
private val HEADING_TOP = 6.dp
private val HELP_GAP = 6.dp
