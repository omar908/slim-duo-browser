package com.squirrelly.slimbrowser.privacy

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], shadows = [com.squirrelly.slimbrowser.testutil.PosixAtomicFileShadow::class])
class CompiledFilterCacheTest {
    @get:Rule val temporary = TemporaryFolder()
    private class Cache : FilterSourceCache {
        val records = linkedMapOf<String, CachedFilterSource>()
        var manifest = FilterCacheState()
        override fun read(id: String) = records[id]
        override fun write(source: CachedFilterSource) { records[source.id] = source }
        override fun state() = manifest
        override fun writeState(state: FilterCacheState) { manifest = state }
        override fun clear() { records.clear() }
    }
    private val specs = listOf(FilterSourceSpec("hosts", FilterListFormat.HOSTS), FilterSourceSpec("network", FilterListFormat.ABP))
    private fun raw() = Cache().apply {
        write(CachedFilterSource("hosts", FilterListFormat.HOSTS, "cdn.example\nother.example", 1))
        write(CachedFilterSource("network", FilterListFormat.ABP, "||cdn.example/ads/*\$script\n@@||cdn.example/player.js\$script\n@@||trusted.example^\$genericblock", 1))
    }
    private fun request(path: String, page: String = "https://page.example/") = FilterRequest("https://cdn.example$path", page, FilterResourceType.SCRIPT, "GET")
    private fun load(raw: Cache, directory: File, stamp: String = "test", readOnly: Boolean = false) =
        FilterSourceRepository(raw, compiledCache = DiskCompiledFilterCache(directory, stamp, readOnly)).apply { configure(specs) }

    @Test fun restartRestoresMatchingExceptionsAndLocationsWithoutCallingTheCompiler() {
        val directory = temporary.newFolder()
        val raw = raw()
        val first = load(raw, directory)
        val stages = mutableListOf<FilterLoadStage>()
        val restored = FilterSourceRepository(raw, compiler = { inputs, validation ->
            check(inputs.isEmpty()) { "A valid compiled cache must bypass source parsing" }
            MaintainedFilterRules.compile(inputs, validation)
        }, compiledCache = DiskCompiledFilterCache(directory, "test"), progress = { stages.add(it.stage) }).apply { configure(specs) }
        try {
            assertTrue(restored.startupTimings.restored)
            assertFalse(FilterLoadStage.VALIDATING in stages)
            assertFalse(FilterLoadStage.COMPILING in stages)
            assertEquals(FilterLoadStage.READY, stages.last())
            for (value in listOf(request("/ads/banner.js"), request("/player.js"), request("/anything", "https://trusted.example/"))) {
                assertEquals(first.snapshot.rules.evaluate(value), restored.snapshot.rules.evaluate(value))
            }
            assertTrue(restored.snapshot.rules.evaluate(request("/ads/banner.js")).blocked)
            assertFalse(restored.snapshot.rules.evaluate(request("/player.js")).blocked)
            assertFalse(restored.snapshot.rules.evaluate(request("/anything", "https://trusted.example/")).blocked)
        } finally { first.snapshot.rules.close(); restored.snapshot.rules.close() }
    }
    @Test fun changedTextInvalidatesEvenWithTheSameTimestampAndLength() {
        val directory = temporary.newFolder(); val raw = raw()
        load(raw, directory).snapshot.rules.close()
        val old = raw.records.getValue("hosts")
        raw.write(old.copy(text = old.text.replace("other.example", "newer.example")))
        val next = load(raw, directory)
        try {
            assertFalse(next.startupTimings.restored)
            assertTrue(next.snapshot.rules.evaluate(request("/a").copy(url = "https://newer.example/a")).blocked)
            assertFalse(next.snapshot.rules.evaluate(request("/a").copy(url = "https://other.example/a")).blocked)
        } finally { next.snapshot.rules.close() }
    }

