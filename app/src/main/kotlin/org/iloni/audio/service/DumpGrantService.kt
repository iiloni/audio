package org.iloni.audio.service

import android.os.Binder
import android.os.IBinder
import android.os.Parcel
import org.iloni.audio.BuildConfig
import java.util.concurrent.TimeUnit
import kotlin.system.exitProcess

/**
 * Runs in a process of its own that Shizuku starts as the shell, and grants this app `android.permission.DUMP` there.
 *
 * The command is fixed but for the number of the user. Shizuku creates this class by its name, which
 * `proguard-rules.pro` keeps, and hands it to this app alone. It is no component of the app, and gets no context.
 */
class DumpGrantService : Binder() {
    override fun onTransact(
        code: Int,
        data: Parcel,
        reply: Parcel?,
        flags: Int,
    ): Boolean =
        when (code) {
            GRANT -> {
                // Through a shell, which finds the command also where this process has no PATH.
                val command =
                    DumpPermission
                        .command(
                            BuildConfig.APPLICATION_ID,
                            user = data.readInt(),
                        ).joinToString(" ")
                val process = ProcessBuilder("/system/bin/sh", "-c", command).inheritIO().start()
                if (!process.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS)) process.destroyForcibly()
                true
            }

            DESTROY -> {
                exitProcess(0)
            }

            else -> {
                super.onTransact(code, data, reply, flags)
            }
        }

    companion object {
        /** Takes the user as an `Int`, and returns when the command has ended. */
        const val GRANT = IBinder.FIRST_CALL_TRANSACTION

        /** Shizuku's own number for "end now". It does not end the process itself. */
        private const val DESTROY = 16_777_115
        private const val TIMEOUT_SECONDS = 10L
    }
}
