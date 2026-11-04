package com.squirrelly.slimbrowser.privacy

import org.junit.Assert.*
import org.junit.Test

class ContentPolicyResolverTest {
    private val site = SiteKey.fromUrl("https://publisher.example/watch")!!
    private val otherSite = SiteKey.fromUrl("https://other.example")!!
    private val host = ResourceHost.from("cdn.example")!!
    private val script = ResourcePermissionKey(host, ControlledContent.SCRIPT)
    private val global = GlobalContentPolicy(noScriptEnabledByDefault = true)

    @Test fun contentPrecedenceAndSourceAreExplicit() {
        val saved = SiteContentPolicy(contentOverrides = mapOf(ControlledContent.SCRIPT to ContentPermission.ALLOW),
            resourceOverrides = mapOf(script to ContentPermission.BLOCK))
        val temp = SiteContentPolicy(contentOverrides = mapOf(ControlledContent.SCRIPT to ContentPermission.ALLOW),
            resourceOverrides = mapOf(script to ContentPermission.BLOCK))
        val scenarios = listOf(
            Triple(saved, temp, ContentPermission.BLOCK to PolicySource.TEMPORARY),
            Triple(saved, temp.copy(resourceOverrides = emptyMap()), ContentPermission.ALLOW to PolicySource.TEMPORARY),
            Triple(saved, SiteContentPolicy(), ContentPermission.BLOCK to PolicySource.SITE),
            Triple(saved.copy(resourceOverrides = emptyMap()), SiteContentPolicy(), ContentPermission.ALLOW to PolicySource.SITE),
            Triple(SiteContentPolicy(), SiteContentPolicy(), ContentPermission.BLOCK to PolicySource.GLOBAL)
        )
        for ((s, t, expected) in scenarios) {
            val snapshot = ContentPolicySnapshot(global, mapOf(site to s), mapOf(TemporaryPolicyKey("tab", site) to t))
            val decision = ContentPolicyResolver.content(snapshot, site, "tab", host, ControlledContent.SCRIPT)
            assertEquals(expected.first, decision.permission)
            assertEquals(expected.second, decision.source)
        }
    }

    @Test fun resourceExceptionsDoNotLeakAcrossSitesTypesOrHosts() {
        val snapshot = ContentPolicySnapshot(global, mapOf(site to SiteContentPolicy(resourceOverrides = mapOf(script to ContentPermission.ALLOW))))
        assertEquals(ContentPermission.ALLOW, content(snapshot, site, host).permission)
        assertEquals(ContentPermission.BLOCK, content(snapshot, otherSite, host).permission)
        assertEquals(ContentPermission.BLOCK, content(snapshot, site, ResourceHost.from("sub.cdn.example")!!).permission)
        assertEquals(ContentPermission.ALLOW, ContentPolicyResolver.content(snapshot, site, "tab", host, ControlledContent.FONT).permission)
    }

    @Test fun disabledNoScriptBypassesContentOverridesButDoesNotEraseThem() {
        val policy = SiteContentPolicy(noScriptMode = SiteMode.DISABLE, contentOverrides = mapOf(ControlledContent.SCRIPT to ContentPermission.BLOCK))
        val snapshot = ContentPolicySnapshot(global, mapOf(site to policy))
        assertEquals(ContentDecisionReason.ENGINE_DISABLED, content(snapshot, site, host).reason)
        assertEquals(ContentPermission.ALLOW, content(snapshot, site, host).permission)
        assertEquals(policy, snapshot.sites[site])
        assertTrue(ContentPolicyResolver.shouldEvaluateAdBlock(snapshot, site, "tab", host))
    }

    @Test fun adBlockExceptionsDoNotGrantScriptTrust_andScriptAllowDoesNotBypassAdBlock() {
        val adException = ContentPolicySnapshot(global, mapOf(site to SiteContentPolicy(adBlockExceptions = setOf(host))))
        assertFalse(ContentPolicyResolver.shouldEvaluateAdBlock(adException, site, "tab", host))
        assertEquals(ContentPermission.BLOCK, content(adException, site, host).permission)
        assertTrue(ContentPolicyResolver.shouldEvaluateAdBlock(adException, otherSite, "tab", host))
        val scriptAllow = ContentPolicySnapshot(global, mapOf(site to SiteContentPolicy(resourceOverrides = mapOf(script to ContentPermission.ALLOW))))
        assertEquals(ContentPermission.ALLOW, content(scriptAllow, site, host).permission)
        assertTrue(ContentPolicyResolver.shouldEvaluateAdBlock(scriptAllow, site, "tab", host))
    }

    @Test fun unknownContentIsAllowedAndLabelled_andGlobalDefaultsAreExplicit() {
        val snapshot = ContentPolicySnapshot(global)
        val unknown = ContentPolicyResolver.content(snapshot, site, "tab", host, null)
        assertEquals(ContentPermission.ALLOW, unknown.permission)
        assertEquals(ContentDecisionReason.UNCONTROLLED_TYPE, unknown.reason)
        assertEquals(ContentPermission.BLOCK, global.permission(ControlledContent.SCRIPT))
        for (type in ControlledContent.values().filter { it != ControlledContent.SCRIPT }) assertEquals(ContentPermission.ALLOW, global.permission(type))
    }

    @Test fun unsupportedSiteAndMissingTabCannotAcquireTemporaryTrust() {
        val snapshot = ContentPolicySnapshot(global, temporary = mapOf(TemporaryPolicyKey("tab", site) to
            SiteContentPolicy(noScriptMode = SiteMode.DISABLE)))
        assertTrue(ContentPolicyResolver.mode(snapshot, null, "tab", BlockingEngine.NOSCRIPT).enabled)
        assertTrue(ContentPolicyResolver.mode(snapshot, site, null, BlockingEngine.NOSCRIPT).enabled)
        assertTrue(ContentPolicyResolver.mode(snapshot, site, "", BlockingEngine.NOSCRIPT).enabled)
    }

    private fun content(snapshot: ContentPolicySnapshot, site: SiteKey, host: ResourceHost) =
        ContentPolicyResolver.content(snapshot, site, "tab", host, ControlledContent.SCRIPT)
}
