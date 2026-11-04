package com.squirrelly.slimbrowser.privacy

import android.content.Intent
import android.view.View
import android.webkit.WebView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.squirrelly.slimbrowser.R
import com.squirrelly.slimbrowser.network.NetworkManager
import com.squirrelly.slimbrowser.ui.MainActivity
import com.squirrelly.slimbrowser.ui.SettingsActivity
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

@RunWith(AndroidJUnit4::class)
class FilterCacheRecoveryInstrumentedTest {
    @Test fun largeRawSourcesCompileWithoutACombinedJavaJsonAllocation() {
        // About 30 MiB of source text, but one existing Java string shared by the inputs.
        // The former JSON transport expanded every copy into a Java tree and large string.
        val text = ("! " + "x".repeat(120) + "\n").repeat(40_000) +
            "||cdn.example/ads/*\$script\n@@||cdn.example/ads/player.js\$script\n"
        val inputs = (0 until 6).map { FilterRuleInput("large-$it", FilterListFormat.ABP, rawText = text) }
        MaintainedFilterRules.compile(inputs).use {
            assertTrue(it.canActivate)
            assertEquals(12, it.acceptedRules)
            assertTrue(it.evaluate(FilterRequest("https://cdn.example/ads/banner.js", "https://publisher.example/", FilterResourceType.SCRIPT, "GET")).blocked)
            assertFalse(it.evaluate(FilterRequest("https://cdn.example/ads/player.js", "https://publisher.example/", FilterResourceType.SCRIPT, "GET")).blocked)
        }
    }

    /** Explicit opt-in: reuse the emulator's crash dataset without wiping its preferences/cache. */
    @Test fun existingCacheRestartsUpdatesAndLeavesBrowsingAndSettingsUsable() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("useExistingFilterCache") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        NetworkManager.initializeFilters(context)
        assertTrue(NetworkManager.isFilteringReady())
        assertTrue("Expected the captured large selection", NetworkManager.getBlocklistCount() > 100_000)
        assertNull("Cold load must fit the real Android heap", NetworkManager.activeRules().healthError)
        logMemory("cold-cache")
        val completion = CountDownLatch(1)
        NetworkManager.downloadAndUpdateBlocklists(context, object : NetworkManager.UpdateListener {
            override fun onProgress(message: String) {}
            override fun onFinished(success: Boolean, count: Int) { completion.countDown() }
        })
        assertTrue("Update must complete", completion.await(6, TimeUnit.MINUTES))
        assertFalse(NetworkManager.isUpdating())
        assertNull("Update must fit the real Android heap", NetworkManager.activeRules().healthError)
        logMemory("after-update")
        assertTrue(NetworkManager.getBlocklistCount() > 100_000)
        ActivityScenario.launch<MainActivity>(Intent(context, MainActivity::class.java)).use { browser ->
            val navigated = AtomicBoolean()
            await { browser.onActivity { navigated.set(it.findViewById<WebView>(R.id.webView).url != null) }; navigated.get() }
            ActivityScenario.launch<SettingsActivity>(Intent(context, SettingsActivity::class.java)).use { settings ->
                val ready = AtomicBoolean()
                await {
                    settings.onActivity {
                        ready.set(it.findViewById<View>(R.id.btnManageSources).isEnabled &&
                            it.findViewById<View>(R.id.btnUpdateBlocklist).isEnabled &&
                            it.findViewById<View>(R.id.btnClearBlocklist).isEnabled)
                    }
                    ready.get()
                }
            }
        }
    }
    private fun logMemory(stage: String) {
        val runtime = Runtime.getRuntime()
        val reports = NetworkManager.getSourceReports(InstrumentationRegistry.getInstrumentation().targetContext)
        val failed = reports.values.count { it.status in setOf(FilterSourceStatus.FAILED, FilterSourceStatus.REJECTED, FilterSourceStatus.UNAVAILABLE) }
        android.util.Log.i("VBrowserFilterMemory", "$stage Java used=${runtime.totalMemory() - runtime.freeMemory()} limit=${runtime.maxMemory()} rules=${NetworkManager.getBlocklistCount()} sources=${reports.size} failed=$failed")
        if (stage == "after-update") {
            val names = NetworkManager.getAllSources(InstrumentationRegistry.getInstrumentation().targetContext).associate { it.url to it.name }
            reports.values.filter { it.status in setOf(FilterSourceStatus.FAILED, FilterSourceStatus.REJECTED, FilterSourceStatus.UNAVAILABLE) }.forEach {
                android.util.Log.i("VBrowserFilterMemory", "Source issue: ${names[it.id] ?: "Custom source"}: ${it.status}: ${it.message?.take(256)}")
            }
        }
    }
    private fun await(condition: () -> Boolean) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30)
        while (!condition() && System.nanoTime() < deadline) Thread.sleep(100)
        assertTrue("UI did not become ready", condition())
    }
}
