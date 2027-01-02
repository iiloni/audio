package org.iloni.swell.ui.profiles

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import org.iloni.swell.R
import org.iloni.swell.data.Profile
import org.iloni.swell.data.ProfileId
import org.iloni.swell.routing.Connection
import org.iloni.swell.ui.ActionRow
import org.iloni.swell.ui.Destination
import org.iloni.swell.ui.InfoRow
import org.iloni.swell.ui.NameDialog
import org.iloni.swell.ui.PageScaffold
import org.iloni.swell.ui.RowGroup
import org.iloni.swell.ui.ScrollingColumn
import org.iloni.swell.ui.WrappingRow
import org.iloni.swell.ui.rowColors

/** From this width of the window on, the list stays on the left (docs/spec.md, 5.1). */
private val TWO_PANES_FROM = 600.dp

/** The list takes two fifths, up to this. */
private const val LIST_SHARE = 0.4f
private val WIDEST_LIST = 360.dp
private val WIDEST_DETAILS = 640.dp

/** Which dialog is open for the profile that is shown. */
enum class ProfileDialog { None, Create, Rename, Delete }

/**
 * The profiles, and what there is to know and do about one of them: beside the list, or as a second step on compact windows.
 *
 * @param opened the profile that was opened, or null. Wide windows then show the active one.
 */
@Composable
fun ProfilesScreen(
    state: ProfilesState,
    actions: ProfilesActions,
    opened: ProfileId?,
    onOpen: (ProfileId?) -> Unit,
    dialog: ProfileDialog,
    onDialog: (ProfileDialog) -> Unit,
    modifier: Modifier = Modifier,
) {
    val isWide = LocalWindowInfo.current.containerDpSize.width >= TWO_PANES_FROM
    // It can be deleted meanwhile, and then the list is what is left.
    val chosen = state.profiles.find { it.id == opened }
    val shown = chosen ?: state.profiles.find { it.isActive }.takeIf { isWide }
    val title = if (isWide || shown == null) stringResource(Destination.Profiles.label) else shown.name
    val onBack = { onOpen(null) }.takeIf { !isWide && shown != null }
    BackHandler(enabled = onBack != null) { onOpen(null) }

    // Out here, as the list is gone while a compact window shows a profile.
    val listScroll = rememberScrollState()

    PageScaffold(title, modifier, onBack) { insets ->
        val direction = LocalLayoutDirection.current
        val sides =
            PaddingValues(
                start = insets.calculateStartPadding(direction),
                end = insets.calculateEndPadding(direction),
            )
        val ends = PaddingValues(top = insets.calculateTopPadding(), bottom = insets.calculateBottomPadding())
        val list = @Composable { listModifier: Modifier ->
            ProfileList(
                state = state,
                actions = actions,
                shown = shown?.id.takeIf { isWide },
                onOpen = onOpen,
                onCreate = { onDialog(ProfileDialog.Create) },
                scroll = listScroll,
                insets = ends,
                modifier = listModifier,
            )
        }
        val details = @Composable { profile: ProfileDetails, detailsModifier: Modifier ->
            // Opens what was only shown, so that its dialog stays if the window becomes compact.
            val openDialog = { it: ProfileDialog ->
                onOpen(profile.id)
                onDialog(it)
            }
            // Another profile starts at its top.
            key(profile.id) { Details(profile, actions, openDialog, hasTitle = isWide, ends, detailsModifier) }
        }
        val body = Modifier.fillMaxSize().padding(sides).consumeWindowInsets(sides)
        if (isWide) {
            Row(modifier = body) {
                val width = LocalWindowInfo.current.containerDpSize.width * LIST_SHARE
                list(Modifier.width(width.coerceAtMost(WIDEST_LIST)).fillMaxHeight())
                if (shown != null) details(shown, Modifier.weight(1f).fillMaxHeight())
            }
        } else if (shown != null) {
            details(shown, body)
        } else {
            list(body)
        }
    }

    val names = state.profiles.mapTo(mutableSetOf()) { it.name } + state.unreadable
    when (dialog) {
        ProfileDialog.None -> {}

        ProfileDialog.Create -> {
            NameDialog(
                title = stringResource(R.string.new_profile),
                confirm = stringResource(R.string.create),
                initial = "",
                maxLength = Profile.MAX_NAME_LENGTH,
                taken = names,
                onDismiss = { onDialog(ProfileDialog.None) },
                onConfirm = {
                    onDialog(ProfileDialog.None)
                    actions.onCreate(it)
                },
            )
        }

        ProfileDialog.Rename -> {
            if (shown != null && !shown.isBypass) {
                NameDialog(
                    title = stringResource(R.string.rename_title),
                    confirm = stringResource(R.string.rename),
                    initial = shown.name,
                    maxLength = Profile.MAX_NAME_LENGTH,
                    taken = names - shown.name,
                    onDismiss = { onDialog(ProfileDialog.None) },
                    onConfirm = {
                        onDialog(ProfileDialog.None)
                        if (it != shown.name) actions.onRename(shown.id, it)
                    },
                )
            }
        }

        ProfileDialog.Delete -> {
            if (shown != null && !shown.isBypass) {
                DeleteDialog(
                    profile = shown,
                    onDismiss = { onDialog(ProfileDialog.None) },
                    onConfirm = {
                        onDialog(ProfileDialog.None)
                        actions.onDelete(shown.id)
                    },
                )
            }
        }
    }
}

