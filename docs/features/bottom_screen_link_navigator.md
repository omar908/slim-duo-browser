# Bottom Screen Link Navigator — Architecture & Implementation Specification

> **Target:** Android 13 (API 33+)  
> **Platforms:** AYN Thor (True Dual-Screen Handheld), Foldables (Book Mode), and Single-Screen Android Devices  
> **Status:** Implemented & Verified in Release Builds (Phase 1)

---

## 1. Overview & Dual-Screen Vision

The **Bottom Screen Link Navigator** extracts all meaningful hyperlinks from the webpage active in the top-screen `WebView`, organizes them intelligently by DOM section, and presents them for one-tap navigation.

On dual-screen hardware such as the **AYN Thor**, the navigator runs as a native companion interface on the bottom 4-inch touch panel (similar to how dual-screen game frontends like Cocoon operate), allowing the user to browse hyperlinks, sections, and search results without occluding the main browsing content on the 6-inch top display.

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

### A. True Multi-Display Devices (AYN Thor, AYANEO Pocket DS)
* **Hardware Characteristics:** Two physically independent display panels managed by the Android display subsystem. Display ID 0 is the primary 6-inch top screen; Display ID 1 (or higher) is the secondary 4-inch bottom touch screen.
* **Absence of Fold Features:** Because these are distinct physical panels rather than a continuous screen folded across a hinge, Jetpack WindowManager's `FoldingFeature` **never emits** fold events on these devices.
* **Presentation Engine:** Companion UI on the bottom screen must be rendered via **`android.app.Presentation`** targeting the secondary display obtained from `DisplayManager`.
* **Touch & Interaction:** Android supports concurrent touch input across multiple displays. Tapping a link inside the bottom display's `Presentation` sends a navigation command directly to the primary display's `WebView`.

### B. Foldable / Flexible Screen Devices (Book Mode)
* **Hardware Characteristics:** A single logical Android display spanning two screen halves across a mechanical hinge.
* **Detection:** Detected via Jetpack WindowManager (`WindowInfoTracker.windowLayoutInfo`) exposing a `FoldingFeature` with `Orientation.HORIZONTAL` and state `HALF_OPENED` or `FLAT`.
* **Layout:** In-window bottom panel expands to fill the lower half of the split window.

