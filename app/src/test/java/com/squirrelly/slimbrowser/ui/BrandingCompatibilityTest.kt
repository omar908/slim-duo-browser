package com.squirrelly.slimbrowser.ui

import android.content.ComponentName
import android.content.Intent
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.VectorDrawable
import android.net.Uri
import android.os.Build
import androidx.test.core.app.ApplicationProvider
import com.squirrelly.slimbrowser.R
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class BrandingCompatibilityTest {
    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()

    @Test fun visibleRenameKeepsTheInstalledPackageAndExistingIntegrations() {
        assertEquals("com.squirrelly.slimbrowser", context.packageName)
        val manager = context.packageManager
        assertEquals("Slim Duo Browser", manager.getApplicationLabel(context.applicationInfo).toString())
        assertEquals("Slim Duo Browser", context.getString(R.string.app_name))
        val provider = manager.resolveContentProvider("com.squirrelly.slimbrowser.provider", 0)
        assertNotNull(provider)
        assertEquals("com.squirrelly.slimbrowser.data.BrowserContentProvider", provider!!.name)
        val callback = Intent(Intent.ACTION_VIEW, Uri.parse("com.squirrelly.slimbrowser://myanimelist-auth?code=test"))
            .addCategory(Intent.CATEGORY_BROWSABLE).addCategory(Intent.CATEGORY_DEFAULT)
        val resolved = manager.resolveActivity(callback, 0)
        assertNotNull(resolved)
        assertEquals("com.squirrelly.slimbrowser.ui.bottomscreen.MyAnimeListCallbackActivity", resolved!!.activityInfo.name)
        assertTrue(resolved.activityInfo.exported)
    }

    @Test fun privateSessionRetainsItsSeparateProcessAndEntryPoint() {
        val activity = context.packageManager.getActivityInfo(ComponentName(context, IncognitoActivity::class.java), 0)
        assertEquals("com.squirrelly.slimbrowser:incognito", activity.processName)
        assertFalse(activity.exported)
        assertEquals("com.squirrelly.slimbrowser.OPEN_PRIVATE_TAB", IncognitoActivity.ACTION_OPEN_PRIVATE_TAB)
    }

    @Test @Config(sdk = [24, 26, 33]) fun launcherResourcesResolveForLegacyAdaptiveAndThemedAndroid() {
        for (resource in listOf(R.mipmap.ic_launcher, R.mipmap.ic_launcher_round)) {
            val icon = context.getDrawable(resource)
            if (Build.VERSION.SDK_INT >= 26) {
                assertTrue(icon is AdaptiveIconDrawable)
                icon as AdaptiveIconDrawable
                assertNotNull(icon.background)
                assertNotNull(icon.foreground)
                if (Build.VERSION.SDK_INT >= 33) assertNotNull(icon.monochrome)
            } else assertTrue(icon is VectorDrawable)
        }
    }
}
