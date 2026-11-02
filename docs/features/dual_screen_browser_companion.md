# Dual Screen Browser Companion — Design Sketch

> A design document exploring a **Third-Party Content Stream Contract** for a dual-screen Android WebView browser.
> 
> *Current implementation: The built-in **Bottom Screen Link Navigator** is documented in [bottom_screen_link_navigator.md](bottom_screen_link_navigator.md). On 2026-11-01, the user confirmed successful launch on physical AYN Thor hardware, with the browser on the top screen and the link panel on the bottom screen. The working approach uses `DisplayManager` and an explicitly themed `android.app.Presentation` with deferred `show()`. The third-party content stream below is a separate integration design, not a requirement for this built-in dual-screen UI.*

---

## Third-Party Content Stream Contract

For the implemented **in-process bottom-screen module host**, see [Bottom Screen Plugin Host](bottom_screen_plugin_host.md). Built-in modules share observable page state and browser actions through `BottomScreenServices`; the external Content Provider/broadcast contract described here is a separate companion-app integration path.

The idea is to publish a well-defined contract so that any third-party app can subscribe to a live stream of what your browser is reading — URL, title, links, and body text — and use it to power their own bottom screen companion experience.

---

### JavaScript Extraction

On every `onPageFinished`, the browser will execute a single-pass extraction script to build the page metadata, links, and text preview:

```javascript
(function() {
    const title = document.title || "";
    const url = window.location.href || "";
    const bodyText = document.body ? document.body.innerText : "";
    
    // Extract language (with a fallback)
    const lang = document.documentElement.lang || document.body?.getAttribute('lang') || 'en';
    
    // Word count calculation
    const words = bodyText.trim().split(/\s+/).filter(w => w.length > 0);
    const wordCount = words.length;
    
    // Extract links with local context
    const links = Array.from(document.querySelectorAll('a[href]'))
        .map(a => {
            const heading = a.closest('section, article, div')
                ?.querySelector('h1, h2, h3')?.innerText ?? null;
            return {
                text: a.innerText.trim(),
                href: a.href,
                section: heading,
                isExternal: !a.href.startsWith(window.location.origin),
                isNav: a.closest('nav, header, footer') !== null
            };
        })
        .filter(l => l.text.length > 2 && l.text.length < 120);
        
    return JSON.stringify({
        url: url,
        title: title,
        lang: lang,
        word_count: wordCount,
        body_preview: bodyText.substring(0, 20000), // Cap body preview to 20k chars
        links: links
    });
})()
```

---

### Payload Mechanics: The Hybrid Approach

To resolve the constraints of Android IPC and size limitations:

* **The Problem:** Android Intent payloads are sent via the binder transaction buffer, which is shared across the process and capped at **1MB**. Attempting to broadcast large JSON blobs (e.g., thousands of extracted links or a full article body preview) will trigger a `TransactionTooLargeException` and crash the application.
* **The Solution (Hybrid Model):**
  1. **Broadcast Intent (The Ping):** The browser fires a lightweight, low-overhead intent containing only the primary metadata.
  2. **Content Provider (The Pull):** The companion app hears the broadcast and queries the browser's Content Provider to pull details (e.g., links, full body text) only when needed.

#### The Broadcast Payload (Ping)
```json
{
  "url": "https://example.com/article",
  "title": "Article Title",
  "timestamp": 1718123456789
}
```

#### The Content Provider Queries (Pull)
* `content://com.squirrelly.slimbrowser.provider/current_page` -> Returns URL, Title, Language, Word Count.
* `content://com.squirrelly.slimbrowser.provider/links` -> Returns a cursor of links (Text, Href, Section, isExternal).
* `content://com.squirrelly.slimbrowser.provider/body` -> Returns the visible page text chunk.

---

### Sync & Lifecycle Scenarios

The combination of in-memory caching and the Content Provider ensures companion sync in all common lifecycle events:

1. **Page Reload:**
   * Browser reloads -> `onPageFinished` fires -> JS extracts new content -> cache is overwritten -> new `PAGE_FINISHED` broadcast is sent. Companion pulls fresh data.
2. **Browser Restart:**
   * Browser dies and restarts -> `TabManager` restores session -> WebView loads URL -> triggers `onPageFinished` -> sends broadcast. Companion gets updated.
3. **Companion Restart (The Cold Start):**
   * If the companion app is killed and restarted while the browser remains active, it doesn't wait for a new broadcast. Upon launch, it immediately queries the browser's Content Provider. Because the browser has the active state cached in memory, it serves the data instantly.

---

### Broadcast Lifecycle Triggers

