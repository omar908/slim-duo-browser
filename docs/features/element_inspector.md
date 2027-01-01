# Main-page inspector and saved page actions

An on-demand research tool for investigating Reddit's app prompt and other page overlays. This is separate from [CSP script permissions](main_browser_csp_prototype.md). Element hiding and unlocking page interaction are separate actions, each saved only by explicit confirmation. No built-in Reddit selectors or downloaded scriptlets are added. Selection and editing stay in the main browser; saved actions also apply in Browse as described below.

## Refresh teardown regression — December 6, 2026

A real pull-to-refresh after Hide/Unlock previews and **Test page** reproduced an
Android `ViewGroup.dispatchDraw` null-child crash on the emulator. The initial
direct `WebView.reload()` test did not reproduce it. Navigation/refresh could close
the inspector during drawing, immediately removing children from the container
whose draw iteration was still in progress.

Close now invalidates the inspector session and hides its controls immediately,
then posts overlay/toolbar removal to the next UI-loop turn. Cleanup captures only
the old views and does not reset a replacement inspector's toolbar inset. Existing
session guards continue to reject late script results; saved actions are unchanged.

`ElementInspectorRefreshTest` covers Details-open reload plus a real injected
pull-to-refresh after both preview actions and Test page, asserting cleanup and
successful reopening. `ElementInspectorLifecycleTest` covers immediate session
invalidation, deferred removal, repeated close, and replacement-session isolation.
Host tests explicitly launch `about:blank` and wait for that navigation to finish:
otherwise asynchronous startup navigation can replace a fixture with a URL saved
by another test (or with the initial blank page), invalidating its selection.

Local verification: 11 focused instrumented tests passed with no skips or failures,
including refresh, engine behavior, parent/child selection, saved-hide confirmation,
and script-host controls. The full JVM suite passed 569 tests; release assembly and
vital lint passed. An earlier broad device run was interrupted after stalling in
script-host controls; the fresh focused run above includes that case and passes.
These are focused device results, not a claim of a full instrumented-suite run.

Physical-device validation confirmed on December 6, 2026: **Test page** refresh no
longer crashes, and inspection reopens correctly. The device model was not specified.

Repeatable manual regression checks:

1. Preview a hide and optionally Unlock scrolling, then choose **Test page**.
2. Pull down to refresh. Confirm no crash, inspector controls disappear, and the
   refreshed page is usable. Reopen inspection and select another element.
3. Refresh with Details open where possible, then repeat Close/reopen. Verify
   normal browser spacing and existing saved hides/repairs remain intact.

## Use

Open the normal Settings module → Current site / Site controls → **Inspect an element on the top page**. It is available in release builds. On Pixel the sheet closes to expose the main page; on Thor the picker operates on the top page. Exit video fullscreen first. An HTTP(S) page and the existing WebView JavaScript permission are required; the tool never enables JavaScript or changes NoScript settings on its own. It can operate under restrictive CSP because the app runs its fixed inspector code through native WebView evaluation.

1. Tap the visible prompt. A native cyan outline identifies the selection. The primary Details panel has fixed, separated action buttons; the long structural report is under **Technical** in a separate scrollable dialog.
2. **Select containing element** moves outward, including from an accessible open shadow root to its host. **Child element** reverses those steps, including after reaching a protected root. Picking a new element starts a new selection history. HTML/body/head and other document-level plumbing cannot be hidden.
3. **Hide selected element (preview)** temporarily sets its inline display property. A separate backdrop may need to be picked and hidden too. Removing the visible box alone may not release interaction locks. The hide operation is unchanged from the validated temporary prototype.
4. **Unlock scrolling and taps (preview)** changes only blocking HTML/body overflow, pointer-events, touch-action and inert attributes. It does not blanket-disable event listeners, change fixed-position layouts, remove arbitrary classes or close native modal dialogs. This is independent of hiding a banner.
5. **Test page** dismisses Details while leaving the toolbar active, so you can try scrolling and links. **Details** reopens the report, **Pick** selects again, and **Undo** restores preview edits.
6. **Close** or system Back exits and restores previews. Starting navigation, reloading, switching tabs, leaving the Activity or destroying it also closes the controller. A page-hide listener restores edits before the document is cached or discarded. Previews alone do not save a rule.

