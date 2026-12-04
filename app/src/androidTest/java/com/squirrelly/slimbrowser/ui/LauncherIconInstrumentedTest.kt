package com.squirrelly.slimbrowser.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.drawable.AdaptiveIconDrawable
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.filters.SdkSuppress
import com.squirrelly.slimbrowser.R
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class LauncherIconInstrumentedTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test @SdkSuppress(minSdkVersion = 26)
    fun adaptiveArtworkHasTransparentInteriorsAndFitsTheCircularSafeZone() {
        val icon = context.getDrawable(R.mipmap.ic_launcher) as AdaptiveIconDrawable
        val bitmap = Bitmap.createBitmap(1080, 1080, Bitmap.Config.ARGB_8888)
        val foreground = icon.foreground.constantState!!.newDrawable(context.resources).mutate()
        foreground.setBounds(0, 0, 1080, 1080)
        foreground.draw(Canvas(bitmap))
        var visible = 0
        for (y in 0 until bitmap.height) for (x in 0 until bitmap.width) {
            if (Color.alpha(bitmap.getPixel(x, y)) > 16) {
                visible++
                val distance = (x - 540.0) * (x - 540.0) + (y - 540.0) * (y - 540.0)
                assertTrue("Artwork must not be clipped by a circular 66dp safe area", distance <= 331.0 * 331.0)
            }
        }
        assertTrue("The mark must be visible", visible > 10000)
        assertEquals(0, Color.alpha(bitmap.getPixel(540, 396))) // Hollow upper panel.
        assertTrue(Color.alpha(bitmap.getPixel(540, 540)) > 200)
        val background = Bitmap.createBitmap(108, 108, Bitmap.Config.ARGB_8888)
        icon.background.setBounds(0, 0, 108, 108)
        icon.background.draw(Canvas(background))
        assertEquals(Color.BLACK, background.getPixel(0, 0))
        assertEquals(Color.BLACK, background.getPixel(54, 54))
    }

    @Test @SdkSuppress(minSdkVersion = 33)
    fun themedLayerReusesTheTransparentMarkAndCanBeTinted() {
        val icon = context.getDrawable(R.mipmap.ic_launcher) as AdaptiveIconDrawable
        // Isolate mutable VectorDrawable state/cache before drawing the same resource
        // twice at a different size and with a different filter.
        val monochrome = icon.monochrome!!.constantState!!.newDrawable(context.resources).mutate()
        val foreground = icon.foreground.constantState!!.newDrawable(context.resources).mutate()
        val normal = Bitmap.createBitmap(216, 216, Bitmap.Config.ARGB_8888)
        foreground.setBounds(0, 0, 216, 216)
        foreground.draw(Canvas(normal))
        val themed = Bitmap.createBitmap(216, 216, Bitmap.Config.ARGB_8888)
        monochrome.setBounds(0, 0, 216, 216)
        monochrome.colorFilter = PorterDuffColorFilter(Color.CYAN, PorterDuff.Mode.SRC_IN)
        monochrome.draw(Canvas(themed))
        for (y in 0 until 216) for (x in 0 until 216) {
            val pixel = themed.getPixel(x, y)
            assertEquals("Alpha differs at $x,$y (${foreground.javaClass.simpleName}/${monochrome.javaClass.simpleName})",
                Color.alpha(normal.getPixel(x, y)), Color.alpha(pixel))
            if (Color.alpha(pixel) == 255) assertEquals(Color.CYAN, pixel)
        }
        // Local preview artifact for reviewing real Android rendering at launcher sizes.
        val preview = Bitmap.createBitmap(720, 300, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(preview)
        canvas.drawColor(0xFFE8E8E8.toInt())
        var left = 20
        for (size in listOf(192, 96, 48)) {
            val adaptive = context.getDrawable(R.mipmap.ic_launcher)!!
            adaptive.setBounds(left, 30, left + size, 30 + size)
            adaptive.draw(canvas)
            left += size + 30
        }
        monochrome.setBounds(500, 30, 692, 222)
        monochrome.draw(canvas)
        File(context.cacheDir, "launcher-icon-preview.png").outputStream().use {
            preview.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }
}
