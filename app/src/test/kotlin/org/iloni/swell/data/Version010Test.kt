package org.iloni.swell.data

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.iloni.swell.dsp.GraphicEqSettings
import org.iloni.swell.dsp.ProcessingSettings
import org.iloni.swell.routing.Connection
import org.iloni.swell.service.FakeSettings
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Reads what Swell 0.1.0 wrote, the first version that was released. The files in `resources/0.1.0` were made by its own code,
 * from [tunedWithPlainRanges] and from gains of the user's own. Never make them again: they stand for what is on the users' devices.
 */
@RunWith(AndroidJUnit4::class)
class Version010Test {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val own = ProcessingSettings(graphicEq = GraphicEqSettings(gainsDb = List(10) { it - 4f }))
    private val settings = AppSettings(true, Appearance(ThemeMode.Dark, false), false, isSpectrumNormalized = true)

    private fun file(name: String) = checkNotNull(javaClass.getResource("/0.1.0/$name")).readBytes()

    private fun backup(name: String) = (BackupJson().decode(file(name).decodeToString()) as BackupResult.Success).backup

    @Test
    fun `its database opens with every profile as it was, and a Shared EQ that changes nothing`() =
        runBlocking {
            app.getDatabasePath(UserDatabase.FILE).apply { parentFile!!.mkdirs() }.writeBytes(file("user.db"))
            val db = UserDatabase.open(app, "Never used")
            val repository = RoomProfileRepository(FakeSettings()) { db }
            val library = repository.library.first()

            assertEquals(
                mapOf("Car" to tunedWithPlainRanges, "My profile" to ProcessingSettings(), "Own" to own),
                library.profiles.associate { it.name to it.settings },
            )
            assertEquals(emptyList<String>(), library.unreadable)
            assertEquals(own, library.activeSettings)
            assertEquals("Car", library.profile(library.defaultId)!!.name)
            assertEquals(library.defaultId, library.boundTo(carScreen))
            assertEquals(library.activeId, library.boundTo(Connection.Wired))
            assertEquals(ProfileId.BYPASS, library.boundTo(Connection.Speaker))
            assertEquals(GraphicEqSettings(), library.sharedEq)
            library.profiles.forEach { assertEquals(it.settings.own, it.settings) }
            db.close()
        }

    @Test
    fun `its backups and shared profiles import`() {
        val everything = backup("backup.json")
        val expected = mapOf("Car" to tunedWithPlainRanges, "My profile" to ProcessingSettings(), "Own" to own)
        assertEquals(expected, everything.profiles.associate { it.name to it.settings })
        assertEquals(BackupSettings("Car", settings), everything.settings)
        assertEquals(3, everything.bindings.size)
        assertEquals(null, everything.sharedEq)

        assertEquals(Backup(listOf(BackupProfile("Car", tunedWithPlainRanges))), backup("profile.json"))
    }
}
