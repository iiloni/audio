package org.iloni.audio.ui.profiles

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import org.iloni.audio.R
import org.iloni.audio.ui.hasRail

/**
 * Switches the profile in one tap, and offers what an output that isn't recognized needs. A small window that floats by the
 * button that opens it: above the toolbar, or beside the rail.
 *
 * @param button where that is in the app's window. It moves when the window changes, and this moves along and keeps its state.
 */
@Composable
fun ProfileSwitcherWindow(
    isOpen: Boolean,
    button: IntRect?,
    state: ProfileSwitcherState,
    actions: ProfileSwitcherActions,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val visibility = remember { MutableTransitionState(false) }
    visibility.targetState = isOpen
    if (button == null || (!visibility.currentState && !visibility.targetState)) return
    val isBeside = hasRail()
    val density = LocalDensity.current
    val top = with(density) { ScaffoldDefaults.contentWindowInsets.getTop(this).toDp() } + GAP
    val place = remember(button, isBeside, top, density) { BesideButton(button, isBeside, top, density) }
    val room =
        with(density) { DpSize(LocalWindowInfo.current.containerDpSize.width, place.highest.toDp()) }
    val isAtStart = isBeside == (LocalLayoutDirection.current == LayoutDirection.Ltr)
    val corner = TransformOrigin(if (isAtStart) 0f else 1f, 1f)
    Popup(
        popupPositionProvider = place,
        onDismissRequest = onDismissRequest,
        // Takes the focus, so that Back closes it and nothing else comes up over it.
        properties = PopupProperties(focusable = true),
    ) {
        AnimatedVisibility(
            visibleState = visibility,
            enter =
                scaleIn(MaterialTheme.motionScheme.fastSpatialSpec(), 0.8f, corner) +
                    fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()),
            exit =
                scaleOut(MaterialTheme.motionScheme.fastSpatialSpec(), 0.8f, corner) +
                    fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()),
        ) {
            val name = stringResource(R.string.switcher_title)
            Surface(
                modifier =
                    modifier
                        .width((WIDTH * density.fontScale.coerceIn(1f, 1.5f)).coerceAtMost(room.width - MARGIN * 2))
                        .heightIn(max = room.height)
                        .semantics { paneTitle = name },
                shape = MaterialTheme.shapes.extraLarge,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shadowElevation = 6.dp,
            ) {
                ProfileSwitcher(state, actions, onDone = onDismissRequest)
            }
        }
    }
}

/** With its end at that of the button and above it, or with [isBeside] next to it and from its foot up. */
internal class BesideButton(
    private val button: IntRect,
    private val isBeside: Boolean,
    top: Dp,
    density: Density,
) : PopupPositionProvider {
    private val top = with(density) { top.roundToPx() }
    private val gap = with(density) { GAP.roundToPx() }
    private val margin = with(density) { MARGIN.roundToPx() }

    /** Clear of the rail, which is wider than the button. */
    private val beside = with(density) { BESIDE.roundToPx() }
    private val foot = if (isBeside) button.bottom else button.top - gap

    /** How high the window can be. In a very low one it has to cover the button to be of use. */
    val highest = (foot - this.top).coerceAtLeast(with(density) { LOWEST.roundToPx() })

    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val width = popupContentSize.width
        val isLtr = layoutDirection == LayoutDirection.Ltr
        val x =
            when {
                isBeside -> if (isLtr) button.right + beside else button.left - beside - width
                else -> if (isLtr) button.right - width else button.left
            }
        return IntOffset(
            x = x.coerceIn(margin, (windowSize.width - margin - width).coerceAtLeast(margin)),
            y = (foot - popupContentSize.height).coerceAtLeast(top),
        )
    }
}

private val WIDTH = 336.dp
private val LOWEST = 200.dp
private val MARGIN = 16.dp
private val GAP = 12.dp
private val BESIDE = 28.dp

