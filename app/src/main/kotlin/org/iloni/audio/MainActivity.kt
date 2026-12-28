package org.iloni.audio

import android.content.Intent
import android.database.sqlite.SQLiteException
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.iloni.audio.data.ProfileId
import org.iloni.audio.routing.BluetoothAccess
import org.iloni.audio.routing.Connection
import org.iloni.audio.routing.label
import org.iloni.audio.ui.AudioApp
import org.iloni.audio.ui.banners.TuneNotice
import org.iloni.audio.ui.profiles.ProfileSwitcherActions
import org.iloni.audio.ui.profiles.ProfilesDestination
import org.iloni.audio.ui.profiles.newProfileName
import org.iloni.audio.ui.profiles.profileIdOf
import org.iloni.audio.ui.profiles.toSwitcherState
import org.iloni.audio.ui.settings.SettingsDestination
import org.iloni.audio.ui.theme.AudioAppTheme
import org.iloni.audio.ui.tune.TuneDestination
import java.io.IOException

class MainActivity : ComponentActivity() {
    private val container by lazy { (application as AudioApplication).container }

    private var creating: Job? = null

    private var askedForBluetoothAt = 0L
    private val bluetoothRequest =
        registerForActivityResult(RequestPermission()) { isGranted ->
            container.bluetoothAccess.refresh()
            // After two refusals Android does not ask any more, and answers sooner than a person could.
            val isBlocked = SystemClock.elapsedRealtime() - askedForBluetoothAt < NOBODY_ANSWERS_WITHIN_MS
            if (!isGranted && isBlocked) openAppSettings()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val actions = switcherActions()
        setContent {
            val settings by container.settings.settings.collectAsStateWithLifecycle(initialValue = null)
            val library by container.profiles.library.collectAsStateWithLifecycle(initialValue = null)
            // Routing works as long as this is collected, so also without the service while the app is on the screen.
            val output by container.router.output.collectAsStateWithLifecycle()
            val canReadBluetooth by container.bluetoothAccess.isGranted.collectAsStateWithLifecycle()
            // Draws nothing until both are read, rather than flash in another theme or without the profile.
            settings?.let { settings ->
                library?.let { library ->
                    val switcher =
                        library.toSwitcherState(
                            bypassName = stringResource(R.string.bypass),
                            output = output,
                            outputName = output?.label(this),
                            isAutoSwitchOn = settings.isAutoSwitchOn,
                            canReadBluetooth = canReadBluetooth,
                        )
                    AudioAppTheme(settings.appearance) {
                        AudioApp(
                            switcher = switcher,
                            switcherActions = actions,
                            profiles = {
                                ProfilesDestination(
                                    sources = container.backupSources,
                                    isDev = container.appInfo.isDev,
                                    onUse = { id -> store(R.string.select_failed) { container.profiles.select(id) } },
                                    canReadBluetooth = canReadBluetooth,
                                    onAllowBluetooth = actions.onAllowBluetooth,
                                )
                            },
                            settings = {
                                SettingsDestination(
                                    sources = container.settingsSources,
                                    canReadBluetooth = canReadBluetooth,
                                    onAllowBluetooth = actions.onAllowBluetooth,
                                )
                            },
                        ) { onOpenSwitcher ->
                            TuneDestination(
                                sources = container.tuneSources,
                                isDev = container.appInfo.isDev,
                                onChooseProfile = onOpenSwitcher,
                                onCreateProfile = ::createProfile,
                                notice = { TuneNotice(container.noticeSources) },
                            )
                        }
                    }
                }
            }
        }
    }

    /**
     * Android always allows it while the app is on the screen, so a start that was refused is made up for here. Not in
     * onStart, which a tap on the notification does not lead to while the app is open.
     */
    override fun onResume() {
        super.onResume()
        container.processing.startIfOn()
        // It can have been given in Android's settings.
        container.bluetoothAccess.refresh()
    }

    /** A second tap before the first has shown an effect would make another one. */
    private fun createProfile() {
        if (creating?.isActive == true) return
        creating =
            store(R.string.select_failed) {
                container.profiles.select(container.profiles.create(getString(R.string.first_profile)))
            }
    }

    private fun switcherActions() =
        ProfileSwitcherActions(
            onSelectProfile = { id ->
                store(R.string.select_failed) { container.profiles.select(profileIdOf(id)) }
            },
            onAutoSwitchChange = { isOn -> store { container.settings.setAutoSwitchOn(isOn) } },
            onBindOutput = { outputId, profileId -> store { bind(outputId) { profileIdOf(profileId) } } },
            onCreateProfile = { outputId ->
                store { bind(outputId) { container.profiles.create(it.newProfileName(this)) } }
            },
            onAllowBluetooth = {
                askedForBluetoothAt = SystemClock.elapsedRealtime()
                bluetoothRequest.launch(BluetoothAccess.PERMISSION)
            },
        )

    /** Only if it is still the output that was shown. The router then selects the profile. */
    private suspend fun bind(
        outputId: String,
        profile: suspend (Connection) -> ProfileId,
    ) {
        val output = container.router.output.value
        val connection = output?.takeIf { it.key == outputId }?.connection ?: return
        // A new profile without its output would be of no use.
        withContext(NonCancellable) { container.profiles.bind(connection, profile(connection)) }
    }

    /** Says so if storage refuses it, as when it is full. The sheet goes on showing what is stored. */
    private fun store(
        @StringRes failure: Int = R.string.change_failed,
        action: suspend () -> Unit,
    ): Job =
        lifecycleScope.launch {
            try {
                action()
            } catch (_: SQLiteException) {
                Toast.makeText(this@MainActivity, failure, Toast.LENGTH_LONG).show()
            } catch (_: IOException) {
                Toast.makeText(this@MainActivity, failure, Toast.LENGTH_LONG).show()
            }
        }

    private fun openAppSettings() =
        startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)),
        )

    private companion object {
        const val NOBODY_ANSWERS_WITHIN_MS = 400L
    }
}
