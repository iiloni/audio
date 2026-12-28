package org.iloni.audio.ui.updates

import android.text.format.Formatter
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import org.iloni.audio.R
import org.iloni.audio.diagnostics.AppInfo
import org.iloni.audio.ui.ActionRow
import org.iloni.audio.ui.InfoRow
import org.iloni.audio.ui.PageScaffold
import org.iloni.audio.ui.RowGroup
import org.iloni.audio.ui.SwitchRow
import org.iloni.audio.ui.settings.SettingsColumn
import org.iloni.audio.updates.ReleaseAddress
import org.iloni.audio.updates.ReleaseNotes
import org.iloni.audio.updates.UpdateProblem
import org.iloni.audio.updates.UpdateState

/** What the page shows. */
@Immutable
data class UpdatesPageState(
    val state: UpdateState,
    /** Null while it is not known. */
    val isDaily: Boolean? = null,
    /** When GitHub last answered, in words. */
    val lastChecked: String? = null,
    /** Whether Android lets this app open the installer. */
    val canInstall: Boolean = true,
)

/** What the page can ask for. */
@Immutable
data class UpdatesActions(
    val onCheck: () -> Unit,
    val onDownload: () -> Unit,
    val onCancel: () -> Unit,
    val onAllowInstalling: () -> Unit,
    val onInstall: () -> Unit,
    val onDaily: (isOn: Boolean) -> Unit,
    /** Opens an address of [ReleaseAddress] in the browser. */
    val onOpenPage: (url: String) -> Unit,
)

