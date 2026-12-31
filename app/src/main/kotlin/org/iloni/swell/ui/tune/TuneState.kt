package org.iloni.swell.ui.tune

import androidx.compose.runtime.Immutable
import org.iloni.swell.dsp.EffectLimits
import org.iloni.swell.dsp.ProcessingPlan
import org.iloni.swell.dsp.ProcessingSettings

/** What Tune shows of the active profile. */
sealed interface TuneState {
    /** Nothing is processed. */
    data class Bypass(
        val hasProfiles: Boolean,
    ) : TuneState

    /** A newer version of the app has saved the profile, so nothing is processed. */
    data object Unreadable : TuneState

    @Immutable
    data class Editable(
        val settings: ProcessingSettings,
        /** What becomes of [settings] on this device. */
        val plan: ProcessingPlan,
        val limits: EffectLimits = EffectLimits.FULL,
        /** Why the last file was not imported. */
        val importError: String? = null,
        /** How many profiles the Shared EQ is heard in, this one included if it is. */
        val sharedEqProfiles: Int = if (settings.autoEq.isInUse) 1 else 0,
        /** The last change could not be stored. */
        val isUnsaved: Boolean = false,
        /** Bypass is on, and this is what it was turned on for. Nothing can be changed. */
        val isBypassed: Boolean = false,
        /** Which profile this is. A drag ends when it changes, and does not go on in the next profile. */
        val profileKey: Any? = null,
    ) : TuneState
}

/** What the user can do to the active profile. */
@Immutable
data class TuneActions(
    /** Applies a change that is to be heard at once, such as a step of a drag. */
    val onChange: (change: (ProcessingSettings) -> ProcessingSettings) -> Unit,
    /** The user is done with the last change, so it can be stored. */
    val onDone: () -> Unit,
    val onChooseHeadphones: () -> Unit = {},
    val onImportCurve: () -> Unit = {},
    /** Opens the profile switcher. */
    val onChooseProfile: () -> Unit = {},
    val onCreateProfile: () -> Unit = {},
) {
    /** For a change that is made in one go, such as a tap. */
    fun set(change: (ProcessingSettings) -> ProcessingSettings) {
        onChange(change)
        onDone()
    }
}

/** The cards, in the order of the screen: the easiest first, and then what protects the sound. */
enum class Module { AutoEq, GraphicEq, BassTuner, BandDynamics, Limiter, Headroom, Balance }
