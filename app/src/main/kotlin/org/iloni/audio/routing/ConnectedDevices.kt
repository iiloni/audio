package org.iloni.audio.routing

import android.annotation.SuppressLint
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.transformLatest
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration.Companion.seconds

/** A device that is connected over Bluetooth for calls (HEADSET) or media (A2DP). */
data class ConnectedDevice(
    val address: BluetoothAddress,
    val name: String?,
    /** What it says that it is, as one of `BluetoothClass.Device`, or null if it says nothing. */
    val deviceClass: Int?,
    val isForCalls: Boolean,
    val isForMedia: Boolean,
)

/** What there is to know about [ConnectedDevice]s at one moment. */
sealed interface BluetoothReading {
    data class Devices(
        val devices: List<ConnectedDevice>,
    ) : BluetoothReading

    data object NoPermission : BluetoothReading

    /** Off, or not there at all. */
    data object Off : BluetoothReading

    /** Bluetooth is on and has not answered yet. */
    data object NoAnswer : BluetoothReading
}

/**
 * What is connected, and every change, for as long as it is collected.
 *
 * @param isAllowed whether the app has `BLUETOOTH_CONNECT`, without which Android tells nothing.
 */
@OptIn(ExperimentalCoroutinesApi::class)
fun connectedDevices(
    context: Context,
    isAllowed: Flow<Boolean>,
    io: CoroutineDispatcher = Dispatchers.IO,
): Flow<BluetoothReading> =
    isAllowed
        .distinctUntilChanged()
        .flatMapLatest { if (it) BluetoothProfiles(context).readings(io) else flowOf(BluetoothReading.NoPermission) }

@SuppressLint("MissingPermission")
private class BluetoothProfiles(
    private val context: Context,
) {
    private val adapter: BluetoothAdapter? = context.getSystemService(BluetoothManager::class.java)?.adapter
    private val proxies = ConcurrentHashMap<Int, BluetoothProfile>()

    @OptIn(ExperimentalCoroutinesApi::class)
    fun readings(io: CoroutineDispatcher): Flow<BluetoothReading> =
        flow {
            if (adapter == null) {
                emit(BluetoothReading.Off)
                return@flow
            }
            val reads =
                changes(adapter).transformLatest {
                    emit(read(adapter))
                    // Each change is announced. These are for one that got lost, or came before Bluetooth itself knew.
                    for (wait in READ_AGAIN_AFTER) {
                        delay(wait)
                        emit(read(adapter))
                    }
                }
            emitAll(reads)
        }.distinctUntilChanged()
            .flowOn(io)

    /**
     * All on the main thread, where the answers and broadcasts arrive as well. This flow never waits for it, as that
     * thread may wait for the flow to end.
     */
    private fun changes(adapter: BluetoothAdapter): Flow<Unit> =
        callbackFlow {
            val main = ContextCompat.getMainExecutor(context)
            var isClosed = false
            val listener =
                object : BluetoothProfile.ServiceListener {
                    override fun onServiceConnected(
                        profile: Int,
                        proxy: BluetoothProfile,
                    ) {
                        if (isClosed) {
                            adapter.closeProfileProxy(profile, proxy)
                        } else {
                            proxies[profile] = proxy
                            trySend(Unit)
                        }
                    }

                    override fun onServiceDisconnected(profile: Int) {
                        proxies.remove(profile)
                        trySend(Unit)
                    }
                }
            val receiver =
                object : BroadcastReceiver() {
                    override fun onReceive(
                        context: Context,
                        intent: Intent,
                    ) {
                        trySend(Unit)
                    }
                }
            main.execute {
                // Bluetooth sends these from an app of its own, which only reach an exported receiver. No other app can
                // send them, as the system protects them.
                ContextCompat.registerReceiver(context, receiver, CHANGES, ContextCompat.RECEIVER_EXPORTED)
                // If Bluetooth is off, the answer comes once it is on (AOSP: BluetoothAdapter.java, getProfileProxy).
                PROFILES.forEach { adapter.getProfileProxy(context, listener, it) }
                trySend(Unit)
            }
            awaitClose {
                main.execute {
                    isClosed = true
                    context.unregisterReceiver(receiver)
                    proxies.forEach { (profile, proxy) -> adapter.closeProfileProxy(profile, proxy) }
                    proxies.clear()
                }
            }
        }.conflate()

    private fun read(adapter: BluetoothAdapter): BluetoothReading =
        try {
            when {
                !adapter.isEnabled -> BluetoothReading.Off
                proxies.isEmpty() -> BluetoothReading.NoAnswer
                else -> BluetoothReading.Devices(devices())
            }
        } catch (_: SecurityException) {
            // Taken away just now, which also ends the process.
            BluetoothReading.NoPermission
        }

    private fun devices(): List<ConnectedDevice> {
        val forCalls = connectedFor(BluetoothProfile.HEADSET)
        val forMedia = connectedFor(BluetoothProfile.A2DP)
        return (forCalls + forMedia).distinctBy { it.address }.mapNotNull { device ->
            ConnectedDevice(
                address = BluetoothAddress.parse(device.address) ?: return@mapNotNull null,
                name = device.name?.takeIf { it.isNotBlank() }?.take(Connection.MAX_NAME_LENGTH),
                deviceClass = device.bluetoothClass?.deviceClass,
                isForCalls = device in forCalls,
                isForMedia = device in forMedia,
            )
        }
    }

    private fun connectedFor(profile: Int): List<BluetoothDevice> = proxies[profile]?.connectedDevices.orEmpty()

    private companion object {
        val PROFILES = listOf(BluetoothProfile.HEADSET, BluetoothProfile.A2DP)
        val CHANGES =
            IntentFilter().apply {
                addAction(BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED)
                addAction(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED)
                addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
            }
        val READ_AGAIN_AFTER = listOf(1.seconds, 2.seconds, 2.seconds, 5.seconds, 10.seconds)
    }
}
