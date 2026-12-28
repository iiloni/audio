package org.iloni.audio.autoeq

import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.provider.OpenableColumns
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream

@RunWith(AndroidJUnit4::class)
class GraphicEqImporterTest {
    private val resolver = ApplicationProvider.getApplicationContext<Application>().contentResolver
    private val importer = GraphicEqImporter(resolver)

    private fun import(
        name: String? = "file.txt",
        query: () -> Cursor? = {
            MatrixCursor(arrayOf(OpenableColumns.DISPLAY_NAME)).apply { addRow(arrayOf(name)) }
        },
        open: () -> InputStream,
    ): GraphicEqImport {
        Robolectric
            .buildContentProvider(NamingProvider::class.java)
            .create(AUTHORITY)
            .get()
            .answer = query
        val uri = Uri.parse("content://$AUTHORITY/1")
        shadowOf(resolver).registerInputStreamSupplier(uri, open)
        return runBlocking { importer.import(uri) }
    }

    private fun errorOf(open: () -> InputStream) = (import(open = open).result as GraphicEqResult.Failure).error

    @Test
    fun `a file gives its curve and the headphone's name`() {
        val file = import("Sony WF-1000XM4 GraphicEQ.txt") { "GraphicEQ: 20 -7.4; 21 -7.3".byteInputStream() }

        assertEquals("Sony WF-1000XM4", file.name)
        assertEquals(2, (file.result as GraphicEqResult.Success).curve.points.size)
    }

    @Test
    fun `other names stay as they are, and none is fine`() {
        assertEquals("Sony WF-1000XM4", import("Sony WF-1000XM4 GraphicEQ (1).txt") { "".byteInputStream() }.name)
        assertEquals("HD 600 (2020)", import("HD 600 (2020).txt") { "".byteInputStream() }.name)
        assertEquals("my curve", import("my curve.TXT") { "".byteInputStream() }.name)
        assertEquals(null, import("GraphicEQ.txt") { "".byteInputStream() }.name)
        assertEquals(null, import(null) { "".byteInputStream() }.name)
    }

    @Test
    fun `a very large file is given up on, not read to its end`() {
        var read = 0L
        val endless =
            object : InputStream() {
                override fun read(): Int = '1'.code.also { read++ }
            }

        assertEquals(GraphicEqError.TooLarge(GraphicEqImporter.MAX_BYTES), errorOf { endless })
        assertTrue("$read bytes", read < 2L * GraphicEqImporter.MAX_BYTES)
    }

    @Test
    fun `binary data and broken encodings are not text`() {
        val bytes = byteArrayOf(0x47, 0xFF.toByte(), 0xFE.toByte(), 0x00)

        assertEquals(GraphicEqError.NotText, errorOf { ByteArrayInputStream(bytes) })
    }

    @Test
    fun `a file that is gone, or fails half way, is unreadable`() {
        assertEquals(GraphicEqError.Unreadable, errorOf { throw SecurityException("not shared any more") })
        val failing =
            object : InputStream() {
                override fun read(): Int = throw IOException("connection lost")
            }
        assertEquals(GraphicEqError.Unreadable, errorOf { failing })
        assertEquals(GraphicEqError.Unreadable, errorOf { throw IllegalStateException("not signed in") })
    }

    @Test
    fun `a provider that goes its own way costs at most the name`() {
        val curve = { "GraphicEQ: 20 1; 21 1".byteInputStream() }
        val rows =
            listOf<() -> Cursor?>(
                { null },
                { throw IllegalStateException("not signed in") },
                { MatrixCursor(arrayOf("_id")).apply { addRow(arrayOf(1234)) } },
                { MatrixCursor(arrayOf(OpenableColumns.DISPLAY_NAME)) },
            )
        for (row in rows) {
            val file = import(query = row, open = curve)
            assertEquals(null, file.name)
            assertTrue(file.result is GraphicEqResult.Success)
        }
        val named =
            MatrixCursor(
                arrayOf("_id", OpenableColumns.DISPLAY_NAME),
            ).apply { addRow(arrayOf<Any>(1234, "a.txt")) }
        assertEquals("a", import(query = { named }, open = curve).name)
    }

    /** Knows a file's name, as the system's file picker does. */
    class NamingProvider : ContentProvider() {
        var answer: () -> Cursor? = { null }

        override fun onCreate() = true

        override fun query(
            uri: Uri,
            projection: Array<out String>?,
            selection: String?,
            selectionArgs: Array<out String>?,
            sortOrder: String?,
        ): Cursor? = answer()

        override fun getType(uri: Uri): String? = null

        override fun insert(
            uri: Uri,
            values: ContentValues?,
        ): Uri? = null

        override fun delete(
            uri: Uri,
            selection: String?,
            selectionArgs: Array<out String>?,
        ) = 0

        override fun update(
            uri: Uri,
            values: ContentValues?,
            selection: String?,
            selectionArgs: Array<out String>?,
        ) = 0
    }

    private companion object {
        const val AUTHORITY = "org.iloni.audio.test.files"
    }
}
