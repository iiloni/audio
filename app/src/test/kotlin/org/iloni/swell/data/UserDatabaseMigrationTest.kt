package org.iloni.swell.data

import android.app.Application
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Opens databases of every version there has been, made from the committed schemas in `app/schemas`. Room compares what
 * the migrations leave with the current schema, and fails if anything differs.
 *
 * With a new version, add its migration to [UserDatabase.open], a row with what is new to [fill], and to the test what
 * should have become of the old rows.
 */
@RunWith(AndroidJUnit4::class)
class UserDatabaseMigrationTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()

    @Test
    fun `the user's data survives the update from every version`() =
        (1..UserDatabase.VERSION).forEach { version ->
            create(version).use { fill(it, version) }

            val db = UserDatabase.open(app, "Never used")
            runBlocking {
                val dao = db.dao()
                val profile = dao.profiles().single()
                assertEquals("from $version", "Car", profile.name)
                assertEquals(tuned, StoredFormat().decode(profile.settings, profile.settingsVersion))
                assertEquals(listOf("wired" to 7L), dao.bindings().map { it.connection to it.profileId })
                assertEquals(SelectionRow(0, null, 7), dao.selection())
                assertEquals(if (version < 2) null else SharedEqRow(0, 6, "Kept as it is"), dao.sharedEq())
            }
            db.close()
            assertTrue(app.deleteDatabase(UserDatabase.FILE))
        }

    /** With columns that are in every version so far, and what is new since the first. */
    private fun fill(
        db: SQLiteDatabase,
        version: Int,
    ) {
        val settings = StoredFormat().encode(tuned)
        db.execSQL(
            "INSERT INTO profiles (id, name, settingsVersion, settings) VALUES (7, 'Car', ?, ?)",
            arrayOf<Any>(StoredFormat().version, settings),
        )
        db.execSQL("INSERT INTO bindings (connection, kind, profileId) VALUES ('wired', 'WIRED', 7)")
        db.execSQL("INSERT INTO selection (id, defaultProfileId, activeProfileId) VALUES (0, NULL, 7)")
        if (version >= 2) {
            db.execSQL("INSERT INTO shared_eq (id, settingsVersion, settings) VALUES (0, 6, 'Kept as it is')")
        }
    }

    private fun create(version: Int): SQLiteDatabase {
        // Unit tests run in the module's directory.
        val schema = File("schemas/${UserDatabase::class.java.canonicalName}/$version.json")
        assertTrue("No schema of version $version: $schema", schema.isFile)
        val database =
            Json
                .parseToJsonElement(schema.readText())
                .jsonObject
                .getValue("database")
                .jsonObject
        val file = app.getDatabasePath(UserDatabase.FILE)
        file.parentFile!!.mkdirs()
        val db = SQLiteDatabase.openOrCreateDatabase(file, null)
        for (entity in database.getValue("entities").jsonArray.map { it.jsonObject }) {
            val table = entity.getValue("tableName").jsonPrimitive.content
            val statements = listOf(entity) + entity["indices"]?.jsonArray.orEmpty().map { it.jsonObject }
            statements.forEach {
                db.execSQL(
                    it
                        .getValue("createSql")
                        .jsonPrimitive.content
                        .replace("\${TABLE_NAME}", table),
                )
            }
        }
        database.getValue("setupQueries").jsonArray.forEach { db.execSQL(it.jsonPrimitive.content) }
        db.version = version
        return db
    }
}
