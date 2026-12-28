package org.iloni.audio

import android.app.Application
import android.graphics.drawable.AdaptiveIconDrawable
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** The installed identity of the dev build, which the review scripts and other apps go by. */
@RunWith(AndroidJUnit4::class)
class AppMetadataTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()

    @Test
    fun `the container describes the dev build`() {
        val info = (app as AudioApplication).container.appInfo

        assertEquals("Audio Dev", info.name)
        assertEquals("org.iloni.audio.dev", info.applicationId)
        assertEquals(info.applicationId, app.packageName)
        assertTrue(info.versionName, info.versionName.endsWith("-dev"))
        assertTrue(info.versionCode in 1_300_000_001..1_399_999_999)
        assertTrue(info.isDev)
    }

    @Test
    fun `the SDK levels are those the hardware was chosen for`() {
        assertEquals(34, app.applicationInfo.minSdkVersion)
        assertEquals(37, app.applicationInfo.targetSdkVersion)
    }

    @Test
    fun `the launcher icon is light blue with a deep mark`() {
        assertTrue(app.getDrawable(app.applicationInfo.icon) is AdaptiveIconDrawable)
        assertEquals(0xFF9AD6FA.toInt(), app.getColor(R.color.dev_background_start))
        assertEquals(0xFF69B3F4.toInt(), app.getColor(R.color.dev_background_mid))
        assertEquals(0xFF3C86EC.toInt(), app.getColor(R.color.dev_background_end))
        assertEquals(0xFF1B4973.toInt(), app.getColor(R.color.launcher_mark))
    }
}
