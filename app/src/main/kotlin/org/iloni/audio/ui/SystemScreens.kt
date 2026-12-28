package org.iloni.audio.ui

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.LifecycleResumeEffect
import org.iloni.audio.R
import org.iloni.audio.diagnostics.BatteryUse
import org.iloni.audio.diagnostics.SOUND_ASSISTANT
import org.iloni.audio.service.PlayerListenerService

/** Android's own screens, for what only the user can change there. */
class SystemScreens(
    private val context: Context,
) {
    private val thisApp get() = Uri.fromParts("package", context.packageName, null)

    /** "Allow restricted settings" is in its menu, and permissions and the battery are rows in it. */
    fun openAppInfo() = openFirst(appInfo())

    /**
     * Android's question whether the app may always run in the background, which leads to Unrestricted in one tap. It says nothing
     * about an app that the user has Restricted, so that leads to the app's page.
     */
    @SuppressLint("BatteryLife") // Only against Google Play's rules. The effects end with the service.
    fun openBattery(now: BatteryUse) =
        if (now == BatteryUse.Restricted) {
            openAppInfo()
        } else {
            openFirst(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, thisApp), appInfo())
        }

    fun openSound() = openFirst(Intent(Settings.ACTION_SOUND_SETTINGS))

    fun openBluetooth() = openFirst(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))

    fun openSoundAssistant() =
        openFirst(
            context.packageManager.getLaunchIntentForPackage(SOUND_ASSISTANT),
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", SOUND_ASSISTANT, null)),
        )

    fun openNotifications() =
        openFirst(
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
        )

    /** The switch for this app, or the list of all apps where a maker has no such page. */
    fun openNotificationAccess() {
        val listener = ComponentName(context, PlayerListenerService::class.java).flattenToString()
        openFirst(
            Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, listener),
            Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS),
        )
    }

    private fun appInfo() = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, thisApp)

    /** The first one this device has. It can also have one and keep it from other apps. */
    private fun openFirst(vararg screens: Intent?) {
        for (screen in screens.filterNotNull()) {
            try {
                context.startActivity(screen)
                return
            } catch (_: ActivityNotFoundException) {
                continue
            } catch (_: SecurityException) {
                continue
            }
        }
        Toast.makeText(context, R.string.no_such_screen, Toast.LENGTH_LONG).show()
    }
}

/** What [read] says now, and again each time the user comes back to the app, for example from [SystemScreens]. */
@Composable
fun <T> rememberOnResume(
    key: Any?,
    read: () -> T,
): T {
    var value by remember(key) { mutableStateOf(read()) }
    val latestRead by rememberUpdatedState(read)
    LifecycleResumeEffect(key) {
        value = latestRead()
        onPauseOrDispose {}
    }
    return value
}
