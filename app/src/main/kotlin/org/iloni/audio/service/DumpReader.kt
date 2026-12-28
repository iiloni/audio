package org.iloni.audio.service

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.IOException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * Runs `dumpsys media.audio_flinger`, away from the main thread and within limits of time and size.
 *
 * **Only with `android.permission.DUMP` granted.** The audio server remembers its first answer to an app until it restarts
 * (`dumpAllowed` in AOSP's `ServiceUtilities.cpp`, and `PermissionCache.cpp`), so one attempt too early would lock the
 * app out.
 */
class DumpReader(
    private val command: List<String> = listOf("/system/bin/dumpsys", "media.audio_flinger"),
    /** Below the 10 seconds after which `dumpsys` gives up by itself, leaving half a dump that looks like a whole one. */
    private val timeout: Duration = 8.seconds,
    /** The largest from the target devices had 300 KB. */
    private val maxBytes: Int = 2 * 1024 * 1024,
) {
    /** All of it, or null if it could not be had. */
    suspend fun read(): String? =
        withContext(Dispatchers.IO) {
            withTimeoutOrNull(timeout) {
                val process =
                    try {
                        ProcessBuilder(command).redirectError(File("/dev/null")).start()
                    } catch (e: IOException) {
                        Log.w(TAG, "Not started", e)
                        return@withTimeoutOrNull null
                    }
                val output = async { process.readAtMost(maxBytes) }
                try {
                    output.await()
                } finally {
                    // Reading blocks and knows nothing of coroutines. It ends with the process.
                    process.destroyForcibly()
                }
            }
        }

    private fun Process.readAtMost(bytes: Int): String? =
        try {
            // One more than allowed tells a dump that is too long from one that just fits.
            inputStream.readNBytes(bytes + 1).takeIf { it.size <= bytes }?.decodeToString()
        } catch (e: IOException) {
            Log.w(TAG, "Not read", e)
            null
        }

    private companion object {
        const val TAG = "DumpReader"
    }
}
