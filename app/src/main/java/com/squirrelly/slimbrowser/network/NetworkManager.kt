package com.squirrelly.slimbrowser.network

import com.squirrelly.slimbrowser.privacy.*
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

import okhttp3.OkHttpClient

import okhttp3.dnsoverhttps.DnsOverHttps
import kotlinx.coroutines.*
import java.io.File
import java.net.InetAddress
import java.util.concurrent.TimeUnit

/**
 * Centralized Network Manager providing an optimal OkHttpClient.
 * Features:
 * 1. Configurable DNS over HTTPS (Cloudflare, Google, AdGuard, Quad9, etc.).
 * 2. Domain lists consumed by the browser's site-aware request policy.
 * 3. Connection Pooling (HTTP/2).
 */
object NetworkManager {

    data class DnsInfo(
        val name: String,
        val url: String,
        val hosts: List<String>,
        val description: String
    )

    val DNS_PROVIDERS = listOf(
        DnsInfo(
            "System Default",
            "",
            emptyList(),
            "Use the system's native DNS settings (Maximum performance/stability)"
        ),
        DnsInfo(
            "Cloudflare",
            "https://1.1.1.1/dns-query",
            listOf("1.1.1.1", "1.0.0.1", "2606:4700:4700::1111", "2606:4700:4700::1001"),
            "Fast and private (1.1.1.1)"
        ),
        DnsInfo(
            "Google",
            "https://dns.google/dns-query",
            listOf("8.8.8.8", "8.8.4.4", "2001:4860:4860::8888", "2001:4860:4860::8844"),
            "Reliable and globally distributed (8.8.8.8)"
        ),
        DnsInfo(
            "AdGuard",
            "https://dns.adguard-dns.com/dns-query",
            listOf("94.140.14.14", "94.140.15.15"),
            "Blocks ads and tracking at DNS level"
        ),
        DnsInfo(
            "Quad9",
            "https://dns.quad9.net/dns-query",
            listOf("9.9.9.9", "149.112.112.112"),
            "Security-focused, blocks malicious domains (9.9.9.9)"
        )
    )

    private const val KEY_SELECTED_DNS_NAME = "selected_dns_name"
    private const val KEY_CUSTOM_DNS_URL = "custom_dns_url"

    fun getSelectedDns(context: android.content.Context): DnsInfo {
        val prefs = context.getSharedPreferences(PREFS_NAME, android.content.Context.MODE_PRIVATE)
        val name = prefs.getString(KEY_SELECTED_DNS_NAME, "System Default") ?: "System Default"
        
        if (name == "Custom") {
            val url = prefs.getString(KEY_CUSTOM_DNS_URL, "") ?: ""
            return DnsInfo("Custom", url, emptyList(), "User-defined DoH URL")
        }
        
        return DNS_PROVIDERS.find { it.name == name } ?: DNS_PROVIDERS[0]
    }

    fun setSelectedDns(context: android.content.Context, name: String, customUrl: String? = null) {
        val prefs = context.getSharedPreferences(PREFS_NAME, android.content.Context.MODE_PRIVATE)
        val editor = prefs.edit().putString(KEY_SELECTED_DNS_NAME, name)
        if (name == "Custom" && customUrl != null) {
            editor.putString(KEY_CUSTOM_DNS_URL, customUrl)
        }
        editor.apply()
    }

    fun getSavedCustomDns(context: android.content.Context): DnsInfo? {
        val url = context.getSharedPreferences(PREFS_NAME, android.content.Context.MODE_PRIVATE)
            .getString(KEY_CUSTOM_DNS_URL, "").orEmpty()
        return url.takeIf { it.isNotBlank() }?.let { DnsInfo("Custom", it, emptyList(), "Saved custom DoH provider") }
    }

    private const val CACHE_SIZE = 50L * 1024 * 1024 // 50MB Cache
    
    // Dynamic DNS over HTTPS
    private var cachedClient: OkHttpClient? = null

