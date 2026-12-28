package org.iloni.audio.ui.updates

import android.text.format.DateUtils
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.iloni.audio.diagnostics.AppInfo
import org.iloni.audio.ui.SystemScreens
import org.iloni.audio.ui.rememberOnResume
import org.iloni.audio.ui.rememberStoring
import org.iloni.audio.updates.AppUpdater
import org.iloni.audio.updates.UpdateState

/** [UpdatesScreen] on the updater. */
@Composable
fun UpdatesPage(
    updater: AppUpdater,
    appInfo: AppInfo,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val screens = remember(context) { SystemScreens(context) }
    val storing = rememberStoring()
    val state by updater.state.collectAsStateWithLifecycle()
    val memory by updater.store.memory.collectAsStateWithLifecycle(initialValue = null)
    val announcement by updater.announcement.collectAsStateWithLifecycle()
    // Whoever is here sees it, and need not be told again elsewhere.
    LaunchedEffect(announcement) { if (announcement != null) updater.announced() }
    UpdatesScreen(
        page =
            UpdatesPageState(
                state = state,
                isDaily = memory?.isDaily,
                lastChecked = memory?.checkedAt?.let(::timeSince),
                // Android refuses to answer an app that does not declare the permission, as Audio Dev.
                canInstall =
                    rememberOnResume(state is UpdateState.Ready) {
                        state is UpdateState.Ready && screens.canInstallApps()
                    },
            ),
        actions =
            UpdatesActions(
                onCheck = { updater.check() },
                onDownload = { updater.download() },
                onCancel = { updater.cancel() },
                onAllowInstalling = screens::openInstallPermission,
                onInstall = { updater.install(screens::openInstaller) },
                onDaily = { storing { updater.store.setDaily(it) } },
                onOpenPage = screens::openPage,
            ),
        appInfo = appInfo,
        onBack = onBack,
        modifier = modifier,
    )
}

/** Such as "5 minutes ago". */
private fun timeSince(millis: Long): String {
    val now = System.currentTimeMillis()
    // The clock can have been set back since.
    return DateUtils.getRelativeTimeSpanString(minOf(millis, now), now, DateUtils.MINUTE_IN_MILLIS).toString()
}
