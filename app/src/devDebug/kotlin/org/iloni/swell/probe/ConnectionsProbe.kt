package org.iloni.swell.probe

import android.Manifest
import android.annotation.SuppressLint
import android.app.Service
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.hardware.usb.UsbManager
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.car.app.connection.CarConnection
import androidx.core.content.ContextCompat
import androidx.lifecycle.Observer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.Instant

private const val PROFILE_WAIT_MS = 3000L

/** Reads what is connected, with labels in place of every address, name and serial number. */
class Connections(
    private val context: Context,
) {
    private val redaction = Redaction.of(context)
    private val audio = context.getSystemService(AudioManager::class.java)

    fun outputs() = JsonArray(audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).map { outputJson(it) })

    fun outputJson(device: AudioDeviceInfo) =
        buildJsonObject {
            put("type", deviceTypeName(device.type))
            put("address", redaction.label("address", device.address))
            put("name", redaction.label("name", device.productName?.toString()))
            put("sampleRates", device.sampleRates.joinToString())
        }

    fun usbAccessories() =
        JsonArray(
            context
                .getSystemService(UsbManager::class.java)
                .accessoryList
                .orEmpty()
                .map {
                    buildJsonObject {
                        put("manufacturer", it.manufacturer)
                        put("model", it.model)
                        put("version", it.version)
                        put("description", redaction.label("text", it.description))
                        put("uri", redaction.label("text", it.uri))
                        put("serial", redaction.label("serial", runCatching { it.serial }.getOrNull()))
                    }
                },
        )

    val mayReadBluetooth: Boolean
        get() =
            context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    fun bluetoothJson(device: BluetoothDevice) =
        buildJsonObject {
            put("address", redaction.label("address", device.address))
            if (!mayReadBluetooth) return@buildJsonObject
            put("name", redaction.label("name", device.name))
            // Such as 0x420 for a car's audio system: the kind of device, not which one.
            put("class", device.bluetoothClass?.deviceClass?.let { "0x%x".format(it) })
        }

    /** The devices connected for [profile], or null when the system gave no answer. */
    @SuppressLint("MissingPermission")
    suspend fun connected(profile: Int): List<BluetoothDevice>? {
        if (!mayReadBluetooth) return null
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter ?: return null
        val answer = CompletableDeferred<BluetoothProfile?>()
        val listener =
            object : BluetoothProfile.ServiceListener {
                override fun onServiceConnected(
                    profile: Int,
                    proxy: BluetoothProfile,
                ) {
                    answer.complete(proxy)
                }

                override fun onServiceDisconnected(profile: Int) {
                    answer.complete(null)
                }
            }
        if (!adapter.getProfileProxy(context, listener, profile)) return null
        val proxy = withTimeoutOrNull(PROFILE_WAIT_MS) { answer.await() } ?: return null
        return try {
            proxy.connectedDevices
        } finally {
            adapter.closeProfileProxy(profile, proxy)
        }
    }

    suspend fun JsonObjectBuilder.putEverything() {
        put("outputs", outputs())
        for ((name, profile) in profiles) {
            val devices = connected(profile)
            put(name, devices?.let { list -> JsonArray(list.map(::bluetoothJson)) } ?: JsonPrimitive("not readable"))
        }
        put("usbAccessories", usbAccessories())
    }

    companion object {
        val profiles = mapOf("HEADSET" to BluetoothProfile.HEADSET, "A2DP" to BluetoothProfile.A2DP)
    }
}

fun carConnectionName(type: Int?): String =
    when (type) {
        null -> "no answer"
        CarConnection.CONNECTION_TYPE_NOT_CONNECTED -> "NOT_CONNECTED"
        CarConnection.CONNECTION_TYPE_NATIVE -> "NATIVE"
        CarConnection.CONNECTION_TYPE_PROJECTION -> "PROJECTION"
        else -> "type $type"
    }

/** Probe G: what is connected now, sound settings to compare, and the recorder. */
suspend fun ProbeRun.connections() {
    when (val action = args.text("action", "now")) {
        "now" -> {
            step("connected") {
                with(Connections(context)) { putEverything() }
                put("carConnection", carConnectionName(currentCarConnection(context)))
            }
        }

        "snapshot" -> {
            soundSnapshot()
        }

        "record" -> {
            step("record") {
                val recorder = Intent(context, RecorderService::class.java)
                put("started", context.startForegroundService(recorder)?.shortClassName)
            }
        }

        "stop" -> {
            step("stop") { put("stopped", context.stopService(Intent(context, RecorderService::class.java))) }
        }

        "events" -> {}

        else -> {
            error("Unknown action: $action")
        }
    }
    step("recorder") {
        val events = ProbeStore(context).recorderEvents()
        put("running", RecorderService.running)
        put("events", events.size)
        put("last", JsonArray(events.takeLast(args.int("last") ?: SHOWN_EVENTS)))
        put("snapshots", snapshotNames(ProbeStore(context)))
    }
}

private suspend fun currentCarConnection(context: Context): Int? =
    withContext(Dispatchers.Main) {
        val answer = CompletableDeferred<Int>()
        val observer = Observer<Int> { answer.complete(it) }
        val type = CarConnection(context).type
        type.observeForever(observer)
        try {
            withTimeoutOrNull(PROFILE_WAIT_MS) { answer.await() }
        } finally {
            type.removeObserver(observer)
        }
    }

/**
 * Writes down every connection until it is stopped, with the app in the background. When Android Auto starts projecting
 * it looks again at once and for a while, as a car's Bluetooth can come later: `msSinceProjection` says how much later.
 */
