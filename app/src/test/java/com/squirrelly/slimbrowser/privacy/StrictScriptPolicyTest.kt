package com.squirrelly.slimbrowser.privacy

import org.junit.Assert.*
import org.junit.Test

class StrictScriptPolicyTest {
    private val site = SiteKey.fromUrl("https://publisher.example")!!
    private val page = BrowserPageContext("tab", site.origin)
    private val host = ResourceHost.from("cdn.example")!!
    private val key = ResourcePermissionKey(host, ControlledContent.SCRIPT)

    @Test fun defaultDenyNeverTrustsSelfInlineEvalWorkersOrWildcardSubdomains() {
        val snapshot = ContentPolicySnapshot(GlobalContentPolicy(noScriptEnabledByDefault = true))
        val plan = StrictScriptPolicy.propose(snapshot, page)
        assertEquals("script-src 'none'; script-src-attr 'none'; worker-src 'none'; object-src 'none'; base-uri 'none'", plan.csp)
        assertTrue(plan.hosts.isEmpty())
        assertFalse(BrowserNoScriptPolicy.javaScriptEnabled(snapshot, page))
    }
    @Test fun hostAllowancesUseResolvedPrecedenceWithoutEnablingLivePageScripts() {
        val global = GlobalContentPolicy(noScriptEnabledByDefault = true)
        val saved = mapOf(site to SiteContentPolicy(resourceOverrides = mapOf(key to ContentPermission.ALLOW)))
        val snapshot = ContentPolicySnapshot(global, saved)
        val plan = StrictScriptPolicy.propose(snapshot, page)
        val csp = requireNotNull(plan.csp)
        assertEquals(setOf(host), plan.hosts)
        assertTrue(csp.contains("http://cdn.example:* https://cdn.example:*"))
        assertFalse(csp.contains("*.cdn.example"))
        assertFalse(BrowserNoScriptPolicy.javaScriptEnabled(snapshot, page))
        val temporary = mapOf(TemporaryPolicyKey("tab", site) to SiteContentPolicy(contentOverrides = mapOf(ControlledContent.SCRIPT to ContentPermission.BLOCK)))
        assertTrue(StrictScriptPolicy.propose(ContentPolicySnapshot(global, saved, temporary), page).hosts.isEmpty())
        assertEquals(setOf(host), StrictScriptPolicy.propose(ContentPolicySnapshot(global, saved, temporary), page.copy(tabId = "other")).hosts)
    }
    @Test fun permissiveDisabledNonHttpAndIpPlansAreUnavailable() {
        assertNull(StrictScriptPolicy.propose(ContentPolicySnapshot(), page).csp)
        assertNull(StrictScriptPolicy.propose(ContentPolicySnapshot(GlobalContentPolicy(noScriptEnabledByDefault = true,
            contentDefaults = mapOf(ControlledContent.SCRIPT to ContentPermission.ALLOW))), page).csp)
        val snapshot = ContentPolicySnapshot(GlobalContentPolicy(noScriptEnabledByDefault = true))
        assertNull(StrictScriptPolicy.propose(snapshot, page.copy(url = "about:blank")).csp)
        val ip = ResourcePermissionKey(ResourceHost.from("127.0.0.1")!!, ControlledContent.SCRIPT)
        assertNull(StrictScriptPolicy.propose(ContentPolicySnapshot(snapshot.global, mapOf(site to SiteContentPolicy(resourceOverrides = mapOf(ip to ContentPermission.ALLOW)))), page).csp)
    }
    @Test fun hostBudgetFailsExplicitlyInsteadOfTruncatingOrRelaxingThePlan() {
        val hosts = (0..256).associate { ResourcePermissionKey(ResourceHost.from("cdn$it.example")!!, ControlledContent.SCRIPT) to ContentPermission.ALLOW }
        val plan = StrictScriptPolicy.propose(ContentPolicySnapshot(GlobalContentPolicy(noScriptEnabledByDefault = true),
            mapOf(site to SiteContentPolicy(resourceOverrides = hosts))), page)
        assertNull(plan.csp); assertNotNull(plan.unavailable)
    }
    @Test fun headerBudgetIsEnforcedEvenBelowTheHostCountLimit() {
        val hosts = (0 until 200).associate {
            ResourcePermissionKey(ResourceHost.from("cdn$it.${"a".repeat(63)}.${"b".repeat(63)}.${"c".repeat(63)}")!!, ControlledContent.SCRIPT) to ContentPermission.ALLOW
        }
        val plan = StrictScriptPolicy.propose(ContentPolicySnapshot(GlobalContentPolicy(noScriptEnabledByDefault = true),
            mapOf(site to SiteContentPolicy(resourceOverrides = hosts))), page)
        assertNull(plan.csp); assertTrue(plan.unavailable!!.contains("budget"))
    }
    @Test fun deliveryGateDoesNotMistakeExistingDohForCompleteCspDelivery() {
        for (path in listOf(CspDeliveryPath.NATIVE_WEBVIEW, CspDeliveryPath.EXISTING_DOH_PROXY))
            assertFalse(CspDelivery.check(path, "GET", 200, page.url!!, page.url!!, true).available)
        fun delivery(method: String = "GET", status: Int = 200, target: String = page.url!!, controlled: Boolean = true, cached: Boolean = false) =
            CspDelivery.check(CspDeliveryPath.CONTROLLED_RESPONSE, method, status, page.url!!, target, controlled, cached).available
        assertTrue(delivery())
        assertFalse(delivery(method = "POST"))
        assertFalse(delivery(status = 302))
        assertFalse(delivery(target = "https://other.example"))
        assertFalse(delivery(controlled = false))
        assertFalse(delivery(cached = true))
        assertFalse(CspDelivery.check(CspDeliveryPath.CONTROLLED_RESPONSE, "GET", 200, page.url!!, page.url!!, true, redirectsObserved = true).available)
    }
}
