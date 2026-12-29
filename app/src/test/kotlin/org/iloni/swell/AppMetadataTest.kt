package org.iloni.swell

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import androidx.core.graphics.createBitmap
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs
import kotlin.math.hypot

/** The installed identity of the dev build, which the review scripts and other apps go by. */
@RunWith(AndroidJUnit4::class)
class AppMetadataTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()

    @Test
    fun `the container describes the dev build`() {
        val info = (app as SwellApplication).container.appInfo

        assertEquals("Swell Dev", info.name)
        assertEquals("org.iloni.swell.dev", info.applicationId)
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
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `the launcher icon is the brand's mark on light blue`() {
        val icon = app.getDrawable(app.applicationInfo.icon) as AdaptiveIconDrawable
        val background = icon.background.draw()

        // Where the gradient starts and ends.
        assertColor(0xFF9AD6FA.toInt(), background.getPixel(218 * SIZE / 1024, 92 * SIZE / 1024))
        assertColor(0xFF3C86EC.toInt(), background.getPixel(806 * SIZE / 1024, 932 * SIZE / 1024))
        // On the front ribbon, and on the shadow below it.
        val foreground = icon.foreground.draw()
        assertColor(0xFFFFF9F0.toInt(), foreground.getPixel(SIZE * 45 / 100, SIZE * 35 / 100))
        assertTrue(foreground.pixels().any { Color.alpha(it) in 10..60 && Color.red(it) == 0 })
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `the themed icon has space around it, whatever the launcher's mask`() {
        val icon = app.getDrawable(app.applicationInfo.icon) as AdaptiveIconDrawable
        val mark = icon.monochrome!!.draw()

        // A round icon is a circle of 72 of the 108 dp, and every mask leaves one of 66. The mark stays within 56.
        val outside =
            mark.pixels().withIndex().filter { (at, color) ->
                hypot(at % SIZE + 0.5 - SIZE / 2, at / SIZE + 0.5 - SIZE / 2) > SIZE * 28.0 / 108 && color != 0
            }
        assertTrue(mark.pixels().any { Color.alpha(it) == 255 })
        assertEquals(emptyList<Any>(), outside)
    }

    private fun Drawable.draw(): Bitmap =
        createBitmap(SIZE, SIZE).also {
            setBounds(0, 0, SIZE, SIZE)
            draw(Canvas(it))
        }

    private fun Bitmap.pixels() = IntArray(SIZE * SIZE).also { getPixels(it, 0, SIZE, 0, 0, SIZE, SIZE) }

    private fun assertColor(
        expected: Int,
        actual: Int,
    ) {
        val differences = listOf(24, 16, 8, 0).map { abs((expected ushr it and 0xFF) - (actual ushr it and 0xFF)) }
        assertTrue("${Integer.toHexString(actual)} is not ${Integer.toHexString(expected)}", differences.max() <= 3)
    }

    private companion object {
        const val SIZE = 432
    }
}
