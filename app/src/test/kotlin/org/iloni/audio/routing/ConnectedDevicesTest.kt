package org.iloni.audio.routing

import android.Manifest
import android.app.Application
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Intent
import android.os.Looper
import android.os.Parcel
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadow.api.Shadow
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.time.Duration.Companion.seconds

@RunWith(AndroidJUnit4::class)
class ConnectedDevicesTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val adapter = app.getSystemService(BluetoothManager::class.java).adapter
    private val headset = Shadow.newInstanceOf(BluetoothHeadset::class.java)
    private val a2dp = Shadow.newInstanceOf(BluetoothA2dp::class.java)
    private val access = BluetoothAccess(app)
    private val seen = CopyOnWriteArrayList<BluetoothReading>()

    private val car = device("AA:BB:CC:00:00:01", "Family car", BluetoothClass.Device.AUDIO_VIDEO_CAR_AUDIO)
    private val buds = device("AA:BB:CC:00:00:02", null, null)

    private fun device(
        address: String,
        name: String?,
        deviceClass: Int?,
    ): BluetoothDevice =
        adapter.getRemoteDevice(address).also { device ->
            shadowOf(device).setName(name)
            shadowOf(device).setBluetoothClass(deviceClass?.let(::classOf))
        }

    private fun classOf(value: Int): BluetoothClass {
        val parcel = Parcel.obtain()
        parcel.writeInt(value)
        parcel.setDataPosition(0)
        return BluetoothClass.CREATOR.createFromParcel(parcel).also { parcel.recycle() }
    }

    private fun turnOn(vararg granted: Boolean = booleanArrayOf(true)) {
        if (granted.first()) shadowOf(app).grantPermissions(Manifest.permission.BLUETOOTH_CONNECT)
        access.refresh()
        shadowOf(adapter).setEnabled(true)
        shadowOf(adapter).setProfileProxy(BluetoothProfile.HEADSET, headset)
        shadowOf(adapter).setProfileProxy(BluetoothProfile.A2DP, a2dp)
    }

    private fun follow(): Job =
        CoroutineScope(Dispatchers.Default).launch { connectedDevices(app, access.isGranted).collect { seen += it } }

    private fun await(reading: BluetoothReading) {
        val end = System.nanoTime() + 10_000_000_000
        while (seen.lastOrNull() != reading) {
            assertTrue("Last seen: ${seen.lastOrNull()}, not $reading", System.nanoTime() < end)
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(5)
        }
    }

    /** From the main thread, which must not have to do anything for it to end. */
    private fun end(job: Job) {
        runBlocking { withTimeout(10.seconds) { job.cancelAndJoin() } }
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun `it has what is connected for calls and for media, each device once`() {
        shadowOf(headset).addConnectedDevice(car)
        shadowOf(a2dp).addDevice(car, BluetoothProfile.STATE_CONNECTED)
        shadowOf(a2dp).addDevice(buds, BluetoothProfile.STATE_CONNECTED)
        turnOn()
        val job = follow()

        await(
            BluetoothReading.Devices(
                listOf(
                    ConnectedDevice(
                        BluetoothAddress.parse(car.address)!!,
                        "Family car",
                        BluetoothClass.Device.AUDIO_VIDEO_CAR_AUDIO,
                        isForCalls = true,
                        isForMedia = true,
                    ),
                    ConnectedDevice(BluetoothAddress.parse(buds.address)!!, null, null, false, true),
                ),
            ),
        )
        end(job)
    }

    @Test
    fun `it reads again when Android announces a change, and lets go of everything at the end`() {
        turnOn()
        val job = follow()
        await(BluetoothReading.Devices(emptyList()))

        shadowOf(headset).addConnectedDevice(buds)
        app.sendBroadcast(Intent(BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED))
        val expected = ConnectedDevice(BluetoothAddress.parse(buds.address)!!, null, null, true, false)
        await(BluetoothReading.Devices(listOf(expected)))

        assertTrue(shadowOf(adapter).hasActiveProfileProxy(BluetoothProfile.HEADSET))
        end(job)
        assertFalse(shadowOf(adapter).hasActiveProfileProxy(BluetoothProfile.HEADSET))
        assertFalse(shadowOf(adapter).hasActiveProfileProxy(BluetoothProfile.A2DP))
    }

    @Test
    fun `without the permission it says so, and goes on once it is given`() {
        turnOn(false)
        val job = follow()
        await(BluetoothReading.NoPermission)

        shadowOf(app).grantPermissions(Manifest.permission.BLUETOOTH_CONNECT)
        access.refresh()

        await(BluetoothReading.Devices(emptyList()))
        end(job)
    }

    @Test
    fun `Bluetooth that is off is not the same as nothing connected`() {
        turnOn()
        shadowOf(adapter).setEnabled(false)
        val job = follow()

        await(BluetoothReading.Off)
        assertEquals(listOf(BluetoothReading.Off), seen)
        end(job)
    }
}
