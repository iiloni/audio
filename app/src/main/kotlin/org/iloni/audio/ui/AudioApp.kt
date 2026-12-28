package org.iloni.audio.ui

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import org.iloni.audio.diagnostics.AppInfo
import org.iloni.audio.ui.profiles.ProfileSwitcherActions
import org.iloni.audio.ui.profiles.ProfileSwitcherSheet
import org.iloni.audio.ui.profiles.ProfileSwitcherState

/** The whole app. It keeps the place in it, each destination's own state included, as long as the task lives. */
@Composable
fun AudioApp(
    appInfo: AppInfo,
    switcher: ProfileSwitcherState,
    switcherActions: ProfileSwitcherActions,
    modifier: Modifier = Modifier,
    /** The screen Tune, which can open the profile switcher. */
    tune: @Composable (onOpenSwitcher: () -> Unit) -> Unit,
) {
    var destination by rememberSaveable { mutableStateOf(Destination.Tune) }
    var isSwitcherOpen by rememberSaveable { mutableStateOf(false) }
    val destinations = rememberSaveableStateHolder()

    BackHandler(enabled = destination != Destination.Tune) { destination = Destination.Tune }
    AppShell(
        destination = destination,
        onDestinationChange = { destination = it },
        switcher = switcher,
        onOpenSwitcher = { isSwitcherOpen = true },
        modifier = modifier,
    ) {
        destinations.SaveableStateProvider(destination) {
            when (destination) {
                Destination.Tune -> tune { isSwitcherOpen = true }
                Destination.Profiles, Destination.Settings -> PlaceholderScreen(destination, appInfo)
            }
        }
    }
    if (isSwitcherOpen) {
        ProfileSwitcherSheet(
            state = switcher,
            actions = switcherActions,
            onDismissRequest = { isSwitcherOpen = false },
        )
    }
}
