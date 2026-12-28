package org.iloni.audio.routing

import android.Manifest
import android.app.Application
import android.bluetooth.BluetoothManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

@RunWith(AndroidJUnit4::class)
class PairedDevicesTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val adapter = app.getSystemService(BluetoothManager::class.java).adapter
    private val paired = AndroidPairedDevices(app)

    private fun allow() = shadowOf(app).grantPermissions(Manifest.permission.BLUETOOTH_CONNECT)

    private fun pair(vararg devices: Pair<String, String?>) {
        val found =
            devices.map { (address, name) ->
                adapter.getRemoteDevice(address).also { shadowOf(it).setName(name) }
            }
        shadowOf(adapter).setBondedDevices(found.toSet())
    }

    @Test
    fun `it has address and name, and no blank one`() {
        allow()
        shadowOf(adapter).setEnabled(true)
        pair("AA:BB:CC:00:00:01" to "Buds", "AA:BB:CC:00:00:02" to " ", "AA:BB:CC:00:00:03" to null)

        val expected =
            setOf("01" to "Buds", "02" to null, "03" to null).map { (end, name) ->
                Connection.Bluetooth(BluetoothAddress.parse("AA:BB:CC:00:00:$end"), name)
            }
        assertEquals(expected.toSet(), paired.current()!!.toSet())
    }

    @Test
    fun `none is not the same as unknown`() {
        shadowOf(adapter).setEnabled(true)
        assertNull("without the permission", paired.current())

        allow()
        assertEquals(emptyList<Connection.Bluetooth>(), paired.current())

        shadowOf(adapter).setEnabled(false)
        assertNull("while it is off", paired.current())
    }
}
