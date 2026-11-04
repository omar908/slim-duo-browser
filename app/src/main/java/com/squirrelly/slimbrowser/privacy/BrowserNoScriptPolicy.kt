package com.squirrelly.slimbrowser.privacy

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** First live NoScript slice: whole-WebView script permission, not per-frame isolation. */
object BrowserNoScriptPolicy {
    fun controlled(type: FilterResourceType): ControlledContent? = when (type) {
        FilterResourceType.SCRIPT -> ControlledContent.SCRIPT
        FilterResourceType.FRAME -> ControlledContent.FRAME
        FilterResourceType.FONT -> ControlledContent.FONT
        FilterResourceType.MEDIA -> ControlledContent.MEDIA
        else -> null
    }

    fun request(snapshot: ContentPolicySnapshot, page: BrowserPageContext, url: String,
                type: FilterResourceType, mainFrame: Boolean): ContentPolicyDecision =
        ContentPolicyResolver.content(snapshot, page.url?.let { SiteKey.fromUrl(it) }, page.tabId,
            url.toHttpUrlOrNull()?.host?.let { ResourceHost.from(it) },
            if (mainFrame) null else controlled(type))
    fun scripts(snapshot: ContentPolicySnapshot, page: BrowserPageContext): ContentPolicyDecision =
        ContentPolicyResolver.content(snapshot, page.url?.let { SiteKey.fromUrl(it) }, page.tabId,
            null, ControlledContent.SCRIPT)

    fun javaScriptEnabled(snapshot: ContentPolicySnapshot, page: BrowserPageContext): Boolean =
        scripts(snapshot, page).permission == ContentPermission.ALLOW

    fun requiresReload(before: ContentPolicySnapshot, after: ContentPolicySnapshot, page: BrowserPageContext): Boolean {
        val site = page.url?.let { SiteKey.fromUrl(it) }
        fun key(snapshot: ContentPolicySnapshot): List<Any?> {
            val mode = ContentPolicyResolver.mode(snapshot, site, page.tabId, BlockingEngine.NOSCRIPT).enabled
            if (!mode) return listOf(false)
            val temporary = if (site != null && !page.tabId.isNullOrBlank()) snapshot.temporary[TemporaryPolicyKey(page.tabId!!, site)] else null
            return listOf(true, ControlledContent.values().map {
                ContentPolicyResolver.content(snapshot, site, page.tabId, null, it).permission
            }, snapshot.sites[site]?.resourceOverrides.orEmpty(), temporary?.resourceOverrides.orEmpty())
        }
        return key(before) != key(after)
    }
}
