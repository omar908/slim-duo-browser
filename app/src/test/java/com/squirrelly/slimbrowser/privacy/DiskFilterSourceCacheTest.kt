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
class DiskFilterSourceCacheTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun originalsAndManifestRoundTripInNewInstance() {
        val directory = temporary.newFolder()
        val source = CachedFilterSource("https://example/list?x=1", FilterListFormat.ABP,
            "||cdn.example/ads.js\$script\n@@||cdn.example/player.js\$script", 123)
        DiskFilterSourceCache(directory).apply {
            write(source)
            writeState(FilterCacheState(false, 456))
        }
        val restored = DiskFilterSourceCache(directory)
        assertEquals(source, restored.read(source.id))
        assertEquals(FilterCacheState(false, 456), restored.state())
        assertNull(restored.read("another source"))
        val updated = source.copy(text = "||new.example^", downloadedAt = 789)
        restored.write(updated)
        assertEquals(updated, DiskFilterSourceCache(directory).read(source.id))
    }

    @Test fun clearRemovesOnlySourceFilesAndPreservesTombstone() {
        val directory = temporary.newFolder()
        val cache = DiskFilterSourceCache(directory)
        val source = CachedFilterSource("../outside", FilterListFormat.HOSTS, "cdn.example", 123)
        cache.write(source)
        val unrelated = File(directory, "notes.txt").apply { writeText("keep") }
        cache.writeState(FilterCacheState(cleared = true))
        cache.clear()
        assertNull(cache.read(source.id))
        assertTrue(cache.state().cleared)
        assertEquals("keep", unrelated.readText())
        assertTrue(directory.listFiles()!!.all { it.parentFile == directory })
    }

    @Test fun damagedOrFutureManifestSuppressesAutomaticRestore() {
        val directory = temporary.newFolder()
        val cache = DiskFilterSourceCache(directory)
        assertFalse(cache.state().cleared)
        for (invalid in listOf("broken", "{\"version\":2,\"cleared\":false}")) {
            File(directory, "state.json").writeText(invalid)
            assertTrue(cache.state().cleared)
        }
    }

    @Test fun corruptedSourceIsReportedInsteadOfActivated() {
        val directory = temporary.newFolder()
        val cache = DiskFilterSourceCache(directory)
        cache.write(CachedFilterSource("source", FilterListFormat.HOSTS, "cdn.example", 123))
        directory.listFiles()!!.single { it.name.matches(Regex("[a-f0-9]{64}\\.json")) }.writeText("{broken")
        val repo = FilterSourceRepository(cache)
        repo.configure(listOf(FilterSourceSpec("source")))
        assertEquals(0, repo.snapshot.rules.acceptedRules)
        assertEquals(FilterSourceStatus.REJECTED, repo.snapshot.reports.getValue("source").status)
    }
}
