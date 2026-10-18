# Bottom Screen Link Navigator

> A design document exploring the link extraction and navigation companion feature for a dual-screen Android WebView browser.
> Originally sketched as part of the dual-screen companion proposals.

---

## Overview

The idea is to extract all meaningful links from the page currently loaded in the top screen WebView, organize them intelligently, and display them on the bottom screen for easy one-tap navigation.

---

## JavaScript Extraction

All approaches start here. On every `onPageFinished`, inject JS to pull links from the DOM:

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

This gives you enough metadata to intelligently organize and filter the list.

---

## Approach A: Flat Filtered List

The simplest implementation. Strip nav/footer/junk links and show a scrollable list.

**Filtering rules:**
- Drop links where `isNav === true`
- Drop links with text under 3 characters
- Drop duplicate hrefs
- Optionally separate internal vs external with a divider or icon

**Pros:** Fast to build, low cognitive load for user  
**Cons:** No context about where on the page a link lives

---

## Approach B: Grouped by Page Section

Links are grouped under the heading/section they appear in, mirroring the page structure.

```
[Introduction]
  → What is WebView?
  → Android display docs

[Getting Started]
  → Download SDK
  → Sample project

[External Links]
  → MDN Reference
  → Stack Overflow thread
```

**How to detect sections:**  
Walk up the DOM from each `<a>` tag looking for the nearest preceding `h1–h3` sibling or parent. If none found, bucket into "General" or "Other."

**Pros:** Preserves page context, feels like a table of contents  
**Cons:** Depends on page using semantic HTML — many pages don't

---

## Approach C: Tabbed by Link Type

Organize links across tabs on the bottom screen:

| Tab | Contents |
|-----|----------|
| **Page Links** | In-page anchor links (`#section`) |
| **Internal** | Same-domain links |
| **External** | Off-site links |
| **Media** | Links to images, PDFs, videos |

**Pros:** Clean, predictable, works on any page structure  
**Cons:** User has to know which tab to look in

---

## Approach D: Live Search / Filter Bar

A search input at the top of the bottom screen that filters the link list in real time as the user types.

**Pros:** Most flexible, great for long pages with many links  
**Cons:** Requires user to know what they're looking for

---

## Approach E: Combined (Recommended)

Group by section (Approach B) as the default view, with a search bar (Approach D) that collapses the grouping and shows flat filtered results while typing. A small toggle switches between internal/external.

---

## Navigation: Bottom Screen → Top Screen

When a user taps a link on the bottom screen, it needs to load in the top screen WebView. Since both screens are within the same app, a shared ViewModel handles this cleanly:

```kotlin
// Bottom screen tap
viewModel.navigateTo.postValue(link.href)

// Top screen WebView observes
viewModel.navigateTo.observe(this) { url ->
    webView.loadUrl(url)
}
```

---

## Keeping the List Fresh

| Trigger | Action |
|---------|--------|
| `onPageFinished` | Full re-extract and rebuild list |
| `onPageStarted` | Show loading state on bottom screen |
| User scrolls top screen | Optionally highlight links that are currently in the viewport |
| User selects text on top screen | Filter list to links near the selection |
