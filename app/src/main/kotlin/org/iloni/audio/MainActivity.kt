package org.iloni.audio

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import org.iloni.audio.data.ProfileRepository
import org.iloni.audio.ui.AudioApp
import org.iloni.audio.ui.profiles.ProfileSwitcherActions
import org.iloni.audio.ui.profiles.profileIdOf
import org.iloni.audio.ui.profiles.toSwitcherState
import org.iloni.audio.ui.theme.AudioAppTheme

class MainActivity : ComponentActivity() {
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
                        AudioApp(container.appInfo, library.toSwitcherState(stringResource(R.string.bypass)), actions)
                    }
                }
            }
        }
    }

    /** The output is not known yet, so the sheet offers nothing that would call the others. */
    private fun switcherActions(profiles: ProfileRepository) =
        ProfileSwitcherActions(
            onSelectProfile = { id -> lifecycleScope.launch { profiles.select(profileIdOf(id)) } },
            onAutoSwitchChange = {},
            onBindOutput = { _, _ -> },
            onCreateProfile = {},
        )
}