class RecorderService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var store: ProbeStore
    private lateinit var connections: Connections
    private var car: Int? = null

    /** When projection began, if it was seen to begin. */
    private var projectionAt: Long? = null
    private var looking: Job? = null

    private val carType by lazy { CarConnection(this).type }
    private val carObserver = Observer<Int> { onCar(it) }

    private val audioCallback =
        object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(added: Array<AudioDeviceInfo>) = outputs("outputs added", added)

            override fun onAudioDevicesRemoved(removed: Array<AudioDeviceInfo>) = outputs("outputs removed", removed)
        }

    private val receiver =
        object : BroadcastReceiver() {
            override fun onReceive(
                context: Context,
                intent: Intent,
            ) = onBroadcast(intent)
        }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        store = ProbeStore(this)
        connections = Connections(this)
    }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        if (running) return START_STICKY
        try {
            startForeground(
                NOTIFICATION,
                probeNotification("Recording connections"),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
            )
        } catch (
            @Suppress("TooGenericExceptionCaught") e: RuntimeException,
        ) {
            record("refused") { put("error", e.toString()) }
            stopSelf()
            return START_NOT_STICKY
        }
        running = true
        record("recorder started") {
            put("restartedBySystem", intent == null)
            put("mayReadBluetooth", connections.mayReadBluetooth)
        }
        carType.observeForever(carObserver)
        getSystemService(AudioManager::class.java).registerAudioDeviceCallback(audioCallback, null)
        val filter = IntentFilter()
        broadcasts.keys.forEach(filter::addAction)
        // Bluetooth sends its broadcasts from an app of its own, which only reach an exported receiver. No other app can
        // send any of these, as the system protects them.
        ContextCompat.registerReceiver(this, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
        scope.launch { record("connected") { with(connections) { putEverything() } } }
        return START_STICKY
    }

    private fun onCar(type: Int) {
        val before = car
        // The same again must not restart the clock.
        if (type == before) return
        car = type
        val now = SystemClock.elapsedRealtime()
        if (type == CarConnection.CONNECTION_TYPE_PROJECTION) {
            // The first answer only says that it projects now, and not since when.
            projectionAt = now.takeIf { before != null }
            looking?.cancel()
            looking =
                scope.launch {
                    var last: JsonObject? = null
                    for (at in lookAtMs) {
                        delay((now + at - SystemClock.elapsedRealtime()).coerceAtLeast(0))
                        val seen = buildJsonObject { with(connections) { putEverything() } }
                        // Only news: the same again is noted as such.
                        record("looked") {
                            put("plannedMs", at)
                            if (seen == last) put("sameAsBefore", true) else put("seen", seen)
                        }
                        last = seen
                    }
                }
        }
        record("car") {
            put("connection", carConnectionName(type))
            if (before == null) put("alreadySo", true)
        }
        if (type != CarConnection.CONNECTION_TYPE_PROJECTION) {
            looking?.cancel()
            projectionAt = null
        }
    }

    private fun outputs(
        event: String,
        devices: Array<AudioDeviceInfo>,
    ) = record(event) {
        put("devices", JsonArray(devices.filter { it.isSink }.map { connections.outputJson(it) }))
    }

    private fun onBroadcast(intent: Intent) {
        val event = broadcasts[intent.action] ?: return
        record(event) {
            val device = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
            device?.let { put("device", connections.bluetoothJson(it)) }
            if (intent.hasExtra(BluetoothProfile.EXTRA_STATE)) {
                val state = intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1)
                put("state", profileStates[state] ?: state.toString())
            }
            if (intent.action.orEmpty().startsWith("android.hardware.usb")) {
                put("usbAccessories", connections.usbAccessories())
            }
        }
    }

    private inline fun record(
        event: String,
        more: JsonObjectBuilder.() -> Unit,
    ) {
        val entry =
            buildJsonObject {
                put("at", Instant.now().toString())
                put("event", event)
                projectionAt?.let { put("msSinceProjection", SystemClock.elapsedRealtime() - it) }
                put("screenOn", getSystemService(PowerManager::class.java).isInteractive)
                runCatching { more() }.onFailure { put("error", it.toString()) }
            }
        store.addRecorderEvent(entry)
        Log.i(LOG_TAG, "RECORDER $entry")
    }

    override fun onDestroy() {
        if (running) {
            carType.removeObserver(carObserver)
            getSystemService(AudioManager::class.java).unregisterAudioDeviceCallback(audioCallback)
            unregisterReceiver(receiver)
            record("recorder stopped") {}
        }
        running = false
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val NOTIFICATION = 2
        private val lookAtMs = listOf(0L, 250, 500, 1000, 1500, 2000, 3000, 4000, 6000, 10_000, 20_000)
        private val broadcasts =
            mapOf(
                "android.bluetooth.headset.profile.action.CONNECTION_STATE_CHANGED" to "HEADSET",
                "android.bluetooth.a2dp.profile.action.CONNECTION_STATE_CHANGED" to "A2DP",
                BluetoothDevice.ACTION_ACL_CONNECTED to "bluetooth link connected",
                BluetoothDevice.ACTION_ACL_DISCONNECTED to "bluetooth link disconnected",
                UsbManager.ACTION_USB_ACCESSORY_ATTACHED to "usb accessory attached",
                UsbManager.ACTION_USB_ACCESSORY_DETACHED to "usb accessory detached",
            )
        private val profileStates =
            mapOf(
                BluetoothProfile.STATE_CONNECTED to "CONNECTED",
                BluetoothProfile.STATE_CONNECTING to "CONNECTING",
                BluetoothProfile.STATE_DISCONNECTED to "DISCONNECTED",
                BluetoothProfile.STATE_DISCONNECTING to "DISCONNECTING",
            )

        @Volatile var running = false
            private set
    }
}

private const val SHOWN_EVENTS = 40
