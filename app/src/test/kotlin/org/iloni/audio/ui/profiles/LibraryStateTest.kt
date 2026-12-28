package org.iloni.audio.ui.profiles

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.iloni.audio.data.Binding
import org.iloni.audio.data.Profile
import org.iloni.audio.data.ProfileId
import org.iloni.audio.data.ProfileLibrary
import org.iloni.audio.data.buds
import org.iloni.audio.data.carScreen
import org.iloni.audio.data.nameless
import org.iloni.audio.dsp.ProcessingSettings
import org.iloni.audio.routing.Connection
import org.iloni.audio.routing.DetectedOutput
import org.iloni.audio.routing.label
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LibraryStateTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val unknownCar = DetectedOutput.UnknownCar(DetectedOutput.UnknownCar.Reason.NO_PERMISSION)
    private val library =
        ProfileLibrary(
            profiles = listOf(Profile(ProfileId(7), "Car", ProcessingSettings())),
            bindings = listOf(Binding(carScreen, ProfileId(7)), Binding(nameless, ProfileId.BYPASS)),
            defaultId = ProfileId(7),
            activeId = ProfileId(7),
        )

    private fun state(
        output: DetectedOutput? = null,
        library: ProfileLibrary = this.library,
        isAutoSwitchOn: Boolean = true,
        canReadBluetooth: Boolean = true,
    ) = library.toSwitcherState("Off", output, output?.label(app), isAutoSwitchOn, canReadBluetooth)

    private fun state(
        connection: Connection,
        canReadBluetooth: Boolean = true,
    ) = state(DetectedOutput.Known(connection), canReadBluetooth = canReadBluetooth)

    @Test
    fun `Bypass comes first, and what is picked is found again`() {
        val state = state()

        assertEquals(listOf("Off", "Car"), state.profiles.map { it.name })
        assertEquals("Car", state.activeProfile?.name)
        assertEquals(listOf(ProfileId.BYPASS, ProfileId(7)), state.profiles.map { profileIdOf(it.id) })
        assertNull(state.output)
        assertFalse(state.needsAttention)
    }

    @Test
    fun `a profile that cannot be read shows as Bypass`() {
        assertEquals("Off", state(library = library.copy(activeId = ProfileId(8))).activeProfile?.name)
    }

    @Test
    fun `an output with a profile needs nothing, and another one can be bound`() {
        val car = state(carScreen)
        assertEquals("Android Auto — Family car", car.output?.name)
        assertEquals(OutputKind.AndroidAuto, car.output?.kind)
        assertFalse(car.needsAttention)
        assertFalse("Bypass is a profile too", state(nameless, canReadBluetooth = false).needsAttention)

        val new = state(buds)
        assertEquals("Buds", new.newOutput?.name)
        assertNull(new.hint)
        assertEquals("Speaker", state(Connection.Speaker).newOutput?.name)
        assertEquals("Wired audio", state(Connection.Wired).newOutput?.name)
    }

    @Test
    fun `a car that is not known cannot be bound, and the hint says what is missing`() {
        val state = state(unknownCar, canReadBluetooth = false)

        assertEquals("Android Auto — Unknown Car", state.output?.name)
        assertNull(state.newOutput)
        assertEquals(OutputHint.CarNeedsPermission, state.hint)
        assertTrue(state.needsAttention)
        assertEquals(OutputHint.CarNotFound, state(unknownCar).hint)
    }

    @Test
    fun `headphones ask for the permission until they are bound`() {
        assertEquals(OutputHint.KnownByNameOnly, state(buds.copy(address = null), canReadBluetooth = false).hint)
        assertEquals(OutputHint.KnownByNameOnly, state(DetectedOutput.UnknownBluetooth, canReadBluetooth = false).hint)
        assertNull(state(nameless, canReadBluetooth = false).hint)
        assertNull("The permission is of no use here", state(Connection.Wired, canReadBluetooth = false).hint)
    }

    @Test
    fun `an output that profiles are not for offers nothing`() {
        val state = state(DetectedOutput.Other)

        assertEquals("Other output", state.output?.name)
        assertFalse(state.needsAttention)
    }

    @Test
    fun `with automatic switching off nothing asks for attention`() {
        for (output in listOf(unknownCar, DetectedOutput.Known(buds))) {
            assertFalse(state(output, isAutoSwitchOn = false, canReadBluetooth = false).needsAttention)
        }
    }

    @Test
    fun `a new profile is called like its device, or like the kind of output`() {
        assertEquals("Family car", carScreen.newProfileName(app))
        assertEquals("Buds", buds.newProfileName(app))
        assertEquals("Speaker", Connection.Speaker.newProfileName(app))
        assertEquals("Android Auto", carScreen.copy(name = null).newProfileName(app))
        assertEquals("Bluetooth", buds.copy(name = "\u0000").newProfileName(app))

        val names = listOf(" My\u0000 buds ", "a".repeat(200), "a".repeat(59) + "🎧", "a".repeat(59) + "  b")
        names.forEach { assertTrue(it, Profile.isValidName(buds.copy(name = it).newProfileName(app))) }
    }
}