## Saving page actions

Preview Hide and/or Unlock, then choose **Test page** to check scrolling and taps. Return through Details. If unlocking was necessary, check **Keep scrolling and taps unlocked for this site**, then choose **Save page actions and reload**. The checkbox is a draft until Save; simply previewing Unlock does not persist it. The confirmation separately names the hide selector and interaction setting. It checks the selection again, saves atomically and reloads. A supported selected hide and the optional interaction fix can be saved together; interaction repair can also be saved alone without a hide selector. Saving enables all saved actions for that exact HTTP(S) origin, including existing disabled rules.

Saved actions stay active when inspection starts, so previously hidden overlays do not obstruct selection of remaining elements. **Reveal saved** explicitly pauses saved hides and interaction repair for baseline diagnosis; **Hide saved** resumes them. Close restores temporary previews and resumes any explicitly paused saved actions. Navigation stops both runtimes and restores owned changes before page caching; reloaded documents use current settings.

Selectors use a bounded tag plus an ID/class combination, or a uniquely matching custom-element tag. Accessible open-shadow roots use a short chain of host/target selectors. The current selected element must uniquely match, and only supported simple selectors are accepted. Generic bare tags, document roots, main content roots, wildcard/complex selectors and arbitrary JavaScript are rejected. If no unique supported selector is available, a hide cannot be saved; try selecting a containing element. The interaction option can still be saved independently. IDs/classes can change when sites update, so persistence is not a guarantee of future matching.

On reload, document-start registration applies only to the top document of enabled exact origins. A small MutationObserver batches changes (100 ms), hiding a rule only when each selector segment matches exactly one element. Zero or multiple matches are skipped; a previously hidden node is restored when its rule becomes ambiguous or no longer matches. Delayed/recreated nodes and already-discovered open-shadow roots are supported. Newly attached shadow roots without a later observable document change may require reload; closed shadows and iframe contents remain out of scope.

By default only display properties are changed. The independent, default-off `restoreInteraction` setting reapplies the same supported HTML/body fixes as the working Unlock preview, including later re-locking. It does not change arbitrary descendant inert attributes, event handlers, fixed positioning or native modal state. It applies across that origin and can affect intentional dialogs; the checkbox, manager and save confirmation explain the scope. Existing saved hides migrate with this setting Off.

Use **Settings → Current site → Saved page actions** to disable/enable the origin, remove individual hides, independently enable/disable saved interaction repair, or reset both kinds of action. Confirm reload. Undo affects the current temporary previews; Close resumes enabled saved settings. Disable/reset is the recovery path for a saved action. History restoration reloads experimental documents so current settings apply.

Regular rules persist in a dedicated preferences file. Incognito inherits regular rules once when its profile starts, but private edits never write them and disappear when the private session ends. Limits are 256 rules per exact origin, 512 origins, four selector segments and a 512-character path budget, plus a 524,288-character combined rule-data budget (including disabled sites) and a 1,048,576-character compiled-script budget. Snapshots are defensive copies; failed validation or persistence does not partially apply a change. Unsupported document-start delivery reports unavailable rather than falling back to late injection. Registration targets only enabled exact origins; its frame guard prevents application in embedded documents. With no enabled rules the asset runtime is not read or registered. JavaScript must remain enabled at the WebView setting level; CSP restrictions are not relaxed.

Ordinary page touch handling is restored outside picking mode; app edge-navigation gestures are suspended only while the inspector is active. Top-screen idle is paused during active inspection. Close remains available while an evaluation is pending.

## Diagnostic and restoration boundaries

The report under **Technical** includes the native canonical origin (no URL paths/queries), selected tag, bounded IDs/classes, rectangle, selected computed interaction styles, bounded ancestors and HTML/body properties. **Copy report** explicitly copies a sanitized report to the clipboard. No page text, input values, raw HTML, cookies, headers or script bodies are exported. IDs/classes can still identify page structure; reports are page-reported clues, not trusted enforcement telemetry. Native limits reject malformed/oversized results. No JavaScript-to-native interface or automatic upload is used.