/** How far an update has got, what it brings, and the one next step. */
@Composable
fun UpdatesScreen(
    page: UpdatesPageState,
    actions: UpdatesActions,
    appInfo: AppInfo,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) = PageScaffold(
    title = stringResource(R.string.updates),
    modifier = modifier,
    onBack = onBack,
) { insets ->
    SettingsColumn(insets) {
        Status(page, actions, appInfo)
        page.state.update?.let { update ->
            Notes(
                version = update.release.version.toString(),
                notes = update.notes,
                onOpen = { actions.onOpenPage(ReleaseAddress.page(update.release.version)) },
            )
        }
        if (page.isDaily != null && page.state != UpdateState.Unsupported) {
            RowGroup {
                row { shapes ->
                    SwitchRow(
                        title = stringResource(R.string.updates_daily),
                        isOn = page.isDaily,
                        onChange = actions.onDaily,
                        shapes = shapes,
                        text =
                            stringResource(
                                if (page.isDaily) R.string.updates_daily_on else R.string.updates_daily_off,
                            ),
                    )
                }
            }
        }
        RowGroup {
            row { shapes ->
                InfoRow(
                    title = stringResource(R.string.updates_installed),
                    shapes = shapes,
                    text = stringResource(R.string.version, appInfo.versionName, appInfo.versionCode),
                )
            }
            row { shapes ->
                ActionRow(
                    title = stringResource(R.string.updates_all),
                    onClick = { actions.onOpenPage(ReleaseAddress.ALL_RELEASES) },
                    shapes = shapes,
                    text = ReleaseAddress.ALL_RELEASES.removePrefix("https://"),
                    isLink = true,
                )
            }
        }
        if (page.state != UpdateState.Unsupported) {
            Text(
                text = stringResource(R.string.updates_online),
                modifier = Modifier.padding(horizontal = 16.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

/** The one next step. It is with the state, as the notes below can be long and the app's toolbar has the foot. */
@Composable
private fun NextStep(
    page: UpdatesPageState,
    actions: UpdatesActions,
) {
    when (val state = page.state) {
        UpdateState.Unsupported -> {}

        UpdateState.Idle, UpdateState.UpToDate -> {
            Step(stringResource(R.string.updates_check), actions.onCheck)
        }

        UpdateState.Checking -> {
            Step(stringResource(R.string.updates_check), actions.onCheck, isEnabled = false)
        }

        is UpdateState.Available -> {
            val version =
                state.update.release.version
                    .toString()
            Step(
                action = stringResource(R.string.updates_download, version),
                onClick = actions.onDownload,
                text = stringResource(R.string.updates_download_text, size(state.update.release.apkSize)),
            )
        }

        is UpdateState.Downloading, is UpdateState.Verifying -> {
            OutlinedButton(onClick = actions.onCancel) { Text(stringResource(R.string.updates_cancel)) }
        }

        is UpdateState.Ready -> {
            if (page.canInstall) {
                Step(
                    action = stringResource(R.string.updates_install),
                    onClick = actions.onInstall,
                    text = stringResource(R.string.updates_install_text),
                )
            } else {
                Step(
                    action = stringResource(R.string.updates_allow),
                    onClick = actions.onAllowInstalling,
                    text = stringResource(R.string.updates_allow_text),
                )
            }
        }

        is UpdateState.Failed -> {
            if (state.update != null) {
                Step(stringResource(R.string.updates_download_again), actions.onDownload)
            } else {
                Step(stringResource(R.string.updates_check), actions.onCheck)
            }
        }
    }
}

/** @param text what the user should know before they do it */
@Composable
private fun Step(
    action: String,
    onClick: () -> Unit,
    text: String? = null,
    isEnabled: Boolean = true,
) = Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
    if (text != null) {
        Text(
            text = text,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
    Button(onClick = onClick, enabled = isEnabled) { Text(action) }
}

@Composable
private fun Status(
    page: UpdatesPageState,
    actions: UpdatesActions,
    appInfo: AppInfo,
) = PageCard {
    val state = page.state
    Column(
        modifier = Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = state.title(),
            modifier = Modifier.semantics { heading() },
            style = MaterialTheme.typography.titleLarge,
        )
        state.text(appInfo, page.lastChecked)?.let { Text(it) }
    }
    if ((state as? UpdateState.Ready)?.isRefused == true) {
        Text(
            text = stringResource(R.string.updates_no_installer),
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            color = MaterialTheme.colorScheme.error,
        )
    }
    if (state is UpdateState.Downloading) {
        // Not in the live region, which would read out every step.
        val all = state.update.release.apkSize
        LinearProgressIndicator(progress = { state.bytes.toFloat() / all }, modifier = Modifier.fillMaxWidth())
        Text(
            text = stringResource(R.string.updates_downloaded, size(state.bytes), size(all)),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
    } else if (state == UpdateState.Checking || state is UpdateState.Verifying) {
        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
    }
    NextStep(page, actions)
}

@Composable
private fun UpdateState.title(): String {
    val version =
        update
            ?.release
            ?.version
            ?.toString()
            .orEmpty()
    return when (this) {
        UpdateState.Unsupported -> stringResource(R.string.updates_unsupported)
        UpdateState.Idle -> stringResource(R.string.updates_idle)
        UpdateState.Checking -> stringResource(R.string.updates_checking)
        UpdateState.UpToDate -> stringResource(R.string.updates_up_to_date)
        is UpdateState.Available -> stringResource(R.string.update_available, version)
        is UpdateState.Downloading -> stringResource(R.string.updates_downloading, version)
        is UpdateState.Verifying -> stringResource(R.string.updates_verifying, version)
        is UpdateState.Ready -> stringResource(R.string.updates_ready, version)
        is UpdateState.Failed -> stringResource(problem.title(isDownload))
    }
}

@Composable
private fun UpdateState.text(
    appInfo: AppInfo,
    lastChecked: String?,
): String? =
    when (this) {
        UpdateState.Unsupported -> {
            stringResource(R.string.updates_unsupported_text, appInfo.name)
        }

        UpdateState.Idle, UpdateState.UpToDate -> {
            lastChecked?.let { stringResource(R.string.updates_last_checked, it) }
        }

        is UpdateState.Ready -> {
            stringResource(R.string.updates_ready_text)
        }

        is UpdateState.Failed -> {
            stringResource(problem.text)
        }

        UpdateState.Checking, is UpdateState.Available, is UpdateState.Downloading, is UpdateState.Verifying -> {
            null
        }
    }

@StringRes
private fun UpdateProblem.title(isDownload: Boolean) =
    when (this) {
        UpdateProblem.NoRelease -> {
            R.string.updates_none
        }

        UpdateProblem.WrongKey -> {
            R.string.updates_wrong_key
        }

        UpdateProblem.Damaged, UpdateProblem.WrongApp, UpdateProblem.WrongVersion, UpdateProblem.Storage -> {
            R.string.updates_download_failed
        }

        UpdateProblem.Network, UpdateProblem.RateLimited, UpdateProblem.BadRelease -> {
            if (isDownload) R.string.updates_download_failed else R.string.updates_check_failed
        }
    }

@get:StringRes
private val UpdateProblem.text
    get() =
        when (this) {
            UpdateProblem.Network -> R.string.updates_network
            UpdateProblem.RateLimited -> R.string.updates_rate_limited
            UpdateProblem.NoRelease -> R.string.updates_none_text
            UpdateProblem.BadRelease -> R.string.updates_bad_release
            UpdateProblem.Damaged -> R.string.updates_damaged
            UpdateProblem.WrongApp -> R.string.updates_wrong_app
            UpdateProblem.WrongVersion -> R.string.updates_wrong_version
            UpdateProblem.WrongKey -> R.string.updates_wrong_key_text
            UpdateProblem.Storage -> R.string.updates_storage
        }

/** What the update changes. The text is GitHub's, so it is shown as it is, without links. */
@Composable
private fun Notes(
    version: String,
    notes: ReleaseNotes?,
    onOpen: () -> Unit,
) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    val sections = notes?.sections.orEmpty()
    PageCard {
        Text(
            text = stringResource(R.string.updates_notes, version),
            modifier = Modifier.semantics { heading() },
            style = MaterialTheme.typography.titleLarge,
        )
        if (sections.isEmpty()) Text(stringResource(R.string.updates_notes_none))
        sections.forEach { section ->
            Text(
                text = section.title,
                modifier = Modifier.semantics { heading() },
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.titleSmall,
            )
            section.changes.forEach { Text(it.text()) }
        }
        if (notes != null && notes.more > 0) {
            Text(pluralStringResource(R.plurals.updates_notes_more, notes.more, notes.more))
        }
    }
    RowGroup {
        row { shapes ->
            ActionRow(stringResource(R.string.updates_notes_all), onOpen, shapes, isLink = true)
        }
    }
}

@Composable
private fun ReleaseNotes.Change.text() =
    buildAnnotatedString {
        if (scope != null) withStyle(SpanStyle(fontWeight = FontWeight.Medium)) { append("$scope: ") }
        append(text)
    }

@Composable
private fun PageCard(content: @Composable ColumnScope.() -> Unit) =
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content,
        )
    }

@Composable
private fun size(bytes: Long): String = Formatter.formatShortFileSize(LocalContext.current, bytes)

/** The state in a line, for the row in Settings that leads here. */
@Composable
internal fun UpdateState.summary(): String =
    when (this) {
        UpdateState.Idle, UpdateState.Checking, is UpdateState.Failed -> stringResource(R.string.updates_text)
        else -> title()
    }
