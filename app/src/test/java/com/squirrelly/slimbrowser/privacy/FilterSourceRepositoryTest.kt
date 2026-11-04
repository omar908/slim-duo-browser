package com.squirrelly.slimbrowser.privacy

import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CancellationException

class FilterSourceRepositoryTest {
    private class Cache : FilterSourceCache {
        val records = mutableMapOf<String, CachedFilterSource>()
        var manifest = FilterCacheState()
        var failWrite = false
        override fun read(id: String) = records[id]
        override fun write(source: CachedFilterSource) {
            if (failWrite) throw IOException("Disk full")
            records[source.id] = source
        }
        override fun state() = manifest
        override fun writeState(state: FilterCacheState) { manifest = state }
        override fun clear() { records.clear() }
    }
    private val source = FilterSourceSpec("https://lists.example/filters", FilterListFormat.ABP)
    private fun request(path: String, type: FilterResourceType = FilterResourceType.SCRIPT) =
        FilterRequest("https://cdn.example$path", "https://publisher.example/watch", type)
    private fun cancelled(action: () -> Unit) {
        try { action(); fail("Stale update should be cancelled") } catch (_: CancellationException) { }
    }

    @Test fun unchangedConfigurationReusesEngineButChangedTextIsRevalidated() {
        val cache = Cache()
        cache.write(CachedFilterSource(source.id, FilterListFormat.ABP, "||cdn.example/ads.js", 1))
        val repo = FilterSourceRepository(cache)
        repo.configure(listOf(source))
        val first = repo.snapshot.rules
        repo.configure(listOf(source))
        assertSame(first, repo.snapshot.rules)
        cache.write(CachedFilterSource(source.id, FilterListFormat.ABP, "||cdn.example/player.js", 2))
        repo.configure(listOf(source))
        assertNotSame(first, repo.snapshot.rules)
        assertFalse(repo.snapshot.rules.evaluate(request("/ads.js")).blocked)
        assertTrue(repo.snapshot.rules.evaluate(request("/player.js")).blocked)
    }
    @Test fun largerPublishedListsRemainBoundedAndCanRestore() {
        val cache = Cache()
        val text = "! comment\n".repeat(150_001) + "||cdn.example/ads.js"
        val repo = FilterSourceRepository(cache)
        repo.configure(listOf(source))
        repo.refresh { text }
        assertEquals(FilterSourceStatus.UPDATED, repo.snapshot.reports.getValue(source.id).status)
        assertTrue(repo.snapshot.rules.evaluate(request("/ads.js")).blocked)
        val restored = FilterSourceRepository(cache)
        restored.configure(listOf(source))
        assertTrue(restored.snapshot.rules.evaluate(request("/ads.js")).blocked)
    }
    @Test fun compatibilityAllowanceIsVisibleAndRetainsSupportedScopes() {
        val cache = Cache()
        val repo = FilterSourceRepository(cache)
        repo.configure(listOf(source))
        repo.refresh { "||cdn.example^\n@@||cdn.example/player.js\$script,domain=publisher.example,strict3p" }
        assertTrue(repo.snapshot.reports.getValue(source.id).message!!.contains("broader allow scopes"))
        assertFalse(repo.snapshot.rules.evaluate(request("/player.js")).blocked)
        assertTrue(repo.snapshot.rules.evaluate(request("/ads.js")).blocked)
    }

