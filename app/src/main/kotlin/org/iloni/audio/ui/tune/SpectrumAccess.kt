package org.iloni.audio.ui.tune

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import org.iloni.audio.R

/** Whether the spectrum may be shown, and the way to allow it. */
internal class SpectrumAccess(
    val isGranted: Boolean,
    /** Says why Android will ask for the microphone, and then lets it ask. */
    val request: () -> Unit,
)

@Composable
internal fun rememberSpectrumAccess(): SpectrumAccess {
    val context = LocalContext.current
    val activity = LocalActivity.current
    var isGranted by remember { mutableStateOf(context.mayRecord()) }
    var isExplaining by rememberSaveable { mutableStateOf(false) }
    var isRefused by rememberSaveable { mutableStateOf(false) }
    var askedAtMs by rememberSaveable { mutableLongStateOf(0) }
    var hadRefusedOnce by rememberSaveable { mutableStateOf(false) }

    fun hasRefusedOnce() = activity?.shouldShowRequestPermissionRationale(MICROPHONE) == true
    val launcher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            isGranted = granted
            val answeredAfterMs = SystemClock.elapsedRealtime() - askedAtMs
            isRefused = !granted && isRefusedForGood(hadRefusedOnce, hasRefusedOnce(), answeredAfterMs)
            if (isRefused) isExplaining = true
        }
    // It can also be changed in Android's settings.
    LifecycleResumeEffect(context) {
        isGranted = context.mayRecord()
        onPauseOrDispose {}
    }
    if (isExplaining && !isGranted) {
        Explanation(
            isRefused = isRefused,
            // Forgotten each time, so that a wrong guess never keeps Android from asking.
            onDismiss = {
                isExplaining = false
                isRefused = false
            },
            onContinue = {
                isExplaining = false
                if (isRefused) {
                    isRefused = false
                    context.openAppSettings()
                } else {
                    hadRefusedOnce = hasRefusedOnce()
                    askedAtMs = SystemClock.elapsedRealtime()
                    launcher.launch(MICROPHONE)
                }
            },
        )
    }
    return SpectrumAccess(isGranted) { isExplaining = true }
}

/**
 * Whether Android will not ask again. It does not say so. It asks for the last time after one refusal, which it does tell of,
 * and from then on it answers by itself, faster than anybody could. Closing its dialog without an answer is no refusal.
 */
internal fun isRefusedForGood(
    hadRefusedOnce: Boolean,
    hasRefusedOnce: Boolean,
    answeredAfterMs: Long,
): Boolean = !hasRefusedOnce && (hadRefusedOnce || answeredAfterMs < FASTEST_ANSWER_MS)

private const val FASTEST_ANSWER_MS = 1_000

@Composable
private fun Explanation(
    isRefused: Boolean,
    onDismiss: () -> Unit,
    onContinue: () -> Unit,
) = AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(stringResource(R.string.spectrum_offer_title)) },
    text = {
        Text(stringResource(if (isRefused) R.string.spectrum_offer_text_denied else R.string.spectrum_offer_text))
    },
    confirmButton = {
        TextButton(onClick = onContinue) {
            Text(stringResource(if (isRefused) R.string.spectrum_open_settings else R.string.spectrum_continue))
        }
    },
    dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
)

private const val MICROPHONE = Manifest.permission.RECORD_AUDIO

private fun Context.mayRecord() =
    ContextCompat.checkSelfPermission(this, MICROPHONE) == PackageManager.PERMISSION_GRANTED

private fun Context.openAppSettings() =
    startActivity(
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)),
    )
