package org.iloni.swell.service

import android.database.sqlite.SQLiteException
import android.util.Log
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.transform
import org.iloni.swell.data.ProfileId
import org.iloni.swell.data.ProfileLibrary
import org.iloni.swell.data.ProfileRepository
import org.iloni.swell.data.SettingsRepository
import org.iloni.swell.dsp.ProcessingSettings
import java.io.IOException

/** What the service applies to the sound, and shows outside the app. */
data class ActiveProcessing(
    /** Null for Bypass. */
    val profileName: String?,
    /** Null for Bypass: the service runs on and leaves the sound alone. */
    val settings: ProcessingSettings?,
    /** Whether there is a profile that Resume could select. */
    val canResume: Boolean = false,
) {
    val isBypassed: Boolean get() = settings == null
}

/** Decides what the service applies. The service only follows it, and never chooses a profile itself. */
interface ActiveProfile {
    /** The present one and every change. It should not fail: that would stop the processing. */
    val current: Flow<ActiveProcessing>

    /**
     * For Bypass and Resume in the notification.
     *
     * Throws an [IOException] when it could not be stored, and then the active profile is the one it was.
     */
    suspend fun setBypassed(isBypassed: Boolean)
}

/**
 * The profile that is selected in the app.
 *
 * **There is one Bypass, the built-in profile.** The notification's Bypass selects it, like the user does in the app, and
 * Resume selects the last active profile that was not Bypass, or else the default. A profile that cannot be read acts like
 * Bypass.
 */
class SelectedProfile(
    private val profiles: ProfileRepository,
    private val settings: SettingsRepository,
    /** What is applied: [profiles]' own, or one that also has changes that are not stored yet. */
    library: Flow<ProfileLibrary> = profiles.library,
) : ActiveProfile {
    override val current: Flow<ActiveProcessing> =
        combine(library, settings.settings) { library, settings -> library to settings.lastProfile }
            .transform { (library, last) ->
                emit(library.toActive(last))
                // Bypass can be selected in the app too, and Resume should then know what was active before.
                try {
                    remember(library)
                } catch (e: IOException) {
                    Log.w(TAG, "The last profile was not stored", e)
                }
            }.distinctUntilChanged()

    override suspend fun setBypassed(isBypassed: Boolean) {
        val library = profiles.library.first()
        if (isBypassed) {
            remember(library)
            select(ProfileId.BYPASS)
        } else if (library.activeSettings == null) {
            library.toResume(settings.settings.first().lastProfile)?.let { select(it) }
        }
    }

    private suspend fun remember(library: ProfileLibrary) {
        // DataStore writes nothing if it is the same as before.
        library.profile(library.activeId)?.let { settings.setLastProfile(it.id) }
    }

    private suspend fun select(id: ProfileId) =
        try {
            profiles.select(id)
        } catch (e: SQLiteException) {
            throw IOException("Profile not selected", e)
        }

    private companion object {
        const val TAG = "SelectedProfile"
    }
}

private fun ProfileLibrary.toActive(last: ProfileId?): ActiveProcessing {
    val active = profile(activeId)
    return ActiveProcessing(active?.name, active?.settings, canResume = active == null && toResume(last) != null)
}

/**
 * The last one can be deleted by now, or unreadable, and the default can be Bypass. Then there is none, as any other profile
 * would be made for something else.
 */
private fun ProfileLibrary.toResume(last: ProfileId?): ProfileId? = (last?.let(::profile) ?: profile(defaultId))?.id