### C. Single-Screen Devices (Fallback)
* **Behavior:** When only a single display is present and no folding hinge is detected, the navigator operates as a peekable, dismissible `BottomSheetBehavior` inside a `CoordinatorLayout` on the primary screen.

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
│  │ LinkNavigatorPresentation     │           │ BottomSheet / In-Window Panel  │  │
│  │ (Mounted on secondary display)│           │ (CoordinatorLayout on main)    │  │
│  └──────────────┬────────────────┘           └────────────────┬───────────────┘  │
│                 │                                             │                  │
│                 └───────────────────────┬─────────────────────┘                  │
│                                         ▼                                        │
│                        ┌─────────────────────────────────┐                       │
│                        │     LinkNavigatorViewModel      │                       │
│                        │ (displayItems, navigateTo, etc) │                       │
│                        └────────────────┬────────────────┘                       │
│                                         │ loadUrl(href)                          │
│                                         ▼                                        │
│                        ┌─────────────────────────────────┐                       │
│                        │       Main Display WebView      │                       │
│                        └─────────────────────────────────┘                       │
└──────────────────────────────────────────────────────────────────────────────────┘
```

### Component Breakdown

1. **`DisplayModeHelper`**
   - Monitors displays using `DisplayManager.DisplayListener` for secondary displays (`displayId != Display.DEFAULT_DISPLAY`).
   - Concurrently monitors Jetpack WindowManager `WindowInfoTracker` flow for foldable book-mode features.
   - Emits three mutually exclusive states:
     - `Mode.SECONDARY_DISPLAY` (Primary priority: hardware secondary screen detected)
     - `Mode.FOLDABLE_DUAL_SCREEN` (Secondary priority: horizontal fold detected)
     - `Mode.SINGLE_SCREEN` (Default fallback)

2. **`LinkNavigatorPresentation`**
   - Subclasses `android.app.Presentation`.
   - Inflates `R.layout.panel_link_navigator` directly onto the secondary display context.
   - Configured specifically as a dedicated companion:
     - Hides drag handle (`sheetDragHandle.visibility = View.GONE`).
     - Hides close button (`btnCloseNavigator.visibility = View.GONE`) for permanent visibility.
     - Connects search bar (`TextInputEditText`) and `RecyclerView` with `LinkNavigatorAdapter`.
     - Observes `LinkNavigatorViewModel` via the activity's lifecycle owner.

3. **`LinkNavigatorViewModel`**
   - Maintains full link state (`_allLinks`), filtered/grouped output (`displayItems`), loading shimmer state (`isLoading`), and navigation dispatch (`navigateTo`).
   - **Section Grouping (Empty Query):** Organizes links under section headers (`NavigatorItem.Header`) derived from heading tags (`h1`–`h3`) closest to each anchor tag.
   - **Flat Search Filtering (Active Query):** Collapses section headers and yields a flat, filtered list of matching `NavigatorItem.LinkRow` items matching text or URL.
   - **Link Sanitization:** Automatically removes navigational/boilerplate links (`isNav == true`, text length < 3) and deduplicates identical URLs.

4. **`LinkNavigatorAdapter`**
   - `ListAdapter` utilizing `DiffUtil` for smooth, flicker-free updates when page content or search queries change.
   - Supports two distinct view types: `HeaderViewHolder` (`item_navigator_header.xml`) and `LinkViewHolder` (`item_navigator_link.xml`).

---

## 4. DOM Extraction & Synchronization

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
1. **Automatic (`onPageFinished`):** Extracted on page finish, cached in `BrowserContentCache`, and pushed to the ViewModel if the navigator is active.
2. **On-Demand Live Sync (`btnPanelLinks` tap):** To support modern Single Page Applications (SPAs) and dynamic AJAX DOM changes that render after initial page load, opening the navigator re-evaluates the script against the live DOM and syncs the list immediately.

### JSON Deserialization & Escaping Resilience
* Android WebView's `evaluateJavascript` returns stringified JSON wrapped in JSON quotes with inner escaped characters.
* Rather than naive regex or raw string replacement (which fails when anchor text or URLs contain quotes, newlines, or emojis), deserialization uses `JsonParser.parseString(rawJson).asString` before parsing with `Gson`.

### Release Build Obfuscation & R8 Configuration
To prevent R8 / ProGuard from shrinking or renaming extraction model fields during minification in release APKs:
* Extraction model classes (`RawLink`, `RawMeta`, `ExtractionResult`) are annotated with `@Keep` and `@SerializedName`.
* `app/proguard-rules.pro` includes rules protecting `com.squirrelly.slimbrowser.data.**` and serialization models.

---

## 5. UI & Interaction Behaviors

| Feature | AYN Thor (Secondary Display) | Foldable (Book Mode) | Single Screen (Standard) |
|---|---|---|---|
| **Host Surface** | `LinkNavigatorPresentation` on Display ID 1 | Lower half of split `MainActivity` window | `CoordinatorLayout` + `BottomSheetBehavior` |
| **Drag Pill** | Hidden | Hidden | Visible (supports dragging) |
| **Close Button** | Hidden (Permanent Companion) | Visible | Visible |
| **Search Filter** | Real-time filtering on bottom screen | Real-time filtering on 2nd half | Real-time filtering in bottom sheet |
| **Back Button Press** | Back navigates `WebView` history | Back navigates `WebView` history | First back press dismisses bottom sheet |
| **Link Tap** | Loads URL in top `WebView`; keeps companion open | Loads URL in top `WebView`; keeps panel open | Loads URL in `WebView`; collapses bottom sheet |

---

## 6. Testing & Quality Assurance

Every scenario is covered by automated unit and integration tests:

1. **`BrowserContentCacheSnapshotTest` (JVM):** Ensures thread-safe immutable snapshot copies of cached links.
2. **`LinkNavigatorViewModelTest` (JVM):** Validates empty states, section grouping, search filtering, nav exclusion, deduplication, navigation events, and loading states.
3. **`LinkNavigatorAdapterTest` (JVM):** Validates header/link view type rendering, text and URL binding, external link icon visibility, and item click callbacks.
4. **`DisplayModeHelperTest` (JVM):** Validates mode resolution across `SECONDARY_DISPLAY`, `FOLDABLE_DUAL_SCREEN`, and `SINGLE_SCREEN`.
5. **`MainActivityBackHandlingTest` (JVM):** Validates that back-presses dismiss the single-screen bottom sheet before triggering WebView back navigation.
6. **`JsonExtractionParserTest` (JVM):** Validates parsing of live DOM extraction payloads with complex quotes, emojis, and newlines.
7. **`DualScreenNavigatorTest` (Instrumented Espresso):** Tests dual-screen layout state injection via `WindowLayoutInfoPublisherRule`.
