package com.squirrelly.slimbrowser.privacy

import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class ContentPolicyStoreTest {
    private class MemoryPersistence : ContentPolicyPersistence {
        var saved = ContentPolicySnapshot()
        var saves = 0
        var fail = false
        override fun load() = saved
        override fun save(snapshot: ContentPolicySnapshot) {
            if (fail) error("Storage unavailable")
            assertTrue(snapshot.temporary.isEmpty())
            saved = snapshot
            saves++
        }
    }
    private val site = SiteKey.fromUrl("https://publisher.example")!!
    private val other = SiteKey.fromUrl("https://other.example")!!
    private val host = ResourceHost.from("cdn.example")!!

    @Test fun temporaryChoicesSurviveReloadNavigationAndReturnButNotTabCloseOrRestart() {
        val disk = MemoryPersistence()
        val store = ContentPolicyStore(disk)
        store.setTemporaryMode("tab1", site, BlockingEngine.NOSCRIPT, SiteMode.ENABLE)
        repeat(3) {
            assertTrue(ContentPolicyResolver.mode(store.snapshot, site, "tab1", BlockingEngine.NOSCRIPT).enabled)
            assertFalse(ContentPolicyResolver.mode(store.snapshot, other, "tab1", BlockingEngine.NOSCRIPT).enabled)
            assertFalse(ContentPolicyResolver.mode(store.snapshot, site, "tab2", BlockingEngine.NOSCRIPT).enabled)
        }
        assertEquals(0, disk.saves)
        store.setSiteMode(other, BlockingEngine.ADBLOCK, SiteMode.DISABLE)
        assertTrue(ContentPolicyStore(disk).snapshot.temporary.isEmpty())
        store.closeTab("tab2")
        assertEquals(1, store.snapshot.temporary.size)
        store.closeTab("tab1")
        assertTrue(store.snapshot.temporary.isEmpty())
        assertFalse(ContentPolicyResolver.mode(store.snapshot, site, "tab1", BlockingEngine.NOSCRIPT).enabled)
    }

    @Test fun resettingEitherEnginePreservesTheOtherInSavedAndTemporaryPolicy() {
        for (engine in BlockingEngine.values()) {
            val store = ContentPolicyStore(MemoryPersistence())
            val policy = SiteContentPolicy(SiteMode.DISABLE, SiteMode.ENABLE,
                mapOf(ControlledContent.SCRIPT to ContentPermission.ALLOW),
                mapOf(ResourcePermissionKey(host, ControlledContent.FONT) to ContentPermission.BLOCK), setOf(host))
            store.setSite(site, policy)
            store.setSite(other, policy)
            store.setTemporary("tab1", site, policy)
            store.setTemporary("tab2", site, policy)
            store.resetSite(site, engine)
            val expected = policy.reset(engine)
            assertEquals(expected, store.snapshot.sites[site])
            assertEquals(policy, store.snapshot.sites[other])
            assertTrue(store.snapshot.temporary.values.all { it == expected })
        }
    }

    @Test fun temporaryRevocationCanTargetOneEngineOrTheWholeSession() {
        val store = ContentPolicyStore(MemoryPersistence())
        store.setTemporaryMode("tab", site, BlockingEngine.ADBLOCK, SiteMode.DISABLE)
        store.setTemporaryMode("tab", site, BlockingEngine.NOSCRIPT, SiteMode.ENABLE)
        store.clearTemporary(BlockingEngine.ADBLOCK)
        assertTrue(ContentPolicyResolver.mode(store.snapshot, site, "tab", BlockingEngine.ADBLOCK).enabled)
        assertTrue(ContentPolicyResolver.mode(store.snapshot, site, "tab", BlockingEngine.NOSCRIPT).enabled)
        store.clearTemporary()
        assertTrue(store.snapshot.temporary.isEmpty())
    }

    @Test fun incognitoTakesAnIsolatedCopyAndNeverWrites() {
        val disk = MemoryPersistence()
        val regular = ContentPolicyStore(disk)
        regular.setSiteMode(site, BlockingEngine.NOSCRIPT, SiteMode.ENABLE)
        val private = ContentPolicyStore(disk, incognito = true)
        val writes = disk.saves
        private.setGlobal(GlobalContentPolicy(false, true))
        private.setSiteMode(site, BlockingEngine.NOSCRIPT, SiteMode.DISABLE)
        private.resetSite(site, BlockingEngine.ADBLOCK)
        assertEquals(writes, disk.saves)
        assertTrue(ContentPolicyResolver.mode(regular.snapshot, site, null, BlockingEngine.NOSCRIPT).enabled)
        assertFalse(ContentPolicyResolver.mode(private.snapshot, site, null, BlockingEngine.NOSCRIPT).enabled)
        regular.setSiteMode(site, BlockingEngine.NOSCRIPT, SiteMode.DISABLE)
        assertTrue(private.snapshot.global.noScriptEnabledByDefault)
    }

    @Test fun snapshotsDefensivelyCopyNestedMapsAndAreReadOnly() {
        val permissions = mutableMapOf(ControlledContent.SCRIPT to ContentPermission.ALLOW)
        val resources = mutableMapOf(ResourcePermissionKey(host, ControlledContent.SCRIPT) to ContentPermission.ALLOW)
        val exceptions = mutableSetOf(host)
        val sites = mutableMapOf(site to SiteContentPolicy(contentOverrides = permissions, resourceOverrides = resources, adBlockExceptions = exceptions))
        val snapshot = ContentPolicySnapshot(GlobalContentPolicy(contentDefaults = permissions), sites)
        permissions.clear(); resources.clear(); exceptions.clear(); sites.clear()
        assertEquals(ContentPermission.ALLOW, snapshot.global.permission(ControlledContent.SCRIPT))
        assertEquals(1, snapshot.sites[site]!!.resourceOverrides.size)
        assertEquals(setOf(host), snapshot.sites[site]!!.adBlockExceptions)
        try {
            (snapshot.sites[site]!!.contentOverrides as MutableMap).clear()
            fail("Published snapshots must reject mutation")
        } catch (_: UnsupportedOperationException) { }
    }

    @Test fun globalEditsAndNewSnapshotsLeaveRetainedSnapshotsIntact() {
        val store = ContentPolicyStore(MemoryPersistence())
        store.setSiteMode(site, BlockingEngine.NOSCRIPT, SiteMode.DISABLE)
        val before = store.snapshot
        store.setGlobal(GlobalContentPolicy(false, true))
        assertFalse(before.global.noScriptEnabledByDefault)
        assertEquals(SiteMode.DISABLE, store.snapshot.sites[site]!!.noScriptMode)
        assertTrue(before.global.adBlockEnabledByDefault)
    }

    @Test fun failedSavedWriteDoesNotPublishAnUnpersistedChoice() {
        val disk = MemoryPersistence()
        val store = ContentPolicyStore(disk)
        val before = store.snapshot
        disk.fail = true
        try { store.setGlobal(GlobalContentPolicy(false, true)); fail("Expected storage failure") }
        catch (_: IllegalStateException) { }
        assertSame(before, store.snapshot)
    }

    @Test fun concurrentRequestsSeeWholeSnapshotsDuringPublication() {
        val store = ContentPolicyStore(MemoryPersistence())
        fun global(permission: ContentPermission) = GlobalContentPolicy(contentDefaults = ControlledContent.values().associateWith { permission })
        store.setGlobal(global(ContentPermission.ALLOW))
        val pool = Executors.newFixedThreadPool(2)
        try {
            val writer = pool.submit { repeat(200) { store.setGlobal(global(if (it % 2 == 0) ContentPermission.ALLOW else ContentPermission.BLOCK)) } }
            val reader = pool.submit { repeat(1000) {
                val snapshot = store.snapshot
                assertEquals(1, ControlledContent.values().map { snapshot.global.permission(it) }.toSet().size)
            } }
            writer.get(10, TimeUnit.SECONDS)
            reader.get(10, TimeUnit.SECONDS)
        } finally { pool.shutdownNow() }
    }
}
