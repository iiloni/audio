package org.iloni.swell.data

import android.content.ContentResolver
import android.net.Uri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException

/**
 * Backups in files that the user picks, with `ActivityResultContracts.CreateDocument` ([MIME_TYPE]) and `OpenDocument`
 * ([OPEN_TYPES]).
 */
class BackupFiles(
    private val resolver: ContentResolver,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    private val json = BackupJson()

    suspend fun read(uri: Uri): BackupResult =
        runInterruptible(io) {
            val bytes =
                unlessUnavailable { resolver.openInputStream(uri)?.use { it.readNBytes(MAX_BYTES + 1) } }
                    ?: return@runInterruptible BackupResult.Failure(BackupError.Unavailable)
            if (bytes.size > MAX_BYTES) return@runInterruptible BackupResult.Failure(BackupError.TooLarge(MAX_BYTES))
            try {
                json.decode(
                    Charsets.UTF_8
                        .newDecoder()
                        .decode(ByteBuffer.wrap(bytes))
                        .toString(),
                )
            } catch (_: CharacterCodingException) {
                BackupResult.Failure(BackupError.NotABackup)
            }
        }

    /** What went wrong, or null if [backup] is written. It never leaves a file that [read] would refuse for its size. */
    suspend fun write(
        uri: Uri,
        backup: Backup,
    ): BackupError? =
        runInterruptible(io) {
            val bytes = json.encode(backup).encodeToByteArray()
            if (bytes.size > MAX_BYTES) return@runInterruptible BackupError.TooLarge(MAX_BYTES)
            val written =
                // Without "t", what is longer in a file that is written over would stay after the end.
                unlessUnavailable { resolver.openOutputStream(uri, "wt")?.use { it.write(bytes) } }
            if (written == null) BackupError.Unavailable else null
        }

    /** Null when the file is gone, full or no longer shared with this app. Most of what the other app throws gets here. */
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
        /** A profile with a curve of AutoEq's takes about 3 KB. */
        const val MAX_BYTES = 8 * 1024 * 1024

        const val MIME_TYPE = "application/json"

        /** Some providers do not know a .json file for what it is. */
        val OPEN_TYPES = arrayOf(MIME_TYPE, "text/*", "application/octet-stream")
    }
}
