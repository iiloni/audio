package org.iloni.swell.ui.profiles

import android.content.res.Resources
import androidx.compose.runtime.Immutable
import org.iloni.swell.R
import org.iloni.swell.dsp.AutoEqSettings
import org.iloni.swell.dsp.GraphicEqPreset
import org.iloni.swell.dsp.ProcessingSettings
import org.iloni.swell.routing.Connection

/** One thing that a profile does to the sound. */
@Immutable
data class SummaryLine(
    val module: String,
    val value: String,
)

/** What the profile does, in the order of Tune's modules. What is off or changes nothing is left out. */
fun ProcessingSettings.summary(resources: Resources): List<SummaryLine> =
    buildList {
        fun line(
            module: Int,
            value: String,
        ) = add(SummaryLine(resources.getString(module), value))

        fun db(value: Float) = resources.getString(R.string.summary_db, value)

        fun gainDb(value: Float) =
            if (value >= 0.05f) resources.getString(R.string.summary_gain_db, value) else db(value)
        if (autoEq.isOn && autoEq.curve != null && autoEq.strengthPercent > 0) {
            val name = autoEq.reference?.name ?: resources.getString(R.string.summary_curve)
            val isFull = autoEq.strengthPercent == AutoEqSettings.FULL_STRENGTH_PERCENT
            val curve =
                if (isFull) name else resources.getString(R.string.autoeq_at_strength, name, autoEq.strengthPercent)
            line(
                R.string.summary_autoeq,
                if (sharedEq.isFlat) curve else resources.getString(R.string.autoeq_with_shared_eq, curve),
            )
        }
        if (graphicEq.isOn && !graphicEq.isFlat) {
            val name =
                when (graphicEq.preset) {
                    GraphicEqPreset.BASS_BOOST -> R.string.summary_bass_boost
                    GraphicEqPreset.TREBLE_BOOST -> R.string.summary_treble_boost
                    GraphicEqPreset.VOCAL_BOOST -> R.string.summary_vocal_boost
                    GraphicEqPreset.CLEAR -> R.string.summary_clear
                    GraphicEqPreset.FLAT -> R.string.preset_flat
                    null -> R.string.summary_custom
                }.let(resources::getString)
            line(
                R.string.summary_graphic_eq,
                if (graphicEq.isEdited) resources.getString(R.string.preset_edited, name) else name,
            )
        }
        if (bassTuner.isOn && bassTuner.gainDb != 0f) {
            line(
                R.string.summary_bass,
                resources.getString(R.string.summary_below, gainDb(bassTuner.gainDb), bassTuner.cutoffHz),
            )
        }
        if (bandDynamics.isOn && bandDynamics.ranges.isNotEmpty()) {
            val count = bandDynamics.ranges.size
            line(R.string.summary_dynamics, resources.getQuantityString(R.plurals.summary_ranges, count, count))
        }
        if (limiter.isOn) {
            line(R.string.summary_limiter, resources.getString(R.string.summary_above, db(limiter.thresholdDb)))
        }
        if (!headroom.isAutomatic &&
            headroom.manualGainDb != 0f
        ) {
            line(R.string.summary_headroom, db(headroom.manualGainDb))
        }
        if (balance.leftDb != balance.rightDb || balance.leftDb != 0f) {
            line(
                R.string.summary_balance,
                resources.getString(R.string.summary_left_right, db(balance.leftDb), db(balance.rightDb)),
            )
        }
    }

/** What the user knows it by, in a row that says how it connects in its [kindLabel]. */
fun Connection.title(resources: Resources): String =
    when (this) {
        is Connection.AndroidAuto -> name ?: resources.getString(R.string.connection_car)
        is Connection.Bluetooth -> name ?: resources.getString(R.string.connection_bluetooth)
        Connection.Wired -> resources.getString(R.string.output_wired)
        Connection.Speaker -> resources.getString(R.string.output_speaker)
    }

/** How it connects, where the [title] alone does not say. */
fun Connection.kindLabel(resources: Resources): String? =
    when (this) {
        is Connection.AndroidAuto -> resources.getString(R.string.output_android_auto)
        is Connection.Bluetooth -> name?.let { resources.getString(R.string.output_bluetooth) }
        Connection.Wired -> resources.getString(R.string.connection_wired_kinds)
        Connection.Speaker -> null
    }

val Connection.outputKind: OutputKind
    get() =
        when (this) {
            is Connection.AndroidAuto -> OutputKind.AndroidAuto
            is Connection.Bluetooth -> OutputKind.Bluetooth
            Connection.Wired -> OutputKind.Wired
            Connection.Speaker -> OutputKind.Speaker
        }
