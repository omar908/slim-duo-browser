package com.squirrelly.slimbrowser.privacy

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

@RunWith(Parameterized::class)
class ContentPolicyMatrixTest(
    private val globalAdBlock: Boolean,
    private val globalNoScript: Boolean,
    private val adBlockMode: SiteMode,
    private val noScriptMode: SiteMode
) {
    private val site = SiteKey.fromUrl("https://publisher.example/watch")!!
    private val host = ResourceHost.from("player.example")!!
    private val saved = SiteContentPolicy(adBlockMode, noScriptMode)
    private val snapshot = ContentPolicySnapshot(GlobalContentPolicy(globalAdBlock, globalNoScript), mapOf(site to saved))

    @Test fun engineModesResolveIndependently() {
        for (engine in BlockingEngine.values()) {
            val siteMode = saved.mode(engine)
            val global = if (engine == BlockingEngine.ADBLOCK) globalAdBlock else globalNoScript
            val result = ContentPolicyResolver.mode(snapshot, site, "tab", engine)
            assertEquals(expected(global, siteMode), result.enabled)
            assertEquals(if (siteMode == SiteMode.INHERIT) PolicySource.GLOBAL else PolicySource.SITE, result.source)
        }
        assertEquals(expected(globalAdBlock, adBlockMode), ContentPolicyResolver.shouldEvaluateAdBlock(snapshot, site, "tab", host))
        val scripts = ContentPolicyResolver.content(snapshot, site, "tab", host, ControlledContent.SCRIPT)
        assertEquals(if (expected(globalNoScript, noScriptMode)) ContentPermission.BLOCK else ContentPermission.ALLOW, scripts.permission)
    }

    @Test fun globalEditsOnlyAffectInheritingSites() {
        val changed = ContentPolicySnapshot(GlobalContentPolicy(!globalAdBlock, !globalNoScript), snapshot.sites)
        assertEquals(expected(!globalAdBlock, adBlockMode), ContentPolicyResolver.mode(changed, site, "tab", BlockingEngine.ADBLOCK).enabled)
        assertEquals(expected(!globalNoScript, noScriptMode), ContentPolicyResolver.mode(changed, site, "tab", BlockingEngine.NOSCRIPT).enabled)
        assertEquals(saved, changed.sites[site])
    }

    @Test fun temporaryOverridesCanEnableOrDisableEitherEngineWithoutAffectingTheOther() {
        for (engine in BlockingEngine.values()) for (temporaryMode in SiteMode.values()) {
            val temporary = SiteContentPolicy().withMode(engine, temporaryMode)
            val changed = ContentPolicySnapshot(snapshot.global, snapshot.sites,
                mapOf(TemporaryPolicyKey("tab", site) to temporary))
            val result = ContentPolicyResolver.mode(changed, site, "tab", engine)
            val base = ContentPolicyResolver.mode(snapshot, site, "tab", engine)
            assertEquals(if (temporaryMode == SiteMode.INHERIT) base.enabled else temporaryMode == SiteMode.ENABLE, result.enabled)
            assertEquals(if (temporaryMode == SiteMode.INHERIT) base.source else PolicySource.TEMPORARY, result.source)
            val other = BlockingEngine.values().first { it != engine }
            assertEquals(ContentPolicyResolver.mode(snapshot, site, "tab", other), ContentPolicyResolver.mode(changed, site, "tab", other))
            assertEquals(base, ContentPolicyResolver.mode(changed, site, "other-tab", engine))
        }
    }

    private fun expected(global: Boolean, mode: SiteMode) = when (mode) {
        SiteMode.INHERIT -> global
        SiteMode.ENABLE -> true
        SiteMode.DISABLE -> false
    }

    companion object {
        @JvmStatic @Parameterized.Parameters(name = "globalAd={0}, globalNS={1}, siteAd={2}, siteNS={3}")
        fun combinations(): List<Array<Any>> = listOf(false, true).flatMap { ad ->
            listOf(false, true).flatMap { ns -> SiteMode.values().flatMap { a ->
                SiteMode.values().map { n -> arrayOf<Any>(ad, ns, a, n) }
            } }
        }
    }
}
