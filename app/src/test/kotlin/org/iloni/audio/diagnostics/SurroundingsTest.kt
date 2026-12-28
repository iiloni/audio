package org.iloni.audio.diagnostics

import android.app.ActivityManager
import android.app.Application
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.os.PowerManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowBuild

@RunWith(AndroidJUnit4::class)
class SurroundingsTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val power = shadowOf(app.getSystemService(PowerManager::class.java))
    private val activities = shadowOf(app.getSystemService(ActivityManager::class.java))

    private val now get() = Surroundings.of(app)

    private fun installSoundAssistant(isEnabled: Boolean) {
        val info =
            PackageInfo().apply {
                packageName = SOUND_ASSISTANT
                applicationInfo =
                    ApplicationInfo().apply {
                        packageName = SOUND_ASSISTANT
                        enabled = isEnabled
                    }
            }
        shadowOf(app.packageManager).installPackage(info)
    }

    @Test
    fun `battery use is what Android's settings call it`() {
        assertEquals(BatteryUse.Optimized, now.battery)

        power.setIgnoringBatteryOptimizations(app.packageName, true)
        assertEquals(BatteryUse.Unrestricted, now.battery)

        activities.setBackgroundRestricted(true)
        assertEquals(BatteryUse.Restricted, now.battery)
    }

    @Test
    fun `Sound Assistant counts while it is installed and not disabled`() {
        assertFalse(now.hasSoundAssistant)
        installSoundAssistant(isEnabled = false)
        assertFalse(now.hasSoundAssistant)
        installSoundAssistant(isEnabled = true)
        assertTrue(now.hasSoundAssistant)
    }

    @Test
    fun `only Samsung's devices have Samsung's effects`() {
        ShadowBuild.setManufacturer("Google")
        assertFalse(now.isSamsung)
        ShadowBuild.setManufacturer("samsung")
        assertTrue(now.isSamsung)
    }

    @Test
    fun `the battery comes first, and nothing is said where nothing is known`() {
        assertEquals(emptyList<Conflict>(), Surroundings().conflicts)
        assertEquals(
            listOf(Conflict.Battery, Conflict.SoundAssistant, Conflict.SamsungEffects),
            Surroundings(BatteryUse.Optimized, hasSoundAssistant = true, isSamsung = true).conflicts,
        )
    }
}
