# Bottom Screen Link Navigator — Architecture & Implementation Specification

> **Target:** Android 13 (API 33+)  
> **Platforms:** AYN Thor (True Dual-Screen Handheld), Foldables (Book Mode), and Single-Screen Android Devices  
> **Status:** Implemented & Verified on physical AYN Thor hardware (Phase 1 complete)

> **Architecture update:** The secondary Presentation now hosts reusable built-in modules, with `LinkNavigatorModule` as the first registration. See [Bottom Screen Plugin Host](bottom_screen_plugin_host.md) for the module API, page state, lifecycle, and extension guide. The user has also confirmed that the host refactor works on physical AYN Thor hardware.

---

## Confirmed Working Approach — AYN Thor (2026-11-01)

The user confirmed on physical AYN Thor hardware that the latest fix allows the app to open successfully, with the browser on the top screen and the link navigator panel on the bottom screen. This is the working baseline for future dual-screen changes.

The implementation uses the following path:

1. `DisplayModeHelper` discovers the first display whose ID differs from `Display.DEFAULT_DISPLAY` through `DisplayManager`. Secondary-display mode takes priority over foldable and single-screen modes; the bottom screen ID is discovered rather than hard-coded.
2. `MainActivity.setupNavigatorForMode()` hides the primary screen's navigator bottom sheet and its coordinator, keeping the top display dedicated to the browser.
3. `BottomScreenPresentation` renders `panel_link_navigator` on the discovered secondary display within the same app. It uses `Presentation(outerContext, display, R.style.Theme_SlimBrowser)` to supply the Material theme explicitly.
4. `createAndShow()` queues `show()` with `Handler(Looper.getMainLooper()).post { ... }`, allowing the host Activity window to become ready before showing the companion. Preserve both the explicit theme and deferred show from fix `dd6d7e6`.
5. The bottom panel shares `LinkNavigatorViewModel` with the host Activity, hides its drag handle and close button, and forwards link taps to the top screen's `webView.loadUrl(link.href)`.

This built-in companion does not require a separate Activity or companion app, or the proposed third-party broadcast/Content Provider contract in [Dual Screen Browser Companion](dual_screen_browser_companion.md).

**Verification scope:** This confirmation covers successful app launch and the correct placement of the browser and link panel on the two screens. Link tapping, search, page refresh, background/resume, and display reconnection remain useful regression checks; this report does not establish that those scenarios were all exercised.

### Foreground restoration follow-up

The user subsequently reported that leaving the app and returning to the existing Activity did not restore the bottom panel. `onStop()` dismissed the Presentation and stopped display monitoring, while monitoring previously started only in `onCreate()`.

Display monitoring now starts in `onStart()` and stops in `onStop()`. Each foreground entry re-evaluates the connected displays and recreates the secondary Presentation when appropriate. The explicit theme and deferred `show()` remain in place; the queued show also checks that the host is still at least `STARTED` to avoid opening a stale panel after backgrounding. This follows Activity visibility rather than individual window-focus changes, which can occur while interacting with the bottom panel or dialogs.

The user confirmed on physical AYN Thor hardware that this fix restores the bottom panel when returning to the app without closing it. Automated test execution was blocked by Gradle's "Unable to establish loopback connection" startup error.

Hardware regression check: launch on the Thor, press Home or switch to another app, then return through Recents without closing Slim Browser. Confirm that the bottom panel reappears, the top page is retained, and link taps still navigate the top WebView. Repeat the round trip and check background/resume with the secondary screen unavailable.

---

## 1. Overview & Dual-Screen Vision

The **Bottom Screen Link Navigator** extracts all meaningful hyperlinks from the webpage active in the top-screen `WebView`, organizes them intelligently by DOM section, and presents them for one-tap navigation.

On dual-screen hardware such as the **AYN Thor**, the navigator runs as a native companion interface on the bottom 4-inch touch panel — the browser occupies the top 6-inch display, and the link list lives persistently on the bottom screen. Users can browse, search, and tap links without ever occluding the main page. This matches how dual-screen game frontends (e.g. Cocoon) operate on the same hardware.

---

## 2. Hardware & Display Architecture

Android devices with multiple screen surfaces fall into two distinct hardware classes:

