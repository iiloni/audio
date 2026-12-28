package org.iloni.audio.autoeq

import android.app.Application
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.nio.ByteBuffer
import java.time.LocalDate

/** The bundled catalog itself, opened the way the app does. */
@RunWith(AndroidJUnit4::class)
class AutoEqCatalogTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val opened = mutableListOf<AutoEqDatabase>()
    private val catalog = open()

    private fun open() = RoomAutoEqCatalog { AutoEqDatabase.open(app).also(opened::add) }

    private fun search(
        query: String,
        filter: AutoEqFilter = AutoEqFilter(),
        limit: Int = 100,
    ) = runBlocking { catalog.search(query, filter, limit) }

    @After
    fun close() = opened.forEach(AutoEqDatabase::close)

    @Test
    fun `it has every source and rig`() =
        runBlocking {
            val sources = catalog.sources()

            assertEquals(8853, sources.sumOf(AutoEqSource::curves))
            assertEquals(29, sources.size)
            assertEquals(23, sources.distinctBy(AutoEqSource::name).size)
            assertTrue(AutoEqSource("crinacle", "GRAS 43AG-7", 334) in sources)
            assertTrue(AutoEqSource("oratory1990", null, 736) in sources)
        }

    @Test
    fun `the asset has the version that Room opens`() {
        val header = app.assets.open(AutoEqDatabase.ASSET).use { it.readNBytes(64) }

        assertEquals(AutoEqDatabase.VERSION, ByteBuffer.wrap(header).getInt(60))
    }

    @Test
    fun `it says what it was made from`() =
        runBlocking {
            assertEquals(
                AutoEqSnapshot("7ae0f56d53074872b028649617a22bbb4232feb7", LocalDate.of(2025, 7, 20)),
                catalog.snapshot(),
            )
        }

    @Test
    fun `a headphone is found however its name is typed`() {
        val typed = listOf("Sony WF-1000XM4", "wf1000xm4", "sony xm4 wf", "WF 1000 XM4", "  wf-1000x ")
        for (query in typed) {
            assertTrue(query, search(query).any { it.name == "Sony WF-1000XM4" })
        }
        assertEquals("Sennheiser Momentum 4 Wireless", search("momentum 4").first().name)
        assertTrue(search("hd600").any { it.name == "Sennheiser HD 600" })
        assertTrue(search("quiet comfort 35").any { it.name == "Bose QuietComfort 35" })
        assertTrue(search("ecoute").any { it.name.startsWith("écoute") })
        assertTrue(search("ÉCOUTE").any { it.name.startsWith("écoute") })
    }

    @Test
    fun `every kind of name is found by itself`() {
        val all = search("", limit = Int.MAX_VALUE)
        assertEquals(8853, all.size)

        val unusual =
            all.filter { entry ->
                entry.name.any { it.code > 126 || it in "!$&'+,^" } ||
                    entry.name.length > 60
            }
        for (entry in unusual + all.filterIndexed { index, _ -> index % 100 == 0 }) {
            val filter = AutoEqFilter(entry.type, entry.source, RigFilter(entry.rig))
            assertTrue(entry.toString(), entry in search(entry.name, filter))
        }
    }

    @Test
    fun `recommended measurements come first`() {
        val found = search("Sennheiser HD 600", limit = 1000)

        assertTrue(found.first().recommended)
        assertEquals(found.sortedByDescending(AutoEqEntry::recommended), found)
        assertEquals(1, found.count { it.name == "Sennheiser HD 600" && it.recommended })
        assertTrue(found.count { it.name == "Sennheiser HD 600" } > 1)
    }

    @Test
    fun `source, rig and type can be typed too`() {
        assertTrue(search("oratory hd 600").all { it.source == "oratory1990" })
        assertTrue(search("gras 43ag hd 600").run { isNotEmpty() && all { it.rig == "GRAS 43AG-7" } })
        assertTrue(search("sony earbud").run { isNotEmpty() && all { it.type == HeadphoneType.EARBUD } })
    }

    @Test
    fun `filters narrow a search down, and work without one`() {
        assertEquals(
            HeadphoneType.IN_EAR,
            search("sony", AutoEqFilter(HeadphoneType.IN_EAR))
                .map {
                    it.type
                }.distinct()
                .single(),
        )
        assertEquals(emptyList<AutoEqEntry>(), search("sony", AutoEqFilter(source = "nobody")))
        assertEquals(5, search("sony", limit = 5).size)
    }

    @Test
    fun `each source and rig has as many entries as it says, those without a rig too`() {
        for (source in runBlocking { catalog.sources() }) {
            val found = search("", AutoEqFilter(source = source.name, rig = RigFilter(source.rig)), limit = 9999)
            assertEquals(source.toString(), source.curves, found.size)
        }
        assertEquals(49 + 28 + 152, search("", AutoEqFilter(source = "HypetheSonics"), limit = 9999).size)
    }

    @Test
    fun `nothing typed breaks the search`() {
        val hostile =
            listOf(
                "\"",
                "*",
                "-",
                "a\"b",
                "sony OR",
                "NOT sony",
                "NEAR/2",
                "name:sony",
                "(",
                "' OR 1=1 --",
                "%",
                "\u0000",
            )
        for (query in hostile) search(query)
        assertEquals(emptyList<AutoEqEntry>(), search("\"*"))
        assertEquals(emptyList<AutoEqEntry>(), search("sony наушники"))
        assertEquals(emptyList<AutoEqEntry>(), search("x".repeat(100_000)))
        assertEquals(emptyList<AutoEqEntry>(), search((1..10_000).joinToString(" ") { "word$it" }))
    }

    @Test
    fun `a curve has the values of AutoEq's file`() =
        runBlocking {
            val entry = search("KZ x HBB PR2", AutoEqFilter(source = "Bakkwatan")).single()
            val points = catalog.curve(entry.id)!!.points

            assertEquals(127, points.size)
            assertEquals(listOf(AutoEqPoint(20f, -7.4f), AutoEqPoint(21f, -7.3f)), points.take(2))
            assertEquals(AutoEqPoint(19871f, -16.1f), points.last())
            assertNull(catalog.curve(0))
        }

    @Test
    fun `an app update replaces the copy of an older catalog`() =
        runBlocking {
            app.getDatabasePath(AutoEqDatabase.FILE).parentFile!!.mkdirs()
            SQLiteDatabase.openOrCreateDatabase(app.getDatabasePath(AutoEqDatabase.FILE), null).use {
                it.execSQL("CREATE TABLE entries (id INTEGER PRIMARY KEY)")
                // Any other version is replaced alike. There is none below the first.
                it.version = AutoEqDatabase.VERSION + 1
            }

            assertEquals(29, catalog.sources().size)
        }

    @Test
    fun `an old copy that cannot be replaced fails, and stays old, rather than become empty`() {
        val file = app.getDatabasePath(AutoEqDatabase.FILE)
        file.parentFile!!.mkdirs()
        SQLiteDatabase.openOrCreateDatabase(file, null).use { it.version = AutoEqDatabase.VERSION + 1 }
        // Without the asset, Room does what it falls back to when it cannot delete the old copy.
        val room =
            Room
                .databaseBuilder(app, AutoEqDatabase::class.java, AutoEqDatabase.FILE)
                .fallbackToDestructiveMigration(dropAllTables = true)
                .addCallback(AutoEqDatabase.NeverEmpty)
                .build()

        assertTrue(runCatching { runBlocking { room.dao().sources() } }.isFailure)
        room.close()
        SQLiteDatabase.openOrCreateDatabase(file, null).use { assertEquals(AutoEqDatabase.VERSION + 1, it.version) }
        assertEquals(29, runBlocking { catalog.sources() }.size)
    }

    @Test
    fun `a damaged copy is replaced at the next start`() =
        runBlocking {
            catalog.sources()
            opened.single().close()
            val file = app.getDatabasePath(AutoEqDatabase.FILE)
            // All but the header, which has the version.
            file.writeBytes(file.readBytes().also { it.fill(0x55, fromIndex = 100) })

            assertTrue(runCatching { open().sources() }.isFailure)
            assertEquals(29, open().sources().size)
        }
}
