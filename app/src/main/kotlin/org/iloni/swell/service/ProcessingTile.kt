package org.iloni.swell.service

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.iloni.swell.R
import org.iloni.swell.SwellApplication

/** The quick settings tile: a tap turns the processing on or off. Android opens the app itself on a long press. */
class ProcessingTile : TileService() {
    private val processing get() = (application as SwellApplication).container.processing
    private var listening: CoroutineScope? = null

    override fun onStartListening() {
        listening?.cancel()
        listening = MainScope().also { scope -> scope.launch { processing.state.collect(::show) } }
    }

    override fun onStopListening() {
        listening?.cancel()
        listening = null
    }

    override fun onDestroy() {
        listening?.cancel()
        super.onDestroy()
    }

    /** Android lets a tap on a tile start the service, whatever state the app is in. */
    override fun onClick() {
        processing.toggle()
    }

    private fun show(state: ProcessingState) {
        val tile = qsTile ?: return
        val status = state.status
        val isOn = status == ProcessingStatus.Running || status == ProcessingStatus.Bypassed
        tile.state = if (isOn) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        // Null leaves it to Android to say "On" or "Off".
        tile.subtitle =
            when (status) {
                ProcessingStatus.Off -> null
                ProcessingStatus.Running -> state.profileName
                ProcessingStatus.Bypassed -> getString(R.string.bypassed)
                is ProcessingStatus.Failed -> getString(R.string.tile_failed)
            }
        tile.updateTile()
    }
}