```
                  ┌─────────────────────────────────────────────────────────┐
                  │                 Android Display Subsystem               │
                  └────────────────────────────┬────────────────────────────┘
                                               │
                      ┌────────────────────────┴────────────────────────┐
                      ▼                                                 ▼
        ┌───────────────────────────┐                     ┌───────────────────────────┐
        │  True Multi-Display HW    │                     │    Foldable / Book-Mode   │
        │  (e.g., AYN Thor)         │                     │  (e.g., Galaxy Fold)      │
        ├───────────────────────────┤                     ├───────────────────────────┤
        │ • 2 distinct displays     │                     │ • 1 logical display       │
        │ • DisplayManager (ID 0, 1)│                     │ • Physical hinge feature  │
        │ • android.app.Presentation│                     │ • Jetpack WindowManager   │
        │ • Persistent companion    │                     │ • FoldingFeature          │
        └───────────────────────────┘                     └───────────────────────────┘
```

### A. True Multi-Display Devices (AYN Thor, AYANEO Pocket DS) — ✅ Verified

* **Hardware:** Two physically independent display panels. Display ID 0 is the primary 6-inch top screen; Display ID 1+ is the secondary 4-inch bottom touch screen.
* **Key fact:** These devices are **not foldables**. Jetpack WindowManager's `FoldingFeature` **never emits** events on them — they have two distinct panels, not one continuous screen with a hinge.
* **Presentation Engine:** Companion UI on the bottom screen is rendered via **`android.app.Presentation`** targeting the secondary display obtained from `DisplayManager`.
* **Touch & Interaction:** Android supports concurrent touch input across both displays. Tapping a link on the bottom screen invokes `webView.loadUrl()` on the top-screen Activity.

### B. Foldable / Flexible Screen Devices (Book Mode)

* **Hardware:** A single logical Android display spanning two screen halves across a mechanical hinge.
* **Detection:** Detected via Jetpack WindowManager (`WindowInfoTracker.windowLayoutInfo`) exposing a `FoldingFeature` with `Orientation.HORIZONTAL` and state `HALF_OPENED` or `FLAT`.
* **Layout:** The in-window panel expands to fill the lower half of the split window using `BottomSheetBehavior.STATE_EXPANDED`.

### C. Single-Screen Devices (Fallback)

* **Behavior:** When only a single display is present and no folding hinge is detected, the navigator appears as a peekable, dismissible `BottomSheetBehavior` inside a `CoordinatorLayout` on the primary screen.

---

## 3. System Architecture & Components

```
┌──────────────────────────────────────────────────────────────────────────────────┐
│                                   MainActivity                                   │
│                                                                                  │
│  ┌───────────────────────┐   mode change   ┌───────────────────────────────────┐ │
│  │   DisplayModeHelper   ├────────────────►│ Mode:                             │ │
│  │ (DisplayManager +     │                 │ • SECONDARY_DISPLAY               │ │
│  │  WindowInfoTracker)   │                 │ • FOLDABLE_DUAL_SCREEN            │ │
│  └───────────────────────┘                 │ • SINGLE_SCREEN                   │ │
│                                            └─────────────────┬─────────────────┘ │
│                                                              │                   │
│         ┌────────────────────────────────────────────────────┴────────┐          │
│         ▼                                                             ▼          │
│  ┌───────────────────────────────┐           ┌────────────────────────────────┐  │
│  │ BottomScreenPresentation     │           │ BottomSheet / In-Window Panel  │  │
│  │ (Mounted on secondary display)│           │ (CoordinatorLayout on main)    │  │
│  └──────────────┬────────────────┘           └────────────────┬───────────────┘  │
│                 │                                             │                  │
│                 └───────────────────────┬─────────────────────┘                  │
│                                         ▼                                        │
│                        ┌─────────────────────────────────┐                       │
│                        │     LinkNavigatorViewModel      │                       │
│                        │ (displayItems, navigateTo, etc) │                       │
│                        └────────────────┬────────────────┘                       │
│                                         │ webView.loadUrl(href)                  │
│                                         ▼                                        │
│                        ┌─────────────────────────────────┐                       │
│                        │       Main Display WebView      │                       │
│                        └─────────────────────────────────┘                       │
└──────────────────────────────────────────────────────────────────────────────────┘
```