    @Test fun memoryFailureDuringColdLoadIsReportedAndClearCanRecover() {
        val cache = Cache()
        cache.write(CachedFilterSource(source.id, FilterListFormat.ABP, "||cdn.example^", 1))
        val repo = FilterSourceRepository(cache, compiler = { inputs, validation ->
            if (inputs.isNotEmpty() && !validation) throw OutOfMemoryError("simulated Android heap")
            MaintainedFilterRules.compile(inputs, validation)
        })
        repo.configure(listOf(source))
        assertEquals(FilterSourceStatus.FAILED, repo.snapshot.reports.getValue(source.id).status)
        assertTrue(repo.snapshot.rules.healthError!!.contains("AdBlock rules are unavailable"))
        assertFalse(repo.snapshot.rules.evaluate(request("/ads.js")).blocked)
        repo.clear()
        assertNull(repo.snapshot.rules.healthError)
        assertTrue(cache.manifest.cleared)
        assertTrue(cache.records.isEmpty())
    }
    @Test fun memoryFailureDuringUpdateKeepsLastGoodRulesAndAllowsLaterRetry() {
        val cache = Cache()
        var fail = false
        val repo = FilterSourceRepository(cache, compiler = { inputs, validation ->
            if (fail && inputs.isNotEmpty() && !validation) throw OutOfMemoryError("simulated Android heap")
            MaintainedFilterRules.compile(inputs, validation)
        })
        repo.configure(listOf(source)); repo.refresh { "||cdn.example/ads.js" }
        fail = true
        repo.refresh { "||cdn.example/player.js" }
        assertTrue(repo.snapshot.rules.evaluate(request("/ads.js")).blocked)
        assertFalse(repo.snapshot.rules.evaluate(request("/player.js")).blocked)
        assertTrue(repo.snapshot.rules.healthError!!.contains("previous rules remain active"))
        fail = false
        repo.refresh { "||cdn.example/player.js" }
        assertNull(repo.snapshot.rules.healthError)
        assertTrue(repo.snapshot.rules.evaluate(request("/player.js")).blocked)
        assertFalse(repo.snapshot.rules.evaluate(request("/ads.js")).blocked)
    }
    @Test fun staleMemoryFailureCannotUndoAnExplicitClear() {
        val cache = Cache()
        var fail = false
        lateinit var repo: FilterSourceRepository
        repo = FilterSourceRepository(cache, compiler = { inputs, validation ->
            if (fail && inputs.isNotEmpty() && !validation) {
                repo.clear()
                throw OutOfMemoryError("simulated stale compile failure")
            }
            MaintainedFilterRules.compile(inputs, validation)
        })
        repo.configure(listOf(source)); repo.refresh { "||cdn.example/ads.js" }
        fail = true
        cancelled { repo.refresh { "||cdn.example/player.js" } }
        assertEquals(0, repo.snapshot.rules.acceptedRules)
        assertNull(repo.snapshot.rules.healthError)
        assertTrue(cache.manifest.cleared)
        assertTrue(cache.records.isEmpty())
    }
    @Test fun unchangedDownloadsReuseEngineAndAdvanceFreshness() {
        val cache = Cache()
        var now = 1L
        val repo = FilterSourceRepository(cache) { now }
        repo.configure(listOf(source)); repo.refresh { "||cdn.example^" }
        val engine = repo.snapshot.rules
        now = 2
        repo.refresh { "||cdn.example^" }
        assertSame(engine, repo.snapshot.rules)
        assertEquals(2L, repo.lastCompleteUpdate())
    }

    @Test fun originalsAndScopedExceptionsSurviveRestart() {
        val cache = Cache()
        val repo = FilterSourceRepository(cache) { 100 }
        repo.configure(listOf(source))
        repo.refresh { "||cdn.example/ads.js\$script\n@@||cdn.example/ads.js\$domain=trusted.example" }
        val restored = FilterSourceRepository(cache)
        restored.configure(listOf(source))
        assertTrue(restored.snapshot.rules.evaluate(request("/ads.js")).blocked)
        assertFalse(restored.snapshot.rules.evaluate(request("/player.js")).blocked)
        assertFalse(restored.snapshot.rules.evaluate(request("/ads.js", FilterResourceType.MEDIA)).blocked)
        assertFalse(restored.snapshot.rules.evaluate(request("/ads.js").copy(topLevelUrl = "https://trusted.example")).blocked)
        assertEquals(100L, restored.lastCompleteUpdate())
    }

    @Test fun failedDownloadRetainsLastGoodAndDoesNotMarkItFresh() {
        val cache = Cache()
        var now = 100L
        val repo = FilterSourceRepository(cache) { now }
        repo.configure(listOf(source))
        repo.refresh { "||cdn.example^" }
        now = 200
        repo.refresh { throw IOException("Offline") }
        assertTrue(repo.snapshot.rules.evaluate(request("/player.js")).blocked)
        assertEquals(100L, repo.lastCompleteUpdate())
        assertEquals(200L, repo.lastAttemptAt())
        assertEquals(FilterSourceStatus.FAILED, repo.snapshot.reports.getValue(source.id).status)
        assertTrue(repo.snapshot.reports.getValue(source.id).message!!.contains("retained"))
    }

    @Test fun unsupportedAllowExceptionRejectsWholeCandidateAndRetainsOldSource() {
        val cache = Cache()
        val repo = FilterSourceRepository(cache)
        repo.configure(listOf(source))
        repo.refresh { "||cdn.example/ads.js" }
        repo.refresh { "||cdn.example^\n@@||cdn.example/player.js\$vbrowser-unknown-option" }
        assertEquals(FilterSourceStatus.REJECTED, repo.snapshot.reports.getValue(source.id).status)
        assertFalse(repo.snapshot.rules.evaluate(request("/player.js")).blocked)
        assertTrue(repo.snapshot.rules.evaluate(request("/ads.js")).blocked)
        assertEquals("||cdn.example/ads.js", cache.records.getValue(source.id).text)
    }

