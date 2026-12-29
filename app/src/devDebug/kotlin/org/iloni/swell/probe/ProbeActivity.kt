package org.iloni.swell.probe

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.iloni.swell.ui.theme.SwellTheme

/** The tool's one screen. It is exported for the launcher, so it takes nothing from its intent. */
class ProbeActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent {
            val status by ProbeRunner.status.collectAsStateWithLifecycle()
            SwellTheme {
                ProbeScreen(
                    status = status,
                    onRun = { probe, args -> ProbeRunner.submit(this, probe, args, inForeground = false) },
                    onCopy = ::copyReport,
                )
            }
        }
    }

    private fun copyReport() {
        val report = ProbeStore(this).report()
        getSystemService(ClipboardManager::class.java)
            .setPrimaryClip(ClipData.newPlainText("Swell probe report", report.take(MAX_CLIP)))
    }

    companion object {
        /** A larger clip does not fit in one binder transaction; the whole report is in report.json. */
        private const val MAX_CLIP = 300_000
    }
}

private val neededPermissions =
    arrayOf(
        Manifest.permission.RECORD_AUDIO,
        Manifest.permission.BLUETOOTH_CONNECT,
        Manifest.permission.POST_NOTIFICATIONS,
    )

private val buttons =
    listOf(
        "A: band limits" to ("a" to Args.of()),
        "B: dynamics" to ("b" to Args.of()),
        "C: implementation" to ("c" to Args.of()),
        "D: list sessions" to ("d" to Args.of()),
        "D: muffle Spotify" to ("d" to Args.of("action" to "attach")),
        "D: follow Spotify" to ("d" to Args.of("action" to "follow")),
        "D: muffle session 0" to ("d" to Args.of("action" to "attach", "session" to "0")),
        "D: measure Spotify" to ("d" to Args.of("action" to "measure")),
        "D: release" to ("d" to Args.of("action" to "release")),
        "E: 10 min, mediaPlayback" to ("e" to Args.of("action" to "start", "type" to "mediaPlayback")),
        "E: 10 min, specialUse" to ("e" to Args.of("action" to "start", "type" to "specialUse")),
        "E: stop" to ("e" to Args.of("action" to "stop")),
        "F: visualizer" to ("f" to Args.of()),
        "G: what is connected" to ("g" to Args.of()),
        "G: sound settings snapshot" to ("g" to Args.of("action" to "snapshot")),
        "G: start recorder" to ("g" to Args.of("action" to "record")),
        "G: stop recorder" to ("g" to Args.of("action" to "stop")),
        "Rate change, 60 s" to ("rate" to Args.of()),
        "Path without effect" to ("path" to Args.of()),
        "Another equalizer: the app" to ("other" to Args.of("cases" to "app")),
        "Another equalizer: raw" to ("other" to Args.of("cases" to "raw")),
        "Listen: EQ" to ("listen" to Args.of("what" to "eq")),
        "Listen: MBC" to ("listen" to Args.of("what" to "mbc")),
        "Stop" to ("stop" to Args.of()),
    )

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProbeScreen(
    status: String,
    onRun: (String, Args) -> Unit,
    onCopy: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {}
    Scaffold(modifier = modifier) { insets ->
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(insets)
                    .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { permissions.launch(neededPermissions) }) {
                    Text("Permissions")
                }
                for ((label, command) in buttons) {
                    Button(onClick = { onRun(command.first, command.second) }) { Text(label) }
                }
                Button(onClick = onCopy) { Text("Copy report") }
            }
            SelectionContainer { Text(status, style = MaterialTheme.typography.bodySmall) }
        }
    }
}
