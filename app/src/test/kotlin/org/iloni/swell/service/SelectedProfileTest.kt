package org.iloni.swell.service

import android.app.Application
import android.database.sqlite.SQLiteFullException
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.iloni.swell.data.ProfileId
import org.iloni.swell.data.ProfileRepository
import org.iloni.swell.data.RoomProfileRepository
import org.iloni.swell.data.UserDatabase
import org.iloni.swell.data.tuned
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import java.io.IOException

/** With the real profiles, in a database. */
@RunWith(AndroidJUnit4::class)
class SelectedProfileTest {
    private val settings = FakeSettings()
    private val db = UserDatabase.open(ApplicationProvider.getApplicationContext<Application>(), "My profile")
    private val profiles = RoomProfileRepository(settings) { db }
    private val selected = SelectedProfile(profiles, settings)

    @After
    fun close() = db.close()

    private suspend fun current() = selected.current.first()

    private suspend fun activeId() = profiles.library.first().activeId

    private suspend fun first() =
        profiles.library
            .first()
            .profiles
            .single { it.name == "My profile" }
            .id

    private fun corrupt(id: ProfileId) =
        db.openHelper.writableDatabase.execSQL(
            "UPDATE profiles SET settings = '{}' WHERE id = ?",
            arrayOf<Any>(id.value),
        )

    @Test
    fun `the selected profile is what is applied`() =
        runBlocking {
            profiles.select(profiles.create("Car", tuned))

            assertEquals(ActiveProcessing("Car", tuned), current())
        }

    @Test
    fun `Bypass selects the built-in profile, and Resume what was active before`() =
        runBlocking {
            val car = profiles.create("Car", tuned)
            profiles.select(car)

            selected.setBypassed(true)
            assertEquals(ProfileId.BYPASS, activeId())
            assertEquals(ActiveProcessing(null, null, canResume = true), current())
            selected.setBypassed(true)

            selected.setBypassed(false)
            assertEquals(car, activeId())
        }

    @Test
    fun `Resume also ends a Bypass that was selected in the app`() =
        runBlocking {
            val car = profiles.create("Car", tuned)
            profiles.select(car)
            // The service follows it, and so knows what was active.
            selected.current.first { it.profileName == "Car" }
            settings.setLastProfile(car)
            profiles.select(ProfileId.BYPASS)

            selected.setBypassed(false)

            assertEquals(car, activeId())
        }

    @Test
    fun `a profile that cannot be read acts like Bypass, and Resume passes it over`() =
        runBlocking {
            val car = profiles.create("Car", tuned)
            profiles.select(car)
            settings.setLastProfile(car)
            corrupt(car)

            assertEquals(ActiveProcessing(null, null, canResume = true), current())
            selected.setBypassed(false)

            assertEquals("The default", first(), activeId())
        }

    @Test
    fun `Resume never picks a profile that was neither active nor the default`() =
        runBlocking {
            profiles.create("Car", tuned)
            selected.setBypassed(true)
            // Bypass becomes the default.
            profiles.delete(first())

            assertEquals(ActiveProcessing(null, null, canResume = false), current())
            selected.setBypassed(false)
            assertEquals(ProfileId.BYPASS, activeId())
        }

    @Test
    fun `Resume while a profile is active changes nothing`() =
        runBlocking {
            settings.setLastProfile(first())
            val car = profiles.create("Car", tuned)
            profiles.select(car)

            selected.setBypassed(false)

            assertEquals(car, activeId())
        }

    @Test
    fun `full storage is reported and leaves the profile active`() {
        val full =
            object : ProfileRepository by profiles {
                override suspend fun select(id: ProfileId) = throw SQLiteFullException()
            }

        assertThrows(IOException::class.java) { runBlocking { SelectedProfile(full, settings).setBypassed(true) } }
        assertEquals("My profile", runBlocking { current() }.profileName)
    }
}
