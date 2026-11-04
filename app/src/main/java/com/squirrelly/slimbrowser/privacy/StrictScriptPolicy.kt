package com.squirrelly.slimbrowser.privacy

/** Research plan only. Existing resource allowances are NOT promoted to live execution trust. */
data class StrictScriptPlan(val csp: String?, val hosts: Set<ResourceHost>, val unavailable: String?)

object StrictScriptPolicy {
    private val dnsHost = Regex("[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?(?:\\.[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?)*")
    fun propose(snapshot: ContentPolicySnapshot, page: BrowserPageContext): StrictScriptPlan {
        val site = page.url?.let { SiteKey.fromUrl(it) }
            ?: return unavailable("An HTTP(S) page origin is required")
        if (!ContentPolicyResolver.mode(snapshot, site, page.tabId, BlockingEngine.NOSCRIPT).enabled)
            return unavailable("NoScript is disabled for this site")
        if (BrowserNoScriptPolicy.scripts(snapshot, page).permission != ContentPermission.BLOCK)
            return unavailable("Strict execution requires a default-deny script policy")
        val temporary = page.tabId?.takeIf { it.isNotBlank() }?.let { snapshot.temporary[TemporaryPolicyKey(it, site)] }
        val candidates = snapshot.sites[site]?.resourceOverrides.orEmpty().keys + temporary?.resourceOverrides.orEmpty().keys
        val hosts = candidates.filter { it.content == ControlledContent.SCRIPT }.map { it.host }.toSet().filter {
            ContentPolicyResolver.content(snapshot, site, page.tabId, it, ControlledContent.SCRIPT).permission == ContentPermission.ALLOW
        }.sortedBy { it.value }
        if (hosts.size > 256) return unavailable("Too many trusted script hosts for the bounded CSP plan")
        if (hosts.any { it.value.length > 253 || !dnsHost.matches(it.value) })
            return unavailable("Only canonical DNS names are supported by the CSP prototype")
        // CSP IP literal matching is not portable enough for this initial DNS-host prototype.
        if (hosts.any { ':' in it.value || it.value.all { c -> c.isDigit() || c == '.' } })
            return unavailable("IP literal script hosts are not supported by the CSP prototype")
        val sources = hosts.flatMap { listOf("http://${it.value}:*", "https://${it.value}:*") }.joinToString(" ")
        val csp = "script-src ${sources.ifEmpty { "'none'" }}; script-src-attr 'none'; worker-src 'none'; object-src 'none'; base-uri 'none'"
        if (csp.length > 32_768) return unavailable("Compiled CSP exceeds the header budget")
        return StrictScriptPlan(csp, hosts.toSet(), null)
    }
    private fun unavailable(reason: String) = StrictScriptPlan(null, emptySet(), reason)
}

enum class CspDeliveryPath { NATIVE_WEBVIEW, EXISTING_DOH_PROXY, CONTROLLED_RESPONSE }
data class CspDeliveryCheck(val available: Boolean, val reason: String)

/** Capability gate, not a fallback that silently runs scripts unprotected. */
object CspDelivery {
    fun check(path: CspDeliveryPath, method: String, status: Int, originalUrl: String,
              finalUrl: String, controlledDocument: Boolean, workerOrCached: Boolean = false,
              redirectsObserved: Boolean = false): CspDeliveryCheck {
        if (path != CspDeliveryPath.CONTROLLED_RESPONSE)
            return CspDeliveryCheck(false, "Arbitrary browsing documents do not have a verified CSP delivery path")
        if (!controlledDocument || workerOrCached) return CspDeliveryCheck(false, "Document delivery is not fully controlled")
        if (method != "GET") return CspDeliveryCheck(false, "Request bodies and non-GET delivery are not supported")
        if (status !in 200..299 || originalUrl != finalUrl || redirectsObserved) return CspDeliveryCheck(false, "Redirect/status delivery is not supported")
        if (SiteKey.fromUrl(originalUrl) == null) return CspDeliveryCheck(false, "An HTTP(S) response is required")
        return CspDeliveryCheck(true, "Controlled response only; not a general browsing guarantee")
    }
}
