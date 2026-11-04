package com.squirrelly.slimbrowser.privacy

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.squirrelly.slimbrowser.network.NetworkManager
import org.junit.Assert.*
import org.junit.Before
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], shadows = [com.squirrelly.slimbrowser.testutil.PosixAtomicFileShadow::class])
class NetworkFilterSourcesTest {
    private val context get() = ApplicationProvider.getApplicationContext<Context>()
    private fun dropRepository() = NetworkManager::class.java.getDeclaredField("repository")
        .apply { isAccessible = true }.set(NetworkManager, null)

    @Before @After fun reset() {
        NetworkManager.cancelUpdate()
        dropRepository()
        listOf("filter_source_settings", "slimbrowser_prefs").forEach {
            context.getSharedPreferences(it, Context.MODE_PRIVATE).edit().clear().commit()
        }
        DiskFilterSourceCache(File(context.filesDir, "filter_sources_v2")).apply {
            clear(); writeState(FilterCacheState())
        }
    }

    @Test fun obsoleteSubscriptionSelectionMigratesWithoutEnablingUnselectedLists() {
        val old = "https://raw.githubusercontent.com/AdguardTeam/AdguardFilters/master/RussianFilter/sections/adservers.txt"
        val cache = DiskFilterSourceCache(File(context.filesDir, "filter_sources_v2"))
        cache.write(CachedFilterSource(old, FilterListFormat.ABP, "||cdn.example^", 123))
        val prefs = context.getSharedPreferences("filter_source_settings", 0)
        prefs.edit().clear().putInt("version", 1).putStringSet("enabled_blocklist_sources", setOf(old)).commit()
        val active = NetworkManager.getActiveSources(context)
        assertEquals(listOf("https://filters.adtidy.org/extension/chromium/filters/1.txt"), active.map { it.url })
        assertEquals(2, prefs.getInt("version", 0))
        assertEquals("||cdn.example^", cache.read(active.single().url)!!.text)
        assertEquals(123L, cache.read(active.single().url)!!.downloadedAt)
        assertFalse(NetworkManager.isSourceEnabled(context, "asset://hosts.txt"))
    }

    @Test fun newInstallHasBalancedNetworkDefaults() {
        val active = NetworkManager.getActiveSources(context)
        assertEquals(setOf("Bundled baseline", "Peter Lowe's List", "AdAway Repo", "EasyList"), active.map { it.name }.toSet())
        assertTrue(NetworkManager.isSourceEnabled(context, "https://easylist.to/easylist/easylist.txt"))
    }

    @Test fun explicitLegacySelectionAndCustomSourcesMigrateDurably() {
        val url = "https://custom.example/hosts"
        context.getSharedPreferences("slimbrowser_prefs", Context.MODE_PRIVATE).edit()
            .putStringSet("enabled_blocklist_sources", setOf(url))
            .putStringSet("custom_blocklist_sources", setOf(url)).commit()
        assertEquals(setOf("asset://hosts.txt", url), NetworkManager.getActiveSources(context).map { it.url }.toSet())
        context.getSharedPreferences("slimbrowser_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        assertTrue(NetworkManager.isSourceEnabled(context, url))
        assertEquals(url, NetworkManager.getCustomSources(context).single().url)
    }

    @Test fun disablingBundledSourceImmediatelyRemovesItAndSurvivesRestart() {
        NetworkManager.provideOkHttpClient(context)
        assertTrue(NetworkManager.shouldBlock("graph.facebook.com"))
        NetworkManager.setSourceEnabled(context, "asset://hosts.txt", false)
        assertFalse(NetworkManager.shouldBlock("graph.facebook.com"))
        dropRepository()
        NetworkManager.provideOkHttpClient(context)
        assertFalse(NetworkManager.shouldBlock("graph.facebook.com"))
    }

    @Test fun explicitClearSurvivesNewRepositoryAndDoesNotRestoreBaseline() {
        NetworkManager.provideOkHttpClient(context)
        NetworkManager.clearBlocklist(context)
        assertEquals("Clear must empty the live snapshot", 0, NetworkManager.getBlocklistCount())
        val cache = DiskFilterSourceCache(File(context.filesDir, "filter_sources_v2"))
        assertTrue("Clear must persist its tombstone: " + File(context.filesDir, "filter_sources_v2/state.json").readText(), cache.state().cleared)
        dropRepository()
        NetworkManager.provideOkHttpClient(context)
        assertEquals(0, NetworkManager.getBlocklistCount())
        NetworkManager.checkForUpdates(context, true)
        assertFalse(NetworkManager.isUpdating())
    }
}
