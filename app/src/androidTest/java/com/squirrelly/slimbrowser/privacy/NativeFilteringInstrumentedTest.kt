package com.squirrelly.slimbrowser.privacy

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Executes the actual packaged ABI, not a Robolectric substitute. */
@RunWith(AndroidJUnit4::class)
class NativeFilteringInstrumentedTest {
    private fun rules() = MaintainedFilterRules.compile(listOf(FilterRuleInput("device-fixture", FilterListFormat.ABP,
        listOf("||cdn.example/ads/*\$script", "@@||cdn.example/ads/player.js\$script",
            "@@||trusted.example^\$document"))))
    private fun request(path: String, page: String = "https://publisher.example/") =
        FilterRequest("https://cdn.example$path", page, FilterResourceType.SCRIPT, "GET")

    @Test fun packagedNativeEngineBlocksScopedAdsAndPreservesPlayerAndDocumentExceptions() {
        rules().use {
            assertTrue(it.canActivate)
            assertTrue(it.evaluate(request("/ads/banner.js")).blocked)
            assertFalse(it.evaluate(request("/ads/player.js")).blocked)
            assertFalse(it.evaluate(request("/player.js")).blocked)
            assertFalse(it.evaluate(request("/ads/banner.js", "https://trusted.example/")).blocked)
        }
    }
    @Test fun concurrentRequestThreadsCanUseOneImmutableNativeSnapshot() {
        rules().use { engine ->
            val executor = Executors.newFixedThreadPool(4)
            try {
                val tasks = (0 until 4).map { executor.submit<Boolean> {
                    repeat(100) {
                        if (!engine.evaluate(request("/ads/banner.js")).blocked || engine.evaluate(request("/player.js")).blocked)
                            return@submit false
                    }
                    true
                } }
                tasks.forEach { assertTrue(it.get(30, TimeUnit.SECONDS)) }
            } finally { executor.shutdownNow() }
        }
    }
}
