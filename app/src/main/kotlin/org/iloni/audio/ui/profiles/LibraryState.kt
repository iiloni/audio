package org.iloni.audio.ui.profiles

import org.iloni.audio.data.ProfileId
import org.iloni.audio.data.ProfileLibrary

/** Bypass and then every profile. The output and automatic switching are not known here. */
fun ProfileLibrary.toSwitcherState(bypassName: String): ProfileSwitcherState {
    // What cannot be read acts like Bypass, so that is what is shown.
    val shown = if (profile(activeId) == null) ProfileId.BYPASS else activeId
    return ProfileSwitcherState(
        profiles =
            listOf(ProfileItem(ProfileId.BYPASS.itemId, bypassName)) +
                profiles.map { ProfileItem(it.id.itemId, it.name) },
        activeProfileId = shown.itemId,
        canAutoSwitch = false,
    )
}

/** The reverse of a [ProfileItem.id] from [toSwitcherState]. */
fun profileIdOf(itemId: String) = ProfileId(itemId.toLong())

private val ProfileId.itemId get() = value.toString()