    @Test fun invalidCandidatesNeverReplaceGoodCache() {
        for (invalid in listOf("", "<html>Error</html>", "! only comments", "x".repeat(FilterSourceRepository.MAX_LINE_CHARS + 1))) {
            val cache = Cache()
            val repo = FilterSourceRepository(cache)
            repo.configure(listOf(source))
            repo.refresh { "||cdn.example^" }
            repo.refresh { invalid }
            assertEquals(FilterSourceStatus.REJECTED, repo.snapshot.reports.getValue(source.id).status)
            assertEquals("||cdn.example^", cache.records.getValue(source.id).text)
        }
    }

    @Test fun longRealisticDomainScopesSurviveRefreshAndColdCacheValidation() {
        val scope = (listOf("publisher.example") + (1..400).map { "publisher$it.example" }).joinToString("|")
        val text = "||cdn.example/ads/*\$script,domain=$scope\n@@||cdn.example/ads/player.js\$script,domain=$scope"
        assertTrue(text.lineSequence().all { it.length > 4096 && it.length < FilterSourceRepository.MAX_LINE_CHARS })
        val cache = Cache()
        val repo = FilterSourceRepository(cache)
        repo.configure(listOf(source))
        repo.refresh { text }
        assertEquals(FilterSourceStatus.UPDATED, repo.snapshot.reports.getValue(source.id).status)
        assertTrue(repo.snapshot.rules.evaluate(request("/ads/banner.js")).blocked)
        assertFalse(repo.snapshot.rules.evaluate(request("/ads/player.js")).blocked)
        val restored = FilterSourceRepository(cache)
        restored.configure(listOf(source))
        assertEquals(FilterSourceStatus.CACHED, restored.snapshot.reports.getValue(source.id).status)
        assertTrue(restored.snapshot.rules.evaluate(request("/ads/banner.js")).blocked)
        assertFalse(restored.snapshot.rules.evaluate(request("/ads/player.js")).blocked)
        assertEquals(text, cache.records.getValue(source.id).text)
    }

    @Test fun oversizedLineReportsItsNumberAndLengthWithoutReplacingLastGoodData() {
        val cache = Cache()
        val repo = FilterSourceRepository(cache)
        repo.configure(listOf(source)); repo.refresh { "||cdn.example/ads.js" }
        repo.refresh { "! header\n" + "x".repeat(FilterSourceRepository.MAX_LINE_CHARS + 1) }
        val report = repo.snapshot.reports.getValue(source.id)
        assertEquals(FilterSourceStatus.REJECTED, report.status)
        assertTrue(report.message!!.contains("line 2 has 65537 characters; maximum is 65536"))
        assertEquals("||cdn.example/ads.js", cache.records.getValue(source.id).text)
        assertTrue(repo.snapshot.rules.evaluate(request("/ads.js")).blocked)
    }

    @Test fun diskWriteFailureRetainsOldActiveAndDurableRules() {
        val cache = Cache()
        val repo = FilterSourceRepository(cache)
        repo.configure(listOf(source))
        repo.refresh { "||cdn.example/ads.js" }
        cache.failWrite = true
        repo.refresh { "||cdn.example^" }
        assertFalse(repo.snapshot.rules.evaluate(request("/player.js")).blocked)
        assertEquals(FilterSourceStatus.FAILED, repo.snapshot.reports.getValue(source.id).status)
    }

    @Test fun partialFailureDoesNotDiscardOtherSources() {
        val cache = Cache()
        val repo = FilterSourceRepository(cache)
        val other = source.copy(id = "https://lists.example/second")
        repo.configure(listOf(source, other))
        repo.refresh { if (it.id == source.id) throw IOException("Offline") else "||cdn.example^" }
        assertTrue(repo.snapshot.rules.evaluate(request("/player.js")).blocked)
        assertEquals(0L, repo.lastCompleteUpdate())
        assertEquals(FilterSourceStatus.UPDATED, repo.snapshot.reports.getValue(other.id).status)
    }

