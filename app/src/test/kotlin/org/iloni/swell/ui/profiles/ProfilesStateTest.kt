package org.iloni.swell.ui.profiles

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.iloni.swell.data.Binding
import org.iloni.swell.data.Profile
import org.iloni.swell.data.ProfileId
import org.iloni.swell.data.ProfileLibrary
import org.iloni.swell.data.buds
import org.iloni.swell.data.carAudio
import org.iloni.swell.data.carScreen
import org.iloni.swell.data.tuned
import org.iloni.swell.dsp.BassTunerSettings
import org.iloni.swell.dsp.GraphicEqPreset
import org.iloni.swell.dsp.GraphicEqSettings
import org.iloni.swell.dsp.HeadroomSettings
import org.iloni.swell.dsp.ProcessingSettings
import org.iloni.swell.routing.Connection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ProfilesStateTest {
    private val resources = ApplicationProvider.getApplicationContext<Application>().resources
    private val car = Profile(ProfileId(1), "Car", tuned)
    private val home = Profile(ProfileId(2), "Home", ProcessingSettings())
    private val library =
        ProfileLibrary(
            profiles = listOf(car, home),
            bindings =
                listOf(
                    Binding(carScreen, car.id),
                    Binding(buds, home.id),
                    Binding(Connection.Speaker, ProfileId.BYPASS),
                ),
            defaultId = home.id,
            activeId = car.id,
        )

    @Test
    fun `Bypass comes first and is protected, and each has what is bound to it`() {
        val (bypass, first, second) = library.toProfilesState("Off").profiles

        assertTrue(bypass.isBypass && bypass.settings == null)
        assertEquals("Off", bypass.name)
        assertEquals(listOf<Connection>(Connection.Speaker), bypass.connections)
        assertEquals(listOf(true, false), listOf(first.isActive, first.isDefault))
        assertEquals(listOf(false, true), listOf(second.isActive, second.isDefault))
        assertEquals(listOf<Connection>(carScreen), first.connections)
    }

    @Test
    fun `a profile that cannot be read acts like Bypass and is named apart`() {
        val state =
            library
                .copy(activeId = ProfileId(9), defaultId = ProfileId(9), unreadable = listOf("New"))
                .toProfilesState("Off")

        assertTrue(state.profiles.first().run { isActive && isDefault })
        assertEquals(1, state.profiles.count { it.isActive })
        assertEquals(listOf("New"), state.unreadable)
    }

    @Test
    fun `what can be added says who has it now, and leaves out what the profile has already`() {
        val choices = library.connectionChoices(home.id, listOf(carAudio, buds), "Off", "unreadable")

        assertEquals(
            listOf(
                ConnectionChoice(Connection.Speaker, "Off"),
                ConnectionChoice(Connection.Wired, null),
                ConnectionChoice(carAudio, null),
            ),
            choices,
        )
    }

    @Test
    fun `a connection of a profile that cannot be read is not offered as free`() {
        val newer = library.copy(bindings = library.bindings + Binding(Connection.Wired, ProfileId(99)))

        val choices = newer.connectionChoices(home.id, emptyList(), "Off", "unreadable")

        assertEquals(
            ConnectionChoice(Connection.Wired, "unreadable"),
            choices.single {
                it.connection ==
                    Connection.Wired
            },
        )
    }

    @Test
    fun `a summary has only what changes the sound`() {
        assertEquals(emptyList<SummaryLine>(), ProcessingSettings().summary(resources))
        val manual = ProcessingSettings(headroom = HeadroomSettings(isAutomatic = false, manualGainDb = 0f))
        assertEquals(emptyList<SummaryLine>(), manual.summary(resources))
        // Every module of this one is off, but for the limiter, the headroom and the balance, which do not depend on a switch.
        assertEquals(
            listOf("Limiter: Above -3.3 dB", "Headroom: -7.3 dB", "Balance: Left -1.5 dB, right -0.1 dB"),
            tuned.summary(resources).map { "${it.module}: ${it.value}" },
        )
        val on =
            tuned.copy(
                autoEq = tuned.autoEq.copy(isOn = true),
                graphicEq = tuned.graphicEq.copy(isOn = true),
                bandDynamics = tuned.bandDynamics.copy(isOn = true),
                bassTuner = BassTunerSettings(cutoffHz = 111.1f, gainDb = 4.4f),
            )
        assertEquals(
            listOf(
                "AutoEq: Sony WF-1000XM4, 65%",
                "Graphic EQ: Vocal boost, edited",
                "Bass Tuner: +4.4 dB below 111 Hz",
                "Band Dynamics: 2 ranges",
            ),
            on.summary(resources).take(4).map { "${it.module}: ${it.value}" },
        )
        val full = on.copy(autoEq = on.autoEq.copy(strengthPercent = 100))
        assertEquals("Sony WF-1000XM4", full.summary(resources).first().value)
        val none = on.copy(autoEq = on.autoEq.copy(strengthPercent = 0))
        assertEquals("Graphic EQ", none.summary(resources).first().module)
        val cut = ProcessingSettings(bassTuner = BassTunerSettings(cutoffHz = 90f, gainDb = -3.5f))
        assertEquals(
            listOf("Bass Tuner: -3.5 dB below 90 Hz"),
            cut.summary(resources).map { "${it.module}: ${it.value}" },
        )
    }

    @Test
    fun `a summary names the preset of the graphic equalizer, and leaves out Flat`() {
        val names =
            GraphicEqPreset.entries.associateWith { preset ->
                val settings = ProcessingSettings(graphicEq = GraphicEqSettings(gainsDb = preset.gainsDb))
                settings.summary(resources).singleOrNull()?.value
            }

        assertEquals(
            mapOf(
                GraphicEqPreset.FLAT to null,
                GraphicEqPreset.BASS_BOOST to "Bass boost",
                GraphicEqPreset.TREBLE_BOOST to "Treble boost",
                GraphicEqPreset.VOCAL_BOOST to "Vocal boost",
                GraphicEqPreset.CLEAR to "Clear",
            ),
            names,
        )
    }

    @Test
    fun `a summary names Custom and a preset that was edited, if they change the sound`() {
        fun nameOf(graphicEq: GraphicEqSettings) =
            ProcessingSettings(graphicEq = graphicEq).summary(resources).singleOrNull()?.value
        val custom = GraphicEqSettings(gainsDb = List(10) { 2f })

        assertEquals("Custom", nameOf(custom))
        assertEquals("Clear", nameOf(custom.withPreset(GraphicEqPreset.CLEAR)))
        assertEquals("Flat, edited", nameOf(custom.withPreset(GraphicEqPreset.FLAT).withBand(0, 1f)))
        assertNull(nameOf(GraphicEqSettings().withCustom()))

        fun autoEq(sharedEq: GraphicEqSettings) =
            tuned
                .copy(autoEq = tuned.autoEq.copy(isOn = true), sharedEq = sharedEq)
                .summary(resources)
                .first()
                .value
        assertEquals("Sony WF-1000XM4, 65%", autoEq(GraphicEqSettings().withCustom()))
        assertEquals("Sony WF-1000XM4, 65%, with Shared EQ", autoEq(custom))
        assertEquals(emptyList<SummaryLine>(), ProcessingSettings(sharedEq = custom).summary(resources))
    }

    @Test
    fun `connections go by the names the user knows`() {
        assertEquals("Family car", carScreen.title(resources))
        assertEquals("Android Auto", carScreen.kindLabel(resources))
        assertEquals("Bluetooth device", Connection.Bluetooth(buds.address).title(resources))
        assertNull(Connection.Bluetooth(buds.address).kindLabel(resources))
    }
}
