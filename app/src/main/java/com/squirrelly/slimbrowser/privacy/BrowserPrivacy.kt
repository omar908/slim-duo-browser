package com.squirrelly.slimbrowser.privacy

import android.content.Context
import android.content.SharedPreferences
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData

/** Shared by browser and Settings in one process; regular and private profiles never share mutable state. */
object BrowserPrivacy {
    const val POLICY_PREFS_NAME = "browser_content_policies"
    private var regular: PrivacyProfile? = null
    private var privateProfile: PrivacyProfile? = null

    @Synchronized fun profile(context: Context, incognito: Boolean): PrivacyProfile {
        val prefs = context.applicationContext.getSharedPreferences("slimbrowser_prefs", Context.MODE_PRIVATE)
        val policyPrefs = context.applicationContext.getSharedPreferences(POLICY_PREFS_NAME, Context.MODE_PRIVATE)
        val hidePrefs = context.applicationContext.getSharedPreferences("saved_main_page_hides", Context.MODE_PRIVATE)
        if (incognito) return privateProfile ?: PrivacyProfile(prefs, true, policyPrefs, hidePrefs).also { privateProfile = it }
        return regular ?: PrivacyProfile(prefs, false, policyPrefs, hidePrefs).also { regular = it }
    }

    @Synchronized fun endPrivateSession() {
        privateProfile?.requestTrace?.clear()
        privateProfile?.clearObservations()
        privateProfile?.clearTemporary()
        privateProfile = null
    }
}

