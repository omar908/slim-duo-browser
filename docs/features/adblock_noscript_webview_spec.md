# AdBlock & NoScript — Native WebView Implementation Spec

> How to implement AdBlock-style request blocking and NoScript-style script/content
> trust management natively in an Android WebView browser — without Chrome extensions.

---

## How WebView Request Interception Works

WebView does **not** have a built-in blocklist. What it provides is a hook called
`shouldInterceptRequest` inside `WebViewClient`. This method fires **before every
network request the page makes** — scripts, images, fonts, iframes, XHR calls, everything.

You return `null` to let the request through, or return a `WebResourceResponse` to
intercept/block it:

```kotlin
webView.webViewClient = object : WebViewClient() {
    override fun shouldInterceptRequest(
        view: WebView,
        request: WebResourceRequest
    ): WebResourceResponse? {
        // Your logic here
        // Return null = allow
        // Return WebResourceResponse(null, null, null) = block (empty response)
        return null
    }
}
```

This single hook is the foundation for both AdBlock and NoScript behavior.

> ⚠️ **Important:** `shouldInterceptRequest` runs on a **background thread**, not the
> main thread. All data it reads (block lists, trust lists) must be thread-safe.

---

---

## Part 1: AdBlock

### What AdBlock Actually Does

1. Maintains a large list of URL patterns known to serve ads and trackers (EasyList)
2. Intercepts every network request and checks it against the list
3. Blocks matching requests before they load
4. Cosmetically hides empty containers left behind by blocked elements

None of this requires a Chrome extension. It maps directly to WebView APIs.

---

### Step 1: Get the Filter Lists

AdBlock uses open, community-maintained filter lists. You don't need AdBlock's extension
at all — just the lists themselves.

| List | What it blocks | URL |
|------|----------------|-----|
| **EasyList** | Ads | `https://easylist.to/easylist/easylist.txt` |
| **EasyPrivacy** | Trackers | `https://easylist.to/easylist/easyprivacy.txt` |
| **Peter Lowe's list** | Ads + trackers | `https://pgl.yoyo.org/adservers/serverlist.php?mimetype=plaintext` |

These are plain text files. Download them at install time and refresh periodically
(weekly is standard).

---

### Step 2: Parse the Filter Rules

EasyList uses the Adblock Plus filter syntax. The most important rule types:

```
||ads.example.com^          → block any request to this domain
||cdn.tracker.io^           → block this domain entirely
/banner_ad.                 → block any URL containing this string
@@||safe.example.com^       → whitelist (never block this)
##.ad-container             → cosmetic rule (CSS selector to hide)
#@#.ad-container            → cosmetic exception
```

A practical parser for the most impactful rules:

```kotlin
data class FilterRule(
    val pattern: String,
    val isDomainBlock: Boolean,   // starts with ||
    val isWhitelist: Boolean,     // starts with @@
    val isCosmetic: Boolean       // contains ##
)

fun parseEasyList(raw: String): List<FilterRule> {
    return raw.lines()
        .filter { line ->
            line.isNotBlank() &&
            !line.startsWith("!") &&   // comments
            !line.startsWith("[")      // headers
        }
        .map { line ->
            FilterRule(
                pattern = line.trimStart('@', '|').trimEnd('^'),
                isDomainBlock = line.startsWith("||"),
                isWhitelist = line.startsWith("@@"),
                isCosmetic = line.contains("##")
            )
        }
}
```

> **Performance note:** EasyList has 75,000+ rules. Do NOT loop through all of them
> per request. Build a `HashSet` of exact domains for O(1) domain lookups, and keep
> a smaller list of pattern rules for substring matching.

---

### Step 3: Efficient Data Structures

```kotlin
class BlockListEngine {
    // O(1) domain lookups — covers ~80% of blocks
    private val blockedDomains = HashSet<String>()

    // Smaller set for pattern matching
    private val patternRules = mutableListOf<Regex>()

    // Whitelisted domains — checked first
    private val whitelistedDomains = HashSet<String>()

    // Cosmetic rules per domain
    val cosmeticRules = HashMap<String, List<String>>()

    fun load(rules: List<FilterRule>) {
        rules.forEach { rule ->
            when {
                rule.isWhitelist -> whitelistedDomains.add(rule.pattern)
                rule.isCosmetic -> { /* handle separately */ }
                rule.isDomainBlock -> blockedDomains.add(rule.pattern)
                else -> patternRules.add(Regex(rule.pattern, RegexOption.IGNORE_CASE))
            }
        }
    }

    fun shouldBlock(url: String, host: String): Boolean {
        if (whitelistedDomains.contains(host)) return false
        if (blockedDomains.contains(host)) return true
        return patternRules.any { it.containsMatchIn(url) }
    }
}
```

