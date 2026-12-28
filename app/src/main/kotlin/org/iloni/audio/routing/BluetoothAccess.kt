package org.iloni.audio.routing

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Whether the app may know which Bluetooth devices are connected (`BLUETOOTH_CONNECT`, "Nearby devices"). Without it,
 * headphones are told apart by their name alone, and one car from another not at all.
 */
class BluetoothAccess(
    private val context: Context,
) {
    private val mutableIsGranted = MutableStateFlow(read())
    val isGranted: StateFlow<Boolean> = mutableIsGranted.asStateFlow()

    /** Android tells no app that a permission was granted, so whoever asked for it, or comes back to the app, calls this. */
    fun refresh() {
        mutableIsGranted.value = read()
    }

    private fun read() = context.checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED

    companion object {
        const val PERMISSION = Manifest.permission.BLUETOOTH_CONNECT
    }
}
