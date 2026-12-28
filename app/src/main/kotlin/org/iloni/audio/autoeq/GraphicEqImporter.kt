package org.iloni.audio.autoeq

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException

/** A file the user picked: what to call its curve, if the file has a name, and what came of reading it. */
data class GraphicEqImport(
    val name: String?,
    val result: GraphicEqResult,
)

/** Reads a `GraphicEQ:` file that was opened with `ActivityResultContracts.OpenDocument` and [MIME_TYPES]. */
class GraphicEqImporter(
    private val resolver: ContentResolver,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    suspend fun import(uri: Uri): GraphicEqImport = runInterruptible(io) { GraphicEqImport(nameOf(uri), read(uri)) }

    private fun read(uri: Uri): GraphicEqResult {
        val bytes =
            unlessUnavailable { resolver.openInputStream(uri)?.use { it.readNBytes(MAX_BYTES + 1) } }
                ?: return GraphicEqResult.Failure(GraphicEqError.Unreadable)
        if (bytes.size > MAX_BYTES) return GraphicEqResult.Failure(GraphicEqError.TooLarge(MAX_BYTES))
        val text =
            try {
                Charsets.UTF_8
                    .newDecoder()
                    .decode(ByteBuffer.wrap(bytes))
                    .toString()
            } catch (_: CharacterCodingException) {
                return GraphicEqResult.Failure(GraphicEqError.NotText)
            }
        return GraphicEqParser.parse(text)
    }

    /** "Sony WF-1000XM4" for AutoEq's "Sony WF-1000XM4 GraphicEQ.txt". */
    private fun nameOf(uri: Uri): String? =
        unlessUnavailable {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                // Not every provider keeps to the columns it is asked for.
                val column = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (column >= 0 && cursor.moveToFirst()) cursor.getString(column) else null
            }
        }?.replace(fileEnding, "")?.trim()?.ifEmpty { null }

    /**
     * Null when the file is gone, or no longer shared with this app. The code is another app's, and most of what it
     * throws reaches this one, so no exception of its is a mistake here.
     */
    private fun <T> unlessUnavailable(block: () -> T?): T? =
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (_: IOException) {
            null
        } catch (_: RuntimeException) {
            null
        }

    companion object {
        /** AutoEq's files have 1.5 KB. This leaves room for a hundred times the points. */
        const val MAX_BYTES = 256 * 1024

        /** Some providers do not know a .txt file for text. */
        val MIME_TYPES = arrayOf("text/*", "application/octet-stream")

        // A second download of a file is called "… GraphicEQ (1).txt".
        private val fileEnding = Regex("(\\s*GraphicEQ(\\s*\\([0-9]+\\))?)?(\\.txt)?$", RegexOption.IGNORE_CASE)
    }
}