---

### Step 4: Wire Into shouldInterceptRequest

```kotlin
override fun shouldInterceptRequest(
    view: WebView,
    request: WebResourceRequest
): WebResourceResponse? {
    val url = request.url.toString()
    val host = request.url.host ?: return null

    if (blockListEngine.shouldBlock(url, host)) {
        // Return empty blocked response
        return WebResourceResponse(
            "text/plain",
            "utf-8",
            ByteArrayInputStream("".toByteArray())
        )
    }

    return null // allow
}
```

---

### Step 5: Cosmetic Filtering (Hide Empty Ad Containers)

After blocking network requests, some pages leave behind empty `<div>` placeholders.
Inject a JS snippet on every page load to hide them:

```kotlin
override fun onPageFinished(view: WebView, url: String) {
    val cosmeticSelectors = blockListEngine.getCosmeticRules(url)
    if (cosmeticSelectors.isNotEmpty()) {
        val css = cosmeticSelectors.joinToString(", ")
        val js = """
            (function() {
                const style = document.createElement('style');
                style.textContent = '$css { display: none !important; }';
                document.head.appendChild(style);
                
                // MutationObserver for dynamically injected ads (SPAs)
                new MutationObserver(() => {
                    document.querySelectorAll('$css').forEach(el => {
                        el.style.display = 'none';
                    });
                }).observe(document.body, { childList: true, subtree: true });
            })();
        """.trimIndent()
        view.evaluateJavascript(js, null)
    }
}
```

---

### Step 6: Keeping Lists Updated

```kotlin
class FilterListUpdater(private val context: Context) {
    // Run this in a background coroutine on app start
    suspend fun updateIfStale() {
        val lastUpdate = prefs.getLong("last_filter_update", 0)
        val weekInMs = 7 * 24 * 60 * 60 * 1000L
        if (System.currentTimeMillis() - lastUpdate > weekInMs) {
            downloadAndCache(EASYLIST_URL, "easylist.txt")
            downloadAndCache(EASYPRIVACY_URL, "easyprivacy.txt")
            prefs.edit().putLong("last_filter_update", System.currentTimeMillis()).apply()
        }
    }
}
```

Bundle a copy of the lists in `assets/` as a fallback for first run with no network.

---

### AdBlock Summary

| Component | Approach | Notes |
|-----------|----------|-------|
| Rule source | EasyList (open, free) | Download + cache locally |
| Domain blocking | HashSet O(1) lookup | Covers ~80% of ads |
| Pattern blocking | Regex list | Covers remaining cases |
| Cosmetic filtering | JS injection + MutationObserver | Hides leftover containers |
| List updates | Background coroutine, weekly | Bundle fallback in assets |
| Performance | Background thread safe | shouldInterceptRequest is already off main thread |

**Estimated implementation time: 1–2 days**

---

---

## Part 2: NoScript

### What NoScript Actually Does

NoScript's core behavior is a **content trust system**:

- By default, block JavaScript, iframes, web fonts, and media from **all unknown domains**
- Maintain a **per-domain trust list** (trusted / untrusted / temporarily trusted)
- When blocked content is detected, show the user a UI to allow/block per domain
- Trust decisions persist across sessions (or optionally only for the current session)

The bottom screen of your dual-screen browser is a **perfect native home** for this UI.

---

### The Trust Model

Every domain a page touches falls into one of four states:

| State | Behavior | Persistence |
|-------|----------|-------------|
| **Trusted** | Allow all content | Saved to disk |
| **Temporarily trusted** | Allow until navigation away | In-memory only |
| **Untrusted** (default) | Block scripts/frames/fonts | Saved to disk |
| **Custom** | Allow some content types, block others | Saved to disk |

---

### Step 1: The Trust Store