    @Test fun restoringUnchangedRulesKeepsTheDocumentRulesIdentity() {
        val directory = temporary.newFolder()
        val raw = raw()
        load(raw, directory).snapshot.rules.close()
        val reader = load(raw, directory, readOnly = true)
        val loaded = reader.snapshot.rules
        try {
            reader.configure(specs)
            assertTrue(reader.startupTimings.restored)
            assertSame(loaded, reader.snapshot.rules)
            assertTrue(loaded.evaluate(request("/ads/banner.js")).blocked)
        } finally { reader.snapshot.rules.close() }
    }
    @Test fun selectionAppVersionAndCorruptPayloadsInvalidateSafely() {
        val directory = temporary.newFolder(); val raw = raw()
        load(raw, directory).snapshot.rules.close()
        val changedApp = load(raw, directory, "updated-app")
        assertFalse(changedApp.startupTimings.restored); changedApp.snapshot.rules.close()
        for (name in listOf("snapshot.hosts", "snapshot.native", "snapshot.json")) {
            File(directory, name).writeText("corrupt")
            val rebuilt = load(raw, directory, "updated-app")
            assertFalse(rebuilt.startupTimings.restored)
            assertTrue(rebuilt.snapshot.rules.evaluate(request("/ads/banner.js")).blocked)
            rebuilt.snapshot.rules.close()
        }
        val selection = FilterSourceRepository(raw, compiledCache = DiskCompiledFilterCache(directory, "updated-app"))
        selection.configure(emptyList())
        assertFalse(selection.startupTimings.restored)
        assertFalse(selection.snapshot.rules.evaluate(request("/ads/banner.js")).blocked)
    }
    @Test fun clearTombstonePreventsRestoringAStaleCompiledSnapshot() {
        val directory = temporary.newFolder(); val raw = raw()
        val before = load(raw, directory)
        raw.writeState(FilterCacheState(cleared = true)) // Simulate termination before deleting old artifacts.
        val cleared = load(raw, directory)
        assertEquals(0, cleared.snapshot.rules.acceptedRules)
        assertFalse(cleared.startupTimings.restored)
        before.snapshot.rules.close(); cleared.clear()
        assertFalse(File(directory, "snapshot.json").exists())
        assertTrue(raw.records.isEmpty())
    }
    @Test fun incognitoReadsSharedCompiledRulesAndNeverWritesOnAMiss() {
        val directory = temporary.newFolder(); val raw = raw()
        load(raw, directory).snapshot.rules.close()
        fun bytes() = directory.listFiles()!!.filter { it.name != "cache.lock" }.associate { it.name to it.readBytes().toList() }
        val original = bytes()
        val privateReader = load(raw, directory, readOnly = true)
        assertTrue(privateReader.startupTimings.restored); privateReader.snapshot.rules.close()
        assertEquals(original, bytes())
        raw.write(raw.records.getValue("hosts").copy(text = "changed.example"))
        val stages = mutableListOf<FilterLoadStage>()
        val miss = FilterSourceRepository(raw, compiledCache = DiskCompiledFilterCache(directory, "test", true),
            progress = { stages.add(it.stage) }).apply { configure(specs) }
        assertFalse(miss.startupTimings.restored)
        assertFalse(FilterLoadStage.SAVING in stages)
        miss.snapshot.rules.close()
        assertEquals(original, bytes())
        val absent = File(temporary.root, "absent")
        load(raw, absent, readOnly = true).snapshot.rules.close()
        assertFalse(absent.exists())
    }
    @Test fun unchangedDownloadFreshnessUsesTheCurrentTimestampAfterRestore() {
        val directory = temporary.newFolder(); val raw = raw()
        load(raw, directory).snapshot.rules.close()
        raw.records.replaceAll { _, value -> value.copy(downloadedAt = 99) }
        val next = load(raw, directory)
        assertTrue(next.startupTimings.restored)
        assertEquals(99L, next.snapshot.reports.getValue("network").downloadedAt)
        next.snapshot.rules.close()
    }
}