    @Test fun clearPersistsAcrossRestartAndSuppressesBundledFallback() {
        val cache = Cache()
        val bundled = FilterSourceSpec("asset://hosts", FilterListFormat.HOSTS, "0.0.0.0 cdn.example")
        val repo = FilterSourceRepository(cache)
        repo.configure(listOf(bundled))
        assertTrue(repo.snapshot.rules.evaluate(request("/player.js")).blocked)
        repo.clear()
        val restarted = FilterSourceRepository(cache)
        restarted.configure(listOf(bundled))
        assertEquals(0, restarted.snapshot.rules.acceptedRules)
        restarted.refresh { error("Bundled source must not download") }
        assertFalse(cache.manifest.cleared)
        assertEquals(1, restarted.snapshot.rules.acceptedRules)
    }

    @Test fun clearDuringDownloadCannotResurrectRulesOrCache() {
        val cache = Cache()
        val repo = FilterSourceRepository(cache)
        repo.configure(listOf(source))
        cancelled { repo.refresh { repo.clear(); "||cdn.example^" } }
        assertTrue(cache.manifest.cleared)
        assertTrue(cache.records.isEmpty())
        assertEquals(0, repo.snapshot.rules.acceptedRules)
    }

    @Test fun disabledSourceCannotBeRepublishedByAnInFlightUpdate() {
        val cache = Cache()
        val repo = FilterSourceRepository(cache)
        repo.configure(listOf(source))
        cancelled { repo.refresh { repo.configure(emptyList()); "||cdn.example^" } }
        assertEquals(0, repo.snapshot.rules.acceptedRules)
        assertTrue(cache.records.isEmpty())
    }

    @Test fun queuedUpdateCannotStartAfterClearOrCancellation() {
        val repo = FilterSourceRepository(Cache())
        repo.configure(listOf(source))
        val queuedRevision = repo.revision
        repo.clear()
        cancelled { repo.refresh(queuedRevision) { error("Must not download after clear") } }
        val secondRevision = repo.revision
        repo.cancelRefresh()
        cancelled { repo.refresh(secondRevision) { error("Cancelled before starting") } }
        assertEquals(0, repo.snapshot.rules.acceptedRules)
    }

    @Test fun explicitSelectionCanResumeAfterClearWithoutForcingOtherSources() {
        val repo = FilterSourceRepository(Cache())
        repo.clear()
        repo.configure(listOf(source), resumeAfterClear = true)
        assertEquals(FilterSourceStatus.UNAVAILABLE, repo.snapshot.reports.getValue(source.id).status)
        repo.configure(emptyList())
        repo.refresh { error("No selected sources") }
        assertEquals(0, repo.snapshot.rules.acceptedRules)
    }

    @Test fun cancellationIsNeverConvertedIntoAnOrdinaryDownloadFailure() {
        val repo = FilterSourceRepository(Cache())
        repo.configure(listOf(source))
        cancelled { repo.refresh { throw CancellationException("Cancelled") } }
        assertEquals(0, repo.snapshot.rules.acceptedRules)
    }

    @Test fun hostSourcesRemainExactAndFormatDetectionSupportsCustomLists() {
        val repo = FilterSourceRepository(Cache())
        repo.configure(listOf(source.copy(format = null)))
        repo.refresh { "# hosts\n0.0.0.0 cdn.example" }
        assertTrue(repo.snapshot.rules.evaluate(request("/player.js")).blocked)
        assertFalse(repo.snapshot.rules.evaluate(request("/player.js").copy(url = "https://sub.cdn.example/player.js")).blocked)
        assertEquals(FilterListFormat.ABP, FilterSourceRepository.detectFormat("! title\n||cdn.example^"))
    }

    @Test fun readerPreservesWriterFailureDetailsOnlyForTheSameCachedVersion() {
        val cache = Cache()
        val writer = FilterSourceRepository(cache) { 100 }
        writer.configure(listOf(source)); writer.refresh { "||cdn.example^" }
        writer.refresh { throw IOException("Offline") }
        val reader = FilterSourceRepository(cache)
        reader.configure(listOf(source))
        reader.applyWriterReports(writer.snapshot.reports.values.toList())
        assertEquals(FilterSourceStatus.FAILED, reader.snapshot.reports.getValue(source.id).status)
        assertTrue(reader.snapshot.rules.evaluate(request("/ads.js")).blocked)
        reader.applyWriterReports(listOf(FilterSourceReport(source.id, FilterSourceStatus.UPDATED, 200)))
        assertEquals(FilterSourceStatus.FAILED, reader.snapshot.reports.getValue(source.id).status)
    }
}
