# Product roadmap and backlog

This backlog follows the [purpose and principles](purpose_and_principles.md). The current
WebView browser is the working baseline: the AdBlock rework has already substantially
improved the browsing experience in user testing. This is a direction for discussion and
incremental work, not a commitment to implement every possible feature.

## Current agreed work queue

Updated on 2026-12-03 after Fix Stutter passed Thor validation and its PR passed CI
and merged. The previous five-item follow-up queue below is completed. The next
focus is refinement of existing experiences, with detailed scope discussed as each
item is reached. This is a discussion sequence, not authorization to implement all
items at once; later Tracker and redirect work remain driven by concrete friction.

| Order | ID | Refinement | Scope / next discussion |
| --- | --- | --- | --- |
| 1 | BRAND-01 | Slim Duo Browser name and icon | Implemented and user-validated on Thor/Pixel on 2026-12-03: the name/icon look correct, existing data and MAL login remain intact. The approved, edited outlined-S SVG supplies legacy, adaptive and themed launcher artwork. Application ID and integration identifiers stay stable. See the [identity and validation notes](design/slim-duo-browser/README.md). |
| 2 | HISTORY-01 | Refine domain-grouped History | Implemented on `codex/history-refinements`; user-validated on Pixel on 2026-12-04, including the global-search crash fix. Thor validation pending. Preserve domain and title-section grouping; add per-domain search, exact-entry/multi-select deletion with undo, retained navigation/scroll, accurate full-history counts and paged results. History's overflow menu offers load-batch sizes and explicit storage caps, with Unlimited retained by default. Follow-up overflow menus and the optional remember-position setting await Thor/Pixel validation; reopening defaults to the domain overview, while app switching and rotation preserve context. See the [History notes](features/history_module.md). |
| 3 | DATA-01 | Optional cleanup when deleting a History domain group | The user clarified this means deleting an entire domain's History group, with extra cleanup choices in that flow. Distinguish history, cached content, cookies/session data, website storage, and saved site policies/hiding rules. Additional categories are explicit choices, not automatic deletion of logins or rules. Verify actual per-domain platform capabilities and host/subdomain scope before promising them; never silently substitute clearing all sites. |
| 4 | SETTINGS-02 | Settings simplicity and recovery clarity | Bring everyday options forward, group technical/experimental controls under Advanced where appropriate, clarify global/site/effective values, and make recovery actions discoverable. The agreed five-group organization and shared module/header settings entry points are implemented on `codex/settings-organization`, pending Thor/Pixel validation; see [Settings organization](features/settings_organization.md). Presets remain a separate decision where their semantics are useful. Preserve existing functionality and user choices. |
| As needed | TRACKER-UX-01 | Tracker refinement | Improve concrete daily friction in finding a show and updating progress; review navigation consistency, loading/error/retry feedback, retained drafts/filters/scroll, and Thor space usage. Discuss specific pain points before adding catalog capability or redesigning working flows. |
| Evidence-led | REDIR-01 | Remaining unexpected redirects | Preserve current handling and recovery banner. Start with a reproducible unwanted replacement and bounded diagnostics, then refine the demonstrated gap while protecting intentional links, logins and players. No automatic expansion of NoScript scope. |

Reliability, performance, privacy isolation and shared host regressions apply to
every item. The historical rankings below provide context; this queue governs the
next discussion. BRAND-01 is validated; HISTORY-01 is Pixel-validated and awaits Thor validation.
DATA-01 adds optional site-data cleanup for full domain history deletion when the installed WebView supports scoped deletion. The confirmation names the site scope and distinguishes reversible history deletion from clearing cookies, cache and storage. See the [History notes](features/history_module.md).

### Previous follow-up queue — completed

Agreed on 2026-11-29, after the inline-script permissions PR merged. Track this
follow-up work here rather than in a separate roadmap. The order below governs the
next five tasks; the broader rankings below retain their existing context. Work starts
from current main on `codex/tracker-playback-idle-refinements`. IDLE-01, IDLE-02,
HIDE-01 and MAL-01 are implemented: all 516 JVM tests, six combined emulator
completion/Browse/input/playback tests, and debug, instrumentation and release builds
passed. The earlier main-browser saved-action regressions also passed. On 2026-11-30
the user confirmed all five changes passed manual validation (device not specified).
MEDIA-03 now has a generic Vidstack quality
adapter: live Gotaku emulator selection and three controlled Playback tests passed,
along with all 516 JVM tests and debug/instrumentation/release builds. The user
clarified that CI is limited by exhausted GitHub Actions minutes, not an unresolved
pipeline defect. Local and manual results do not substitute for a new CI run.

