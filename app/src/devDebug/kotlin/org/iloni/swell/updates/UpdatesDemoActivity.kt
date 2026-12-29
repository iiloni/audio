package org.iloni.swell.updates

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.iloni.swell.diagnostics.AppInfo
import org.iloni.swell.ui.theme.SwellTheme
import org.iloni.swell.ui.updates.UpdateDialog
import org.iloni.swell.ui.updates.UpdatesActions
import org.iloni.swell.ui.updates.UpdatesPageState
import org.iloni.swell.ui.updates.UpdatesScreen
import java.io.File
import kotlin.time.Duration.Companion.milliseconds

/**
 * The announcement and the Updates page with an invented release, as Swell Dev has none. Each check for updates gives another
 * answer. Nothing is downloaded or installed.
 */
class UpdatesDemoActivity : ComponentActivity() {
    private var isAnnounced by mutableStateOf(false)
    private var page by mutableStateOf(UpdatesPageState(AVAILABLE, isDaily = true, "5 minutes ago", canInstall = false))
    private var work: Job? = null
    private var looks = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val app = AppInfo("Swell", "org.iloni.swell", "0.1.0", 1_300_000_001, isDev = true)
        val actions =
            UpdatesActions(
                onCheck = ::check,
                onDownload = ::download,
                onCancel = {
                    work?.cancel()
                    show(AVAILABLE)
                },
                onAllowInstalling = { page = page.copy(canInstall = true) },
                onInstall = {
                    say("Android's installer would open here.")
                    show(UpdateState.UpToDate)
                },
                onDaily = { page = page.copy(isDaily = it) },
                onOpenPage = { say("The browser would open $it") },
            )
        setContent {
            SwellTheme {
                UpdatesScreen(page, actions, app, onBack = ::finish)
                if (!isAnnounced) {
                    UpdateDialog("0.2.0", onLater = { isAnnounced = true }, onView = { isAnnounced = true })
                }
            }
        }
    }

    private fun check() {
        show(UpdateState.Checking)
        work =
            lifecycleScope.launch {
                delay(STEP * STEPS)
                show(ANSWERS[looks++ % ANSWERS.size])
            }
    }

    private fun download() {
        work =
            lifecycleScope.launch {
                repeat(STEPS) {
                    show(UpdateState.Downloading(UPDATE, UPDATE.release.apkSize * it / STEPS))
                    delay(STEP)
                }
                show(UpdateState.Verifying(UPDATE))
                delay(STEP * STEPS)
                show(UpdateState.Ready(UPDATE, File("")))
            }
    }

    private fun show(state: UpdateState) {
        page = page.copy(state = state)
    }

    private fun say(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()

    private companion object {
        const val STEPS = 20
        val STEP = 100.milliseconds

        val UPDATE =
            AvailableUpdate(
                Release(
                    version = ReleaseVersion(major = 0, minor = 2, patch = 0),
                    applicationId = "org.iloni.swell",
                    versionCode = 1_300_000_002,
                    signingCertSha256 = "",
                    apkSha256 = "",
                    apkSize = 5_000_000,
                ),
                ReleaseNotes.parse(
                    """
                    ### Features

                    - **tune:** draw each range's threshold on the graph ([#1](https://example.com))
                    - **profiles:** bind one profile to several cars ([#2](https://example.com))

                    ### Fixes

                    - keep the profile when headphones drop out for a moment ([#3](https://example.com))
                    """.trimIndent(),
                ),
            )
        val AVAILABLE = UpdateState.Available(UPDATE)
        val ANSWERS =
            listOf(
                UpdateState.Failed(UpdateProblem.Network),
                UpdateState.Failed(UpdateProblem.NoRelease),
                UpdateState.Failed(UpdateProblem.WrongKey),
                UpdateState.Failed(UpdateProblem.Damaged, UPDATE, isDownload = true),
                AVAILABLE,
            )
    }
}