```kotlin
enum class TrustLevel { TRUSTED, TEMP_TRUSTED, UNTRUSTED, CUSTOM }

data class DomainPolicy(
    val domain: String,
    val trust: TrustLevel,
    val allowScript: Boolean = false,
    val allowFrame: Boolean = false,
    val allowFont: Boolean = false,
    val allowMedia: Boolean = false
)

class TrustStore(private val prefs: SharedPreferences) {

    // Persisted policies
    private val policies = HashMap<String, DomainPolicy>()

    // Session-only temp trust (cleared on new top-level navigation)
    private val tempTrusted = HashSet<String>()

    fun isTrusted(domain: String): Boolean {
        if (tempTrusted.contains(domain)) return true
        return policies[domain]?.trust == TrustLevel.TRUSTED
    }

    fun getPolicy(domain: String): DomainPolicy {
        return policies[domain] ?: DomainPolicy(domain, TrustLevel.UNTRUSTED)
    }

    fun trustDomain(domain: String, permanent: Boolean) {
        if (permanent) {
            policies[domain] = DomainPolicy(domain, TrustLevel.TRUSTED,
                allowScript = true, allowFrame = true, allowFont = true, allowMedia = true)
            persist()
        } else {
            tempTrusted.add(domain)
        }
    }

    fun untrustDomain(domain: String) {
        policies[domain] = DomainPolicy(domain, TrustLevel.UNTRUSTED)
        tempTrusted.remove(domain)
        persist()
    }

    fun clearTempTrust() {
        tempTrusted.clear()
    }

    private fun persist() {
        prefs.edit().putString("policies", Gson().toJson(policies)).apply()
    }
}
```

---

### Step 2: Detecting Content Type in shouldInterceptRequest

WebView's `WebResourceRequest` gives you the URL but not always the content type.
You infer it from URL pattern and request headers:

```kotlin
enum class ContentType { SCRIPT, FRAME, FONT, MEDIA, IMAGE, OTHER }

fun inferContentType(request: WebResourceRequest): ContentType {
    val url = request.url.toString().lowercase()
    val accept = request.requestHeaders["Accept"] ?: ""

    return when {
        url.endsWith(".js") || url.contains(".js?") -> ContentType.SCRIPT
        accept.contains("text/html") -> ContentType.FRAME
        url.endsWith(".woff") || url.endsWith(".woff2") ||
        url.endsWith(".ttf") || url.endsWith(".eot") -> ContentType.FONT
        url.endsWith(".mp4") || url.endsWith(".webm") ||
        url.endsWith(".mp3") -> ContentType.MEDIA
        url.endsWith(".png") || url.endsWith(".jpg") ||
        url.endsWith(".gif") || url.endsWith(".webp") -> ContentType.IMAGE
        else -> ContentType.OTHER
    }
}
```

---

### Step 3: Wire Into shouldInterceptRequest

```kotlin
override fun shouldInterceptRequest(
    view: WebView,
    request: WebResourceRequest
): WebResourceResponse? {
    val host = request.url.host ?: return null
    val type = inferContentType(request)

    // Images are always allowed (NoScript default behavior)
    if (type == ContentType.IMAGE || type == ContentType.OTHER) return null

    val policy = trustStore.getPolicy(host)

    val shouldBlock = when (type) {
        ContentType.SCRIPT -> !policy.allowScript && !trustStore.isTrusted(host)
        ContentType.FRAME  -> !policy.allowFrame  && !trustStore.isTrusted(host)
        ContentType.FONT   -> !policy.allowFont   && !trustStore.isTrusted(host)
        ContentType.MEDIA  -> !policy.allowMedia  && !trustStore.isTrusted(host)
        else -> false
    }

    if (shouldBlock) {
        // Track this blocked domain so UI can show it
        blockedDomainsOnPage.add(host)
        notifyBottomScreen(host, type)
        return WebResourceResponse(
            "text/plain", "utf-8",
            ByteArrayInputStream("".toByteArray())
        )
    }

    return null
}
```

---

### Step 4: The Bottom Screen UI

This is where your dual-screen setup shines. NoScript's popup becomes a persistent
panel on the bottom screen, showing all domains the current page contacted:

