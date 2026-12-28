package org.iloni.audio.ui.profiles

import androidx.annotation.DrawableRes
import androidx.compose.runtime.Immutable
import org.iloni.audio.R

/** What the profile pill and its sheet show. The defaults are an app that has no profiles and knows of no output. */
@Immutable
data class ProfileSwitcherState(
    /** All profiles, in the order they are offered. */
    val profiles: List<ProfileItem> = emptyList(),
    val activeProfileId: String? = null,
    /** Where the sound goes now, or null as long as that is unknown. */
    val output: OutputItem? = null,
    val isAutoSwitchOn: Boolean = true,
    /** False as long as the app does not follow the output, and then the sheet has no switch for it. */
    val canAutoSwitch: Boolean = true,
) {
    val activeProfile: ProfileItem? get() = profiles.find { it.id == activeProfileId }

    /** The current output, if it is one that no profile is bound to. */
    val newOutput: OutputItem? get() = output?.takeUnless { it.isRecognized }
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
    val isRecognized: Boolean,
)

enum class OutputKind(
    @param:DrawableRes val icon: Int,
) {
    AndroidAuto(R.drawable.ic_output_car),
    Wired(R.drawable.ic_output_wired),
    Bluetooth(R.drawable.ic_output_bluetooth),
    Speaker(R.drawable.ic_output_speaker),
}

/** What the sheet can ask for. */
@Immutable
data class ProfileSwitcherActions(
    val onSelectProfile: (profileId: String) -> Unit,
    val onAutoSwitchChange: (isOn: Boolean) -> Unit,
    /** Uses the profile for this output from now on. */
    val onBindOutput: (outputId: String, profileId: String) -> Unit,
    /** Starts a new profile that will be bound to this output. */
    val onCreateProfile: (outputId: String) -> Unit,
)
