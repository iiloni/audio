package org.iloni.swell.ui.updates

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.iloni.swell.R
import org.iloni.swell.updates.AppUpdater

/** Tells the user of a new version, once, and not before they have a moment for it, which is when it [canInterrupt]. */
@Composable
fun UpdateAnnouncement(
    updater: AppUpdater,
    canInterrupt: Boolean,
    onView: () -> Unit,
) {
    val announcement by updater.announcement.collectAsStateWithLifecycle()
    val version = announcement?.release?.version ?: return
    // It stays once it is there: the dialog itself lies over the window, which is then no moment to interrupt.
    var isShown by rememberSaveable(version.tag) { mutableStateOf(false) }
    LaunchedEffect(canInterrupt) { if (canInterrupt) isShown = true }
    if (isShown) {
        UpdateDialog(
            version = version.toString(),
            onLater = { updater.announced() },
            onView = {
                updater.announced()
                onView()
            },
        )
    }
}

@Composable
fun UpdateDialog(
    version: String,
    onLater: () -> Unit,
    onView: () -> Unit,
    modifier: Modifier = Modifier,
) = AlertDialog(
    onDismissRequest = onLater,
    confirmButton = { Button(onClick = onView) { Text(stringResource(R.string.update_view)) } },
    modifier = modifier,
    dismissButton = { TextButton(onClick = onLater) { Text(stringResource(R.string.update_later)) } },
    title = { Text(stringResource(R.string.update_available, version)) },
    text = { Text(stringResource(R.string.update_announcement)) },
)
