package com.squirrelly.slimbrowser.privacy

import org.junit.Assert.*
import org.junit.Test

class BrowserAdBlockPolicyTest {
    private val site = SiteKey.fromUrl("https://publisher.example")!!
    private val page = BrowserPageContext("tab", "https://publisher.example/watch")
    private val player = "https://player.example/manifest.m3u8"

    @Test fun disabledSiteSkipsHostBlockingForItsThirdPartyPlayer() {
        val state = ContentPolicySnapshot(sites = mapOf(site to SiteContentPolicy(adBlockMode = SiteMode.DISABLE)))
        val result = BrowserAdBlockPolicy.evaluate(state, page, player, false) { error("Disabled site must bypass matcher") }
        assertFalse(result.blocked)
        assertEquals(AdBlockRequestReason.DISABLED, result.reason)
    }
    @Test fun siteCanEnableBlockingWithGlobalDefaultOff() {
        val state = ContentPolicySnapshot(GlobalContentPolicy(false), mapOf(site to SiteContentPolicy(adBlockMode = SiteMode.ENABLE)))
        assertTrue(BrowserAdBlockPolicy.evaluate(state, page, player, false) { true }.blocked)
    }
    @Test fun firstPartyExemptionAppliesBeforeAnyProxy_andMainFrameUsesItsOwnOrigin() {
        val state = ContentPolicySnapshot()
        assertFalse(BrowserAdBlockPolicy.evaluate(state, page, "https://publisher.example/player.js", false) { error("First-party compatibility") }.blocked)
        assertFalse(BrowserAdBlockPolicy.evaluate(state, page, "https://sub.publisher.example/player.js", false) { error("First-party compatibility") }.blocked)
        assertFalse(BrowserAdBlockPolicy.evaluate(state, page, "https://new-site.example/", true) { error("Main document compatibility") }.blocked)
        assertTrue(BrowserAdBlockPolicy.evaluate(state, page, "https://notpublisher.example/player.js", false) { true }.blocked)
    }
    @Test fun temporaryDisableIsTabAndOriginScoped() {
        val state = ContentPolicySnapshot(temporary = mapOf(TemporaryPolicyKey("tab", site) to SiteContentPolicy(adBlockMode = SiteMode.DISABLE)))
        assertFalse(BrowserAdBlockPolicy.evaluate(state, page, player, false) { true }.blocked)
        assertTrue(BrowserAdBlockPolicy.evaluate(state, page.copy(tabId = "other"), player, false) { true }.blocked)
        assertTrue(BrowserAdBlockPolicy.evaluate(state, page.copy(url = "https://other.example"), player, false) { true }.blocked)
    }
    @Test fun explicitResourceExceptionIsHonoredWithoutCallingMatcher() {
        val state = ContentPolicySnapshot(sites = mapOf(site to SiteContentPolicy(adBlockExceptions = setOf(ResourceHost.from("player.example")!!))))
        val result = BrowserAdBlockPolicy.evaluate(state, page, player, false) { error("Explicit exception") }
        assertEquals(AdBlockRequestReason.SITE_EXCEPTION, result.reason)
    }
    @Test fun unsupportedUrlsNeverEnterTheNetworkMatcher() {
        assertEquals(AdBlockRequestReason.UNSUPPORTED_URL,
            BrowserAdBlockPolicy.evaluate(ContentPolicySnapshot(), page, "blob:https://publisher.example/id", false) { error("No host") }.reason)
    }
    @Test fun firstPartyCanUseScopedRulesWithoutReintroducingBroadHostOrDocumentBlocks() {
        val state = ContentPolicySnapshot()
        val resource = "https://publisher.example/ads/banner.js"
        assertTrue(BrowserAdBlockPolicy.evaluateScoped(state, page, resource, false, { true }) {
            error("First-party matching must not use broad HOSTS callback")
        }.blocked)
        assertFalse(BrowserAdBlockPolicy.evaluateScoped(state, page, resource, true, { error("Main document compatibility") }) {
            error("Main document compatibility")
        }.blocked)
        val off = ContentPolicySnapshot(sites = mapOf(site to SiteContentPolicy(adBlockMode = SiteMode.DISABLE)))
        assertEquals(AdBlockRequestReason.DISABLED,
            BrowserAdBlockPolicy.evaluateScoped(off, page, resource, false, { error("Site Off") }) { error("Site Off") }.reason)
    }
    @Test fun reloadIsNeededOnlyWhenTheCurrentSitesEffectiveAdPolicyChanges() {
        val initial = ContentPolicySnapshot()
        val unrelated = ContentPolicySnapshot(sites = mapOf(SiteKey.fromUrl("https://other.example")!! to SiteContentPolicy(adBlockMode = SiteMode.DISABLE)))
        assertFalse(BrowserAdBlockPolicy.requiresReload(initial, unrelated, page))
        val changed = ContentPolicySnapshot(sites = mapOf(site to SiteContentPolicy(adBlockMode = SiteMode.DISABLE)))
        assertTrue(BrowserAdBlockPolicy.requiresReload(initial, changed, page))
        val inherited = ContentPolicySnapshot(GlobalContentPolicy(false))
        assertTrue(BrowserAdBlockPolicy.requiresReload(initial, inherited, page))
        assertFalse(BrowserAdBlockPolicy.requiresReload(changed, ContentPolicySnapshot(GlobalContentPolicy(false), changed.sites), page))
    }
}
