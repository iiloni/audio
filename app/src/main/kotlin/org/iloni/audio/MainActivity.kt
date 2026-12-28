package org.iloni.audio

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.iloni.audio.ui.AudioApp
import org.iloni.audio.ui.profiles.ProfileSwitcherActions
import org.iloni.audio.ui.profiles.ProfileSwitcherState
import org.iloni.audio.ui.theme.AudioAppTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val container = (application as AudioApplication).container
        setContent {
            val settings by container.settings.settings.collectAsStateWithLifecycle(initialValue = null)
            // Draws nothing until the choice of theme is read, rather than flash in another theme.
            settings?.let {
                AudioAppTheme(it.appearance) {
                    AudioApp(container.appInfo, ProfileSwitcherState(), NO_ACTIONS)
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

    private companion object {
        /** Without profiles and outputs, the switcher offers nothing that would call these. */
        val NO_ACTIONS =
            ProfileSwitcherActions(
                onSelectProfile = {},
                onAutoSwitchChange = {},
                onBindOutput = { _, _ -> },
                onCreateProfile = {},
            )
    }
}
