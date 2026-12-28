package org.iloni.audio.routing

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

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

/**
 * Whether Android refused the permission without asking the user, which it does after two refusals and tells nobody. Only its
 * settings help then.
 *
 * @param couldExplain what `shouldShowRequestPermissionRationale` said before the request, which is true after one refusal.
 * @param canExplain what it says afterwards.
 */
internal fun isRefusedUnasked(
    couldExplain: Boolean,
    canExplain: Boolean,
    after: Duration,
): Boolean = !couldExplain && !canExplain && after < NOBODY_CLOSES_IT_WITHIN

/** Closing the question without an answer looks the same otherwise. A busy device can take most of this to refuse. */
private val NOBODY_CLOSES_IT_WITHIN = 1_500.milliseconds