    private fun getDns(context: android.content.Context): Dns {
        val selected = getSelectedDns(context)
        
        // Handle System Default
        if (selected.name == "System Default" || selected.url.isEmpty()) {
            return Dns.SYSTEM
        }
        
        val builder = DnsOverHttps.Builder()
            .client(OkHttpClient.Builder().build())
            .url(selected.url.toHttpUrl())

        if (selected.hosts.isNotEmpty()) {
            builder.bootstrapDnsHosts(selected.hosts.map { InetAddress.getByName(it) })
        }
        
        return builder.build()
    }

    private val loadingState = kotlinx.coroutines.flow.MutableStateFlow(FilterLoadProgress())
    val filterLoading: kotlinx.coroutines.flow.StateFlow<FilterLoadProgress> = loadingState
    @Volatile var lastFilterStartupTimings = FilterStartupTimings(); private set
    @Volatile private var repository: FilterSourceRepository? = null
    private var updateJob: kotlinx.coroutines.Job? = null
    private val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO)
    
    data class AdBlockSource(
        val name: String,
        val url: String,
        val isDefault: Boolean = false
    )

    // Reputable sources for hosts and ABP files
    private const val BUNDLED_SOURCE = "asset://hosts.txt"
    private val DEFAULT_SOURCES = listOf(
        AdBlockSource("Bundled baseline", BUNDLED_SOURCE, true),
        AdBlockSource("EasyList", "https://easylist.to/easylist/easylist.txt", true),
        AdBlockSource("uBlock filters", "https://ublockorigin.github.io/uAssetsCDN/filters/filters.min.txt", true),
        AdBlockSource("AdGuard Base filter", "https://filters.adtidy.org/extension/chromium/filters/2.txt", true),
        AdBlockSource("EasyPrivacy", "https://easylist.to/easylist/easyprivacy.txt", true),
        AdBlockSource("Peter Lowe's List", "https://pgl.yoyo.org/adservers/serverlist.php?hostformat=hosts&showintro=0&mimetype=plaintext", true),
        AdBlockSource("AAakList (Anti-Adblock Killer)", "https://raw.githubusercontent.com/reek/anti-adblock-killer/master/anti-adblock-killer-filters.txt", true),
        AdBlockSource("Adblock Warning Removal", "https://easylist-downloads.adblockplus.org/antiadblockfilters.txt", true),
        AdBlockSource("uBlock filters - Unbreak", "https://ublockorigin.github.io/uAssetsCDN/filters/unbreak.min.txt", true),
        AdBlockSource("AdGuard Mobile Ads filter", "https://raw.githubusercontent.com/AdguardTeam/AdguardFilters/master/MobileFilter/sections/adservers.txt", true),
        AdBlockSource("uBlock filters - Resource abuse", "https://raw.githubusercontent.com/uBlockOrigin/uAssets/master/filters/resource-abuse.txt", true),
        AdBlockSource("AdGuard Annoyances", "https://filters.adtidy.org/extension/chromium/filters/14.txt", true),
        AdBlockSource("Fanboy's Annoyance List", "https://easylist.to/easylist/fanboy-annoyance.txt", true),
        AdBlockSource("Easylist Cookie List", "https://ublockorigin.github.io/uAssets/thirdparties/easylist-cookies.txt", true),
        AdBlockSource("1Hosts (Lite)", "https://raw.githubusercontent.com/badmojr/1Hosts/master/Lite/hosts.txt", true),
        AdBlockSource("Fanboy's Indian filter", "https://easylist-downloads.adblockplus.org/indianlist.txt", true),
        AdBlockSource("AdGuard Turkish filter", "https://raw.githubusercontent.com/AdguardTeam/AdguardFilters/master/TurkishFilter/sections/adservers.txt", true),
        AdBlockSource("ABPindo Indonesian filter", "https://raw.githubusercontent.com/ABPindo/indonesianadblockrules/master/subscriptions/abpindo.txt", true),
        AdBlockSource("AdGuard Russian filter", "https://filters.adtidy.org/extension/chromium/filters/1.txt", true),
        AdBlockSource("AdGuard Spanish/Portuguese filter", "https://filters.adtidy.org/extension/chromium/filters/9.txt", true),
        AdBlockSource("EasyList German filter", "https://easylist.to/easylistgermany/easylistgermany.txt", true),
        AdBlockSource("OISD Abp Full", "https://abp.oisd.nl/", true),
        AdBlockSource("StevenBlack Repo", "https://raw.githubusercontent.com/StevenBlack/hosts/master/hosts", true),
        AdBlockSource("AdAway Repo", "https://adaway.org/hosts.txt", true)
    )
    
    // Custom Sources Pref Key
    private const val KEY_CUSTOM_SOURCES = "custom_blocklist_sources"
    private const val KEY_ENABLED_SOURCES = "enabled_blocklist_sources"

    private val sourceAliases = mapOf(
        "https://raw.githubusercontent.com/uBlockOrigin/uAssets/master/filters/filters.txt" to "https://ublockorigin.github.io/uAssetsCDN/filters/filters.min.txt",
        "https://raw.githubusercontent.com/uBlockOrigin/uAssets/master/filters/unbreak.txt" to "https://ublockorigin.github.io/uAssetsCDN/filters/unbreak.min.txt",
        "https://raw.githubusercontent.com/AdguardTeam/AdguardFilters/master/BaseFilter/sections/adservers.txt" to "https://filters.adtidy.org/extension/chromium/filters/2.txt",
        "https://raw.githubusercontent.com/AdguardTeam/AdguardFilters/master/AnnoyancesFilter/sections/adservers.txt" to "https://filters.adtidy.org/extension/chromium/filters/14.txt",
        "https://easylist.to/easylist/fanboy-cookiemonster.txt" to "https://ublockorigin.github.io/uAssets/thirdparties/easylist-cookies.txt",
        "https://easylist.to/easylist/fanboy-indian.txt" to "https://easylist-downloads.adblockplus.org/indianlist.txt",
        "https://raw.githubusercontent.com/ABPindo/indonesian-adblock-rules/master/abpindo.txt" to "https://raw.githubusercontent.com/ABPindo/indonesianadblockrules/master/subscriptions/abpindo.txt",
        "https://raw.githubusercontent.com/AdguardTeam/AdguardFilters/master/RussianFilter/sections/adservers.txt" to "https://filters.adtidy.org/extension/chromium/filters/1.txt",
        "https://raw.githubusercontent.com/AdguardTeam/AdguardFilters/master/SpanishPortugueseFilter/sections/adservers.txt" to "https://filters.adtidy.org/extension/chromium/filters/9.txt",
    )

    private fun defaultEnabledSources(): Set<String> = DEFAULT_SOURCES.filter {
        it.url == BUNDLED_SOURCE || it.name == "Peter Lowe's List" || it.name == "AdAway Repo" || it.name == "EasyList"
    }.map { it.url }.toSet()

    private fun sourcePreferences(context: android.content.Context): android.content.SharedPreferences {
        val prefs = context.getSharedPreferences("filter_source_settings", android.content.Context.MODE_PRIVATE)
        if (!prefs.contains("version") && isPrivateProcess(context))
            return context.getSharedPreferences("slimbrowser_prefs", android.content.Context.MODE_PRIVATE)
        if (!prefs.contains("version") && !isPrivateProcess(context)) {
            val legacy = context.getSharedPreferences("slimbrowser_prefs", android.content.Context.MODE_PRIVATE)
            val selected = legacy.getStringSet(KEY_ENABLED_SOURCES, null)?.plus(BUNDLED_SOURCE) ?: defaultEnabledSources()
            check(prefs.edit().putInt("version", 1).putStringSet(KEY_ENABLED_SOURCES, selected)
                .putStringSet(KEY_CUSTOM_SOURCES, legacy.getStringSet(KEY_CUSTOM_SOURCES, emptySet())).commit())
        }
        if (prefs.getInt("version", 0) < 2 && !isPrivateProcess(context)) {
            val selected = prefs.getStringSet(KEY_ENABLED_SOURCES, null) ?: defaultEnabledSources()
            val cache = DiskFilterSourceCache(File(context.filesDir, "filter_sources_v2"))
            if (!cache.state().cleared) selected.forEach { old ->
                sourceAliases[old]?.let { replacement ->
                    // Keep last-good source text available until the repaired endpoint updates.
                    // The repository still revalidates it before activation.
                    runCatching {
                        if (cache.read(replacement) == null) cache.read(old)?.let { cache.write(it.copy(id = replacement)) }
                    }
                }
            }
            check(prefs.edit().putInt("version", 2).putStringSet(KEY_ENABLED_SOURCES,
                selected.map { sourceAliases[it] ?: it }.toSet()).commit())
        }
        return prefs
    }
    fun getCustomSources(context: android.content.Context): List<AdBlockSource> {
        val prefs = sourcePreferences(context)
        val urls = prefs.getStringSet(KEY_CUSTOM_SOURCES, emptySet()) ?: emptySet()
        return urls.map { AdBlockSource(it.substringAfterLast("/"), it, false) }
    }

    fun addCustomSource(context: android.content.Context, url: String) {
        if (isPrivateProcess(context)) return
        require(url.startsWith("https://") && getAllSources(context).size < FilterSourceRepository.MAX_SOURCES) { "Use HTTPS; maximum 40 sources" }
        val prefs = sourcePreferences(context)
        val current = prefs.getStringSet(KEY_CUSTOM_SOURCES, HashSet())?.toMutableSet() ?: HashSet()
        if (current.add(url)) {
            prefs.edit().putStringSet(KEY_CUSTOM_SOURCES, current).apply()
            // Enable it by default
            setSourceEnabled(context, url, true)
        }
    }

    fun removeCustomSource(context: android.content.Context, url: String) {
        if (isPrivateProcess(context)) return
        val prefs = sourcePreferences(context)
        val current = prefs.getStringSet(KEY_CUSTOM_SOURCES, HashSet())?.toMutableSet() ?: HashSet()
        if (current.remove(url)) {
            prefs.edit().putStringSet(KEY_CUSTOM_SOURCES, current).apply()
            // Also remove from enabled state storage to keep it clean
            val enabled = prefs.getStringSet(KEY_ENABLED_SOURCES, HashSet())?.toMutableSet() ?: HashSet()
            enabled.remove(url)
            check(prefs.edit().putStringSet(KEY_ENABLED_SOURCES, enabled).commit())
            reconfigure(context)
        }
    }
    
    fun setSourceEnabled(context: android.content.Context, url: String, enabled: Boolean) {
        if (isPrivateProcess(context)) return
        val prefs = sourcePreferences(context)
        val current = prefs.getStringSet(KEY_ENABLED_SOURCES, null)?.toMutableSet() 
            ?: defaultEnabledSources().toMutableSet() // Compatibility-focused defaults for a new selection
            
        if (enabled) current.add(url) else current.remove(url)
        check(prefs.edit().putStringSet(KEY_ENABLED_SOURCES, current).commit())
        reconfigure(context)
    }

    fun isSourceEnabled(context: android.content.Context, url: String): Boolean {
        val prefs = sourcePreferences(context)
        val enabledSet = prefs.getStringSet(KEY_ENABLED_SOURCES, null)
        if (!prefs.contains("version") && url == BUNDLED_SOURCE) return true
        if (enabledSet == null) {
            // If never configured, only default sources are enabled
            return url in defaultEnabledSources()
        }
        return enabledSet.any { (sourceAliases[it] ?: it) == url }
    }

    fun getAllSources(context: android.content.Context): List<AdBlockSource> {
        val custom = getCustomSources(context)
        return DEFAULT_SOURCES + custom
    }

    fun getActiveSources(context: android.content.Context): List<AdBlockSource> {
        return getAllSources(context).distinctBy { it.url }.filter { isSourceEnabled(context, it.url) }
    }

    private const val PREFS_NAME = "slimbrowser_prefs"
    private const val CACHE_FILE = "blocked_domains_cache.txt"

    // State callback
    interface UpdateListener {
        fun onProgress(message: String)
        fun onFinished(success: Boolean, count: Int)
    }

    private fun isPrivateProcess(context: android.content.Context): Boolean {
        val name = if (android.os.Build.VERSION.SDK_INT >= 28) android.app.Application.getProcessName()
            else (context.getSystemService(android.content.Context.ACTIVITY_SERVICE) as android.app.ActivityManager)
                .runningAppProcesses?.firstOrNull { it.pid == android.os.Process.myPid() }?.processName
        // Do not mutate shared source data when the process identity cannot be established.
        return name == null || name.endsWith(":incognito")
    }

    private fun filters(context: android.content.Context): FilterSourceRepository {
        repository?.let { return it }
        return synchronized(this) { createFilters(context) }
    }

    private fun createFilters(context: android.content.Context): FilterSourceRepository {
        repository?.let { return it }
        val cache = DiskFilterSourceCache(File(context.filesDir, "filter_sources_v2"))
        // An explicitly empty old cache represents Clear, not an invitation to restore the baseline.
        val legacy = File(context.filesDir, CACHE_FILE)
        val marker = File(context.filesDir, "filter_sources_v2/state.json")
        val legacyCleared = !marker.exists() && legacy.exists() && legacy.length() == 0L
        if (!isPrivateProcess(context) && legacyCleared)
            cache.writeState(FilterCacheState(cleared = true))
        return FilterSourceRepository(cache, compiledCache = compiledCache(context), progress = { loadingState.value = it }).also {
            it.configure(if (legacyCleared && isPrivateProcess(context)) emptyList() else sourceSpecs(context))
            repository = it
            lastFilterStartupTimings = it.startupTimings
            android.util.Log.i("BrowserStartup", "filters private=${isPrivateProcess(context)} rules=${it.snapshot.rules.acceptedRules} timings=${it.startupTimings}")
        }
    }

    private fun compiledCache(context: android.content.Context): CompiledFilterCache {
        @Suppress("DEPRECATION")
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        val stamp = "adapter-1:adblock-0.13.5:${info.lastUpdateTime}:${android.os.Process.is64Bit()}"
        return DiskCompiledFilterCache(File(context.filesDir, "filter_compiled_v1"), stamp, readOnly = isPrivateProcess(context))
    }

    private fun sourceSpecs(context: android.content.Context): List<FilterSourceSpec> =
        getActiveSources(context).map {
            if (it.url == BUNDLED_SOURCE) FilterSourceSpec(it.url, FilterListFormat.HOSTS,
                context.assets.open("hosts.txt").bufferedReader().use { reader -> reader.readText() })
            else FilterSourceSpec(it.url)
        }

    private fun reconfigure(context: android.content.Context) {
        if (isPrivateProcess(context)) return
        val existing = repository
        if (existing == null) filters(context).configure(sourceSpecs(context), resumeAfterClear = true)
        else existing.configure(sourceSpecs(context), resumeAfterClear = true)
    }

    @Synchronized
    fun reloadCoordinatedSources(context: android.content.Context, activeIds: List<String>,
                                reports: List<FilterSourceReport> = emptyList()) {
        // Regular Settings already shares the writer's memory. A delayed IPC status
        // must not invalidate a newer update that started after that status was sent.
        if (isUpdating()) return
        require(activeIds.size <= FilterSourceRepository.MAX_SOURCES && activeIds.distinct().size == activeIds.size)
        val specs = activeIds.map { id ->
            if (id == BUNDLED_SOURCE) FilterSourceSpec(id, FilterListFormat.HOSTS,
                context.assets.open("hosts.txt").bufferedReader().use { it.readText() })
            else FilterSourceSpec(id)
        }
        val reader = repository ?: FilterSourceRepository(DiskFilterSourceCache(File(context.filesDir, "filter_sources_v2")), compiledCache = compiledCache(context), progress = { loadingState.value = it })
        reader.configure(specs)
        reader.applyWriterReports(reports)
        repository = reader
    }
    fun initializeFilters(context: android.content.Context) { filters(context.applicationContext) }
    fun isFilteringReady() = repository != null
    fun getSourceReports(context: android.content.Context): Map<String, FilterSourceReport> = filters(context).snapshot.reports
    private val emptyRules: FilterRules = DomainFilterRules.compile(emptyList())
    fun activeRules(): FilterRules = repository?.snapshot?.rules ?: emptyRules
    fun filteringEngineName(): String = if (activeRules().hasScopedRules)
        "Brave adblock-rust 0.13.5 (network) + exact HOSTS" else "Exact HOSTS; no active ABP rules"
    fun evaluate(request: FilterRequest): AdBlockRuleDecision =
        repository?.snapshot?.rules?.evaluate(request) ?: AdBlockRuleDecision(false)

    private val updateListeners = linkedSetOf<UpdateListener>()
    @Synchronized fun isUpdating(): Boolean = updateJob != null
    @Synchronized fun removeUpdateListener(listener: UpdateListener) { updateListeners.remove(listener) }
    @Synchronized fun observeUpdate(listener: UpdateListener): Boolean {
        if (updateJob == null) return false
        updateListeners.add(listener)
        return true
    }
    private fun notifyUpdateProgress(message: String) {
        val listeners = synchronized(this) { updateListeners.toList() }
        listeners.forEach { runCatching { it.onProgress(message) } }
    }
    private fun finishUpdate(success: Boolean, count: Int) {
        val listeners = synchronized(this) {
            updateJob = null
            updateListeners.toList().also { updateListeners.clear() }
        }
        listeners.forEach { runCatching { it.onFinished(success, count) } }
    }
    @Synchronized private fun finishOwnedUpdate(job: Job, success: Boolean, count: Int) {
        if (updateJob === job) finishUpdate(success, count)
    }
    fun cancelUpdate() { repository?.cancelRefresh(); updateJob?.cancel() }

    @OptIn(kotlinx.coroutines.InternalCoroutinesApi::class)
    @Synchronized fun downloadAndUpdateBlocklists(context: android.content.Context, listener: UpdateListener) {
        if (isPrivateProcess(context)) {
            listener.onProgress("Source updates are available in regular Settings")
            listener.onFinished(false, getBlocklistCount())
            return
        }
        if (isUpdating()) {
            updateListeners.add(listener)
            listener.onProgress("Joining update in progress")
            return
        }
        val repo = filters(context)
        val revision = repo.revision
        updateListeners.add(listener)
        val job = scope.launch(start = CoroutineStart.LAZY) {
            val runningJob = coroutineContext[Job]!!
            try {
                val client = OkHttpClient.Builder().callTimeout(30, TimeUnit.SECONDS).followSslRedirects(false).build()
                val result = repo.refresh(revision) { source ->
                    ensureActive()
                    notifyUpdateProgress("Fetching: ${source.id}")
                    val call = client.newCall(okhttp3.Request.Builder().url(source.id).build())
                    require(call.request().url.isHttps) { "Filter sources require HTTPS" }
                    // Cancellation must interrupt a blocked socket, not wait for its timeout.
                    val cancellation = coroutineContext[Job]!!.invokeOnCompletion(onCancelling = true, invokeImmediately = true) { cause ->
                        if (cause != null) call.cancel()
                    }
                    try {
                        call.execute().use { response ->
                            require(response.isSuccessful) { "HTTP ${response.code}" }
                            require(response.header("Content-Type")?.contains("text/html", true) != true) { "HTML is not a filter list" }
                            val body = checkNotNull(response.body) { "Empty response" }
                            require(body.contentLength() <= FilterSourceRepository.MAX_SOURCE_BYTES) { "Source exceeds download limit" }
                            body.byteStream().use { input ->
                                val bytes = java.io.ByteArrayOutputStream()
                                val buffer = ByteArray(8192)
                                while (true) {
                                    ensureActive()
                                    val count = input.read(buffer)
                                    if (count < 0) break
                                    require(bytes.size() + count <= FilterSourceRepository.MAX_SOURCE_BYTES) { "Source exceeds download limit" }
                                    bytes.write(buffer, 0, count)
                                }
                                Charsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes.toByteArray())).toString()
                            }
                        }.also { ensureActive() }
                    } finally { cancellation.dispose(); ensureActive() }
                }
                val failures = result.reports.values.count { it.status in setOf(FilterSourceStatus.FAILED, FilterSourceStatus.REJECTED, FilterSourceStatus.UNAVAILABLE) }
                withContext(Dispatchers.Main) {
                    notifyUpdateProgress(if (failures == 0) "Sources updated" else "$failures sources failed or were rejected. See Manage Sources.")
                    finishOwnedUpdate(runningJob, failures == 0, result.rules.acceptedRules)
                }
            } catch (cancel: CancellationException) {
                withContext(NonCancellable + Dispatchers.Main) {
                    notifyUpdateProgress("Update cancelled")
                    finishOwnedUpdate(runningJob, false, getBlocklistCount())
                }
                throw cancel
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    notifyUpdateProgress(error.message ?: "Update failed")
                    finishOwnedUpdate(runningJob, false, getBlocklistCount())
                }
            }
        }
        updateJob = job
        monitorUpdateCompletion(job)
        job.start()
    }

    private fun monitorUpdateCompletion(job: Job) {
        // Cancellation before the coroutine body starts never enters its try/catch.
        job.invokeOnCompletion { error ->
            if (error != null) scope.launch(Dispatchers.Main.immediate) {
                finishOwnedUpdate(job, false, getBlocklistCount())
            }
        }
    }

    fun clearBlocklist(context: android.content.Context) {
        if (isPrivateProcess(context)) return
        cancelUpdate()
        filters(context).clear()
    }

    fun checkForUpdates(context: android.content.Context, adBlockInUse: Boolean? = null) {
        if (isPrivateProcess(context)) return
        val prefs = context.getSharedPreferences(PREFS_NAME, android.content.Context.MODE_PRIVATE)
        if (!(adBlockInUse ?: prefs.getBoolean("enable_ad_block", true)) ||
            !prefs.getBoolean("auto_update_blocklist", true)) return
        val repo = filters(context)
        // Explicit Clear remains effective until a manual update or source selection change.
        if (DiskFilterSourceCache(File(context.filesDir, "filter_sources_v2")).state().cleared) return
        if (System.currentTimeMillis() - repo.lastAttemptAt() > 24 * 60 * 60 * 1000L)
            downloadAndUpdateBlocklists(context, object : UpdateListener {
                override fun onProgress(message: String) {}
                override fun onFinished(success: Boolean, count: Int) {}
            })
    }

    fun getLastUpdated(context: android.content.Context): Long = filters(context).lastCompleteUpdate()
    fun getBlocklistCount(): Int = repository?.snapshot?.rules?.acceptedRules ?: 0
    fun shouldBlock(host: String): Boolean = evaluate(FilterRequest("https://$host/", null, FilterResourceType.UNKNOWN)).blocked
    fun provideOkHttpClient(context: android.content.Context): OkHttpClient {
        filters(context)
        cachedClient?.let { return it }
        
        val client = OkHttpClient.Builder()
            .dns(getDns(context)) 
            // AdBlock is resolved once in the site-aware WebView request gate.
            .cache(okhttp3.Cache(context.cacheDir, CACHE_SIZE)) 
            .connectTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(20, java.util.concurrent.TimeUnit.SECONDS)
            .writeTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .retryOnConnectionFailure(true)
            .build()
            
        cachedClient = client
        return client
    }

    /**
     * Proxies a WebView request through our DNS-configured OkHttpClient.
     * Only GET requests are proxied currently for speed and stability.
     */
    fun proxyRequest(context: android.content.Context, request: android.webkit.WebResourceRequest,
                     topLevelUrl: String?, userAgent: String? = null): android.webkit.WebResourceResponse? {
        val selected = getSelectedDns(context)
        // If "System Default" is selected, return null to let WebView handle it natively
        if (selected.name == "System Default") return null

        // Enforce DNS only for GET to avoid complexity with request bodies
        if (request.method != "GET") return null
        
        val url = request.url.toString()
        // Skip non-http URLs (data:, file:, etc)
        val requestUrl = url.toHttpUrlOrNull() ?: return null

        try {
            val client = provideOkHttpClient(context)
            val allowsCookies = ProxyCookiePolicy.allowsCookies(
                requestUrl, topLevelUrl, request.isForMainFrame, request.requestHeaders)
            val okRequest = okhttp3.Request.Builder()
                .url(requestUrl)
                // Forward original headers
                .apply {
                    request.requestHeaders.forEach { (key, value) ->
                        if (allowsCookies || !key.equals("Cookie", true)) addHeader(key, value)
                    }
                    if (!allowsCookies) cacheControl(okhttp3.CacheControl.Builder().noCache().noStore().build())
                    
                    // 1. Explicitly set User-Agent (CRITICAL for captcha)
                    if (userAgent != null) {
                        header("User-Agent", userAgent)
                    } else if (request.requestHeaders["User-Agent"] == null) {
                        // Fallback to a standard one if totally missing
                        header("User-Agent", "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/119.0.0.0 Mobile Safari/537.36")
                    }

                    // 2. Ensure standard mobile headers for fingerprinting
                    val h = request.requestHeaders
                    if (h["Accept"] == null && h["accept"] == null) header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,image/apng,*/*;q=0.8,application/signed-exchange;v=b3;q=0.7")
                    if (h["Accept-Language"] == null && h["accept-language"] == null) header("Accept-Language", "en-US,en;q=0.9")
                    if (h["Sec-Fetch-Dest"] == null && h["sec-fetch-dest"] == null) header("Sec-Fetch-Dest", "document")
                    if (h["Sec-Fetch-Mode"] == null && h["sec-fetch-mode"] == null) header("Sec-Fetch-Mode", "navigate")
                    if (h["Sec-Fetch-Site"] == null && h["sec-fetch-site"] == null) header("Sec-Fetch-Site", "none")
                    if (h["Sec-Fetch-User"] == null && h["sec-fetch-user"] == null) header("Sec-Fetch-User", "?1")
                    if (h["Upgrade-Insecure-Requests"] == null && h["upgrade-insecure-requests"] == null) header("Upgrade-Insecure-Requests", "1")
                    
                    // 3. SYNC COOKIES: WebView might not put them in requestHeaders
                    if (allowsCookies && request.requestHeaders.keys.none { it.equals("Cookie", true) }) {
                        val cookies = android.webkit.CookieManager.getInstance().getCookie(url)
                        if (!cookies.isNullOrEmpty()) header("Cookie", cookies)
                    }
                }
                .build()

            val response = client.newCall(okRequest).execute()
            
            // Convert OkHttp Response to WebView Response
            val contentTypeAndCharset = parseContentType(response.header("Content-Type"))
            
            // Map headers for WebView
            val responseHeaders = WebResponseHeaders.combine(response.headers
                .filterNot { it.first.equals("Set-Cookie", true) || it.first.equals("Set-Cookie2", true) })
            val responseCookies = response.headers("Set-Cookie")
            if (allowsCookies && responseCookies.isNotEmpty()) {
                val cookieManager = android.webkit.CookieManager.getInstance()
                responseCookies.forEach { cookieManager.setCookie(url, it) }
                cookieManager.flush()
            }

            return android.webkit.WebResourceResponse(
                contentTypeAndCharset.first,
                contentTypeAndCharset.second,
                response.code,
                response.message.ifEmpty { "OK" },
                responseHeaders,
                response.body?.byteStream() // ZERO-BUFFER STREAMING
            )
        } catch (e: Exception) {
            // ENFORCEMENT: If the user provided an invalid DNS, we should show an error
            // instead of silent fallback. This confirms the DNS is being used.
            return android.webkit.WebResourceResponse(
                "text/plain", 
                "utf-8", 
                503, 
                "DNS/Proxy Error: ${e.message}", 
                null, 
                null
            )
        }
    }

    private fun parseContentType(contentType: String?): Pair<String, String> {
        if (contentType == null) return Pair("text/html", "UTF-8")
        val parts = contentType.split(";")
        val mimeType = parts[0].trim()
        var charset = "UTF-8"
        if (parts.size > 1) {
            val charsetPart = parts[1].trim()
            if (charsetPart.startsWith("charset=")) {
                charset = charsetPart.substring("charset=".length)
            }
        }
        return Pair(mimeType, charset)
    }
}
