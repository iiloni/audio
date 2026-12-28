package org.iloni.audio.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import org.iloni.audio.R
import org.iloni.audio.service.DumpPermission
import org.iloni.audio.service.EnhancedAccess
import org.iloni.audio.service.EnhancedDetection
import org.iloni.audio.service.ShizukuState
import org.iloni.audio.ui.PageScaffold
import org.iloni.audio.ui.SystemScreens

/** Where setting up enhanced detection has got to. */
@Immutable
data class DetectionSetup(
    val detection: EnhancedDetection,
    val missing: Set<EnhancedAccess>,
    val shizuku: ShizukuState,
    val adbCommand: String,
    val isGranting: Boolean = false,
    /** What came of the last try through Shizuku. */
    val lastResult: DumpPermission.Result? = null,
    val legacyMode: Boolean = false,
)

/** Explains enhanced detection, and takes the user through its two steps in any order. */
@Composable
fun DetectionScreen(
    setup: DetectionSetup,
    onGrantThroughShizuku: () -> Unit,
    onCopyCommand: () -> Unit,
    screens: SystemScreens,
    onBack: () -> Unit,
    isDev: Boolean,
    modifier: Modifier = Modifier,
) = PageScaffold(stringResource(R.string.detection), isDev, modifier, onBack) { insets ->
    SettingsColumn(insets) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.detection_intro), style = MaterialTheme.typography.bodyLarge)
            Text(
                text = setup.detection.text(),
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.titleMedium,
            )
            if (setup.legacyMode) Text(stringResource(R.string.detection_legacy))
        }
        Step(
            title = stringResource(R.string.detection_step_permission),
            isDone = EnhancedAccess.DUMP_PERMISSION !in setup.missing,
        ) {
            PermissionStep(setup, onGrantThroughShizuku, onCopyCommand)
        }
        Step(
            title = stringResource(R.string.detection_step_access),
            isDone = EnhancedAccess.NOTIFICATION_ACCESS !in setup.missing,
        ) {
            Text(stringResource(R.string.detection_access_text))
            Button(onClick = screens::openNotificationAccess) { Text(stringResource(R.string.detection_access_open)) }
            Text(stringResource(R.string.detection_restricted_text))
            OutlinedButton(onClick = screens::openAppInfo) { Text(stringResource(R.string.open_app_info)) }
        }
    }
}

@Composable
private fun ColumnScope.PermissionStep(
    setup: DetectionSetup,
    onGrantThroughShizuku: () -> Unit,
    onCopyCommand: () -> Unit,
) {
    Text(stringResource(R.string.detection_permission_text))
    Text(
        stringResource(
            when (setup.shizuku) {
                ShizukuState.NOT_RUNNING -> R.string.shizuku_not_running
                ShizukuState.NOT_ALLOWED -> R.string.shizuku_will_ask
                ShizukuState.REFUSED -> R.string.shizuku_refused
                ShizukuState.READY -> R.string.shizuku_ready
            },
        ),
    )
    Button(
        onClick = onGrantThroughShizuku,
        enabled =
            !setup.isGranting && (setup.shizuku == ShizukuState.READY || setup.shizuku == ShizukuState.NOT_ALLOWED),
    ) {
        Text(stringResource(R.string.shizuku_grant))
    }
    val problem =
        when (setup.lastResult) {
            null, DumpPermission.Result.GRANTED -> null

            // Said above already, for as long as it is so.
            DumpPermission.Result.SHIZUKU_NOT_RUNNING -> null

            // The user can have allowed it in Shizuku since.
            DumpPermission.Result.REFUSED -> R.string.shizuku_was_refused.takeIf { setup.shizuku != ShizukuState.READY }

            DumpPermission.Result.FAILED -> R.string.shizuku_failed
        }
    if (problem != null) {
        Text(
            text = stringResource(problem),
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            color = MaterialTheme.colorScheme.error,
        )
    }
    Text(stringResource(R.string.adb_text))
    SelectionContainer {
        Text(setup.adbCommand, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodyMedium)
    }
    OutlinedButton(onClick = onCopyCommand) { Text(stringResource(R.string.adb_copy)) }
}

/** Shows how to do it until it [isDone], and then only that it is. */
@Composable
private fun Step(
    title: String,
    isDone: Boolean,
    content: @Composable ColumnScope.() -> Unit,
) = Card(
    modifier = Modifier.fillMaxWidth(),
    shape = MaterialTheme.shapes.extraLarge,
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
) {
    Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (isDone) Icon(painterResource(R.drawable.ic_check), contentDescription = null)
            Column {
                Text(title, modifier = Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                if (isDone) Text(stringResource(R.string.detection_step_done))
            }
        }
        if (!isDone) content()
    }
}