### Component Breakdown

**1. `DisplayModeHelper`**
- Registers a `DisplayManager.DisplayListener` to detect secondary physical displays (`displayId != Display.DEFAULT_DISPLAY`).
- Concurrently collects `WindowInfoTracker.windowLayoutInfo` for foldable hinge events.
- Emits three mutually exclusive modes with clear priority ordering:
  - `Mode.SECONDARY_DISPLAY` — Priority 1: A physical secondary screen is detected (AYN Thor)
  - `Mode.FOLDABLE_DUAL_SCREEN` — Priority 2: A horizontal fold/hinge is detected
  - `Mode.SINGLE_SCREEN` — Default fallback

**2. `BottomScreenPresentation`**
- Subclasses `android.app.Presentation`.
- Owns the generic `BottomScreenModuleHost`; link-specific view creation and binding live in `LinkNavigatorModule`.
- Instantiated and shown via the static `createAndShow()` factory method which defers `show()` to the next main-thread loop iteration via `Handler(Looper.getMainLooper()).post { }`. This avoids a race condition where the secondary display's WindowManager context is not yet fully initialized when `setupNavigatorForMode()` is called during Activity startup.
- Uses the **3-argument** `Presentation(outerContext, display, R.style.Theme_SlimBrowser)` constructor. This is critical — the default 2-argument constructor calls `createPresentationContext()` internally, which resolves `android:attr/presentationTheme` from the bare system theme of the secondary display rather than the app theme, causing `TextInputLayout` and `TextInputEditText` to throw `IllegalArgumentException` on launch.
- Configured as a permanent companion: drag handle and close button are hidden. The panel is always visible on the bottom screen.
- Hosts `BottomScreenModuleHost`, which mounts `LinkNavigatorModule` with a dedicated lifecycle owner. Module observers stop in the background and are removed when unmounted. The module observes shared page state and binds the existing `LinkNavigatorViewModel`.

**3. `LinkNavigatorViewModel`**
- Maintains full link state (`_allLinks`), filtered/grouped output (`displayItems`), loading shimmer state (`isLoading`), and navigation dispatch (`navigateTo`).
- **Section Grouping (empty query):** Links appear under `NavigatorItem.Header` rows derived from the nearest `h1–h3` heading in the DOM.
- **Flat Search Filtering (active query):** Headers collapse; only matching `NavigatorItem.LinkRow` items are shown.
- **Deduplication:** Keeps the first extracted link for each `href`.

**4. `LinkNavigatorAdapter`**
- `ListAdapter` with `DiffUtil` for smooth, flicker-free animated updates.
- Two view types: `HeaderViewHolder` and `LinkViewHolder`.

---

## 4. Critical Implementation Notes for `android.app.Presentation`

> [!IMPORTANT]
> Both of the following pitfalls were encountered and resolved during hardware verification on the AYN Thor. Future maintainers must not regress these.

### Pitfall 1 — Theme: Use the 3-argument Constructor

```kotlin
// ❌ WRONG — uses createPresentationContext() which resolves system presentationTheme,
//            NOT the app theme. Material Components crash immediately.
class BottomScreenPresentation(...) : Presentation(outerContext, display)

// ✅ CORRECT — passes the app theme ID directly, bypassing system theme resolution.
class BottomScreenPresentation(...) : Presentation(outerContext, display, R.style.Theme_SlimBrowser)
```

Material Components (`TextInputLayout`, `TextInputEditText`, etc.) require Material theme attributes (`colorPrimary`, `colorSurface`, etc.). The 2-argument `Presentation` constructor internally calls `createPresentationContext()` which looks up `android:attr/presentationTheme` from the secondary display's system context — not the app's theme. This causes an immediate `IllegalArgumentException` crash when `setContentView()` tries to inflate the layout. Passing the theme resource ID in the 3-argument constructor bypasses this lookup and correctly applies the Material Components theme.

### Pitfall 2 — Timing: Defer `show()` via `Handler.post()`