Each preview operation journals individual properties or the inert attribute in memory (at most 32 edits). Undo preserves other properties and skips changed values or detached elements instead of overwriting subsequent page changes. It restores the original property value/priority and removes newly created empty style attributes. A selected element that disappears is not replaced by a matching selector on another element. Async callbacks are scoped to the session and URL; old sessions cannot modify the new document. Reload remains a recovery option if the page changes state independently or reapplies its locks.

The initial picker covers the main DOM and accessible open shadow roots. Selecting an iframe reports the iframe element, not its contents. Closed shadow roots, touch-listener discovery, native modal-dialog state and arbitrary layout locks are outside this prototype. Selecting or hiding a dialog does not imply that its modal behavior was removed. Pinch zoom, keyboard resizing and device-specific coordinate behavior need physical validation; re-pick after layout changes.

## Validation gate

JVM tests cover report sanitization/bounds, explicit main-page entry wiring and existing Settings/MainActivity/privacy behavior. Controlled WebView tests cover picking/parent selection, separate overlay/backdrop hiding, limited root repair, conflict-aware Undo, protected roots, Close, stale navigation, page-hide expiration, iframe boundaries and open-shadow selection. The fixture uses offline responses with publisher `script-src 'none'`.

The initial temporary tool passed 311 selected JVM tests and 18 emulator instrumentation tests, plus debug/release builds. The new recovery-flow verification passed 320 selected JVM tests and 23 emulator tests. It includes actual injected center-point taps on Hide and Unlock, save-confirmation revalidation, persistent interaction-only actions, re-locking, private isolation, disable/reset, iframe/origin boundaries and pause/resume during inspection. Pixel device validation passed: the user confirmed correct button alignment and that saved hides and the scroll fix persist after reopening. Thor validation of these latest changes remains pending.

### Thor / Pixel

1. Load the Reddit page until the actual blocking prompt appears. Avoid whole-page NoScript disable for this inspection. Start the tool from Settings → Current site.
2. Tap the prompt; check that the outline matches what you touched. Move to its containing element if needed. Copy a structural report before hiding it.
3. Preview hiding, then test the page. Pick any remaining backdrop separately. If scrolling/taps remain blocked, inspect Details and try the supported root-lock repair. Record which step changes behavior.
4. Copy the post-repair report too if a lock remains. Do not assume an unavailable repair means more script restriction is needed; native modality, page event handlers or another overlay may be involved.
5. Verify Undo, Close/Back, reload and leaving/returning to the app. Confirm the toolbar is removed, previews recover, and normal gestures return. Check normal Browse, Playback and module switching remain unchanged.
6. On Thor verify selection aligns on the top display; on Pixel verify the Settings sheet closes and does not intercept the picker. Report any offsets at normal or pinch zoom. In incognito, confirm nothing persists across session closure.

The Pixel follow-up reported that hiding alone did not consistently restore scrolling, the native Details buttons felt offset, and the Unlock preview worked but could not be retained. This prompted separate persistent interaction repair, pausing saved actions during inspection, and fixed primary action geometry. No webpage coordinate adjustment was made for the reported native-button issue. The user subsequently confirmed that the revised buttons align correctly on Pixel.

Initial user validation found that hiding the first element restored Reddit scrolling and a second hide removed the banner. The later Pixel report found hiding insufficient but confirmed the Unlock preview worked. The hide operation did not change; saving/reloading had not preserved any temporary interaction repair, and active saved rules could change what was available for selection. The recovery flow initially paused saved actions while inspecting and added a separately confirmed persistent interaction option instead of implicitly treating hiding and unlocking as equivalent.

### Saved-hide device test

1. Preview Hide and Unlock as needed, Test page, then return to Details. Check Keep scrolling and taps unlocked if the Unlock preview was required. Choose Save page actions and reload, reviewing both actions in confirmation.
2. If the banner remains, select/preview it and save that second hide. Verify both effects return after reload, later navigation on the same origin and a full normal-browser restart.
3. Test **Saved page actions** disable, enable, individual removal, interaction repair toggle and reset. Confirm other intentional dialogs and page actions still work. Confirm Browse follows saved actions on its next document without reloading the current lower page on edits.
4. Test Cancel on the save confirmation; it must not save. Confirm private edits do not change regular saved hides.
5. If Save is unavailable, or a rule stops matching, report the structural diagnostic and selector shown. The tool skips ambiguous matches rather than guessing or broadening the hide.

