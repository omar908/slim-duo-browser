# Temporary main-page element inspector

An on-demand research tool for investigating Reddit's app prompt and other page overlays. This is separate from [CSP script permissions](main_browser_csp_prototype.md). No permanent cosmetic filters, domain-specific Reddit selectors, downloaded scriptlets or automatic interaction repairs are added. Browse is untouched.

## Use

Open the normal Settings module → Current site / Site controls → **Inspect an element on the top page**. It is available in release builds. On Pixel the sheet closes to expose the main page; on Thor the picker operates on the top page. Exit video fullscreen first. An HTTP(S) page and the existing WebView JavaScript permission are required; the tool never enables JavaScript or changes NoScript settings on its own. It can operate under restrictive CSP because the app runs its fixed inspector code through native WebView evaluation.

1. Tap the visible prompt. A native cyan outline identifies the selection and a Details dialog shows bounded structural information.
2. **Select containing element** moves outward, including from an accessible open shadow root to its host. HTML/body/head and other document-level plumbing cannot be hidden.
3. **Preview hiding this element** temporarily sets its inline display property. A separate backdrop may need to be picked and hidden too. Removing the visible box alone may not release interaction locks.
4. **Preview supported page-lock repairs** changes only blocking HTML/body overflow, pointer-events, touch-action and inert attributes. It does not blanket-disable event listeners, change fixed-position layouts, remove arbitrary classes or close native modal dialogs.
5. **Test page** dismisses Details while leaving the toolbar active, so you can try scrolling and links. **Details** reopens the report, **Pick** selects again, and **Undo** restores preview edits.
6. **Close** or system Back exits and restores previews. Starting navigation, reloading, switching tabs, leaving the Activity or destroying it also closes the controller. A page-hide listener restores edits before the document is cached or discarded. No rule is saved or automatically reapplied on the next page.

Ordinary page touch handling is restored outside picking mode; app edge-navigation gestures are suspended only while the inspector is active. Top-screen idle is paused during active inspection. Close remains available while an evaluation is pending.

## Diagnostic and restoration boundaries

The report includes the native canonical origin (no URL paths/queries), selected tag, bounded IDs/classes, rectangle, selected computed interaction styles, bounded ancestors and HTML/body properties. **Copy structural diagnostic** explicitly copies a sanitized report to the clipboard. No page text, input values, raw HTML, cookies, headers or script bodies are exported. IDs/classes can still identify page structure; reports are page-reported clues, not trusted enforcement telemetry. Native limits reject malformed/oversized results. No JavaScript-to-native interface or automatic upload is used.

Each preview operation journals individual properties or the inert attribute in memory (at most 32 edits). Undo preserves other properties and skips changed values or detached elements instead of overwriting subsequent page changes. It restores the original property value/priority and removes newly created empty style attributes. A selected element that disappears is not replaced by a matching selector on another element. Async callbacks are scoped to the session and URL; old sessions cannot modify the new document. Reload remains a recovery option if the page changes state independently or reapplies its locks.

The initial picker covers the main DOM and accessible open shadow roots. Selecting an iframe reports the iframe element, not its contents. Closed shadow roots, touch-listener discovery, native modal-dialog state and arbitrary layout locks are outside this prototype. Selecting or hiding a dialog does not imply that its modal behavior was removed. Pinch zoom, keyboard resizing and device-specific coordinate behavior need physical validation; re-pick after layout changes.

## Validation gate

JVM tests cover report sanitization/bounds, explicit main-page entry wiring and existing Settings/MainActivity/privacy behavior. Controlled WebView tests cover picking/parent selection, separate overlay/backdrop hiding, limited root repair, conflict-aware Undo, protected roots, Close, stale navigation, page-hide expiration, iframe boundaries and open-shadow selection. The fixture uses offline responses with publisher `script-src 'none'`.

Verification passed: 311 selected JVM tests, 18 emulator instrumentation tests (six inspector cases plus the existing CSP/editor regressions), and debug/release builds. Lifecycle coverage includes native picker Back handling without page navigation and refusing to enable whole-page JavaScript. Report tests verify exported-field sanitization and bounds. No live Reddit success is claimed yet; physical Thor/Pixel validation is the next gate.

### Thor / Pixel

1. Load the Reddit page until the actual blocking prompt appears. Avoid whole-page NoScript disable for this inspection. Start the tool from Settings → Current site.
2. Tap the prompt; check that the outline matches what you touched. Move to its containing element if needed. Copy a structural report before hiding it.
3. Preview hiding, then test the page. Pick any remaining backdrop separately. If scrolling/taps remain blocked, inspect Details and try the supported root-lock repair. Record which step changes behavior.
4. Copy the post-repair report too if a lock remains. Do not assume an unavailable repair means more script restriction is needed; native modality, page event handlers or another overlay may be involved.
5. Verify Undo, Close/Back, reload and leaving/returning to the app. Confirm the toolbar is removed, previews recover, and normal gestures return. Check normal Browse, Playback and module switching remain unchanged.
6. On Thor verify selection aligns on the top display; on Pixel verify the Settings sheet closes and does not intercept the picker. Report any offsets at normal or pinch zoom. In incognito, confirm nothing persists across session closure.

Saving per-site cosmetic rules is deferred until the temporary actions demonstrate an actual useful repair.

User validation: hiding the first selected element restored Reddit scrolling, and a second hide removed the banner itself. The user did not identify the device in this report. This confirms a useful temporary hiding path for that variant; no supported root-lock repair was needed or claimed. The next step is explicitly saved per-origin hide selections, with disable/reset, rather than automatic broad page-lock repair.
