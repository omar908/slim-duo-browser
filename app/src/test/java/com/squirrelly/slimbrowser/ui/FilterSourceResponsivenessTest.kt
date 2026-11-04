package com.squirrelly.slimbrowser.ui

import android.content.Context
import android.os.Looper
import android.view.View
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ApplicationProvider
import com.google.android.material.switchmaterial.SwitchMaterial
import com.squirrelly.slimbrowser.R
import com.squirrelly.slimbrowser.network.NetworkManager
import com.squirrelly.slimbrowser.privacy.*
import com.squirrelly.slimbrowser.testutil.awaitMainCondition
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowDialog
import org.robolectric.annotation.Config
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class FilterSourceResponsivenessTest {
    @Test fun toggleBuildsReplacementOffMainAndKeepsOldSnapshotReadable() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val id = "https://lists.example/hosts"
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        var armed = false
        var readOnMain = false
        val record = CachedFilterSource(id, FilterListFormat.HOSTS, "cdn.example", 1)
        val cache = object : FilterSourceCache {
            override fun read(key: String): CachedFilterSource? {
                if (armed) {
                    readOnMain = Looper.myLooper() == Looper.getMainLooper()
                    entered.countDown()
                    check(release.await(10, TimeUnit.SECONDS))
                }
                return record.takeIf { key == id }
            }
            override fun write(source: CachedFilterSource) {}
            override fun state() = FilterCacheState()
            override fun writeState(state: FilterCacheState) {}
            override fun clear() {}
        }
        val repo = FilterSourceRepository(cache)
        repo.configure(listOf(FilterSourceSpec(id)))
        val field = NetworkManager::class.java.getDeclaredField("repository").apply { isAccessible = true }
        field.set(NetworkManager, repo)
        context.getSharedPreferences("filter_source_settings", 0).edit().clear().putInt("version", 2)
            .putStringSet("custom_blocklist_sources", setOf(id))
            .putStringSet("enabled_blocklist_sources", setOf(id, "asset://hosts.txt")).commit()
        val controller = Robolectric.buildActivity(SettingsActivity::class.java).setup()
        try {
            val activity = controller.get()
            awaitMainCondition { activity.findViewById<View>(R.id.btnManageSources).isEnabled }
            activity.findViewById<View>(R.id.btnManageSources).performClick()
            val rv = ShadowDialog.getLatestDialog().findViewById<RecyclerView>(R.id.rvAdBlockSources)
            @Suppress("UNCHECKED_CAST")
            val adapter = rv.adapter as RecyclerView.Adapter<RecyclerView.ViewHolder>
            val holder = adapter.createViewHolder(rv, 0)
            adapter.bindViewHolder(holder, 0)
            armed = true
            holder.itemView.findViewById<SwitchMaterial>(R.id.switchSourceEnabled).isChecked = false
            org.robolectric.Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertTrue("Toggle must schedule background work", entered.await(5, TimeUnit.SECONDS))
            assertFalse("Cache reads must not block the UI", readOnMain)
            assertTrue(NetworkManager.getSourceReports(activity).containsKey(id))
            assertTrue(NetworkManager.activeRules().evaluate(FilterRequest("https://cdn.example/a", "https://page.example", FilterResourceType.SCRIPT)).blocked)
            release.countDown()
            awaitMainCondition { activity.findViewById<View>(R.id.btnManageSources).isEnabled && "asset://hosts.txt" !in repo.snapshot.records }
            assertFalse(NetworkManager.isSourceEnabled(activity, "asset://hosts.txt"))
        } finally {
            release.countDown()
            controller.pause().stop().destroy()
            field.set(NetworkManager, null)
        }
    }
}
