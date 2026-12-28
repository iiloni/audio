package org.iloni.audio.ui

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.roundToIntRect
import org.iloni.audio.ui.power.PowerButton
import org.iloni.audio.ui.power.PowerState
import org.iloni.audio.ui.profiles.ProfileButton
import org.iloni.audio.ui.profiles.ProfileSwitcherActions
import org.iloni.audio.ui.profiles.ProfileSwitcherState
import org.iloni.audio.ui.profiles.ProfileSwitcherWindow

/** The whole app. It keeps the place in it, each destination's own state included, as long as the task lives. */
@Composable
fun AudioApp(
    power: PowerState,
    onPowerChange: (isOn: Boolean) -> Unit,
    switcher: ProfileSwitcherState,
    switcherActions: ProfileSwitcherActions,
    profiles: @Composable () -> Unit,
    settings: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    /** The screen Tune, which can open the profile switcher. */
    tune: @Composable (onOpenSwitcher: () -> Unit) -> Unit,
) {
    var destination by rememberSaveable { mutableStateOf(Destination.Tune) }
    var isSwitcherOpen by rememberSaveable { mutableStateOf(false) }
    var button by remember { mutableStateOf<IntRect?>(null) }
    val destinations = rememberSaveableStateHolder()

    BackHandler(enabled = destination != Destination.Tune) { destination = Destination.Tune }
    AppShell(
        destination = destination,
        onDestinationChange = { destination = it },
        powerButton = {
            PowerButton(
                state = power,
                onChange = { isOn ->
                    onPowerChange(isOn)
                    // Only the user can say what to process the sound with.
                    if (isOn && !power.hasProfile) isSwitcherOpen = true
                },
            )
        },
        profileButton = {
            ProfileButton(
                state = switcher,
                onClick = { isSwitcherOpen = true },
                modifier = Modifier.onGloballyPositioned { button = it.boundsInWindow().roundToIntRect() },
            )
        },
        modifier = modifier,
    ) {
        destinations.SaveableStateProvider(destination) {
            when (destination) {
                Destination.Tune -> tune { isSwitcherOpen = true }
                Destination.Profiles -> profiles()
                Destination.Settings -> settings()
            }
        }
    }
    ProfileSwitcherWindow(
        isOpen = isSwitcherOpen,
        button = button,
        state = switcher,
        actions = switcherActions,
        onDismissRequest = { isSwitcherOpen = false },
    )
}