```kotlin
// ❌ WRONG — calling show() synchronously during onCreate() can race the
//            secondary display's WindowManager initialization.
BottomScreenPresentation(...).show()

// ✅ CORRECT — defer to next looper iteration so the WindowManager is ready.
Handler(Looper.getMainLooper()).post {
    try {
        if (!presentation.isShowing) presentation.show()
    } catch (e: Exception) {
        Log.e(TAG, "Failed to show on display ${display.displayId}", e)
    }
}
```

`setupNavigatorForMode()` is called as display monitoring starts in `Activity.onStart()`. On the AYN Thor, the secondary display's WindowManager context is not always fully initialized at that exact point. Posting `show()` to the next main-thread message loop iteration ensures the system is ready. The `try/catch` logs any remaining failure via `adb logcat -s BottomScreenHost` without crashing the app.

---

## 5. DOM Extraction & Synchronization

Links are extracted dynamically from the `WebView` using JavaScript injection.

### Extraction Script
```javascript
(function() {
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
    return JSON.stringify(links);
})()
```

### Synchronization Triggers
1. **Automatic (`onPageFinished`):** Full extraction on page load, cached in `BrowserContentCache`, pushed to the ViewModel if the navigator is visible.
2. **On-Demand Live Sync (Links button tap):** Re-evaluates the script against the live DOM for SPAs and AJAX-heavy pages that update after initial load.

### JSON Deserialization Resilience
Android WebView's `evaluateJavascript` returns JSON-encoded strings. Naive string replacement fails on anchor text containing quotes, newlines, or emoji. The implementation uses `JsonParser.parseString(rawJson).asString` before passing to Gson.

### Release Build R8 Configuration
Extraction model classes (`RawLink`, `RawMeta`, `ExtractionResult`) use `@Keep` and `@SerializedName`. `app/proguard-rules.pro` protects `com.squirrelly.slimbrowser.data.**`. Without these, R8 silently renames fields and Gson returns empty link lists in release builds.

---

## 6. UI & Interaction Behaviors

| Feature | AYN Thor (Secondary Display) | Foldable (Book Mode) | Single Screen |
|---|---|---|---|
| **Host Surface** | `BottomScreenPresentation` on Display ID 1+ | Lower half of split `MainActivity` window | `CoordinatorLayout` + `BottomSheetBehavior` |
| **Drag Pill** | Hidden | Hidden | Visible |
| **Close Button** | Hidden (permanent companion) | Visible | Visible |
| **Search Filter** | Real-time on bottom screen | Real-time on 2nd half | Real-time in bottom sheet |
| **Android Back** | Navigates `WebView` history | Navigates `WebView` history | First press dismisses sheet |
| **Link Tap** | Loads in top `WebView`; companion stays open | Loads in top `WebView`; panel stays open | Loads in `WebView`; sheet collapses |
| **Lifecycle** | `Presentation.dismiss()` called in `onStop()` | Panel hidden on mode change | Sheet hidden on back/close |

---

## 7. Testing & Quality Assurance

The test suite covers the scenarios below. For the module-host refactor and current validation limitations, see [Bottom Screen Plugin Host](bottom_screen_plugin_host.md#validation). Hardware scenarios also require manual verification.

| Test File | Type | Coverage |
|---|---|---|
| `BrowserContentCacheSnapshotTest` | JVM | Thread-safe immutable snapshot copies |
| `LinkNavigatorViewModelTest` | JVM | Empty states, section grouping, search, deduplication, navigation events, loading states |
| `LinkNavigatorAdapterTest` | JVM | Header/link rendering, text binding, external icon, click callbacks |
| `DisplayModeHelperTest` | JVM | `SECONDARY_DISPLAY`, `FOLDABLE_DUAL_SCREEN`, `SINGLE_SCREEN` mode resolution; secondary display priority over foldable |
| `MainActivityBackHandlingTest` | JVM | Back press dismisses single-screen sheet before WebView history navigation |
| `JsonExtractionParserTest` | JVM | Parsing with quotes, emojis, and newlines in anchor text |
| `DualScreenNavigatorTest` | Instrumented | Dual-screen layout states via `WindowLayoutInfoPublisherRule` |

### Debugging the Secondary Display

If the `Presentation` fails to show on the bottom screen, capture the exact error with:
```bash
adb logcat -s BottomScreenHost AndroidRuntime
```
The `createAndShow()` factory wraps `show()` in a try-catch that logs to the `BottomScreenHost` tag.