/** The window's content. [onDone] follows every choice that leaves nothing more to do here. */
@Composable
internal fun ProfileSwitcher(
    state: ProfileSwitcherState,
    actions: ProfileSwitcherActions,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val newOutput = state.newOutput
    // Starts over with another output, so that a tap can never bind one that has just connected.
    var isBinding by rememberSaveable(newOutput?.id) { mutableStateOf(false) }
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (newOutput != null && isBinding) {
            Title(stringResource(R.string.bind_title, newOutput.name))
            ProfileList(state.profiles) { profile, index ->
                ProfileRow(profile, index, state.profiles.size, onClick = {
                    actions.onBindOutput(newOutput.id, profile.id)
                    onDone()
                })
            }
            TextButton(onClick = { isBinding = false }, modifier = Modifier.align(Alignment.End)) {
                Text(stringResource(R.string.cancel))
            }
        } else {
            Title(state.profileName(), stringResource(R.string.switcher_output, state.outputName()))
            if (newOutput != null) {
                NewOutputCard(
                    output = newOutput,
                    canBind = state.profiles.isNotEmpty(),
                    onBind = { isBinding = true },
                    onCreateProfile = {
                        actions.onCreateProfile(newOutput.id)
                        onDone()
                    },
                )
            }
            state.hint?.let { HintCard(it, onAllowBluetooth = actions.onAllowBluetooth) }
            AutoSwitchRow(
                isOn = state.isAutoSwitchOn,
                onChange = actions.onAutoSwitchChange,
                enabled = state.profiles.isNotEmpty(),
            )
            if (state.profiles.isEmpty()) {
                Text(
                    text = stringResource(R.string.switcher_empty),
                    modifier = Modifier.padding(horizontal = 16.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyLarge,
                )
            } else {
                ProfileList(state.profiles, Modifier.selectableGroup()) { profile, index ->
                    SelectableProfileRow(
                        profile = profile,
                        index = index,
                        count = state.profiles.size,
                        isActive = profile.id == state.activeProfileId,
                        onClick = {
                            actions.onSelectProfile(profile.id)
                            onDone()
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun Title(
    text: String,
    supportingText: String? = null,
) {
    Column(modifier = Modifier.padding(start = 16.dp, top = 4.dp, end = 16.dp)) {
        Text(text, modifier = Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
        if (supportingText != null) {
            Text(
                text = supportingText,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
private fun NewOutputCard(
    output: OutputItem,
    canBind: Boolean,
    onBind: () -> Unit,
    onCreateProfile: () -> Unit,
) {
    Card(
        colors =
            CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
            ),
        shape = MaterialTheme.shapes.large,
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = stringResource(R.string.new_output_title, output.name),
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                text =
                    stringResource(if (canBind) R.string.new_output_text else R.string.new_output_text_no_profiles),
                style = MaterialTheme.typography.bodyMedium,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                // Material's narrower padding, with which both fit beside each other.
                val padding = ButtonDefaults.contentPaddingFor(ButtonDefaults.MinHeight)
                if (canBind) {
                    Button(onClick = onBind, contentPadding = padding) { Text(stringResource(R.string.bind_output)) }
                }
                // The default outline is lost on this container.
                val color = MaterialTheme.colorScheme.onTertiaryContainer
                OutlinedButton(
                    onClick = onCreateProfile,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = color),
                    border = BorderStroke(1.dp, color),
                    contentPadding = padding,
                ) {
                    Text(stringResource(R.string.create_profile))
                }
            }
        }
    }
}

/** What would help to recognize the output. */
@Composable
private fun HintCard(
    hint: OutputHint,
    onAllowBluetooth: () -> Unit,
) {
    Card(shape = MaterialTheme.shapes.large) {
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(hint.title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(hint.text), style = MaterialTheme.typography.bodyMedium)
            if (hint.asksForBluetooth) {
                Button(onClick = onAllowBluetooth) { Text(stringResource(R.string.allow_bluetooth)) }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun AutoSwitchRow(
    isOn: Boolean,
    onChange: (Boolean) -> Unit,
    enabled: Boolean,
) {
    val explanation =
        when {
            !enabled -> R.string.auto_switch_unavailable
            isOn -> R.string.auto_switch_on
            else -> R.string.auto_switch_off
        }
    SegmentedListItem(
        checked = isOn,
        onCheckedChange = onChange,
        shapes = ListItemDefaults.segmentedShapes(index = 0, count = 1),
        enabled = enabled,
        verticalAlignment = Alignment.CenterVertically,
        // The switch shows the state. In a selected row's color it would look like the active profile.
        colors =
            ListItemDefaults.segmentedColors(
                selectedContainerColor = MaterialTheme.colorScheme.surface,
                selectedContentColor = MaterialTheme.colorScheme.onSurface,
                selectedSupportingContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            ),
        supportingContent = { Text(stringResource(explanation)) },
        // The row is the control.
        trailingContent = { Switch(checked = isOn, onCheckedChange = null, enabled = enabled) },
    ) {
        Text(stringResource(R.string.auto_switch))
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ProfileList(
    profiles: List<ProfileItem>,
    modifier: Modifier = Modifier,
    row: @Composable ColumnScope.(profile: ProfileItem, index: Int) -> Unit,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
        profiles.forEachIndexed { index, profile -> row(profile, index) }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SelectableProfileRow(
    profile: ProfileItem,
    index: Int,
    count: Int,
    isActive: Boolean,
    onClick: () -> Unit,
) {
    SegmentedListItem(
        selected = isActive,
        onClick = onClick,
        shapes = ListItemDefaults.segmentedShapes(index, count),
        trailingContent = {
            if (isActive) Icon(painterResource(R.drawable.ic_check), contentDescription = null)
        },
    ) {
        Text(profile.name)
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ProfileRow(
    profile: ProfileItem,
    index: Int,
    count: Int,
    onClick: () -> Unit,
) {
    SegmentedListItem(onClick = onClick, shapes = ListItemDefaults.segmentedShapes(index, count)) {
        Text(profile.name)
    }
}
