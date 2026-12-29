package org.iloni.swell.ui.profiles

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import org.iloni.swell.R

/** What the profile button and its window show. The defaults are an app that has no profiles and knows of no output. */
@Immutable
data class ProfileSwitcherState(
    /** All profiles, in the order they are offered. */
    val profiles: List<ProfileItem> = emptyList(),
    val activeProfileId: String? = null,
    /** Where the sound goes now, or null as long as that is unknown. */
    val output: OutputItem? = null,
    val isAutoSwitchOn: Boolean = true,
    /** What keeps the output from being recognized, if the user can do something about it. */
    val hint: OutputHint? = null,
) {
    val activeProfile: ProfileItem? get() = profiles.find { it.id == activeProfileId }

    /** The current output, if it is one that no profile is bound to, and one could be. */
    val newOutput: OutputItem? get() = output?.takeIf { !it.isRecognized && it.canBind && isAutoSwitchOn }

    /** Whether the window has something to say about the output. */
    val needsAttention: Boolean get() = newOutput != null || hint != null
}

@Immutable
data class ProfileItem(
    val id: String,
    val name: String,
)

@Immutable
data class OutputItem(
    val id: String,
    val name: String,
    val kind: OutputKind,
    /** Whether a profile is bound to it. */
    val isRecognized: Boolean,
    /** False if it cannot be told from others, such as a car that has not shown itself. */
    val canBind: Boolean = true,
)

enum class OutputKind(
    @param:DrawableRes val icon: Int,
) {
    AndroidAuto(R.drawable.ic_output_car),
    Wired(R.drawable.ic_output_wired),
    Bluetooth(R.drawable.ic_output_bluetooth),
    Speaker(R.drawable.ic_output_speaker),

    /** Such as HDMI. */
    Other(R.drawable.ic_output_none),
}

enum class OutputHint(
    @param:StringRes val title: Int,
    @param:StringRes val text: Int,
    /** Whether the permission for Bluetooth would help. */
    val asksForBluetooth: Boolean,
) {
    CarNeedsPermission(R.string.unknown_car_title, R.string.car_needs_permission, asksForBluetooth = true),
    CarNotFound(R.string.unknown_car_title, R.string.car_not_found, asksForBluetooth = false),
    KnownByNameOnly(R.string.known_by_name_title, R.string.known_by_name, asksForBluetooth = true),
}

/** What the window can ask for. */
@Immutable
data class ProfileSwitcherActions(
    val onSelectProfile: (profileId: String) -> Unit,
    val onAutoSwitchChange: (isOn: Boolean) -> Unit,
    /** Uses the profile for this output from now on. */
    val onBindOutput: (outputId: String, profileId: String) -> Unit,
    /** Starts a new profile that will be bound to this output. */
    val onCreateProfile: (outputId: String) -> Unit,
    /** Asks for the permission to see which Bluetooth devices are connected. */
    val onAllowBluetooth: () -> Unit,
)