Earlier saved-hide verification passed 317 JVM and 21 emulator tests; the revised flow passed the expanded suite above and debug/release builds. On November 28, 2026, the user confirmed on Pixel that the buttons align correctly and saved hides and the scroll fix persist after reopening. This validates that tested Reddit recovery flow on Pixel, not all Reddit variants or sites. No additional device/provider version was supplied. Thor testing of the latest saved-action and layout changes remains outstanding.

## Inspector usability follow-up

The native toolbar now reserves space above the WebView rather than covering webpage content. Top-fixed banners remain available to the picker. Parent selection has a bounded child-selection history, and a new pick clears that history. Cancel/Close clear dialog listeners and session state before dismissing; late Technical-dialog callbacks cannot reopen Details after closure or Activity teardown.

Inspector, Site controls and Settings alert dialogs use the shared black Material dialog builder. Custom dialog content uses the same explicit light-text palette in both system light and dark modes; host-window attachment and incognito secure flags remain intact. Saved elements stay hidden by default, with explicit Reveal saved/Hide saved controls for diagnosis.

The reported Pixel parent/cancel crash still needs physical retesting. Emulator coverage exercises protected-root selection, child selection, cancellation, a queued Technical cancellation after Close, toolbar/content separation, and saved-action reveal/resume. These changes do not add a webpage long-press override or change Browse.

Follow-up verification: 322 selected JVM tests and 25 emulator instrumentation tests passed, including light/dark custom-dialog contrast, parent-history recovery, queued-cancel closure, actual Hide/Unlock touch targets, and the saved-action runtime with explicit reveal. The emulator crash buffer was empty after the run. Physical Pixel/Thor retesting of the reported parent/cancel sequence and the revised toolbar remains required.
Debug, Android test and release APK builds also passed. No device validation is implied by the emulator results.

## Selection clarity and expanded capacity

The smaller-selection action is labeled **Child element**. The toolbar and Details show a compact structural summary such as `<div id="prompt" class="banner overlay">`; only the already-sanitized tag, ID and first three classes are used. No raw HTML, page text or input values are read for this summary.

Details shows the saved count and limit before saving. A new hide at capacity is disabled with instructions to remove a saved rule; existing hides and interaction-only actions remain saveable. Capacity is checked again before and after confirmation. A rejected write is caught without closing the inspector or discarding earlier saved rules. The storage loader and runtime support all 256 hides, including after restart; old entries remain compatible. This is a bounded manual-hide tool, not a downloaded cosmetic filter engine. Large sets add selector work during page mutations.

A saved parent already hides descendants visually. Child rules are retained because those elements might move outside that parent later. No automatic parent promotion or destructive rule consolidation is performed.

The user reported a crash after a limit warning. Emulator tests cover reaching capacity while confirmation is open and a failing save callback; the exact physical-device crash has not been captured, so physical retesting remains required.
Expanded-capacity verification passed all 498 JVM tests and 30 emulator instrumentation tests, plus debug, Android test and release builds. The device suite includes all 256 active hides/restorations, capacity changing during confirmation, rejected-save recovery, and shared dialog attachment on simulated second-display and single-screen hosts. The user-reported physical-device crash still requires a device reproduction if it recurs; these results do not establish its exact cause.

Device retest: verify Child element and the structural summary while moving through a banner's parents; save more than eight hides on the same origin and reopen; check Saved page actions still lists them. Check Inspector, Exit Incognito, link actions, battery reports and Settings DNS/filter-list dialogs for readable text in both light and dark system modes. Keep Browse and playback/module switching in the regression check.

## Applying saved actions in Browse

Browse now owns a separate `SavedElementHider` instance bound to its retained WebView,
using the same session's `PrivacyProfile.savedHides` as the main browser. Enabled,
exact-origin selectors and the independently saved interaction/scroll repair are reused;
no lower-screen element picker or editing surface is added. Experimental NoScript/CSP
permissions remain main-browser-only.