| Order | ID | Item | Scope and acceptance |
| --- | --- | --- | --- |
| 1 | IDLE-01 | Wake the top screen when playback starts | When idle during playback is disabled, starting playback through the Playback module must wake the top screen and keep it awake while video plays. Preserve the option to remain idle during playback when explicitly enabled. Test inline/fullscreen playback and paused playback. |
| 2 | IDLE-02 | Count fullscreen keyboard editing as interaction | Typing and editing in the keyboard's fullscreen editor must count as activity for the screen owning that field. Preserve independent top/bottom inactivity timers; do not keep both displays awake just because the keyboard is open. Cover insertion, deletion, and editor completion. |
| 3 | HIDE-01 | Apply saved page actions in Browse | Keep element selection and rule editing on the main browser. Reuse the saved-hide engine in Browse for enabled origin-scoped hides and saved interaction/scroll repairs. Synchronize before navigation; changes apply on the lower page's next reload/navigation without forced reloads. Preserve private-session isolation and clean up with the lower WebView. Cover disable/reset, navigation, and module switching. This does not extend experimental NoScript/CSP permissions to Browse. |
| 4 | MAL-01 | Offer Completed after reaching the episode total | After a successful manual progress save reaches the known, positive episode total, offer to mark the show Completed. Declining preserves the saved episode progress and current status. Do not silently change status or treat unknown totals as completion. |
| 5 | MEDIA-03 | Recognize the affected Gotaku player's quality choices | The supplied `https://gotaku.to/title/2esjnq` loads a Vidstack embed on `gotakuplay.nl`. A generic public-API adapter exposes Auto/360p/720p/1080p and selection worked through Playback on the emulator. JW Player and unsupported/read-only states remain covered. User validation passed; other servers may use different players. |

For each item, add focused regression coverage, record implementation and device
validation separately, and preserve the reliability/performance requirements below.
Update this queue as work progresses. The agreed order puts the two existing idle
defects first, followed by shared saved-page behavior, the Tracker convenience, and
player-specific investigation.

Follow-ups from device testing: Vidstack fullscreen wrapper targeting is fixed with
regression coverage and awaits device validation. Thor frame drops remain under
investigation; stationary/scrolling traces reproduce the difference, with a correlated
CPU-cluster boost during touch. No speculative frame-pacing workaround is enabled.
See the [playback rendering investigation](features/playback_rendering_investigation.md).

`codex/playback-fix-stutter` adds manual, confirmed, exact-video resume recovery in
Playback diagnostics after the standalone lab reset restored smooth playback on
Thor (including seeking afterward). Availability is general; unsupported storage
formats remain untouched. On 2026-12-03, the user validated main-browser recovery
on Thor: smooth playback returns and remains smooth after seeking back. This does
not mark all stutter causes resolved.

## Workstreams

The four workstreams below were the initial discussion order. They are not a final ranking
of implementation items. The priority numbers below record the agreed ranking. Lower numbers come first. Item IDs are stable references, not priorities.

| Discussion order | Focus | Desired outcome and initial scope |
| --- | --- | --- |
| 1 | Everyday browsing UX review | Identify and refine friction in navigation, tabs, address/search entry, back behavior, playback and fullscreen on Pixel and Thor. Use the current app as the baseline; measure specific issues as they arise. |
| 2 | Unexpected redirects | Refine the existing handling of rare, tap-associated unwanted replacement of the current page. Preserve intentional navigation and the bottom-banner recovery option; investigate before changing detection. |
| 3 | Second-screen refinement | Preserve working Links and screen restoration; investigate the Site controls modification crash, introduce reusable Settings, and explore independent browsing and playback controls on the bottom screen. |
| 4 | Site recovery and control clarity | Make active settings understandable and temporary site recovery straightforward. Preserve independent AdBlock and NoScript controls and clearly distinguish saved from temporary choices. |

## Implementation and discussion backlog

This table retains the earlier roadmap and recorded implementation checkpoints.
The current queue above supersedes its scheduling; some historical descriptions
below predate subsequent fixes and should not be read as fresh defect reports.