@Composable
private fun ProfileList(
    state: ProfilesState,
    actions: ProfilesActions,
    shown: ProfileId?,
    onOpen: (ProfileId) -> Unit,
    onCreate: () -> Unit,
    scroll: ScrollState,
    insets: PaddingValues,
    modifier: Modifier = Modifier,
) {
    ScrollingColumn(insets, modifier, scroll, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        RowGroup(modifier = if (shown == null) Modifier else Modifier.selectableGroup()) {
            state.profiles.forEach { profile ->
                row { shapes ->
                    ProfileRow(profile, isShown = shown?.let { it == profile.id }, { onOpen(profile.id) }, shapes)
                }
            }
        }
        if (state.unreadable.isNotEmpty()) {
            RowGroup(title = stringResource(R.string.unreadable_title)) {
                state.unreadable.forEach { name ->
                    row { shapes ->
                        InfoRow(
                            name,
                            shapes,
                            text = stringResource(R.string.unreadable_text),
                            icon = R.drawable.ic_lock,
                        )
                    }
                }
            }
        }
        WrappingRow {
            Button(onClick = onCreate) { Text(stringResource(R.string.new_profile)) }
            OutlinedButton(onClick = actions.onImport) { Text(stringResource(R.string.import_file)) }
        }
    }
}

/** @param isShown whether its details are beside the list, or null if it leads to them */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ProfileRow(
    profile: ProfileDetails,
    isShown: Boolean?,
    onClick: () -> Unit,
    shapes: ListItemShapes,
) {
    val count = profile.connections.size
    val facts =
        listOfNotNull(
            stringResource(R.string.profile_active).takeIf { profile.isActive },
            stringResource(R.string.profile_default).takeIf { profile.isDefault },
            pluralStringResource(R.plurals.profile_connections, count, count).takeIf { count > 0 },
        ).joinToString(" · ")
    if (isShown == null) {
        ActionRow(profile.name, onClick, shapes, text = facts.ifEmpty { null }, isLink = true)
    } else {
        SegmentedListItem(
            selected = isShown,
            onClick = onClick,
            shapes = shapes,
            colors =
                ListItemDefaults.segmentedColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            supportingContent = if (facts.isEmpty()) null else ({ Text(facts) }),
        ) {
            Text(profile.name)
        }
    }
}

