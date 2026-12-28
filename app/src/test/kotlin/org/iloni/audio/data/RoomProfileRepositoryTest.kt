package org.iloni.audio.data

import android.app.Application
import android.database.sqlite.SQLiteException
import androidx.datastore.core.IOException
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.iloni.audio.dsp.ProcessingSettings
import org.iloni.audio.routing.Connection
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RoomProfileRepositoryTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val settings = FakeSettings()
    private var db = UserDatabase.open(app, "My profile")
    private val profiles = RoomProfileRepository(settings) { db }
    private val flat = ProcessingSettings()

    private class FakeSettings : SettingsRepository {
        var fails = false
        var beforeReplacing = {}
        override val settings = MutableStateFlow(AppSettings())

        override suspend fun setProcessingOn(on: Boolean) = error("unused")

        override suspend fun setLastProfile(id: ProfileId) = error("unused")

        override suspend fun setLegacyMode(on: Boolean) = error("unused")

        override suspend fun setAutoSwitchOn(on: Boolean) = error("unused")

        override suspend fun setThemeMode(mode: ThemeMode) = error("unused")

        override suspend fun setUseDynamicColor(on: Boolean) = error("unused")

        override suspend fun setSpectrumNormalized(on: Boolean) = error("unused")

        override suspend fun replaceAll(settings: AppSettings) {
            beforeReplacing()
            yield()
            if (fails) throw IOException("full")
            this.settings.value = settings
        }
    }

    @After
    fun close() = db.close()

    private suspend fun library() = profiles.library.first()

    private suspend fun names() = library().profiles.map { it.name }

    private suspend fun idOf(name: String) = library().profiles.single { it.name == name }.id

    private suspend fun bound() =
        library().let { all -> all.bindings.associate { it.connection to all.profile(it.profileId)?.name } }

    private fun corrupt(
        id: ProfileId,
        settings: String = "{}",
    ) = db.openHelper.writableDatabase.execSQL(
        "UPDATE profiles SET settings = ? WHERE id = ?",
        arrayOf<Any>(settings, id.value),
    )

    @Test
    fun `a new installation has one profile that changes nothing, active and the default`() =
        runBlocking {
            val library = library()

            val first = library.profiles.single()
            assertEquals("My profile", first.name)
            assertEquals(flat, first.settings)
            assertEquals(first.id, library.defaultId)
            assertEquals(first.id, library.activeId)
            assertEquals(emptyList<Binding>(), library.bindings)
        }

    @Test
    fun `everything is there after a restart`() =
        runBlocking {
            val car = profiles.create("Car", tuned)
            profiles.select(car)
            profiles.setDefault(ProfileId.BYPASS)
            listOf(carScreen, carAudio, nameless, Connection.Wired).forEach { profiles.bind(it, car) }
            profiles.bind(Connection.Speaker, ProfileId.BYPASS)
            val before = library()
            db.close()

            db = UserDatabase.open(app, "Another name")
            val after = RoomProfileRepository(settings) { db }.library.first()

            assertEquals(before, after)
            assertEquals(tuned, after.activeSettings)
            assertEquals(ProfileId.BYPASS, after.defaultId)
            assertEquals(5, after.bindings.size)
        }

    @Test
    fun `whoever collects the library sees every kind of change`() =
        runBlocking {
            val seen = mutableListOf<ProfileLibrary>()
            val job = launch { profiles.library.take(4).toList(seen) }

            suspend fun await(count: Int) {
                while (seen.size < count) delay(5)
            }
            // toList adds each as it comes.
            await(1)
            val id = profiles.create("Car")
            await(2)
            profiles.select(id)
            await(3)
            profiles.bind(buds, id)
            job.join()

            assertEquals(listOf(1, 2, 2, 2), seen.map { it.profiles.size })
            assertEquals(id, seen[2].activeId)
            assertEquals(id, seen[3].boundTo(buds))
        }

    @Test
    fun `profiles are listed by name, and a taken one gets a number`() =
        runBlocking {
            profiles.create("car")
            profiles.create("Bus")
            profiles.create("Bus")
            profiles.create("Bus")
            assertEquals(listOf("Bus", "Bus (2)", "Bus (3)", "car", "My profile"), names())

            val long = "🎧".repeat(30)
            repeat(2) { profiles.create(long) }
            assertTrue(names().all(Profile::isValidName))
        }

    @Test
    fun `renaming does not take another's name`() =
        runBlocking {
            val car = profiles.create("Car")

            assertFalse(profiles.rename(car, "My profile"))
            assertTrue(profiles.rename(car, "Car"))
            assertTrue(profiles.rename(car, "Van"))
            assertEquals(listOf("My profile", "Van"), names())
            assertThrows(IllegalArgumentException::class.java) { runBlocking { profiles.rename(car, " ") } }
            Unit
        }

    @Test
    fun `a copy has the settings and not the bindings, and goes its own way`() =
        runBlocking {
            val car = profiles.create("Car", tuned)
            profiles.bind(buds, car)

            val copy = profiles.duplicate(car)!!
            assertEquals(Profile(copy, "Car (2)", tuned), library().profile(copy))
            val third = profiles.duplicate(copy)!!
            assertEquals("Car (3)", library().profile(third)!!.name)
            assertEquals(mapOf(buds to "Car"), bound())

            profiles.update(copy, flat)
            assertEquals(tuned, library().profile(car)!!.settings)
        }

    @Test
    fun `deleting a profile makes its connections unknown and passes on what it was`() =
        runBlocking {
            val first = library().activeId
            val car = profiles.create("Car")
            profiles.bind(buds, car)
            profiles.bind(Connection.Wired, first)
            profiles.select(car)

            profiles.delete(car)
            assertEquals(mapOf<Connection, String?>(Connection.Wired to "My profile"), bound())
            assertEquals(first, library().activeId)

            profiles.delete(first)
            assertEquals(ProfileLibrary(emptyList(), emptyList(), ProfileId.BYPASS, ProfileId.BYPASS), library())
            assertFalse(profiles.create("New") in listOf(first, car))
        }

    @Test
    fun `an active profile stays when the default is deleted`() =
        runBlocking {
            val first = library().defaultId
            val car = profiles.create("Car")
            profiles.select(car)

            profiles.delete(first)

            assertEquals(car, library().activeId)
            assertEquals(ProfileId.BYPASS, library().defaultId)
        }

    @Test
    fun `Bypass cannot be changed`() {
        val changes =
            listOf<suspend () -> Any?>(
                { profiles.delete(ProfileId.BYPASS) },
                { profiles.rename(ProfileId.BYPASS, "On") },
                { profiles.duplicate(ProfileId.BYPASS) },
                { profiles.update(ProfileId.BYPASS, tuned) },
            )
        changes.forEach { assertThrows(IllegalArgumentException::class.java) { runBlocking { it() } } }
    }

    @Test
    fun `what is meant for a deleted profile does nothing`() =
        runBlocking {
            val gone = profiles.create("Gone")
            profiles.delete(gone)
            val before = library()

            profiles.select(gone)
            profiles.setDefault(gone)
            profiles.bind(buds, gone)
            profiles.update(gone, tuned)
            profiles.delete(gone)
            assertNull(profiles.duplicate(gone))
            profiles.rename(gone, "Back")

            assertEquals(before, library())
        }

    @Test
    fun `a profile can be made for a connection, and is not made if that fails`() =
        runBlocking {
            val car = profiles.create("Car", connection = carScreen)
            assertEquals(car, library().boundTo(carScreen))

            db.openHelper.writableDatabase.execSQL(
                "CREATE TRIGGER full BEFORE INSERT ON bindings BEGIN SELECT RAISE(ABORT, 'full'); END",
            )
            assertThrows(SQLiteException::class.java) {
                runBlocking { profiles.create("Buds", connection = Connection.Wired) }
            }
            assertEquals(listOf("Car", "My profile"), names())
        }

    @Test
    fun `a connection has one profile, and can lose it`() =
        runBlocking {
            val car = profiles.create("Car")
            profiles.bind(buds, car)
            profiles.bind(buds.copy(name = "Renamed"), ProfileId.BYPASS)

            assertEquals(mapOf<Connection, String?>(buds.copy(name = "Renamed") to null), bound())
            profiles.unbind(buds)
            assertEquals(emptyMap<Connection, String?>(), bound())
        }

    @Test
    fun `a profile that cannot be read is kept, named and acts like Bypass`() =
        runBlocking {
            val car = profiles.create("Car", tuned)
            profiles.select(car)
            corrupt(car)

            assertEquals(listOf("Car"), library().unreadable)
            assertEquals(setOf(car), library().unreadableIds)
            assertTrue(library().isThere(car))
            assertEquals(listOf("My profile"), names())
            assertNull(library().activeSettings)
            profiles.create("Car")
            assertEquals(listOf("Car (2)", "My profile"), names())

            corrupt(car, StoredFormat().encode(tuned))
            assertEquals(tuned, library().activeSettings)
        }

    @Test
    fun `a device bound by its name is the same once its address is known`() =
        runBlocking {
            val car = profiles.create("Car")
            val unknown = buds.copy(address = null)

            profiles.bind(unknown, car)
            profiles.bind(buds, ProfileId.BYPASS)
            assertEquals(mapOf<Connection, String?>(buds to null), bound())
            assertEquals(ProfileId.BYPASS, library().boundTo(unknown))

            profiles.unbind(unknown)
            assertNull(library().boundTo(buds))
            profiles.bind(unknown, car)
            profiles.unbind(buds)
            assertNull(library().boundTo(unknown))
        }

    @Test
    fun `an import does not bind a device anew that is bound by its name`() =
        runBlocking {
            val mine = profiles.create("Mine")
            profiles.bind(buds.copy(address = null), mine)

            profiles.import(backup)
            assertEquals(mine, library().boundTo(buds))

            profiles.import(backup, ImportChoices(replaceBindings = true))
            assertEquals("Car", bound()[buds])
            assertFalse(buds.copy(address = null) in bound())
        }

    @Test
    fun `an import that is cancelled while it stores the settings is still whole`() =
        runBlocking {
            lateinit var job: Job
            settings.beforeReplacing = { job.cancel() }
            job = launch(start = CoroutineStart.LAZY) { profiles.import(backup, ImportChoices(replaceSettings = true)) }
            job.join()

            assertTrue(settings.settings.value.legacyMode)
            assertEquals(listOf("Car", "Home", "My profile"), names())
            assertEquals(idOf("Home"), library().defaultId)
        }

    private val backup =
        Backup(
            profiles = listOf(BackupProfile("Car", tuned), BackupProfile("Home", flat)),
            bindings =
                listOf(
                    BackupBinding(buds, "Car"),
                    BackupBinding(carScreen, "Car"),
                    BackupBinding(Connection.Speaker, null),
                ),
            settings = BackupSettings("Home", AppSettings(legacyMode = true)),
        )

    @Test
    fun `an import adds everything and touches nothing of the user's`() =
        runBlocking {
            val before = library()
            val mine = profiles.create("Car", flat)
            profiles.bind(buds, mine)

            profiles.import(backup)

            assertEquals(listOf("Car", "Car (2)", "Home", "My profile"), names())
            assertEquals(flat, library().profile(mine)!!.settings)
            assertEquals(tuned, library().profile(idOf("Car (2)"))!!.settings)
            val expected = mapOf(buds to "Car", carScreen to "Car (2)", Connection.Speaker to null)
            assertEquals(expected, bound())
            assertEquals(before.defaultId, library().defaultId)
            assertEquals(before.activeId, library().activeId)
            assertEquals(AppSettings(), settings.settings.value)
        }

    @Test
    fun `the same import again changes nothing`() =
        runBlocking {
            profiles.create("Car", flat)
            profiles.import(backup)
            val once = library()

            profiles.import(backup)

            assertEquals(once, library())
        }

    @Test
    fun `an import takes the place of what the user gives up`() =
        runBlocking {
            val mine = profiles.create("Car", flat)
            val other = profiles.create("Other")
            profiles.bind(buds, other)

            profiles.import(backup, ImportChoices(replaceProfiles = true))
            assertEquals(tuned, library().profile(mine)!!.settings)
            assertEquals("Other", bound()[buds])

            profiles.import(backup, ImportChoices(replaceBindings = true))
            assertEquals("Car", bound()[buds])
            assertEquals("My profile", library().profile(library().defaultId)!!.name)

            profiles.import(backup, ImportChoices(replaceSettings = true))
            assertEquals(idOf("Home"), library().defaultId)
            assertTrue(settings.settings.value.legacyMode)
            assertEquals(listOf("Car", "Home", "My profile", "Other"), names())
        }

    @Test
    fun `numbered names in a backup do not get into each other's way`() =
        runBlocking {
            profiles.create("Car", flat)
            profiles.create("Car (2)", flat)
            val other = tuned.copy(balance = flat.balance)
            val tricky =
                Backup(
                    listOf(
                        BackupProfile("Car (2)", tuned),
                        BackupProfile("Car", tuned),
                        BackupProfile("Car (3)", other),
                    ),
                )

            profiles.import(tricky)

            assertEquals(listOf("Car", "Car (2)", "Car (3)", "Car (4)", "Car (5)", "My profile"), names())
            assertEquals(other, library().profile(idOf("Car (3)"))!!.settings)
        }

    @Test
    fun `an import that fails at its last step leaves nothing behind`() =
        runBlocking {
            val before = library()
            settings.fails = true

            assertThrows(IOException::class.java) {
                runBlocking { profiles.import(backup, ImportChoices(true, true, true)) }
            }

            assertEquals(before, library())
        }

    @Test
    fun `everything exported here comes back on another device`() =
        runBlocking {
            val car = profiles.create("Car", tuned)
            profiles.setDefault(car)
            profiles.bind(carScreen, car)
            profiles.bind(Connection.Wired, ProfileId.BYPASS)
            val text = BackupJson().encode(Backup.of(library(), AppSettings(legacyMode = true)))
            val exported = library()
            db.close()
            app.deleteDatabase(UserDatabase.FILE)
            db = UserDatabase.open(app, "My profile")
            val there = RoomProfileRepository(settings) { db }

            there.import(
                (BackupJson().decode(text) as BackupResult.Success).backup,
                ImportChoices(replaceSettings = true),
            )

            val library = there.library.first()
            assertEquals(
                exported.profiles.map { it.name to it.settings },
                library.profiles.map { it.name to it.settings },
            )
            assertEquals("Car", library.profile(library.defaultId)!!.name)
            assertEquals("Car", library.profile(library.boundTo(carScreen)!!)!!.name)
            assertEquals(ProfileId.BYPASS, library.boundTo(Connection.Wired))
        }
}