We will limit broadcasts to key lifecycle milestones to keep system resource usage low.

*Note on Tabs:* Because Slim Browser uses a single-WebView "pseudo-tab" architecture, switching tabs calls `webView.loadUrl(...)` under the hood. This naturally triggers standard page load lifecycle events, making a separate `TAB_CHANGED` event redundant.

| Broadcast Action | Trigger Event | Description |
|------------------|---------------|-------------|
| `com.squirrelly.slimbrowser.PAGE_LOADING` | `onPageStarted` | Fired when a page load begins (including pseudo-tab switches). Companion app can show a loading/shimmer state. |
| `com.squirrelly.slimbrowser.PAGE_FINISHED` | `onPageFinished` | Fired when a page completes loading and Javascript has finished extracting links/text. |
| `com.squirrelly.slimbrowser.PAGE_FAILED` | `onReceivedError` | Fired when a load fails (network down, 404, etc.). Companion app can transition to an error/empty state. |

---

## Implementation Specifications (Chosen Hybrid Model)

The following components define the technical interface for the Content Stream Contract:

### 1. Broadcast Intents (Pings)

The browser fires a system-wide implicit broadcast to signal state changes.

* **Action:** `com.squirrelly.slimbrowser.PAGE_FINISHED`
* **Extras:**
  * `url` (String): The active webpage URL.
  * `title` (String): The webpage document title.
  * `timestamp` (Long): System time in milliseconds when the event was recorded.

#### Broadcaster implementation (in Slim Browser):
```kotlin
val intent = Intent("com.squirrelly.slimbrowser.PAGE_FINISHED").apply {
    putExtra("url", url)
    putExtra("title", title)
    putExtra("timestamp", System.currentTimeMillis())
}
sendBroadcast(intent)
```

#### Receiver implementation (in Companion App):
```kotlin
val receiver = object : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val url = intent.getStringExtra("url")
        val timestamp = intent.getLongExtra("timestamp", 0L)
        // Safe to query Content Provider here to pull links or body text
    }
}
registerReceiver(receiver, IntentFilter("com.squirrelly.slimbrowser.PAGE_FINISHED"))
```

### 2. Content Provider (Pull API)

Exposes the in-memory cache of the currently active page.

* **Authority:** `com.squirrelly.slimbrowser.provider`
* **Endpoints:**
  * `content://com.squirrelly.slimbrowser.provider/currentpage` -> Cursor contains: `url` (TEXT), `title` (TEXT), `lang` (TEXT), `word_count` (INTEGER)
  * `content://com.squirrelly.slimbrowser.provider/links` -> Cursor rows contain: `text` (TEXT), `href` (TEXT), `section` (TEXT), `is_external` (INTEGER)
  * `content://com.squirrelly.slimbrowser.provider/body` -> Cursor contains: `body_preview` (TEXT)

---

### Integration Permission Model: A Staged Approach

