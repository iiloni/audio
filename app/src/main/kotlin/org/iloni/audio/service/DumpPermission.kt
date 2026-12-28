package org.iloni.audio.service

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Process
import kotlinx.coroutines.flow.Flow

/** Whether [DumpPermission.grantThroughShizuku] can work now. */
enum class ShizukuState {
    /** Not installed, not started since the device did, or too old. */
    NOT_RUNNING,

    /** Runs, and will ask the user. */
    NOT_ALLOWED,

    /** The user chose not to be asked again. Only Shizuku's own app can change that. */
    REFUSED,

    READY,
}

/** Shizuku, for the one thing it is needed for. */
interface Shizuku {
    /** The current state and every change. */
    val state: Flow<ShizukuState>

    fun currentState(): ShizukuState

    /** Shows Shizuku's question to the user. False if they refuse, or it goes away meanwhile. */
    suspend fun ask(): Boolean

    /** Runs [DumpPermission.command] as the shell. It can fail or not run at all, so check the permission afterwards. */
    suspend fun grantDump()
}

/**
 * `android.permission.DUMP`, which Android gives to no app that asks, but which the shell can grant: over ADB, or through Shizuku.
 *
 * Granted once, it stays until it is revoked or the app is uninstalled. So Shizuku, which has to be started again after each
 * restart of the device, is needed only for that moment.
 */
class DumpPermission(
    private val context: Context,
    val shizuku: Shizuku,
    /** Called once the permission was granted here. */
    private val onGranted: () -> Unit,
) {
    enum class Result { GRANTED, SHIZUKU_NOT_RUNNING, REFUSED, FAILED }

    val granted: Boolean
        get() = context.checkSelfPermission(Manifest.permission.DUMP) == PackageManager.PERMISSION_GRANTED

    /** For the user to run on a computer. */
    val adbCommand: String = (listOf("adb", "shell") + command(context.packageName, currentUser())).joinToString(" ")

    /** Only for a user who asked for it, as Shizuku may show them its question. */
    suspend fun grantThroughShizuku(): Result {
        if (!granted) {
            when (shizuku.currentState()) {
                ShizukuState.NOT_RUNNING -> return Result.SHIZUKU_NOT_RUNNING
                ShizukuState.REFUSED -> return Result.REFUSED
                ShizukuState.NOT_ALLOWED -> if (!shizuku.ask()) return refusedOrGone()
                ShizukuState.READY -> Unit
            }
            shizuku.grantDump()
            // Whatever the command said, what counts is the permission.
            if (!granted) return Result.FAILED
        }
        onGranted()
        return Result.GRANTED
    }

    private fun refusedOrGone() =
        if (shizuku.currentState() == ShizukuState.NOT_RUNNING) Result.SHIZUKU_NOT_RUNNING else Result.REFUSED

    companion object {
        /** What grants the permission, in Android's shell. Without a user it would be for the first one. */
        fun command(
            packageName: String,
            user: Int,
        ) = listOf("pm", "grant", "--user", "$user", packageName, Manifest.permission.DUMP)

        /** Android's number for the user, or the work profile, that this app runs for. */
        fun currentUser() = Process.myUid() / UIDS_PER_USER
    }
}