A store subscription updates the future-document handler after a successful saved-action
change, including private edits held only in memory. New Browse pages, navigation,
and reloads therefore use the latest choices. An already loaded lower document is not
modified or forcibly reloaded when rules change; reload/navigate it to apply disable,
reset, or new rules. Module switches retain the same WebView and page. Closing the
lower page or browser releases the handler and subscription; a replacement WebView
uses the current session rules. No observers are installed in unrelated origins or
child documents. Unsupported document-start delivery uses the existing unavailable
warning rather than claiming rules applied.

Incognito keeps its existing one-time inherited snapshot and memory-only edits; private
changes do not update regular rules, and regular changes do not overwrite an existing
private session. This work adds no new persistence, scriptlets, or response rewriting.

Verification passed all 511 JVM tests, ten emulator tests, and debug, instrumentation
and release builds. New coverage exercises Browse rule delivery with publisher CSP,
disable/re-enable/reset and direct reloads, Back/Forward, retained module switching,
unrelated origins/child frames, repair-only rules, private isolation, and replacement
WebViews. Existing main-browser saved-action and playback/idle instrumentation also
passed. Device validation is pending. For the Thor device gate, save a hide and scroll repair on
the main screen, then open that exact origin below. Confirm both actions apply, unrelated
origins remain unchanged, and module switches preserve the lower page/scroll position
and top playback. Disable/reset on the main screen: the current lower document should
stay put, with the change taking effect on its next reload/navigation. Repeat with
private-session edits, Back/Forward, and closing/reopening the lower page. Existing idle
fixes can be checked in the same build.

## Opt-in Reddit quick action (0.1.3)

On `https://www.reddit.com`, Site controls offers **Suppress Reddit app prompts** beside
**Saved page actions**, with visible help explaining the nine hides and scroll
repair. It uses the complete nine-hide combination and enabled
scrolling/tap repair copied from the maintainer's Pixel Saved page actions dialog.
The definition is centralized in `RedditPageFix`; it includes the two saved
configured-xpromo ID/shadow paths, app link, image, paragraph, action row, title,
modal card, and the configured-xpromo class/shadow path. No selectors were removed
or replaced by a broader parent-only preset.

Confirmation merges all missing rules in one validated write, enables the site's
saved actions, and reloads using the existing Site controls flow. Matching paths
are deduplicated; unrelated/manual rules are retained. **Reddit app-prompt suppression already applied**
is disabled when all nine rules, interaction repair and site actions are enabled.
This status is derived from saved rules, not a separate preference that can drift.
Removing a preset rule, disabling site actions/repair, or resetting makes the
action available again. Reapplying a complete preset does not write or duplicate
entries. Capacity or persistence failure leaves the previous state intact.

The action is available only on the exact HTTPS `www.reddit.com` origin; it does
not apply to HTTP, `old.reddit.com`, lookalike hosts or other ports. Regular rules
persist; private edits remain session-only. The existing saved-action engine
delivers these choices to the top document in the main browser and Browse on their
next reload/navigation. There is no new injected engine, scriptlet or NoScript
policy change. Disabling/resetting still happens through Saved page actions.

This is an optional user-tested preset, not a guarantee for every Reddit layout.
It deliberately retains all nine requested selectors, including generic styles
and session-specific IDs: matching text, images or intentional dialogs can be
affected, and future Reddit markup may require another manual rule. The existing
runtime skips ambiguous matches, observes delayed/recreated elements, and still
requires JavaScript and document-start support.

Regression coverage checks atomic merge, repeated/partial application, existing
manual rules, restart, private isolation, exact-origin restrictions, confirmation
cancellation/navigation guards, and disable/reset/reapply. A controlled WebView
fixture exercises all nine hides (including shadow roots), scroll repair,
unrelated origins, child documents and disabling. Physical Reddit validation on
Thor/Pixel is pending. Keep one device on the signed 0.1.2 release until 0.1.3 is
published so the complete in-app update can be tested there; do not tag 0.1.3
before the feature is validated and merged.

Implementation verification: all 673 JVM tests, 18 emulator saved-action/host
regressions, and four release-tooling tests passed. Debug, instrumentation and
minified release builds succeeded. The controlled Reddit fixture confirmed all
nine hides and scroll repair without modifying the connected phone's saved rules.
Real Reddit behavior on Thor/Pixel and the 0.1.2 → 0.1.3 installation remain manual
validation gates; version 0.1.3 / code 5 is prepared but not tagged or published.
