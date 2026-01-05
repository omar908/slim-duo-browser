package com.squirrelly.slimbrowser.network

import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.dnsoverhttps.DnsOverHttps
import kotlinx.coroutines.*
import java.io.File
import java.net.InetAddress
import java.util.concurrent.TimeUnit

/**
 * Centralized Network Manager providing an optimal OkHttpClient.
 * Features:
 * 1. Configurable DNS over HTTPS (Cloudflare, Google, AdGuard, Quad9, etc.).
 * 2. AdBlock Interceptor to strip ads and trackers.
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

    private val blockedDomains = HashSet<String>()
    private var updateJob: kotlinx.coroutines.Job? = null
    private val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO)
    
    data class AdBlockSource(
        val name: String,
        val url: String,
        val isDefault: Boolean = false
    )

    // Reputable sources for hosts and ABP files
    private val DEFAULT_SOURCES = listOf(
        AdBlockSource("EasyList", "https://easylist.to/easylist/easylist.txt", true),
        AdBlockSource("uBlock filters", "https://raw.githubusercontent.com/uBlockOrigin/uAssets/master/filters/filters.txt", true),
        AdBlockSource("AdGuard Base filter", "https://raw.githubusercontent.com/AdguardTeam/AdguardFilters/master/BaseFilter/sections/adservers.txt", true),
        AdBlockSource("EasyPrivacy", "https://easylist.to/easylist/easyprivacy.txt", true),
        AdBlockSource("Peter Lowe's List", "https://pgl.yoyo.org/adservers/serverlist.php?hostformat=hosts&showintro=0&mimetype=plaintext", true),
        AdBlockSource("AAakList (Anti-Adblock Killer)", "https://raw.githubusercontent.com/reek/anti-adblock-killer/master/anti-adblock-killer-filters.txt", true),
        AdBlockSource("Adblock Warning Removal", "https://easylist-downloads.adblockplus.org/antiadblockfilters.txt", true),
        AdBlockSource("uBlock filters - Unbreak", "https://raw.githubusercontent.com/uBlockOrigin/uAssets/master/filters/unbreak.txt", true),
        AdBlockSource("AdGuard Mobile Ads filter", "https://raw.githubusercontent.com/AdguardTeam/AdguardFilters/master/MobileFilter/sections/adservers.txt", true),
        AdBlockSource("uBlock filters - Resource abuse", "https://raw.githubusercontent.com/uBlockOrigin/uAssets/master/filters/resource-abuse.txt", true),
        AdBlockSource("AdGuard Annoyances", "https://raw.githubusercontent.com/AdguardTeam/AdguardFilters/master/AnnoyancesFilter/sections/adservers.txt", true),
        AdBlockSource("Fanboy's Annoyance List", "https://easylist.to/easylist/fanboy-annoyance.txt", true),
        AdBlockSource("Easylist Cookie List", "https://easylist.to/easylist/fanboy-cookiemonster.txt", true),
        AdBlockSource("1Hosts (Lite)", "https://raw.githubusercontent.com/badmojr/1Hosts/master/Lite/hosts.txt", true),
        AdBlockSource("Fanboy's Indian filter", "https://easylist.to/easylist/fanboy-indian.txt", true),
        AdBlockSource("AdGuard Turkish filter", "https://raw.githubusercontent.com/AdguardTeam/AdguardFilters/master/TurkishFilter/sections/adservers.txt", true),
        AdBlockSource("ABPindo Indonesian filter", "https://raw.githubusercontent.com/ABPindo/indonesian-adblock-rules/master/abpindo.txt", true),
        AdBlockSource("AdGuard Russian filter", "https://raw.githubusercontent.com/AdguardTeam/AdguardFilters/master/RussianFilter/sections/adservers.txt", true),
        AdBlockSource("AdGuard Spanish/Portuguese filter", "https://raw.githubusercontent.com/AdguardTeam/AdguardFilters/master/SpanishPortugueseFilter/sections/adservers.txt", true),
        AdBlockSource("EasyList German filter", "https://easylist.to/easylistgermany/easylistgermany.txt", true),
        AdBlockSource("OISD Abp Full", "https://abp.oisd.nl/", true),
        AdBlockSource("FFAdblock (Anti-Adblock)", "https://raw.githubusercontent.com/fastforwardteam/FastForward/main/rules/rules.txt", true),
        AdBlockSource("Sorrow-San", "https://raw.githubusercontent.com/Sorrow-San/Hosts/master/Hosts.txt", true),
        AdBlockSource("StevenBlack Repo", "https://raw.githubusercontent.com/StevenBlack/hosts/master/hosts", true),
        AdBlockSource("AdAway Repo", "https://adaway.org/hosts.txt", true)
    )
    
    // Custom Sources Pref Key
    private const val KEY_CUSTOM_SOURCES = "custom_blocklist_sources"
    private const val KEY_ENABLED_SOURCES = "enabled_blocklist_sources"

    fun getCustomSources(context: android.content.Context): List<AdBlockSource> {
        val prefs = context.getSharedPreferences(PREFS_NAME, android.content.Context.MODE_PRIVATE)
        val urls = prefs.getStringSet(KEY_CUSTOM_SOURCES, emptySet()) ?: emptySet()
        return urls.map { AdBlockSource(it.substringAfterLast("/"), it, false) }
    }

    fun addCustomSource(context: android.content.Context, url: String) {
        val prefs = context.getSharedPreferences(PREFS_NAME, android.content.Context.MODE_PRIVATE)
        val current = prefs.getStringSet(KEY_CUSTOM_SOURCES, HashSet())?.toMutableSet() ?: HashSet()
        if (current.add(url)) {
            prefs.edit().putStringSet(KEY_CUSTOM_SOURCES, current).apply()
            // Enable it by default
            setSourceEnabled(context, url, true)
        }
    }

    fun removeCustomSource(context: android.content.Context, url: String) {
        val prefs = context.getSharedPreferences(PREFS_NAME, android.content.Context.MODE_PRIVATE)
        val current = prefs.getStringSet(KEY_CUSTOM_SOURCES, HashSet())?.toMutableSet() ?: HashSet()
        if (current.remove(url)) {
            prefs.edit().putStringSet(KEY_CUSTOM_SOURCES, current).apply()
            // Also remove from enabled state storage to keep it clean
            val enabled = prefs.getStringSet(KEY_ENABLED_SOURCES, HashSet())?.toMutableSet() ?: HashSet()
            enabled.remove(url)
            prefs.edit().putStringSet(KEY_ENABLED_SOURCES, enabled).apply()
        }
    }
    
    fun setSourceEnabled(context: android.content.Context, url: String, enabled: Boolean) {
        val prefs = context.getSharedPreferences(PREFS_NAME, android.content.Context.MODE_PRIVATE)
        val current = prefs.getStringSet(KEY_ENABLED_SOURCES, null)?.toMutableSet() 
            ?: DEFAULT_SOURCES.map { it.url }.toMutableSet() // Default to all DEFAULTS enabled if never set
            
        if (enabled) current.add(url) else current.remove(url)
        prefs.edit().putStringSet(KEY_ENABLED_SOURCES, current).apply()
    }

    fun isSourceEnabled(context: android.content.Context, url: String): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, android.content.Context.MODE_PRIVATE)
        val enabledSet = prefs.getStringSet(KEY_ENABLED_SOURCES, null)
        if (enabledSet == null) {
            // If never configured, only default sources are enabled
            return DEFAULT_SOURCES.any { it.url == url }
        }
        return enabledSet.contains(url)
    }

    fun getAllSources(context: android.content.Context): List<AdBlockSource> {
        val custom = getCustomSources(context)
        return DEFAULT_SOURCES + custom
    }

    fun getActiveSources(context: android.content.Context): List<AdBlockSource> {
        return getAllSources(context).filter { isSourceEnabled(context, it.url) }
    }

    private const val PREFS_NAME = "slimbrowser_prefs"
    private const val KEY_LAST_UPDATED = "blocklist_last_updated"
    private const val CACHE_FILE = "blocked_domains_cache.txt"

    // State callback
    interface UpdateListener {
        fun onProgress(message: String)
        fun onFinished(success: Boolean, count: Int)
    }

    private fun loadBlockedDomains(context: android.content.Context) {
        if (blockedDomains.isNotEmpty()) return // Already loaded
        
        // 1. Try loading from internal cache first (Dynamic updates)
        val cacheFile = File(context.filesDir, CACHE_FILE)
        if (cacheFile.exists()) {
            try {
                cacheFile.forEachLine { line -> blockedDomains.add(line) }
                return
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }

        // 2. Fallback to assets (Shipped version)
        try {
            context.assets.open("hosts.txt").bufferedReader().use { reader ->
                parseHostsStream(reader, blockedDomains)
            }
        } catch (e: Exception) {
            e.printStackTrace()
            // 3. Ultimate Fallback
            blockedDomains.addAll(setOf(
               "doubleclick.net", "googleadservices.com", "googlesyndication.com",
               "adservice.google.com", "facebook.com", "analytics.google.com"
            ))
        }
    }

    fun isUpdating(): Boolean = updateJob?.isActive == true

    fun cancelUpdate() {
        updateJob?.cancel()
    }

    fun downloadAndUpdateBlocklists(context: android.content.Context, listener: UpdateListener) {
        if (isUpdating()) {
            listener.onProgress("Update already in progress...")
            return
        }

        updateJob = scope.launch {
            try {
                val tempSet = HashSet<String>()
                
                // Load existing cache into temp to preserve manual rules if we had any (optional)
                // For now, we rebuild fresh to ensure cleanliness.
                
                // 1. Load from Assets (Baseline)
                withContext(Dispatchers.IO) {
                    listener.onProgress("Loading baseline rules...")
                    context.assets.open("hosts.txt").bufferedReader().use { 
                        parseHostsStream(it, tempSet) 
                    }
                }

                // 2. Download from Sources
                val client = OkHttpClient()
                val activeSources = getActiveSources(context)
                
                activeSources.forEachIndexed { index, source ->
                    val sourceUrl = source.url
                    listener.onProgress("Fetching source ${index + 1}/${activeSources.size}:\n${source.name}")
                    
                    try {
                        val request = okhttp3.Request.Builder().url(sourceUrl).build()
                        client.newCall(request).execute().use { response ->
                            if (response.isSuccessful) {
                                response.body?.byteStream()?.bufferedReader()?.use { 
                                    parseHostsStream(it, tempSet) 
                                }
                            }
                        }
                    } catch (e: Exception) {
                        e.printStackTrace()
                        // Continue to next source even if one fails
                    }
                    if (!isActive) return@launch // Handle cancellation
                }

                // 3. Save to Cache
                listener.onProgress("Optimizing & Saving (${tempSet.size} rules)...")
                val cacheFile = File(context.filesDir, CACHE_FILE)
                cacheFile.bufferedWriter().use { writer ->
                    tempSet.forEach { 
                        writer.write(it)
                        writer.newLine() 
                    }
                }

                // 4. Update Memory & Timestamp
                blockedDomains.clear()
                blockedDomains.addAll(tempSet)
                
                context.getSharedPreferences(PREFS_NAME, android.content.Context.MODE_PRIVATE)
                    .edit()
                    .putLong(KEY_LAST_UPDATED, System.currentTimeMillis())
                    .apply()

                withContext(Dispatchers.Main) {
                    listener.onFinished(true, blockedDomains.size)
                }

            } catch (e: Exception) {
                e.printStackTrace()
                withContext(Dispatchers.Main) {
                    listener.onFinished(false, 0)
                }
            }
        }
    }



    fun clearBlocklist(context: android.content.Context) {
        // 1. Clear Memory
        blockedDomains.clear()
        
        // 2. Create Empty Cache File (Prevents fallback to assets)
        val cacheFile = File(context.filesDir, CACHE_FILE)
        try {
            cacheFile.writeText("") 
        } catch (e: Exception) {
            e.printStackTrace()
        }
        
        // 3. Reset Timestamp
        context.getSharedPreferences(PREFS_NAME, android.content.Context.MODE_PRIVATE)
            .edit()
            .putLong(KEY_LAST_UPDATED, 0L)
            .apply()
    }

    fun checkForUpdates(context: android.content.Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, android.content.Context.MODE_PRIVATE)
        
        // Respect Master Toggle
        if (!prefs.getBoolean("enable_ad_block", true)) return
        
        val autoUpdate = prefs.getBoolean("auto_update_blocklist", true)
        
        if (!autoUpdate) return
        
        val lastUpdated = getLastUpdated(context)
        val currentTime = System.currentTimeMillis()
        val oneDayMillis = 24 * 60 * 60 * 1000L
        
        val shouldUpdate = (currentTime - lastUpdated > oneDayMillis) || (getBlocklistCount() < 1000)
        
        if (shouldUpdate) {
            downloadAndUpdateBlocklists(context, object : UpdateListener {
                override fun onProgress(message: String) {}
                override fun onFinished(success: Boolean, count: Int) {}
            })
        }
    }

    fun getLastUpdated(context: android.content.Context): Long {
        return context.getSharedPreferences(PREFS_NAME, android.content.Context.MODE_PRIVATE)
            .getLong(KEY_LAST_UPDATED, 0L)
    }

    fun getBlocklistCount(): Int = blockedDomains.size

    private fun parseHostsStream(reader: java.io.BufferedReader, destination: HashSet<String>) {
        reader.forEachLine { line ->
            val trimmed = line.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#") || trimmed.startsWith("!") || trimmed.startsWith("@@")) {
                 return@forEachLine // Skip empty, comments, or exceptions
            }

            // 1. Handle Standard Hosts (0.0.0.0 domain) or raw domains
            if (trimmed.contains(" ")) {
                val parts = trimmed.split("\\s+".toRegex())
                if (parts.size >= 2 && (parts[0] == "0.0.0.0" || parts[0] == "127.0.0.1")) {
                    destination.add(parts[1].split("#")[0].trim()) // Strip inline comments
                    return@forEachLine
                }
            }

            // 2. Handle ABP syntax: ||domain.com^ or ||domain.com^$options
            if (trimmed.startsWith("||")) {
                var domain = trimmed.substring(2)
                // Strip options after $
                if (domain.contains("$")) {
                    domain = domain.substringBefore("$")
                }
                // Strip boundary ^
                if (domain.endsWith("^")) {
                    domain = domain.substring(0, domain.length - 1)
                }
                // Strip paths/ports
                domain = domain.split("/")[0].split(":")[0].trim()
                
                if (domain.isNotEmpty() && !domain.contains("*")) {
                    destination.add(domain)
                }
                return@forEachLine
            }

            // 3. Handle Raw Domain lines (commonly found in some lists)
            if (!trimmed.contains("/") && !trimmed.contains(":") && !trimmed.contains("*")) {
                // If it looks like a domain (has a dot) and no weird characters
                if (trimmed.contains(".") && trimmed.length > 3) {
                    destination.add(trimmed)
                }
            }
        }
    }

    fun shouldBlock(host: String): Boolean {
        // 1. Check strict Set
        if (blockedDomains.contains(host)) return true
        
        // 2. Check contains (for subdomains if not strictly matched above, 
        // though our naive loader does exact matches mostly. 
        // We'll stick to a stricter check or use the 'any' approach if the set is small, 
        // but for 150k rules, 'any' is slow. 
        // For this streamlined browser, we assume the hosts file has the specific domains 
        // or we rely on the interceptor's logic which used 'any' (which might be slow for large lists).
        // Let's refine the interceptor to use this method too.
        
        // Optimization: If the hosts file is standard (0.0.0.0 domain), it's exact.
        // But often ad servers are 'ads.google.com'.
        // Let's stick to the set lookup for O(1).
        return blockedDomains.contains(host) 
               // Or partial match if essential (but risky for performance on large lists)
               || (blockedDomains.size < 100 && blockedDomains.any { domain -> host.contains(domain) })
    }

    private fun createAdBlockInterceptor(context: android.content.Context) = Interceptor { chain ->
        // Check Master Toggle
        val prefs = context.getSharedPreferences(PREFS_NAME, android.content.Context.MODE_PRIVATE)
        if (!prefs.getBoolean("enable_ad_block", true)) {
             return@Interceptor chain.proceed(chain.request())
        }

        val url = chain.request().url
        val host = url.host

        if (shouldBlock(host)) {
            return@Interceptor Response.Builder()
                .code(403)
                .protocol(okhttp3.Protocol.HTTP_2)
                .message("Blocked by SlimAdBlock")
                .addHeader("Cache-Control", "no-store") // Prevent caching of blocks
                .body(okhttp3.ResponseBody.create(null, ""))
                .request(chain.request())
                .build()
        }
        
        chain.proceed(chain.request())
    }

    fun provideOkHttpClient(context: android.content.Context): OkHttpClient {
        cachedClient?.let { return it }
        
        loadBlockedDomains(context)
        
        val client = OkHttpClient.Builder()
            .dns(getDns(context)) 
            .addInterceptor(createAdBlockInterceptor(context)) 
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
    fun proxyRequest(context: android.content.Context, request: android.webkit.WebResourceRequest, userAgent: String? = null): android.webkit.WebResourceResponse? {
        val selected = getSelectedDns(context)
        // If "System Default" is selected, return null to let WebView handle it natively
        if (selected.name == "System Default") return null

        // Enforce DNS only for GET to avoid complexity with request bodies
        if (request.method != "GET") return null
        
        val url = request.url.toString()
        // Skip non-http URLs (data:, file:, etc)
        if (!url.startsWith("http")) return null

        try {
            val client = provideOkHttpClient(context)
            val okRequest = okhttp3.Request.Builder()
                .url(url)
                // Forward original headers
                .apply {
                    request.requestHeaders.forEach { (key, value) ->
                        addHeader(key, value)
                    }
                    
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
                    val cookieManager = android.webkit.CookieManager.getInstance()
                    val cookies = cookieManager.getCookie(url)
                    if (!cookies.isNullOrEmpty()) {
                        header("Cookie", cookies)
                    }
                }
                .build()

            val response = client.newCall(okRequest).execute()
            
            // Convert OkHttp Response to WebView Response
            val contentTypeAndCharset = parseContentType(response.header("Content-Type"))
            
            // Map headers for WebView
            val responseHeaders = mutableMapOf<String, String>()
            val cookieManager = android.webkit.CookieManager.getInstance()
            
            response.headers.forEach { pair ->
                val name = pair.first
                val value = pair.second
                
                // MULTI-VALUE HEADER HANDLING (especially Set-Cookie)
                if (responseHeaders.containsKey(name)) {
                    responseHeaders[name] = responseHeaders[name] + "; " + value
                } else {
                    responseHeaders[name] = value
                }

                // SYNC COOKIES BACK: Critical for Cloudflare challenge persistence
                if (name.equals("Set-Cookie", ignoreCase = true)) {
                    cookieManager.setCookie(url, value)
                }
            }
            
            // Ensure CookieManager is flushed to disk/memory
            cookieManager.flush()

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
