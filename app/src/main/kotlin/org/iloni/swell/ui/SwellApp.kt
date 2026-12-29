package org.iloni.swell.ui

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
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
import org.iloni.swell.ui.power.PowerButton
import org.iloni.swell.ui.power.PowerState
import org.iloni.swell.ui.profiles.ProfileButton
import org.iloni.swell.ui.profiles.ProfileSwitcherActions
import org.iloni.swell.ui.profiles.ProfileSwitcherState
import org.iloni.swell.ui.profiles.ProfileSwitcherWindow

/** What the screen Tune has to do with the app around it. */
@Immutable
class TuneSurroundings(
    val onOpenSwitcher: () -> Unit,
    /** The toolbar's, which is away while a card is open. */
    val powerButton: @Composable () -> Unit,
    /** Called with whether a card is open. It then has the toolbar's place, and no announcement comes over it. */
    val onCardOpenChange: (isOpen: Boolean) -> Unit,
)

/** The whole app. It keeps the place in it, each destination's own state included, as long as the task lives. */
@Composable
fun SwellApp(
    power: PowerState,
    onPowerChange: (isOn: Boolean) -> Unit,
    switcher: ProfileSwitcherState,
    switcherActions: ProfileSwitcherActions,
    profiles: @Composable () -> Unit,
    /** The screen Settings, which opens its updates while it is asked for them, and then calls back. */
    settings: @Composable (isAskedForUpdates: Boolean, onShowUpdates: () -> Unit) -> Unit,
    modifier: Modifier = Modifier,
    /** Tells of a new version when it may, and can lead to it. */
    announcement: @Composable (canInterrupt: Boolean, onView: () -> Unit) -> Unit = { _, _ -> },
    tune: @Composable (TuneSurroundings) -> Unit,
) {
    var destination by rememberSaveable { mutableStateOf(Destination.Tune) }
    var isSwitcherOpen by rememberSaveable { mutableStateOf(false) }
    var isAskedForUpdates by rememberSaveable { mutableStateOf(false) }
    // Tune keeps which one. It is known here too, for the toolbar to be away from the start when the app is back.
    var isCardOpen by rememberSaveable { mutableStateOf(false) }
    val touches = remember { Touches() }
    var button by remember { mutableStateOf<IntRect?>(null) }
    val destinations = rememberSaveableStateHolder()

    val powerButton = @Composable {
        PowerButton(
            state = power,
            onChange = { isOn ->
                onPowerChange(isOn)
                // Only the user can say what to process the sound with.
                if (isOn && !power.hasProfile) isSwitcherOpen = true
            },
        )
    }

    BackHandler(enabled = destination != Destination.Tune) { destination = Destination.Tune }
    AppShell(
        destination = destination,
        onDestinationChange = { destination = it },
        powerButton = powerButton,
        profileButton = {
            ProfileButton(
                state = switcher,
                onClick = { isSwitcherOpen = true },
                modifier = Modifier.onGloballyPositioned { button = it.boundsInWindow().roundToIntRect() },
            )
        },
        modifier = modifier.noticeTouches(touches),
        isToolbarAway = isCardOpen,
    ) {
        destinations.SaveableStateProvider(destination) {
            when (destination) {
                Destination.Tune -> tune(TuneSurroundings({ isSwitcherOpen = true }, powerButton) { isCardOpen = it })
                Destination.Profiles -> profiles()
                Destination.Settings -> settings(isAskedForUpdates) { isAskedForUpdates = false }
            }
        }
    }
    // Settings has a row for it, and whoever is there is after something.
    announcement(destination != Destination.Settings && isQuiet(touches, isBusy = isSwitcherOpen || isCardOpen)) {
        isAskedForUpdates = true
        destination = Destination.Settings
    }
    ProfileSwitcherWindow(
        isOpen = isSwitcherOpen,
        button = button,
        state = switcher,
        actions = switcherActions,
        onDismissRequest = { isSwitcherOpen = false },
    )
}
