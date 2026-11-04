package com.squirrelly.slimbrowser.privacy

import org.junit.Assert.*
import org.junit.Test

class BrowserNoScriptPolicyTest {
    private val site = SiteKey.fromUrl("https://publisher.example")!!
    private val page = BrowserPageContext("tab", "https://publisher.example/watch")

    @Test fun defaultsRemainCompatibleAndEnginesAreIndependent() {
        for (adBlock in listOf(false, true)) for (noScript in listOf(false, true)) {
            val snapshot = ContentPolicySnapshot(GlobalContentPolicy(adBlockEnabledByDefault = adBlock, noScriptEnabledByDefault = noScript))
            assertEquals(!noScript, BrowserNoScriptPolicy.javaScriptEnabled(snapshot, page))
            assertEquals(adBlock, ContentPolicyResolver.mode(snapshot, site, "tab", BlockingEngine.ADBLOCK).enabled)
        }
    }

    @Test fun savedAndTemporaryModesOverrideGlobalOnlyForTheirOriginAndTab() {
        val snapshot = ContentPolicySnapshot(GlobalContentPolicy(noScriptEnabledByDefault = true),
            mapOf(site to SiteContentPolicy(noScriptMode = SiteMode.DISABLE)),
            mapOf(TemporaryPolicyKey("tab", site) to SiteContentPolicy(noScriptMode = SiteMode.ENABLE)))
        assertFalse(BrowserNoScriptPolicy.javaScriptEnabled(snapshot, page))
        assertTrue(BrowserNoScriptPolicy.javaScriptEnabled(snapshot, page.copy(tabId = "other")))
        assertFalse(BrowserNoScriptPolicy.javaScriptEnabled(snapshot, page.copy(url = "http://publisher.example")))
        assertFalse(BrowserNoScriptPolicy.javaScriptEnabled(snapshot, page.copy(url = "https://other.example")))
    }

    @Test fun perHostScriptTrustCannotEnableWholePageJavaScript() {
        val snapshot = ContentPolicySnapshot(GlobalContentPolicy(noScriptEnabledByDefault = true), mapOf(site to SiteContentPolicy(
            resourceOverrides = mapOf(ResourcePermissionKey(ResourceHost.from("publisher.example")!!, ControlledContent.SCRIPT) to ContentPermission.ALLOW))))
        assertFalse(BrowserNoScriptPolicy.javaScriptEnabled(snapshot, page))
    }

    @Test fun contentPrecedenceAndEffectiveReloadWorkWithoutChangingAdBlock() {
        val before = ContentPolicySnapshot(GlobalContentPolicy(noScriptEnabledByDefault = true))
        val after = ContentPolicySnapshot(before.global, mapOf(site to SiteContentPolicy(contentOverrides = mapOf(ControlledContent.SCRIPT to ContentPermission.ALLOW))))
        assertTrue(BrowserNoScriptPolicy.requiresReload(before, after, page))
        assertFalse(BrowserAdBlockPolicy.requiresReload(before, after, page))
        val same = ContentPolicySnapshot(before.global, mapOf(site to SiteContentPolicy(noScriptMode = SiteMode.ENABLE)))
        assertFalse(BrowserNoScriptPolicy.requiresReload(before, same, page))
    }

    @Test fun requestControlsRespectHostTypeAndOriginAndNeverBlockMainOrUnknownAsFrames() {
        val host = ResourceHost.from("cdn.example")!!
        val snapshot = ContentPolicySnapshot(GlobalContentPolicy(noScriptEnabledByDefault = true,
            contentDefaults = mapOf(ControlledContent.FRAME to ContentPermission.BLOCK, ControlledContent.MEDIA to ContentPermission.BLOCK)),
            mapOf(site to SiteContentPolicy(resourceOverrides = mapOf(ResourcePermissionKey(host, ControlledContent.MEDIA) to ContentPermission.ALLOW))))
        fun permission(url: String, type: FilterResourceType, context: BrowserPageContext = page, main: Boolean = false) =
            BrowserNoScriptPolicy.request(snapshot, context, url, type, main).permission
        assertEquals(ContentPermission.ALLOW, permission("https://cdn.example/movie.mp4", FilterResourceType.MEDIA))
        assertEquals(ContentPermission.BLOCK, permission("https://sub.cdn.example/movie.mp4", FilterResourceType.MEDIA))
        assertEquals(ContentPermission.BLOCK, permission("https://cdn.example/movie.mp4", FilterResourceType.MEDIA, page.copy(url = "https://other.example")))
        assertEquals(ContentPermission.BLOCK, permission("https://cdn.example/frame", FilterResourceType.FRAME))
        assertEquals(ContentPermission.ALLOW, permission("https://cdn.example/page", FilterResourceType.DOCUMENT, main = true))
        assertEquals(ContentPermission.ALLOW, permission("https://cdn.example/unknown", FilterResourceType.UNKNOWN))
        assertTrue(BrowserNoScriptPolicy.requiresReload(ContentPolicySnapshot(), snapshot, page))
    }
}
