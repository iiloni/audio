package org.iloni.audio

import android.database.sqlite.SQLiteException
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.iloni.audio.data.ProfileRepository
import org.iloni.audio.ui.AudioApp
import org.iloni.audio.ui.profiles.ProfileSwitcherActions
import org.iloni.audio.ui.profiles.profileIdOf
import org.iloni.audio.ui.profiles.toSwitcherState
import org.iloni.audio.ui.theme.AudioAppTheme
import org.iloni.audio.ui.tune.TuneDestination

class MainActivity : ComponentActivity() {
    private var creating: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val container = (application as AudioApplication).container
        val actions = switcherActions(container.profiles)
        setContent {
            val settings by container.settings.settings.collectAsStateWithLifecycle(initialValue = null)
            val library by container.profiles.library.collectAsStateWithLifecycle(initialValue = null)
            // Draws nothing until both are read, rather than flash in another theme or without the profile.
            settings?.let { settings ->
                library?.let { library ->
                    AudioAppTheme(settings.appearance) {
                        AudioApp(
                            appInfo = container.appInfo,
                            switcher = library.toSwitcherState(stringResource(R.string.bypass)),
                            switcherActions = actions,
                        ) { onOpenSwitcher ->
                            TuneDestination(
                                sources = container.tuneSources,
                                isDev = container.appInfo.isDev,
                                onChooseProfile = onOpenSwitcher,
                                onCreateProfile = { createProfile(container.profiles) },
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
        (application as AudioApplication).container.processing.startIfOn()
    }

    /** A second tap before the first has shown an effect would make another one. */
    private fun createProfile(profiles: ProfileRepository) {
        if (creating?.isActive == true) return
        creating =
            lifecycleScope.launch {
                orSayWhy { profiles.select(profiles.create(getString(R.string.first_profile))) }
            }
    }

    /** The output is not known yet, so the sheet offers nothing that would call the others. */
    private fun switcherActions(profiles: ProfileRepository) =
        ProfileSwitcherActions(
            onSelectProfile = { id -> lifecycleScope.launch { orSayWhy { profiles.select(profileIdOf(id)) } } },
            onAutoSwitchChange = {},
            onBindOutput = { _, _ -> },
            onCreateProfile = {},
        )

    private suspend fun orSayWhy(change: suspend () -> Unit) =
        try {
            change()
        } catch (_: SQLiteException) {
            // As with full storage. The sheet goes on showing the profile that is still active.
            Toast.makeText(this, R.string.select_failed, Toast.LENGTH_LONG).show()
        }
}
