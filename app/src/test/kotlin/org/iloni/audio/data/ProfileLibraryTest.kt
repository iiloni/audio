package org.iloni.audio.data

import org.iloni.audio.dsp.ProcessingSettings
import org.iloni.audio.routing.BluetoothAddress
import org.iloni.audio.routing.Connection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfileLibraryTest {
    private val car = ProfileId(1)
    private val home = ProfileId(2)

    private fun library(vararg bindings: Pair<Connection, ProfileId>) =
        ProfileLibrary(
            profiles = listOf(Profile(car, "Car", tuned), Profile(home, "Home", ProcessingSettings())),
            bindings = bindings.map { Binding(it.first, it.second) },
            defaultId = home,
            activeId = car,
        )

    @Test
    fun `Bypass has no settings`() {
        assertEquals(tuned, library().activeSettings)
        assertNull(library().copy(activeId = ProfileId.BYPASS).activeSettings)
    }

    @Test
    fun `a car is itself in Android Auto and in plain Bluetooth`() {
        val library = library(carScreen to car, carAudio to home, Connection.Speaker to ProfileId.BYPASS)

        assertEquals(car, library.boundTo(carScreen.copy(name = "Renamed")))
        assertEquals(home, library.boundTo(carAudio))
        assertEquals(ProfileId.BYPASS, library.boundTo(Connection.Speaker))
        assertNull(library.boundTo(Connection.Wired))
        assertNull(library.boundTo(buds))
    }

    @Test
    fun `a name counts only where an address is missing`() {
        val twin = buds.copy(address = BluetoothAddress.parse("AA:BB:CC:00:00:09"))
        val unknown = buds.copy(address = null)

        assertNull(library(buds to car).boundTo(twin))
        assertEquals(car, library(buds to car).boundTo(unknown))
        assertEquals(car, library(unknown to car).boundTo(buds))
        assertEquals(car, library(unknown to home, buds to car).boundTo(buds))
        assertNull(library(buds to car, twin to home).boundTo(unknown))
        assertEquals(car, library(buds to car, twin to car).boundTo(unknown))
        assertNull(library(carScreen to car).boundTo(carAudio.copy(address = null)))
    }

    @Test
    fun `names are tidy and not endless`() {
        listOf("Car", "ß 中 🎧", "a".repeat(60)).forEach { assertTrue(it, Profile.isValidName(it)) }
        listOf("", " ", " Car", "Car\n", "a\tb", "a".repeat(61), "\uD83C").forEach {
            assertFalse(it, Profile.isValidName(it))
        }
    }

    @Test
    fun `a preview has what is taken and what is not paired`() {
        val library = library(buds to car, carAudio to home, Connection.Wired to car).copy(unreadable = listOf("Old"))
        val backup =
            Backup(
                profiles =
                    listOf("Car", "Home", "New", "Old").map { BackupProfile(it, ProcessingSettings()) },
                bindings =
                    listOf(
                        BackupBinding(buds, "Car"),
                        BackupBinding(carAudio, "Home"),
                        BackupBinding(carScreen, "New"),
                        BackupBinding(nameless, "New"),
                        BackupBinding(Connection.Wired, null),
                    ),
            )
        val preview = ImportPreview.of(backup, library, paired = listOf(carAudio))

        // The user's Car has other settings, so what is bound to it is not what the backup means.
        assertEquals(listOf("Car", "Old"), preview.conflictingProfiles)
        assertEquals(listOf(buds, Connection.Wired), preview.conflictingBindings)
        assertEquals(listOf(buds, nameless), preview.unpaired)
        assertNull(ImportPreview.of(backup, library, paired = null).unpaired)
    }

    @Test
    fun `a binding to a profile that cannot be read is no binding to Bypass`() {
        val library = library(Connection.Wired to ProfileId(9), Connection.Speaker to ProfileId.BYPASS)
        val backup =
            Backup(emptyList(), listOf(BackupBinding(Connection.Wired, null), BackupBinding(Connection.Speaker, null)))

        assertEquals(listOf(Connection.Wired), ImportPreview.of(backup, library, paired = null).conflictingBindings)
    }

    @Test
    fun `what an earlier import has added is no conflict`() {
        val copy = ProfileId(3)
        val library = library(carScreen to copy)
        val withCopy = library.copy(profiles = library.profiles + Profile(copy, "Car (2)", ProcessingSettings()))
        val backup =
            Backup(listOf(BackupProfile("Car", ProcessingSettings())), listOf(BackupBinding(carScreen, "Car")))

        assertEquals(emptyList<Connection>(), ImportPreview.of(backup, withCopy, paired = null).conflictingBindings)
    }

    @Test
    fun `a device that is bound by its name is a conflict under its address`() {
        val backup = Backup(emptyList(), listOf(BackupBinding(buds, null)))
        val library = library(buds.copy(address = null) to car)

        assertEquals(listOf(buds), ImportPreview.of(backup, library, paired = null).conflictingBindings)
    }
}