Because broadcasting page URLs and titles has privacy implications (any malicious app could listen to a user's browsing history), we will implement security in stages:

#### Stage 1: Foundation (Open & Easy Development)
* **Design:** Send broadcasts with no custom permissions enforced in the intent.
* **Benefit:** Allows rapid local prototyping of both the browser and companion app without fighting manifest setup.
* **Risk:** Temporary exposure of browsing metadata to other apps on the development device.

#### Stage 2: Hardening (Production Security)
We will introduce manifest-level security. This is non-brittle and can be layered in cleanly after the core logic is verified:
1. **Custom Permission:** Declare `com.squirrelly.slimbrowser.permission.READ_CONTENT` in the browser.
2. **Settings Toggle:** Add a setting in the browser: *"Allow companion integrations"*. If disabled, the browser does not send broadcasts and restricts Content Provider queries.
3. **Future Considerations:** Package signature validation, targeted explicit intents, and runtime approval dialogs can be added here without affecting Phase 1.

---

### What Third-Party Companion Apps Could Build With This

| App Idea | Data Used |
|----------|-----------|
| Link navigator | Queries `/links` |
| Dictionary / word lookup | Queries `/body` |
| Reading time estimator | Queries `/currentpage` word count |
| Language translator | Queries `/body` + lang |
| Bookmark / read-later manager | Intent extras (`url` + `title`) |

---

## Architectural Decisions Log (ADL)

### 1. IPC Protocol Choice

| IPC Approach | Complexity | Large Payloads? | Cold-Start Sync? | Multi-Device? | Selection | Decision Rationale |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| **A: Broadcast Intents Only** | Low | ❌ No (1MB limit) | ❌ No (Misses past events) | ❌ No | Rejected | High risk of `TransactionTooLargeException` crashes and no way to sync on cold boot. |
| **B: Content Provider Only** | Medium |  Yes |  Yes | ❌ No | Rejected | Lacks real-time push triggers. Companion app would have to constantly poll the browser. |
| **C: Local WebSocket Server** | High |  Yes |  Yes |  Yes | **Deferred** | Great for multi-device/watch/web companion setups, but over-engineered for Phase 1. |
| **D: AIDL (Bound Service)** | High |  Yes |  Yes | ❌ No | Rejected | Robust, but requires complex AIDL bindings which increases friction for third-party developers. |
| **E: Combined Hybrid (Intent + Provider)** | **Medium** | ** Yes** | ** Yes** | ❌ No | **Chosen (Phase 1)** | **Best balance: lightweight real-time pings to notify, and safe Content Provider queries to retrieve links/text.** |

### 2. Payload Serialization Choice

| Payload Format | Complexity | Parsing Friction | Extensibility | Selection | Decision Rationale |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **Option A: Pure JSON String** | Low | Medium | High | Rejected | Packing the whole payload as a JSON string works, but causes unnecessary parsing overhead on lightweight pings. |
| **Option B: Pure Distinct Extras** | High | Low | Low | Rejected | Difficult to represent nested object structures (like the `links` list of title/url/section metadata) in standard Intent Extras. |
| **Option C: Hybrid Format** | **Medium** | **Low** | **High** | **Chosen (Phase 1)** | **Pings use standard primitive extras (`url`, `title`). The Content Provider returns flat tables for basic metadata and link queries.** |

---

## Pre-requisites & Tab Restore Bugfix

To ensure the companion app can properly sync on cold restarts, we must fix the tab restoration bug in Slim Browser's pseudo-tab implementation:

* **The Issue:** `TabManager.saveState(this)` is only called in `onStop()` and `onDestroy()`. If the user force-closes the browser (swiping it away from the Recents menu), the OS kills the process immediately via `SIGKILL`, bypassing these lifecycle events. The last active URL is never written to disk.
* **The Solution:** Auto-save tab states to disk immediately following any mutation. In [MainActivity.kt](file:///c:/Users/Squirrelly/Documents/Coding/Projects/Android/slim-browser/app/src/main/java/com/squirrelly/slimbrowser/ui/MainActivity.kt), call `TabManager.saveState(this)` asynchronously immediately after executing:
  * `TabManager.updateCurrentTab(...)` (when a page finishes loading or resolving its title)
  * `TabManager.addTab(...)` (when a new tab is created)
  * `TabManager.switchTo(...)` (when switching active tabs)
  * `TabManager.closeTab(...)` (when closing a tab)
  * `TabManager.insertTab(...)` (when restoring/undoing a closed tab)

---

## Codebase Analysis & Feasibility

We analyzed the current codebase of **Slim Browser** to assess implementation feasibility:

1. **ExoPlayer Removal:** 
   * **Location:** We will remove `androidx.media3` dependencies from [build.gradle.kts](file:///c:/Users/Squirrelly/Documents/Coding/Projects/Android/slim-browser/app/build.gradle.kts).
   * **Code Cleanup:** Remove `VideoPlayerManager` and occurrences of `playerView` / custom layout settings in [MainActivity.kt](file:///c:/Users/Squirrelly/Documents/Coding/Projects/Android/slim-browser/app/src/main/java/com/squirrelly/slimbrowser/ui/MainActivity.kt) and [activity_main.xml](file:///c:/Users/Squirrelly/Documents/Coding/Projects/Android/slim-browser/app/src/main/res/layout/activity_main.xml).
   * **Verification:** Externalizing videos to dedicated system players already works via intent forwarding in `shouldOverrideUrlLoading`.

2. **AdBlock Preservation:**
   * Toggleable AdBlock will remain intact in `NetworkManager` and custom `WebViewClient` setup, as it is self-contained and does not conflict with content broadcasting.

3. **Single-Screen Native Compatibility:**
   * The Hybrid Model ensures compatibility across all form factors. A companion app on single-screen displays can sit alongside the browser in split-screen or overlay windows.

---

## Summary

| Phase | Component | Action |
|-------|-----------|--------|
| **Phase 1** | Bugfix | Fix pseudo-tab state restoration via immediate auto-save in `MainActivity`. |
| **Phase 1** | Intent Pings | Broadcast `PAGE_LOADING`, `PAGE_FINISHED`, and `PAGE_FAILED`. |
| **Phase 1** | Content Provider | Expose tables for current page details, parsed links, and body content. |
| **Phase 2** | Security | Implement custom permission and user opt-in toggle settings. |