/** Main-thread commands; request threads read only [store.snapshot]. */
class PrivacyProfile(
    private val prefs: SharedPreferences,
    val incognito: Boolean,
    private val policyPrefs: SharedPreferences = prefs,
    private val prefsForHides: SharedPreferences = policyPrefs
) {
    private val persistence = PreferencesContentPolicyPersistence(policyPrefs, prefs)
    val store = ContentPolicyStore(persistence, incognito)
    val mainCsp = MainCspSettings(policyPrefs, incognito)
    val savedHides = SavedElementHides(prefsForHides, incognito)
    val adBlockDiagnostics = AdBlockDiagnostics()
    val requestTrace = RequestTrace()
    val observedResources = ObservedResources()
    private val observedState = MutableLiveData(observedResources.snapshot())
    val observations: LiveData<ObservedResourceSnapshot> = observedState
    private val observationHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val observationPending = java.util.concurrent.atomic.AtomicBoolean(false)
    fun beginObservation(page: BrowserPageContext) {
        if (observedResources.begin(page)) observedState.value = observedResources.snapshot()
    }
    fun clearObservations() {
        observationHandler.removeCallbacksAndMessages(null)
        observationPending.set(false)
        observedResources.clear()
        observedState.value = observedResources.snapshot()
    }
    fun recordObservation(page: BrowserPageContext, url: String, classification: FilterRequestClassifier.Classification,
                          adBlock: BrowserAdBlockDecision, noScript: ContentPolicyDecision, rule: AdBlockRuleDecision?) {
        if (!observedResources.record(page, url, classification, adBlock, noScript, rule)) return
        if (observationPending.compareAndSet(false, true)) observationHandler.postDelayed({
            observationPending.set(false)
            observedState.value = observedResources.snapshot()
        }, 500)
    }
    private val mutableState = MutableLiveData(store.snapshot)
    private var reloadRequest: BrowserPageContext? = null
    val state: LiveData<ContentPolicySnapshot> = mutableState
    val adBlockMayBeUsed: Boolean get() = store.snapshot.let { snapshot ->
        snapshot.global.adBlockEnabledByDefault || snapshot.sites.values.any { it.adBlockMode == SiteMode.ENABLE } ||
            snapshot.temporary.values.any { it.adBlockMode == SiteMode.ENABLE }
    }
    private var migrationFailed = false
    val canEdit: Boolean get() = !migrationFailed && persistence.loadStatus in setOf(PolicyLoadStatus.LOADED, PolicyLoadStatus.LEGACY_DEFAULTS)
    var revision = 0L
        private set
    var queueAutomaticNavigations: Boolean = prefs.getBoolean(NAVIGATION_KEY, prefs.getBoolean("enable_ad_block", true))
        private set

    init {
        // Only the regular process writes the authoritative policy file. Legacy settings
        // and list updates also run in the private process and must not clobber this JSON.
        if (!incognito && policyPrefs !== prefs && !policyPrefs.contains(PreferencesContentPolicyPersistence.KEY) &&
            persistence.loadStatus == PolicyLoadStatus.LOADED) {
            try { persistence.save(store.snapshot) } catch (_: RuntimeException) { migrationFailed = true }
        }
        // Freeze the old choice once; later AdBlock edits must not change navigation policy.
        if (!incognito && !prefs.contains(NAVIGATION_KEY))
            prefs.edit().putBoolean(NAVIGATION_KEY, queueAutomaticNavigations).apply()
    }

    fun setAdBlockDefault(enabled: Boolean) {
        edit { store.setGlobal(store.snapshot.global.copy(adBlockEnabledByDefault = enabled)) }
        // Compatibility mirror for the existing list updater; never the request-policy authority.
        if (!incognito) prefs.edit().putBoolean("enable_ad_block", enabled).apply()
    }

    fun setAdBlockMode(site: SiteKey, tabId: String?, mode: SiteMode, temporary: Boolean) = edit {
        if (temporary) store.setTemporaryMode(requireNotNull(tabId), site, BlockingEngine.ADBLOCK, mode)
        else store.setSiteMode(site, BlockingEngine.ADBLOCK, mode)
    }

    fun resetAdBlock(site: SiteKey) = edit { store.resetSite(site, BlockingEngine.ADBLOCK) }
    fun setNoScriptDefault(enabled: Boolean) = edit {
        store.setGlobal(store.snapshot.global.copy(noScriptEnabledByDefault = enabled))
    }
    fun setPlaybackWithoutGestureDefault(enabled: Boolean) = edit {
        store.setGlobal(store.snapshot.global.copy(allowPlaybackWithoutGesture = enabled))
    }

    fun setPlaybackWithoutGestureMode(site: SiteKey, mode: SiteMode) = edit {
        store.setPlaybackWithoutGestureMode(site, mode)
    }
    fun setNoScriptMode(site: SiteKey, tabId: String?, mode: SiteMode, temporary: Boolean) = edit {
        if (temporary) store.setTemporaryMode(requireNotNull(tabId), site, BlockingEngine.NOSCRIPT, mode)
        else store.setSiteMode(site, BlockingEngine.NOSCRIPT, mode)
    }
    fun resetNoScript(site: SiteKey) = edit { store.resetSite(site, BlockingEngine.NOSCRIPT) }
    fun setMainCsp(site: SiteKey, level: MainCspLevel, hosts: Set<ResourceHost> = mainCsp.scriptHosts(site),
                   permissions: CustomScriptPermissions = mainCsp.permissions(site)) = edit { mainCsp.set(site, level, hosts, permissions) }
    fun saveElementHide(site: SiteKey, rule: SavedHideRule) = publish { savedHides.add(site, rule) }
    fun savePageActions(site: SiteKey, rule: SavedHideRule?, restore: Boolean) = publish { savedHides.saveActions(site, rule, restore) }
    fun applyRedditFix(site: SiteKey) = edit { RedditPageFix.apply(savedHides, site) }
    fun restorePageInteraction(site: SiteKey, enabled: Boolean) = publish { savedHides.setRestoreInteraction(site, enabled) }
    fun enableElementHides(site: SiteKey, enabled: Boolean) = publish { savedHides.setEnabled(site, enabled) }
    fun removeElementHide(site: SiteKey, rule: SavedHideRule) = publish { savedHides.remove(site, rule) }
    fun resetElementHides(site: SiteKey) = publish { savedHides.reset(site) }
    fun setContentDefault(type: ControlledContent, permission: ContentPermission) = edit {
        store.setGlobal(store.snapshot.global.copy(contentDefaults = store.snapshot.global.contentDefaults + (type to permission)))
    }
    fun setContentPermission(site: SiteKey, tabId: String?, type: ControlledContent, permission: ContentPermission?,
                             temporary: Boolean, host: ResourceHost? = null) = edit {
        check(ContentPolicyResolver.mode(store.snapshot, site, tabId, BlockingEngine.NOSCRIPT).enabled) { "Enable NoScript before editing content permissions" }
        store.setContent(site, tabId, type, permission, temporary, host)
    }
    fun clearTemporary() = publish { store.clearTemporary() }
    fun closeTab(tabId: String) = publish { store.closeTab(tabId) }

    fun setQueueAutomaticNavigations(enabled: Boolean) {
        queueAutomaticNavigations = enabled
        if (!incognito) prefs.edit().putBoolean(NAVIGATION_KEY, enabled).apply()
    }

    fun requestReload(page: BrowserPageContext) { reloadRequest = page }
    fun consumeReloadRequest(page: BrowserPageContext): Boolean {
        val request = reloadRequest
        reloadRequest = null
        val requestedSite = request?.url?.let { SiteKey.fromUrl(it) }
        return request != null && requestedSite != null && request.tabId == page.tabId &&
            requestedSite == page.url?.let { SiteKey.fromUrl(it) }
    }

    private fun edit(command: () -> Unit) {
        check(canEdit) { "Saved policy cannot be edited until its storage problem is resolved" }
        publish(command)
    }

    private fun publish(command: () -> Unit) {
        command()
        revision++
        mutableState.value = store.snapshot
    }

    companion object {
        const val NAVIGATION_KEY = "queue_automatic_cross_site_navigation"
        const val SITE_EXTRA = "privacy_site_origin"
        const val TAB_EXTRA = "privacy_tab_id"
    }
}
