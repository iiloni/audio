package org.iloni.swell.service

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import android.os.Parcel
import android.os.RemoteException
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.iloni.swell.BuildConfig
import kotlin.time.Duration.Companion.seconds
import rikka.shizuku.Shizuku as Api

/** The real [Shizuku]. Its service can go away at any moment, and its API then throws, so each call here allows for that. */
class ShizukuApp(
    private val context: Context,
) : Shizuku {
    override val state: Flow<ShizukuState> =
        callbackFlow {
            val onReceived = Api.OnBinderReceivedListener { trySend(currentState()) }
            val onDead = Api.OnBinderDeadListener { trySend(ShizukuState.NOT_RUNNING) }
            val onAnswer = Api.OnRequestPermissionResultListener { _, _ -> trySend(currentState()) }
            trySend(currentState())
            Api.addBinderReceivedListener(onReceived)
            Api.addBinderDeadListener(onDead)
            Api.addRequestPermissionResultListener(onAnswer)
            awaitClose {
                Api.removeBinderReceivedListener(onReceived)
                Api.removeBinderDeadListener(onDead)
                Api.removeRequestPermissionResultListener(onAnswer)
            }
        }.distinctUntilChanged()

    override fun currentState(): ShizukuState =
        orWhenGone(ShizukuState.NOT_RUNNING) {
            when {
                !Api.pingBinder() || Api.isPreV11() -> ShizukuState.NOT_RUNNING
                Api.checkSelfPermission() == PackageManager.PERMISSION_GRANTED -> ShizukuState.READY
                Api.shouldShowRequestPermissionRationale() -> ShizukuState.REFUSED
                else -> ShizukuState.NOT_ALLOWED
            }
        }

    override suspend fun ask(): Boolean =
        orWhenGone(false) {
            callbackFlow {
                val onAnswer =
                    Api.OnRequestPermissionResultListener { _, result ->
                        trySend(result == PackageManager.PERMISSION_GRANTED)
                    }
                val onDead = Api.OnBinderDeadListener { trySend(false) }
                Api.addRequestPermissionResultListener(onAnswer)
                Api.addBinderDeadListener(onDead)
                try {
                    Api.requestPermission(REQUEST)
                    awaitClose()
                } finally {
                    Api.removeRequestPermissionResultListener(onAnswer)
                    Api.removeBinderDeadListener(onDead)
                }
            }.first()
        }

    override suspend fun grantDump() {
        orWhenGone(Unit) {
            val service =
                Api
                    .UserServiceArgs(ComponentName(context, DumpGrantService::class.java))
                    .processNameSuffix("grant")
                    .tag("dump-grant")
                    .version(BuildConfig.VERSION_CODE)
                    .daemon(false)
            // The service ends with the collection, so the command has to run inside it.
            val done = withTimeoutOrNull(TIMEOUT) { connections(service).map { it != null && grant(it) }.first() }
            if (done != true) Log.w(TAG, "The service for the grant did not run")
        }
    }

    /** The service's binder once it runs, or null if it ended. Ends the service with the collection. */
    private fun connections(service: Api.UserServiceArgs): Flow<IBinder?> =
        callbackFlow {
            val connection =
                object : ServiceConnection {
                    override fun onServiceConnected(
                        name: ComponentName?,
                        binder: IBinder?,
                    ) {
                        trySend(binder)
                    }

                    override fun onServiceDisconnected(name: ComponentName?) {
                        trySend(null)
                    }
                }
            try {
                Api.bindUserService(service, connection)
                awaitClose()
            } finally {
                orWhenGone(Unit) { Api.unbindUserService(service, connection, true) }
            }
        }

    private suspend fun grant(service: IBinder): Boolean =
        withContext(Dispatchers.IO) {
            val data = Parcel.obtain()
            val reply = Parcel.obtain()
            try {
                data.writeInt(DumpPermission.currentUser())
                service.transact(DumpGrantService.GRANT, data, reply, 0)
            } catch (e: RemoteException) {
                Log.w(TAG, "The service ended early", e)
                false
            } finally {
                reply.recycle()
                data.recycle()
            }
        }

    private inline fun <T> orWhenGone(
        otherwise: T,
        call: () -> T,
    ): T =
        try {
            call()
        } catch (e: CancellationException) {
            throw e
        } catch (e: RuntimeException) {
            Log.w(TAG, "Shizuku did not answer", e)
            otherwise
        }

    private companion object {
        const val TAG = "ShizukuApp"

        /** Tells this app's requests apart. There is only one. */
        const val REQUEST = 1
        val TIMEOUT = 20.seconds
    }
}
