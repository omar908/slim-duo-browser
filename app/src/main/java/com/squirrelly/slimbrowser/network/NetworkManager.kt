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
 * 1. Cloudflare DNS (1.1.1.1) for speed and privacy.
 * 2. AdBlock Interceptor to strip ads and trackers.
 * 3. Connection Pooling (HTTP/2).
 */
object NetworkManager {

    private const val CACHE_SIZE = 50L * 1024 * 1024 // 50MB Cache
    
    // Cloudflare DNS over HTTPS
    private val dns by lazy {
        DnsOverHttps.Builder()
            .client(OkHttpClient.Builder().build())
            .url("https://1.1.1.1/dns-query".toHttpUrl())
            .bootstrapDnsHosts(
                InetAddress.getByName("1.1.1.1"),
                InetAddress.getByName("1.0.0.1"),
                InetAddress.getByName("2606:4700:4700::1111"),
                InetAddress.getByName("2606:4700:4700::1001")
            )
            .build()
    }

    private val blockedDomains = HashSet<String>()
    private var updateJob: kotlinx.coroutines.Job? = null
    private val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO)
    
    // Reputable sources for hosts files
    private val DEFAULT_SOURCES = listOf(
        "https://raw.githubusercontent.com/StevenBlack/hosts/master/hosts",
        "https://adaway.org/hosts.txt",
        "https://raw.githubusercontent.com/Tiuxo/hosts/master/ads", // Added: Tiuxo
        "https://pgl.yoyo.org/adservers/serverlist.php?hostformat=hosts&showintro=0&mimetype=plaintext" // Added: Yoyo
    )
    
    // Custom Sources Pref Key
    private const val KEY_CUSTOM_SOURCES = "custom_blocklist_sources"

    fun getCustomSources(context: android.content.Context): Set<String> {
        return context.getSharedPreferences(PREFS_NAME, android.content.Context.MODE_PRIVATE)
            .getStringSet(KEY_CUSTOM_SOURCES, emptySet()) ?: emptySet()
    }

    fun addCustomSource(context: android.content.Context, url: String) {
        val prefs = context.getSharedPreferences(PREFS_NAME, android.content.Context.MODE_PRIVATE)
        val current = prefs.getStringSet(KEY_CUSTOM_SOURCES, HashSet())?.toMutableSet() ?: HashSet()
        current.add(url)
        prefs.edit().putStringSet(KEY_CUSTOM_SOURCES, current).apply()
    }

    fun removeCustomSource(context: android.content.Context, url: String) {
        val prefs = context.getSharedPreferences(PREFS_NAME, android.content.Context.MODE_PRIVATE)
        val current = prefs.getStringSet(KEY_CUSTOM_SOURCES, HashSet())?.toMutableSet() ?: HashSet()
        current.remove(url)
        prefs.edit().putStringSet(KEY_CUSTOM_SOURCES, current).apply()
    }
    
    fun getAllSources(context: android.content.Context): List<String> {
        val custom = getCustomSources(context)
        return DEFAULT_SOURCES + custom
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
                val allSources = getAllSources(context)
                
                allSources.forEachIndexed { index, sourceUrl ->
                    // Make name readable
                    val readableName = when {
                        sourceUrl.contains("StevenBlack") -> "StevenBlack Repo"
                        sourceUrl.contains("adaway") -> "AdAway Repo"
                        sourceUrl.contains("Tiuxo") -> "Tiuxo Ads"
                        sourceUrl.contains("yoyo.org") -> "Yoyo Ads"
                        else -> "Custom Source ${index + 1}"
                    }
                    
                    listener.onProgress("Fetching source ${index + 1}/${allSources.size}:\n$readableName")
                    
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
            if (!trimmed.startsWith("#") && trimmed.isNotEmpty()) {
                // Supports "0.0.0.0 domain.com" or just "domain.com" if source varies
                // Standard hosts is "0.0.0.0 domain" or "127.0.0.1 domain"
                val parts = trimmed.split("\\s+".toRegex())
                if (parts.size >= 2 && (parts[0] == "0.0.0.0" || parts[0] == "127.0.0.1")) {
                    destination.add(parts[1])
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
               || (blockedDomains.size < 100 && blockedDomains.any { host.contains(it) })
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
        loadBlockedDomains(context)
        
        return OkHttpClient.Builder()
            .dns(dns) 
            .addInterceptor(createAdBlockInterceptor(context)) 
            .cache(okhttp3.Cache(context.cacheDir, CACHE_SIZE)) 
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }
}
