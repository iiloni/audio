package org.iloni.swell.ui.updates

import android.text.format.DateUtils
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import org.iloni.swell.R
import org.iloni.swell.diagnostics.AppInfo
import org.iloni.swell.ui.SystemScreens
import org.iloni.swell.ui.rememberOnResume
import org.iloni.swell.ui.rememberStoring
import org.iloni.swell.updates.AppUpdater
import org.iloni.swell.updates.UpdateState
import kotlin.time.Duration.Companion.minutes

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
                lastChecked = memory?.checkedAt?.let { timeSince(it) },
                // Android refuses to answer an app that does not declare the permission, as Swell Dev.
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

/** Such as "5 minutes ago", and kept up to date. */
@Composable
private fun timeSince(millis: Long): String {
    val justNow = stringResource(R.string.updates_just_now)
    var now by remember(millis) { mutableLongStateOf(System.currentTimeMillis()) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(millis, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                now = System.currentTimeMillis()
                delay(1.minutes)
            }
        }
    }
    // Also if the clock was set back since.
    if (now - millis < DateUtils.MINUTE_IN_MILLIS) return justNow
    return DateUtils.getRelativeTimeSpanString(millis, now, DateUtils.MINUTE_IN_MILLIS).toString()
}
