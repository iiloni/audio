package org.iloni.audio.ui.profiles

import org.iloni.audio.data.Profile
import org.iloni.audio.data.ProfileId
import org.iloni.audio.data.ProfileLibrary
import org.iloni.audio.dsp.ProcessingSettings
import org.junit.Assert.assertEquals
import org.junit.Test

class LibraryStateTest {
    private val library =
        ProfileLibrary(
            profiles = listOf(Profile(ProfileId(7), "Car", ProcessingSettings())),
            bindings = emptyList(),
            defaultId = ProfileId(7),
            activeId = ProfileId(7),
        )

    @Test
    fun `Bypass comes first, and what is picked is found again`() {
        val state = library.toSwitcherState("Off")

        assertEquals(listOf("Off", "Car"), state.profiles.map { it.name })
        assertEquals("Car", state.activeProfile?.name)
        assertEquals(listOf(ProfileId.BYPASS, ProfileId(7)), state.profiles.map { profileIdOf(it.id) })
    }

    @Test
    fun `a profile that cannot be read shows as Bypass`() {
        assertEquals(
            "Off",
            library
                .copy(activeId = ProfileId(8))
                .toSwitcherState("Off")
                .activeProfile
                ?.name,
        )
    }
}