```
┌─────────────────────────────────────────────┐
│  Scripts on this page                       │
├─────────────────────────────────────────────┤
│  ✅ example.com          [Trusted]          │
│  🚫 cdn.tracking.io      [Blocked] [Allow▼] │
│  🚫 fonts.gstatic.com    [Blocked] [Allow▼] │
│  🚫 player.vimeo.com     [Blocked] [Allow▼] │
├─────────────────────────────────────────────┤
│  [Trust all on this page]  [Block all]      │
└─────────────────────────────────────────────┘
```

The `[Allow▼]` dropdown offers:
- **Allow temporarily** (this session only)
- **Allow always** (saved permanently)
- **Allow only scripts** (custom policy)

When the user makes a choice, the top screen WebView reloads the page automatically
so newly-trusted content loads:

```kotlin
fun onUserTrustDecision(domain: String, permanent: Boolean) {
    trustStore.trustDomain(domain, permanent)
    runOnUiThread {
        webView.reload()
    }
}
```

---

### Step 5: Handling the Top-Level Page Domain

The domain of the page itself (e.g. `example.com` when visiting `https://example.com`)
should be **auto-trusted** for its own scripts, since blocking the page's own JS
usually breaks it entirely — matching NoScript's default behavior:

```kotlin
override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
    trustStore.clearTempTrust()
    blockedDomainsOnPage.clear()

    // Auto-trust the top-level domain for its own content
    val topLevelHost = Uri.parse(url).host ?: return
    trustStore.trustDomain(topLevelHost, permanent = false)
}
```

---

### Step 6: Persisted Trusted Sites (The Allow List)

Pre-populate with commonly trusted CDNs that break pages if blocked, similar to
NoScript's default trusted list:

```kotlin
val defaultTrustedDomains = listOf(
    "cdn.jsdelivr.net",
    "cdnjs.cloudflare.com",
    "ajax.googleapis.com",
    "fonts.googleapis.com",   // optional — NoScript blocks these by default
    "unpkg.com"
)
```

Let users manage their full trust list in Settings.

---

### NoScript Summary

| Component | Approach | Notes |
|-----------|----------|-------|
| Script blocking | `shouldInterceptRequest` + content type inference | Background thread safe |
| Trust store | `SharedPreferences` + in-memory temp set | Persisted across sessions |
| Per-domain UI | Bottom screen persistent panel | Native dual-screen advantage |
| Top-level auto-trust | `onPageStarted` hook | Prevents page self-breakage |
| Reload on trust change | `webView.reload()` | Loads newly allowed content |
| Default trusted list | Bundled common CDNs | User editable in settings |

**Estimated implementation time: 3–5 days for solid coverage**

---

---

## Combining Both

AdBlock and NoScript complement each other well and share infrastructure:

```
shouldInterceptRequest fires
        ↓
1. Check whitelist (user-trusted domains) → allow immediately
        ↓
2. Run AdBlock filter engine → block if matched
        ↓
3. Run NoScript trust check → block if untrusted content type
        ↓
4. Allow
```

They share the same `shouldInterceptRequest` override — just chain the checks.
The bottom screen panel can toggle between **Ad Block stats** (requests blocked count,
domains blocked) and **NoScript panel** (per-domain trust controls) with a tab or swipe.

---

## Overall Architecture Summary

```
WebViewClient.shouldInterceptRequest
    ├── AdBlock Engine
    │     ├── BlockedDomains (HashSet)
    │     ├── PatternRules (Regex list)
    │     └── Cosmetic Rules (JS injection on page finish)
    │
    └── NoScript Engine
          ├── TrustStore (SharedPreferences + in-memory temp)
          ├── ContentType inference
          └── Bottom screen notification → user trust UI

Bottom Screen (Presentation)
    ├── Tab: Ad Block — blocked request count, toggle on/off
    └── Tab: NoScript — per-domain trust panel, allow/block controls
```

| Feature | Implementation | Estimated Time |
|---------|----------------|----------------|
| AdBlock (domain blocking) | HashSet + shouldInterceptRequest | 0.5 days |
| AdBlock (pattern rules) | Regex + EasyList parser | 0.5 days |
| AdBlock (cosmetic filtering) | JS injection + MutationObserver | 0.5 days |
| NoScript (script blocking) | shouldInterceptRequest + type inference | 1 day |
| NoScript (trust store) | SharedPreferences | 0.5 days |
| NoScript (bottom screen UI) | Presentation panel | 1–2 days |
| List auto-update | Background coroutine | 0.5 days |
| **Total** | | **~5–6 days** |
