package com.squirrelly.slimbrowser.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.View
import android.webkit.WebView
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.squirrelly.slimbrowser.R
import com.squirrelly.slimbrowser.network.NetworkManager
import com.squirrelly.slimbrowser.privacy.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], shadows = [com.squirrelly.slimbrowser.testutil.PosixAtomicFileShadow::class])
class FilterRecoveryUiTest {
    @Test fun failedColdCompilationDoesNotLeaveBrowsingOrSourceManagementWaiting() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences("slimbrowser_prefs", 0).edit().putBoolean("auto_update_blocklist", false).commit()
        val id = "https://lists.example/filters"
        val cache = object : FilterSourceCache {
            override fun read(id: String) = CachedFilterSource(id, FilterListFormat.ABP, "||cdn.example^", 1)
            override fun write(source: CachedFilterSource) {}
            override fun state() = FilterCacheState()
            override fun writeState(state: FilterCacheState) {}
            override fun clear() {}
        }
        val repo = FilterSourceRepository(cache, compiler = { inputs, validation ->
            if (inputs.isNotEmpty() && !validation) throw OutOfMemoryError("simulated device heap")
            MaintainedFilterRules.compile(inputs, validation)
        })
        repo.configure(listOf(FilterSourceSpec(id)))
        val field = NetworkManager::class.java.getDeclaredField("repository").apply { isAccessible = true }
        val previous = field.get(NetworkManager)
        field.set(NetworkManager, repo)
        val browser = Robolectric.buildActivity(MainActivity::class.java,
            Intent(context, MainActivity::class.java).setData(Uri.parse("https://publisher.example/watch"))).setup()
        val settings = Robolectric.buildActivity(SettingsActivity::class.java).setup()
        try {
            assertTrue(NetworkManager.isFilteringReady())
            assertEquals(View.GONE, browser.get().findViewById<View>(R.id.filterStartupOverlay).visibility)
            assertEquals("https://publisher.example/watch", browser.get().findViewById<WebView>(R.id.webView).url)
            assertTrue(settings.get().findViewById<View>(R.id.btnManageSources).isEnabled)
            assertTrue(settings.get().findViewById<View>(R.id.btnClearBlocklist).isEnabled)
            assertTrue(settings.get().findViewById<TextView>(R.id.tvStatus).text.contains("AdBlock rules are unavailable"))
        } finally {
            settings.pause().stop().destroy()
            browser.pause().stop().destroy()
            field.set(NetworkManager, previous)
        }
    }
}
