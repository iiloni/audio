package org.iloni.swell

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
import kotlinx.coroutines.launch
import org.iloni.swell.data.ProfileRepository
import org.iloni.swell.routing.BluetoothAccess
import org.iloni.swell.routing.Connection
import org.iloni.swell.routing.isRefusedUnasked
import org.iloni.swell.routing.label
import org.iloni.swell.ui.SwellApp
import org.iloni.swell.ui.banners.TuneNotice
import org.iloni.swell.ui.power.rememberPower
import org.iloni.swell.ui.profiles.ProfileSwitcherActions
import org.iloni.swell.ui.profiles.ProfilesDestination
import org.iloni.swell.ui.profiles.newProfileName
import org.iloni.swell.ui.profiles.profileIdOf
import org.iloni.swell.ui.profiles.toSwitcherState
import org.iloni.swell.ui.settings.SettingsDestination
import org.iloni.swell.ui.theme.SwellAppTheme
import org.iloni.swell.ui.tune.TuneDestination
import org.iloni.swell.ui.updates.UpdateAnnouncement
import java.io.IOException
import kotlin.time.Duration.Companion.milliseconds

class MainActivity : ComponentActivity() {
    private val container by lazy { (application as SwellApplication).container }

    private var creating: Job? = null

    private var askedForBluetoothAt = 0L
    private var couldExplainBluetooth = false
    private val bluetoothRequest =
        registerForActivityResult(RequestPermission()) { isGranted ->
            container.bluetoothAccess.refresh()
            val waited = (SystemClock.elapsedRealtime() - askedForBluetoothAt).milliseconds
            if (!isGranted && isRefusedUnasked(couldExplainBluetooth, canExplainBluetooth(), waited)) openAppSettings()
        }

    private fun canExplainBluetooth() = shouldShowRequestPermissionRationale(BluetoothAccess.PERMISSION)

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
            // Draws nothing until all of it is read, rather than flash in another theme or without the profile.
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
                    val power = rememberPower(container.powerSources) ?: return@let
                    SwellAppTheme(settings.appearance) {
                        SwellApp(
                            power = power.state,
                            onPowerChange = power.onChange,
                            switcher = switcher,
                            switcherActions = actions,
                            profiles = {
                                ProfilesDestination(
                                    sources = container.backupSources,
                                    onUse = { id -> store(R.string.select_failed) { container.profiles.select(id) } },
                                    canReadBluetooth = canReadBluetooth,
                                    onAllowBluetooth = actions.onAllowBluetooth,
                                )
                            },
                            settings = { isAskedForUpdates, onShowUpdates ->
                                SettingsDestination(
                                    sources = container.settingsSources,
                                    canReadBluetooth = canReadBluetooth,
                                    onAllowBluetooth = actions.onAllowBluetooth,
                                    isAskedForUpdates = isAskedForUpdates,
                                    onShowUpdates = onShowUpdates,
                                )
                            },
                            announcement = { canInterrupt, onView ->
                                UpdateAnnouncement(container.updater, canInterrupt, onView)
                            },
                        ) { surroundings ->
                            TuneDestination(
                                sources = container.tuneSources,
                                onChooseProfile = surroundings.onOpenSwitcher,
                                onCreateProfile = {
                                    createProfile {
                                        select(
                                            create(getString(R.string.first_profile)),
                                        )
                                    }
                                },
                                powerButton = surroundings.powerButton,
                                onCardOpenChange = surroundings.onCardOpenChange,
                                notice = { TuneNotice(container.noticeSources) },
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        container.updater.checkIfDue()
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

    private fun switcherActions() =
        ProfileSwitcherActions(
            onSelectProfile = { id ->
                store(R.string.select_failed) { container.profiles.select(profileIdOf(id)) }
            },
            onAutoSwitchChange = { isOn -> store { container.settings.setAutoSwitchOn(isOn) } },
            onBindOutput = { outputId, profileId ->
                store { connected(outputId)?.let { container.profiles.bind(it, profileIdOf(profileId)) } }
            },
            onCreateProfile = { outputId ->
                connected(
                    outputId,
                )?.let { createProfile { create(it.newProfileName(this@MainActivity), connection = it) } }
            },
            onAllowBluetooth = {
                askedForBluetoothAt = SystemClock.elapsedRealtime()
                couldExplainBluetooth = canExplainBluetooth()
                bluetoothRequest.launch(BluetoothAccess.PERMISSION)
            },
        )

    /** Null if that is no longer the output. Once a profile is bound to it, the router selects that. */
    private fun connected(outputId: String): Connection? =
        container.router.output.value
            ?.takeIf { it.key == outputId }
            ?.connection

    /** A second tap before the first has shown an effect would make another one. */
    private fun createProfile(create: suspend ProfileRepository.() -> Unit) {
        if (creating?.isActive == true) return
        creating = store { container.profiles.create() }
    }

    /** Says so if storage refuses it, as when it is full. The switcher goes on showing what is stored. */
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
}
