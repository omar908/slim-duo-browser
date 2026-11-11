package com.squirrelly.slimbrowser.privacy

interface ContentPolicyPersistence {
    fun load(): ContentPolicySnapshot
    /** Only global/saved policies are persisted, never temporary permissions. */
    fun save(snapshot: ContentPolicySnapshot)
}

/**
 * One instance per browser profile/session, shared by that profile's future consumers.
 * Incognito loads a private copy and never writes to persistence. BrowserPrivacy shares it with UI.
 */
class ContentPolicyStore(private val persistence: ContentPolicyPersistence, private val incognito: Boolean = false) {
    @Volatile var snapshot: ContentPolicySnapshot = persistence.load().let { ContentPolicySnapshot(it.global, it.sites) }
        private set

    @Synchronized fun setGlobal(global: GlobalContentPolicy) = publish(ContentPolicySnapshot(global, snapshot.sites, snapshot.temporary), true)

    @Synchronized fun setSite(site: SiteKey, policy: SiteContentPolicy) = publish(
        ContentPolicySnapshot(snapshot.global, snapshot.sites + (site to policy), snapshot.temporary), true)

    @Synchronized fun setSiteMode(site: SiteKey, engine: BlockingEngine, mode: SiteMode) {
        setSite(site, (snapshot.sites[site] ?: SiteContentPolicy()).withMode(engine, mode))
    }

    @Synchronized fun setPlaybackWithoutGestureMode(site: SiteKey, mode: SiteMode) {
        val updated = (snapshot.sites[site] ?: SiteContentPolicy()).copy(playbackWithoutGestureMode = mode)
        val sites = if (updated == SiteContentPolicy()) snapshot.sites - site else snapshot.sites + (site to updated)
        publish(ContentPolicySnapshot(snapshot.global, sites, snapshot.temporary), true)
    }

    @Synchronized fun setTemporary(tabId: String, site: SiteKey, policy: SiteContentPolicy) = publish(
        ContentPolicySnapshot(snapshot.global, snapshot.sites, snapshot.temporary + (TemporaryPolicyKey(tabId, site) to policy)), false)

    @Synchronized fun setTemporaryMode(tabId: String, site: SiteKey, engine: BlockingEngine, mode: SiteMode) {
        val key = TemporaryPolicyKey(tabId, site)
        setTemporary(tabId, site, (snapshot.temporary[key] ?: SiteContentPolicy()).withMode(engine, mode))
    }

    @Synchronized fun setContent(site: SiteKey, tabId: String?, type: ControlledContent,
                                 permission: ContentPermission?, temporary: Boolean, host: ResourceHost? = null) {
        val old = if (temporary) snapshot.temporary[TemporaryPolicyKey(requireNotNull(tabId), site)]
            else snapshot.sites[site]
        val policy = old ?: SiteContentPolicy()
        val updated = if (host == null) policy.copy(contentOverrides = policy.contentOverrides.toMutableMap().apply {
            if (permission == null) remove(type) else put(type, permission)
        }) else policy.copy(resourceOverrides = policy.resourceOverrides.toMutableMap().apply {
            val key = ResourcePermissionKey(host, type)
            if (permission == null) remove(key) else put(key, permission)
        })
        if (temporary) setTemporary(requireNotNull(tabId), site, updated) else setSite(site, updated)
    }

    /** Reset one engine for this origin in saved policy and across all currently open tabs. */
    @Synchronized fun resetSite(site: SiteKey, engine: BlockingEngine) {
        val sites = snapshot.sites.toMutableMap()
        sites[site]?.let { policy ->
            val reset = policy.reset(engine)
            if (reset == SiteContentPolicy()) sites.remove(site) else sites[site] = reset
        }
        val temporary = snapshot.temporary.mapValues { (key, policy) -> if (key.site == site) policy.reset(engine) else policy }
            .filterValues { it != SiteContentPolicy() }
        publish(ContentPolicySnapshot(snapshot.global, sites, temporary), true)
    }

    @Synchronized fun closeTab(tabId: String) = publish(ContentPolicySnapshot(snapshot.global, snapshot.sites,
        snapshot.temporary.filterKeys { it.tabId != tabId }), false)

    /** End a session or explicitly revoke all temporary permissions (optionally one engine). */
    @Synchronized fun clearTemporary(engine: BlockingEngine? = null) {
        val temporary = if (engine == null) emptyMap() else snapshot.temporary
            .mapValues { it.value.reset(engine) }.filterValues { it != SiteContentPolicy() }
        publish(ContentPolicySnapshot(snapshot.global, snapshot.sites, temporary), false)
    }

    private fun publish(next: ContentPolicySnapshot, persist: Boolean) {
        // A persistence failure must not publish a supposedly saved policy.
        if (persist && !incognito) persistence.save(ContentPolicySnapshot(next.global, next.sites))
        snapshot = next
    }
}