@Composable
private fun Details(
    profile: ProfileDetails,
    actions: ProfilesActions,
    onDialog: (ProfileDialog) -> Unit,
    hasTitle: Boolean,
    insets: PaddingValues,
    modifier: Modifier = Modifier,
) {
    ScrollingColumn(insets, modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Column(
            modifier = Modifier.width(WIDEST_DETAILS),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            if (hasTitle) {
                Text(
                    text = profile.name,
                    modifier = Modifier.padding(horizontal = 16.dp).semantics { heading() },
                    style = MaterialTheme.typography.headlineSmall,
                )
            }
            Summary(profile)
            Connections(profile, actions)
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Uses(profile, actions)
                if (!profile.isBypass) {
                    WrappingRow {
                        FilledTonalButton(onClick = { onDialog(ProfileDialog.Rename) }) {
                            Text(stringResource(R.string.rename))
                        }
                        FilledTonalButton(onClick = { actions.onDuplicate(profile.id) }) {
                            Text(stringResource(R.string.duplicate))
                        }
                        FilledTonalButton(onClick = { actions.onShare(profile.id) }) {
                            Text(stringResource(R.string.share_file))
                        }
                        OutlinedButton(onClick = { onDialog(ProfileDialog.Delete) }) {
                            Text(stringResource(R.string.delete))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Summary(profile: ProfileDetails) {
    val resources = LocalResources.current
    RowGroup(title = stringResource(R.string.summary_title)) {
        val lines = profile.settings?.summary(resources).orEmpty()
        lines.forEach { line -> row { shapes -> InfoRow(line.module, shapes, text = line.value) } }
        if (lines.isEmpty()) {
            row { shapes ->
                InfoRow(
                    title = stringResource(if (profile.isBypass) R.string.summary_bypass else R.string.summary_flat),
                    shapes = shapes,
                )
            }
        }
    }
}

@Composable
private fun Connections(
    profile: ProfileDetails,
    actions: ProfilesActions,
) {
    val resources = LocalResources.current
    RowGroup(title = stringResource(R.string.connections_title)) {
        profile.connections.forEach { connection ->
            row { shapes ->
                InfoRow(
                    title = connection.title(resources),
                    shapes = shapes,
                    text = connection.kindLabel(resources),
                    icon = connection.outputKind.icon,
                    trailing = { RemoveButton(connection, connection.title(resources), actions.onRemoveConnection) },
                )
            }
        }
        if (profile.connections.isEmpty()) {
            row { shapes -> InfoRow(stringResource(R.string.connections_none), shapes) }
        }
        row { shapes ->
            ActionRow(
                title = stringResource(R.string.add_connection),
                onClick = { actions.onAddConnection(profile.id) },
                shapes = shapes,
                icon = R.drawable.ic_add,
            )
        }
    }
}

@Composable
private fun RemoveButton(
    connection: Connection,
    label: String,
    onRemove: (Connection) -> Unit,
) = IconButton(onClick = { onRemove(connection) }) {
    Icon(painterResource(R.drawable.ic_close), stringResource(R.string.remove_connection, label))
}

/** What the profile is for: now, and for connections that have none. */
@Composable
private fun Uses(
    profile: ProfileDetails,
    actions: ProfilesActions,
) = RowGroup {
    row { shapes ->
        if (profile.isActive) {
            InfoRow(stringResource(R.string.is_active), shapes, icon = R.drawable.ic_check)
        } else {
            ActionRow(stringResource(R.string.use_now), { actions.onUse(profile.id) }, shapes)
        }
    }
    row { shapes ->
        if (profile.isDefault) {
            InfoRow(
                title = stringResource(R.string.is_default),
                shapes = shapes,
                text = stringResource(R.string.is_default_text),
                icon = R.drawable.ic_check,
            )
        } else {
            ActionRow(
                title = stringResource(R.string.make_default),
                onClick = { actions.onSetDefault(profile.id) },
                shapes = shapes,
                text = stringResource(R.string.make_default_text),
            )
        }
    }
}
