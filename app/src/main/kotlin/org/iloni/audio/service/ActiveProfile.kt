package org.iloni.audio.service

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import org.iloni.audio.data.SettingsRepository
import org.iloni.audio.dsp.HeadroomSettings
import org.iloni.audio.dsp.ProcessingSettings
import java.io.IOException

/** What the service applies to the sound, and shows outside the app. */
data class ActiveProcessing(
    /** The profile's name, or null while there is no profile. */
    val profileName: String?,
    /** The profile's settings, also while bypassed, when they are not applied. */
    val settings: ProcessingSettings,
    /** Takes the effects off the sound and leaves the service running. */
    val isBypassed: Boolean = false,
)

/** Decides what the service applies. The service only follows it, and never chooses a profile itself. */
interface ActiveProfile {
    /** The present one and every change. It should not fail: that would stop the processing. */
    val current: Flow<ActiveProcessing>

    /**
     * For Bypass and Resume in the notification. Resume goes back to what was active before. It lasts beyond the process.
     *
     * Throws an [IOException] when it could not be stored, and then nothing has changed.
     */
    suspend fun setBypassed(isBypassed: Boolean)
}

/** Stands in until there are profiles: processes the sound without changing it. */
class NeutralProfile(
    private val settings: SettingsRepository,
) : ActiveProfile {
    override val current: Flow<ActiveProcessing> =
        settings.settings
            .map { ActiveProcessing(profileName = null, NEUTRAL, it.isBypassed) }
            .distinctUntilChanged()

    override suspend fun setBypassed(isBypassed: Boolean) = settings.setBypassed(isBypassed)

    companion object {
        /** Not simply the defaults: automatic headroom keeps its safety margin, which makes everything 1 dB quieter. */
        val NEUTRAL = ProcessingSettings(headroom = HeadroomSettings(isAutomatic = false, manualGainDb = 0f))
    }
}
