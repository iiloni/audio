package org.iloni.swell.updates

import android.Manifest
import android.app.Application
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.iloni.swell.ui.SystemScreens
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import java.io.File

/** What Android is told: the permissions of each build, and the way to its installer. */
@RunWith(AndroidJUnit4::class)
class InstallTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val screens by lazy {
        SystemScreens(
            Robolectric.buildActivity(ComponentActivity::class.java).setup().get(),
        )
    }
    private val online = listOf(Manifest.permission.INTERNET, Manifest.permission.REQUEST_INSTALL_PACKAGES)

    @Test
    fun `Swell Dev has no permission to go online or to install`() {
        val info = app.packageManager.getPackageInfo(app.packageName, PackageManager.GET_PERMISSIONS)

        assertEquals(emptyList<String>(), info.requestedPermissions.orEmpty().filter { it in online })
    }

    /** Nothing else here is built as Swell, and without them no installed version could ever be updated. */
    @Test
    fun `Swell has both`() {
        val manifest = File("src/stable/AndroidManifest.xml").readText()

        online.forEach { assertTrue(it, "<uses-permission android:name=\"$it\" />" in manifest) }
    }

    /** One test, as the file provider keeps its directories for the process and each test has new ones. */
    @Test
    fun `the installer can read the downloaded APK, and nothing else can be shared`() {
        val apk =
            File(app.cacheDir, "${AppUpdater.DIRECTORY}/1-swell-0.2.0.apk").apply {
                parentFile?.mkdirs()
                writeText("an APK")
            }
        assertTrue(screens.openInstaller(apk))

        val intent = shadowOf(app).nextStartedActivity
        assertEquals(Intent.ACTION_VIEW, intent.action)
        assertEquals("application/vnd.android.package-archive", intent.type)
        assertEquals("${app.packageName}.updates", intent.data?.authority)
        assertEquals(Intent.FLAG_GRANT_READ_URI_PERMISSION, intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION)
        assertFalse(intent.flags and Intent.FLAG_GRANT_WRITE_URI_PERMISSION != 0)
        val read = app.contentResolver.openInputStream(checkNotNull(intent.data))?.use { it.readBytes() }
        assertArrayEquals("an APK".toByteArray(), read)

        val private = File(app.filesDir, "settings").apply { writeText("private") }
        assertThrows(IllegalArgumentException::class.java) { screens.openInstaller(private) }
    }

    @Test
    fun `the permission is asked for on this app's own page`() {
        screens.openInstallPermission()

        val intent = shadowOf(app).nextStartedActivity
        assertEquals(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, intent.action)
        assertEquals("package:${app.packageName}", intent.dataString)
    }
}
