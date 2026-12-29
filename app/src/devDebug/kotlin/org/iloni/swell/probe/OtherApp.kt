package org.iloni.swell.probe

import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.media.audiofx.DynamicsProcessing
import android.os.Binder
import android.os.IBinder
import android.os.Parcel
import android.os.Process
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeout

/** Plays another equalizer, in a process of its own: it holds a `DynamicsProcessing` on a session of the tool's. */
class OtherAppService : Service() {
    private var effect: DynamicsProcessing? = null

    override fun onBind(intent: Intent?): IBinder =
        object : Binder() {
            override fun onTransact(
                code: Int,
                data: Parcel,
                reply: Parcel?,
                flags: Int,
            ): Boolean {
                when (code) {
                    ATTACH -> attach(data.readInt(), data.readInt(), data.readFloat())
                    ENABLE -> effect?.enabled = data.readInt() == 1
                    RELEASE -> release()
                    KILL -> Process.killProcess(Process.myPid())
                    else -> return super.onTransact(code, data, reply, flags)
                }
                reply?.writeInt(if (effect?.hasControl() == true) 1 else 0)
                return true
            }
        }

    /** Releases the one before right away, as an app does that changes its layout. */
    private fun attach(
        session: Int,
        priority: Int,
        gainDb: Float,
    ) {
        release()
        val cutoffs = bandCutoffsHz(BANDS)
        val config = bandConfig(BandStage.PRE, cutoffs, cutoffs.indices.associateWith { gainDb }, DEFAULT_FRAME_MS)
        effect = DynamicsProcessing(priority, session, config).also { it.enabled = true }
    }

    private fun release() {
        effect?.release()
        effect = null
    }

    companion object {
        const val ATTACH = IBinder.FIRST_CALL_TRANSACTION
        const val ENABLE = ATTACH + 1
        const val RELEASE = ATTACH + 2
        const val KILL = ATTACH + 3
        private const val BANDS = 10
    }
}

/** The way to [OtherAppService]. Every call blocks until it is done there, and says whether it has control. */
class OtherApp private constructor(
    private val context: Context,
    private val connection: ServiceConnection,
    private val binder: IBinder,
) : AutoCloseable {
    fun attach(
        session: Int,
        priority: Int,
        gainDb: Float,
    ) = call(OtherAppService.ATTACH) {
        writeInt(session)
        writeInt(priority)
        writeFloat(gainDb)
    }

    fun setEnabled(isOn: Boolean) = call(OtherAppService.ENABLE) { writeInt(if (isOn) 1 else 0) }

    fun release() = call(OtherAppService.RELEASE) {}

    /** Its process ends as if Android had ended it: nothing is released. */
    fun kill() {
        val data = Parcel.obtain()
        try {
            binder.transact(OtherAppService.KILL, data, null, IBinder.FLAG_ONEWAY)
        } finally {
            data.recycle()
        }
        close()
    }

    private fun call(
        code: Int,
        write: Parcel.() -> Unit,
    ): Boolean {
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        try {
            data.write()
            binder.transact(code, data, reply, 0)
            return reply.readInt() == 1
        } finally {
            data.recycle()
            reply.recycle()
        }
    }

    override fun close() {
        runCatching { context.unbindService(connection) }
    }

    companion object {
        private const val START_MS = 5000L

        suspend fun start(context: Context): OtherApp {
            val connected = CompletableDeferred<IBinder>()
            val connection =
                object : ServiceConnection {
                    override fun onServiceConnected(
                        name: ComponentName?,
                        service: IBinder,
                    ) {
                        connected.complete(service)
                    }

                    override fun onServiceDisconnected(name: ComponentName?) = Unit
                }
            val intent = Intent(context, OtherAppService::class.java)
            check(context.bindService(intent, connection, Context.BIND_AUTO_CREATE)) { "The other app did not start" }
            return OtherApp(context, connection, withTimeout(START_MS) { connected.await() })
        }
    }
}
