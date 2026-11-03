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
        if (incognito) return privateProfile ?: PrivacyProfile(prefs, true, policyPrefs).also { privateProfile = it }
        return regular ?: PrivacyProfile(prefs, false, policyPrefs).also { regular = it }
    }

    @Synchronized fun endPrivateSession() {
        privateProfile?.requestTrace?.clear()
        privateProfile?.clearTemporary()
        privateProfile = null
    }
}

/** Main-thread commands; request threads read only [store.snapshot]. */
class PrivacyProfile(
    private val prefs: SharedPreferences,
    val incognito: Boolean,
    private val policyPrefs: SharedPreferences = prefs
) {
    private val persistence = PreferencesContentPolicyPersistence(policyPrefs, prefs)
    val store = ContentPolicyStore(persistence, incognito)
    val adBlockDiagnostics = AdBlockDiagnostics()
    val requestTrace = RequestTrace()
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
