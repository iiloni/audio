package org.iloni.swell.diagnostics

import android.content.Context
import android.media.audiofx.Visualizer
import android.os.Build
import android.provider.Settings

/** What the device says about itself, without anything that tells one device of a model from another. */
data class DeviceFacts(
    val model: String,
    val androidVersion: String,
    val apiLevel: Int,
    val captures: CaptureFacts?,
    /** Samsung's own settings, by name. What they mean is not documented, so they are only for a debug bundle. */
    val samsungSettings: Map<String, String>,
) {
    companion object {
        fun of(context: Context) =
            DeviceFacts(
                model = "${Build.MANUFACTURER} ${Build.MODEL}",
                androidVersion = Build.VERSION.RELEASE,
                apiLevel = Build.VERSION.SDK_INT,
                captures = CaptureFacts.read(),
                samsungSettings =
                    SAMSUNG_SETTINGS
                        .mapNotNull { name -> readSetting(context, name)?.let { name to it } }
                        .toMap(),
            )

        /** Only a small number, which is what a switch or a mode has. Anything else could be about the user. */
        private fun readSetting(
            context: Context,
            name: String,
        ): String? =
            try {
                Settings.System.getString(context.contentResolver, name)?.takeIf(smallNumber::matches)
            } catch (_: SecurityException) {
                null
            }

        private val smallNumber = Regex("-?[0-9]{1,3}")

        /** From what users report on forums. Whether they follow the switches in Samsung's settings is an open probe. */
        private val SAMSUNG_SETTINGS = listOf("dolby_enable", "k2hd_effect", "sound_alive_effect", "tube_amp_effect")
    }
}

/** What Android's `Visualizer` offers here. */
data class CaptureFacts(
    /** In samples. */
    val smallest: Int,
    val largest: Int,
    val maxRateHz: Int,
) {
    companion object {
        /** Null if the device has none. No visualizer is created for this, and it needs no permission. */
        fun read(): CaptureFacts? =
            try {
                val sizes = Visualizer.getCaptureSizeRange()
                sizes?.takeIf { it.size == 2 }?.let { (smallest, largest) ->
                    CaptureFacts(smallest, largest, Visualizer.getMaxCaptureRate() / MILLIHERTZ)
                }
            } catch (_: RuntimeException) {
                null
            }

        private const val MILLIHERTZ = 1_000
    }
}
