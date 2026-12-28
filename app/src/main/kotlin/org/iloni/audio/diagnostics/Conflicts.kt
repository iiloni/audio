package org.iloni.audio.diagnostics

import android.app.ActivityManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager

/** What can get in the way of the processing, the most important first. Stored by name once it is dismissed. */
enum class Conflict {
    /** [BatteryUse] is not [BatteryUse.Unrestricted]. */
    Battery,

    /** [SOUND_ASSISTANT] is there. Whether any of its effects is on cannot be read. */
    SoundAssistant,

    /**
     * Only a hint, on every Samsung device: Dolby Atmos and the UHQ upscaler are theirs, and there is no documented way for an
     * app to read whether either is on, or for which output.
     */
    SamsungEffects,
}

/** How far Android lets the app run in the background, as its settings call it. */
enum class BatteryUse { Unrestricted, Optimized, Restricted }

/** What the app can really read about the device around it. Everything here can change while the app is in the background. */
data class Surroundings(
    val battery: BatteryUse = BatteryUse.Unrestricted,
    val hasSoundAssistant: Boolean = false,
    val isSamsung: Boolean = false,
) {
    val conflicts: List<Conflict>
        get() =
            Conflict.entries.filter {
                when (it) {
                    Conflict.Battery -> battery != BatteryUse.Unrestricted
                    Conflict.SoundAssistant -> hasSoundAssistant
                    Conflict.SamsungEffects -> isSamsung
                }
            }

    companion object {
        fun of(context: Context) =
            Surroundings(
                battery = batteryUse(context),
                hasSoundAssistant = context.packageManager.hasEnabled(SOUND_ASSISTANT),
                isSamsung = Build.MANUFACTURER.equals("samsung", ignoreCase = true),
            )

        private fun batteryUse(context: Context): BatteryUse {
            val power = context.getSystemService(PowerManager::class.java)
            val activities = context.getSystemService(ActivityManager::class.java)
            return when {
                activities.isBackgroundRestricted -> BatteryUse.Restricted
                power.isIgnoringBatteryOptimizations(context.packageName) -> BatteryUse.Unrestricted
                else -> BatteryUse.Optimized
            }
        }

        /** The manifest's `queries` make it visible. */
        private fun PackageManager.hasEnabled(name: String) =
            try {
                getApplicationInfo(name, 0).enabled
            } catch (_: PackageManager.NameNotFoundException) {
                false
            }
    }
}

const val SOUND_ASSISTANT = "com.samsung.android.soundassistant"