| ID | Priority | Status | Item | Scope / next decision |
| --- | --- | --- | --- | --- |
| NAV-04 | 7 | Validated on Thor | Tabs and History modules | Move Tabs and History into the shared module host on the Thor bottom screen and the Pixel bottom sheet. Preserve existing behavior and regular/incognito separation. History pilots Compose with Material 3. Tabs uses its existing list and actions in the shared host. Thor testing confirmed both modules and inline History deletion. Pixel device validation remains open. |
| NAV-01 | 8 | Implemented and Thor-validated | Long-press link actions | Text links and linked images offer Open in a new tab, Open in a background tab, and Copy link. Background tabs appear immediately in Tabs and load when selected. Thor testing confirmed all three actions use the link destination. |
| NAV-02 | 4 | Implemented; Pixel validated; long-term testing ongoing | One-handed Back and Forward gestures | Swipe from either edge and choose Back or Forward using the curved regions. The overlay highlights the selected action, and returning to the Cancel semicircle lets the user cancel or choose again before releasing. On-screen navigation controls remain available. |
| NAV-03 | 14 | Optional idea | Tab UI quality of life | Existing pseudo tabs meet current expectations. Capture concrete improvements before defining a redesign; no explicit change requested yet. |
| REDIR-01 | 9 | Investigation | Tap-associated unwanted page replacement | Investigate occasional unwanted destinations replacing the current page immediately after a tap. Preserve existing detection, intentional links opening in place, and the bottom banner allowing deliberately opening a suppressed destination. Use bounded diagnostics to identify escapes, including whether new-window requests are routed into the current page; do not assume that mechanism is responsible. Refine detection only with evidence and add targeted regression coverage for intentional links, unsolicited navigation and tap-triggered additional navigation. Preserve login/player flows; no tab/popup redesign, blanket cross-site prompts or deeper NoScript dependency. |
| MEDIA-01 | Deferred | Revisit after other priorities | External media reliability | Retain external playback as a user option. Investigate intermittent handoff failures separately from native media improvements. MX Player opens but sometimes fails to load the stream. See the [handoff investigation](#external-media-handoff-investigation). |
| DUAL-01 | 10 | Prototype implemented and Thor-validated | Independent bottom-screen browsing | Browse has a retained WebView and its own navigation history on the dedicated display. Thor testing confirmed uninterrupted top-screen playback, link handoff to Browse, and retained lower-page scroll position across module switches. Both screens offer link actions, including opening a new private tab. |
| DUAL-02 | 12 | Regression gate; applies throughout | Second-screen and single-screen host regression coverage | Maintain a repeatable regression checklist and appropriate automated coverage for Links, module switching, host open/close, Thor foreground restoration, intentional manual sheet opening on Pixel, current-page/tab state, observer cleanup and regular/incognito separation. Run relevant checks for every change or update; record why unaffected checks do not apply. Extend coverage as Settings, browsing and media modules are added, including policy application and uninterrupted top-screen playback. This gate applies at every rank. |
| SITE-02 | 1 | Completed; Thor validated | Site controls modification crash | The Thor panel renders but the user reports a crash when modifying any control. Reproduce and identify whether the failure is in the panel or policy-update path before carrying behavior into a replacement UI. Preserve saved policies and add appropriate regression coverage. No root cause is confirmed yet. |
| SETTINGS-01 | 2 | Completed; Thor/Pixel validated | Reusable Settings module | Replace the separate Settings activity presentation with shared Settings content hosted on the Thor second screen or in a Pixel/single-screen bottom sheet. Incorporate current-site controls, replacing the existing standalone Site controls module presentation. Clearly distinguish browser-wide Settings from Current site controls and preserve existing capabilities, regular/incognito scope and policy semantics. Investigate SITE-02 independently so the defect is not carried into the new module. |
| MEDIA-02 | 6 | Implemented and Thor-validated | Top-screen video playback controls module | Provide play/pause; seek backward/forward by 5 or 10 seconds; a timeline scrubber with precise/fine seeking for long videos; and normal (1x), 1.5x, 2x, 3x and 4x playback speeds. Control the active top-screen video and preserve it when switching bottom-screen modules. Investigate embedded/cross-frame player capabilities; accurately show unavailable actions rather than promise universal support. Fine seeking uses ±1-second buttons alongside the timeline. |
| SITE-01 | 3 | Completed; Thor/Pixel validated | Settings organization, visual consistency and recovery clarity | After SETTINGS-01, replace the growing flat list with meaningful sections and consistent, readable text in supported themes. Clearly distinguish global/current-site settings, effective policy sources, and saved/temporary choices. Existing settings are functionally useful but not yet ready for general users. Preserve independent AdBlock and NoScript behavior; no additional policy system is required. |
| SETTINGS-02 | 11 | Later; design discussion | Friendly presets and Advanced options | After SETTINGS-01 and SITE-01, provide approachable presets per major settings section with detailed tweaking under Advanced options. Define suitable choices per section rather than assume every setting fits an intensity scale. Specify exactly what presets change, how manual edits show a Custom state, and how existing choices are preserved. Keep AdBlock and NoScript independent. |

### Dependencies and acceptance requirements

- Investigate SITE-02 first so the Settings migration does not carry forward an unexplained
  policy-update crash. The replacement UI must validate the affected modification paths.
- SETTINGS-01 is a prerequisite for substantial Settings UX changes in SITE-01 and for
  presets in SETTINGS-02. Organize and clarify the shared module before layering presets on it.
- Preserve the current deferred apply-and-reload experience when returning to browsing.
  Do not introduce reloads while editing or lose pending changes through host/module switching.
- DUAL-02 is a regression gate throughout development, not a feature to complete at the end.
  Assess its coverage for every change or update and run checks appropriate to the affected
  behavior. New modules must extend that coverage and coexist with working Links/restoration.
- MEDIA-02 comes before DUAL-01 in the agreed order to establish active-video targeting
  and supported controls before adding independent browsing. They remain separate features;
  the feasibility investigation may revise this sequencing.

### Current user feedback to preserve

Navigation is generally satisfactory apart from link actions and one-handed gesture access.
Tabs behave as intended. Page interaction, in-browser media and continuity are working well
in current user testing. Preserve those experiences; no general redesign is requested.

On Thor, Links and foreground restoration work well. On Pixel, opening the sheet manually
is intended. Site controls visually renders on the second screen but modifications reportedly
crash; this is an outstanding defect, not successful functional validation of that panel.

Existing unwanted-navigation handling works well in the user's experience; the approximate
"97%" description is not a measured success rate. Remaining reported escapes replace the
current page after a tap. Treat this as a bounded refinement of the working baseline rather
than a replacement navigation system. Whether site-requested new windows are rejected or
routed into that page requires implementation inspection, independent of explicit tab UI.

### Priority rationale

Address the confirmed user-reported crash first, then establish the shared Settings foundation
and make it approachable. Next address one-handed gestures, external-media reliability and
playback controls, followed by long-press link actions and evidence-based redirect refinement.
Presets follow the more concrete work because their semantics need further
design. All 15 entries are ranked in the overview below, including preservation, candidate,
deferred and paused work. A rank does not change an item's status or authorize resuming it.
Use this agreed ranking to guide implementation, subject to dependencies and status.

### Complete agreed ranking

| Priority | ID | Item | Status / scheduling constraint |
| --- | --- | --- | --- |
| 1 | SITE-02 | Site controls modification crash | Fixed and user-validated on Thor |
| 2 | SETTINGS-01 | Reusable Settings module | User-validated on Thor/Pixel, including Pixel sheet fixes |
| 3 | SITE-01 | Settings organization, visual consistency and recovery clarity | Categorized/theme-consistent UI user-validated on Thor/Pixel |
| 4 | NAV-02 | One-handed Back and Forward gestures | Implemented and Pixel-validated; long-term testing ongoing |
| Deferred (was 5) | MEDIA-01 | External media reliability | Revisit after the other priorities; MX Player device validation pending |
| 6 | MEDIA-02 | Top-screen video playback controls module | Playback, ±10-second and ±1-second seek, timeline, speed, and module switching validated on Thor |
| 7 | NAV-04 | Tabs and History modules | Shared host and Material 3 History pilot validated on Thor, including inline deletion |
| 8 | NAV-01 | Long-press link actions | Text links and linked images validated on Thor for foreground tabs, background tabs, and copying the destination |
| 9 | REDIR-01 | Tap-associated unwanted page replacement | Evidence-led refinement of current behavior |
| 10 | DUAL-01 | Independent bottom-screen browsing | Prototype validated on Thor. Lower link handoff, uninterrupted top playback, and retained scroll across module switches work. |
| 11 | SETTINGS-02 | Friendly presets and Advanced options | Later; depends on module and organized Settings |
| 12 | DUAL-02 | Second-screen and single-screen host regression coverage | Regression gate for every change/update; extend coverage with new modules, applies at every rank |
| 13 | FILTER-01 | Exception-aware cosmetic filtering | Candidate; benefit/effort review before scheduling |
| 14 | NAV-03 | Tab UI quality of life | Optional idea; concrete need not yet defined |
| 15 | SCRIPT-01 | Deeper NoScript execution controls | Deferred; demonstrated need and explicit reconsideration required |
| 16 | ENGINE-01 | GeckoView policy lab and engine evaluation | Paused until active work is addressed and explicitly reconsidered |

Priority expresses relative roadmap preference, not a strict execution dependency or a promise
to implement every entry. In particular, preservation and regression requirements apply from
the first change regardless of their position in this overview.

## Requirements across every step

Current implementation checkpoint: `codex/site-controls-recovery` reproduces SITE-02 on an
emulator virtual display and attaches Site controls editors to their host window. The same
module selector is now accessible from the single-screen Links sheet for testing. The user
confirmed the fix works on Thor. The subsequent
[reusable Settings module](features/reusable_settings_module.md) is implemented with shared
Settings/Current site content and deferred reload on return. The user validated it on Thor
and Pixel, then reported Pixel scrolling and Links reopening issues. Those have emulator-tested
fixes confirmed by the user on Pixel. Settings organization and visual consistency were
also user-validated on Thor/Pixel. A subsequent persistent reload notice keeps the reload
action visible while Settings stays open, with a reload/cancel fallback on exit. This
reload-flow follow-up is the next device gate; presets remain a separate later priority.

Reliability and performance are continuing acceptance requirements, not a later backlog phase.
Preserve working filtering, site compatibility, responsiveness, session behavior and incognito
isolation as each priority advances. Use regression checks appropriate to the change and
validate relevant behavior on Pixel/Thor. Concrete regressions become explicit work items
when observed; do not expand this into an unbounded optimization or measurement project.

## External media handoff investigation

- MX Player opens, then sometimes fails to load a stream that plays in SlimBrowser.
- SlimBrowser sends the URL as `video/*` and supplies the WebView user agent and cookies for the media URL through a generic bundle and separate extras. MX Player documents a `headers` string array with alternating names and values. The updated handoff supplies that array alongside the existing extras, using the same header values. [MX Player intent definition](https://sites.google.com/site/mxvpen/api)
- The detection queue now keeps the observed Referer and Origin, when present, for the exact media URL. Cookies are still looked up for that URL at launch. Detection also accepts individual `.ts` segments alongside manifests and direct video files. A listed URL is therefore not necessarily the stream entry point.
- On anikototv.to, MX Player failed to load master.m3u8. Opening the playlist directly in SlimBrowser showed a Cloudflare block on shiora.top, while the embedded player kept working. Detected entries and direct manifests now offer External Player and Cancel. Only direct files with a typically WebView-playable extension also offer Open in SlimBrowser. The server response to MX Player remains unknown.
- Start with one reproducible failure and compare an immediate handoff of the same manifest or direct file. Record the player version, URL type, exact error and HTTP status if available. The JVM regression compares both formats against a loopback server with a manifest and a synthetic segment. The client models the documented format. Validation with the installed MX Player remains open. Keep cookie values and signed URLs out of diagnostics. This separates header handling from URL expiry, segment selection, and server challenges.

## Candidate, deferred and paused work

| Priority | ID | Status | Work | Revisit condition |
| --- | --- | --- | --- | --- |
| 13 | FILTER-01 | Candidate | Exception-aware cosmetic filtering | Evaluate its browsing benefit and implementation cost before scheduling. Ordinary selectors/exceptions do not imply a commitment to procedural filtering or scriptlets. |
| 15 | SCRIPT-01 | Deferred | Deeper NoScript execution controls | Revisit for a demonstrated browsing problem that existing filtering, page-level JavaScript controls or targeted navigation handling cannot adequately address. Existing supported controls remain available and maintained. |
| 16 | ENGINE-01 | Paused | GeckoView policy lab and engine evaluation | Retain the isolated prototype and findings on `codex/geckoview-policy-lab`. Resume only after the active work is addressed and an explicit reconsideration. WebView remains the production foundation; no engine migration is scheduled. |

Historical technical plans may describe additional possibilities. Their presence does not
override the statuses or priorities here. Keep observed problems, proposed ideas and committed
implementation scope distinct as this backlog evolves.
