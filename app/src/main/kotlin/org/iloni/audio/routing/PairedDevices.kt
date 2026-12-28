package org.iloni.audio.routing

import android.Manifest
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager

/** The Bluetooth devices this one is paired with. */
fun interface PairedDevices {
    /** Null if that is unknown: without the permission, without Bluetooth, or while it is off. */
    fun current(): List<Connection.Bluetooth>?
}

class AndroidPairedDevices(
    private val context: Context,
) : PairedDevices {
    override fun current(): List<Connection.Bluetooth>? {
        val permission = context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)
        if (permission != PackageManager.PERMISSION_GRANTED) return null
        // Android reports no paired devices at all while Bluetooth is off.
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter?.takeIf { it.isEnabled }
        return adapter?.bondedDevices?.mapNotNull { device ->
            val name = device.name?.takeIf { it.isNotBlank() }?.take(Connection.MAX_NAME_LENGTH)
            BluetoothAddress.parse(device.address)?.let { Connection.Bluetooth(it, name) }
        }
    }
}
