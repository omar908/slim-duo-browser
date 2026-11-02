# AdBlock & NoScript — Built-in Filtering and Site Policies

> **Status:** AdBlock site-policy persistence and per-site overrides verified by the user
> in a release APK on AYN Thor. Validated source snapshots and scoped filtering are now
> connected and tested by the user on Thor, with an open navigation-queue interaction below.
> NoScript enforcement remains gated.
> **Purpose:** Revamp built-in ad/tracker filtering and add NoScript-style content
> permissions, with global defaults and site-level overrides.

## Implementation progress

The user tested this filtering build on physical AYN Thor and reported that it works,
with one unresolved interaction: AdBlock appears effective only when **Queue automatic
cross-site navigation** is disabled. That dependency is not intended. The live request-gate
regression verifies filtering with either queue value for a stable page, but does not
reproduce actual navigation/redirect chains on the device. Capture an affected URL and
compare the final page origin, queued navigation and requests before assigning a cause.
Use the queue-disabled setting as the reported workaround while this is investigated.

The phase-1 foundation is in `app/src/main/java/com/squirrelly/slimbrowser/privacy/`:

- `ContentPolicy`: canonical origin/host keys, independent modes, content precedence,
  scoped AdBlock exceptions, source-labelled decisions, immutable snapshots.
- `ContentPolicyStore`: atomic publication, saved and per-tab temporary policies,
  engine-specific reset/revoke, legacy default migration, and incognito isolation.
- `PreferencesContentPolicyPersistence`: versioned explicit JSON encoding, corrupt-data
  diagnostics, future-schema protection, and no serialization of temporary permissions.
- `ContentPolicyEvaluator`: combined engine-neutral decisions, including both blocking
  reasons when AdBlock and NoScript would deny the same request.
- `DomainFilterRules`: an indexed, constrained compiler/evaluator that preserves the
  supported rule scopes and exceptions rather than broadening them into host blocks.

The policy model is now connected to live **AdBlock** decisions through `BrowserPrivacy`,
`PrivacyProfile`, and `BrowserAdBlockPolicy`. Settings and the browser share one regular
profile; private sessions get isolated policy state. Saved/temporary AdBlock modes apply
to a site's third-party requests before either native networking or the DoH proxy. Closing
a tab revokes its temporary policies; process restart drops all temporary policies.

The duplicate context-free OkHttp blocker has been removed. The live request gate now uses
`DomainFilterRules` with the full URL, top-level page and conservative resource classification.
The existing first-party compatibility exemption is retained. Unknown resource types remain
unknown; HTML Accept headers do not turn fetches into frames. Video-queue eligibility uses
the same scoped engine rather than substring heuristics.

`FilterSourceRepository` validates original per-source rules, preserves supported scopes and
allow exceptions, and publishes an immutable snapshot. `DiskFilterSourceCache` stores versioned
JSON with AtomicFile replacement, hashed filenames and cross-process disk locks. Failed or
rejected updates retain each source's last good data and timestamp. Cancellation, source
changes and Clear invalidate queued/in-flight publication. Clear persists a tombstone across
restart and suppresses auto-update/bundled fallback until an explicit update or source change.

The old flattened cache is not imported: its lost options/exceptions cannot be reconstructed.
Its explicitly empty state is migrated as Clear. Saved source selections/custom URLs migrate
to a dedicated regular-writer preferences file, preserving explicit selections plus the
historically forced baseline on that one-time migration. The baseline is now independently
disableable. With no saved selection, defaults are bundled hosts, Peter Lowe and AdAway;
annoyance, regional and ABP lists remain available as opt-ins. Private processes read cached
sources but cannot update/clear/change the shared configuration. Running processes capture
their source snapshot at initialization; cross-process live source synchronization is not
implemented, so restart private browsing after changing regular source settings.

Manage Sources shows per-source state, supported/skipped counts and failure/fallback details.
The downloader accepts HTTPS, requires HTTP success, rejects HTML/empty or unusable lists,
decodes strict UTF-8 and caps downloads at 6 MiB per source. Limits are 40 active sources,
150,000 lines/source, 4,096 characters/line, 16 MiB combined source text and a conservative
250,000-rule/line active budget. Attempts have a 30-second call timeout and daily automatic
retry backoff. Startup compilation and source-selection changes are currently synchronous;
large-list startup responsiveness and real player compatibility require device validation.
Proxy response/header conversion is unchanged and remains a separate compatibility issue.

Settings exposes the AdBlock default, current/saved site editors, and a separate automatic
cross-site navigation setting. List management stays available, and auto-update eligibility
includes enabled site overrides when the global default is off. Navigation queuing no longer
depends on AdBlock, never queues embedded-frame loads, and uses host-boundary search checks.

`SiteControlsView` is reused in the secondary-display `SiteControlsModule` and the Settings
bottom sheet. It shows effective policy/source, saved or temporary site modes, and an
AdBlock-only reset. Apply/reset asks before reloading; stale confirmations and dismissed
views cannot apply changes. Returning from Settings offers reload only if the current
site's effective AdBlock policy changed. Explicitly approved reloads are origin/tab scoped.

**NoScript is not active yet**, and the UI says so. Its settings/enforcement adapters and
resource-level controls remain pending the WebView prototype/device evidence below.
This integration does not claim NoScript-only browsing is enabled in the running app yet.

The JVM suite passes **278 tests across 30 suites**. It covers policy/filter and live integration cases, source failure recovery,
durable cache reconstruction, selection migration and clear/cancellation races.
`WebViewPolicyPrototypeTest` adds three instrumentation cases for whole-document script
denial and external-request blocking versus inline execution. The instrumentation APK
compiles, but no device/emulator was connected, so those cases have not been executed.
Phase 1's device evidence gate therefore remains open. See [testing instructions](../testing.md#privacy-policy-and-enforcement-prototype).

The user tested the earlier policy-foundation build on physical AYN Thor hardware and confirmed that
existing behavior still works as before. This is a compatibility check of the current
app, not execution of the new WebView instrumentation prototype or validation of live
NoScript enforcement, which is not connected yet.

The source/filter integration needs the next manual check. See
[the source validation checklist](../testing.md#validated-filter-sources-manual-check).

### Follow-up: site override and restart report

The user reported that an exception showed “Off · saved site policy” in memory, but did
not restore playback and disappeared after a full app restart. The exact affected URL
and device-side storage state were not available for diagnosis.

A regression reproduced a navigation-context defect: after a redirect, the controls could
still use the initial HTTP/origin while the actual page was on a different HTTPS/host
origin. Context now synchronizes at page commit and completion against the WebView's
visible URL, and ignores late completion callbacks from another origin. Confirmed site
choices also survive path/query changes within the same origin and tab.

Persistence is hardened separately: `browser_content_policies` is now the authoritative
policy preferences file, with only the regular profile writing it. Valid legacy JSON is
migrated without deleting the original. New saved policy is committed to disk before
publishing it in memory or reloading; failed writes are reported instead of acknowledged
as saved. Legacy list/settings writers cannot erase the authoritative policy document.
See [Android's SharedPreferences limitations](https://developer.android.com/reference/android/content/SharedPreferences)
for asynchronous durability and cross-process constraints. This addresses storage risks;
it does not establish which risk caused the original Thor report.

Private mode now labels its site choices “private-session site policy” and explains
their ephemeral lifetime. The cold-restart regression tests cover legacy-file replacement,
dedicated-file migration, regular/private isolation, and exception matching after redirects.
Debug, device-test, and minified release builds compile. The user subsequently tested the
updated release APK on physical AYN Thor hardware and confirmed that site policies now
persist and per-site AdBlock overrides work. This resolves the reported policy issue;
it does not establish NoScript enforcement coverage or completion of every device scenario.

### Initial filter support matrix

| Rule feature | Prototype behavior |
| --- | --- |
| Hosts/raw-domain lists | Exact host matches, aliases and comments; canonical hostnames |
| `||host^` and `@@||host^` | Host-boundary/subdomain matching and exception precedence |
| Literal paths, trailing `|` / `^` | Preserve prefix/end/separator semantics; no path broadening |
| Resource-type options | `script`, `subdocument`, `font`, `media`, `image`, `stylesheet`, `document`, and negation; unknown types do not satisfy type restrictions |
| `domain=` include/exclude | Preserve page-host scope with hostname boundaries |
| `third-party` / `~third-party` | Use registrable-domain comparison, not substring checks |
| Page-wide `@@...$document` exceptions | Unsupported; block activation of the entire candidate snapshot |
| Other options, wildcards, arbitrary regex, cosmetics, scriptlets, rewrites | Unsupported, reported with source/line diagnostics |

Any unsupported network exception prevents evaluation/activation (`canActivate=false`)
instead of silently removing an unbreak rule. The live source updater retains the
previous good source in that case. This intentionally means existing full EasyList,
uBlock, and AdGuard source sets are not automatically compatible with this prototype.
Before declaring this phase accepted, evaluate compatibility and performance against real source lists;
choose between expanding this bounded engine or integrating a maintained engine.

## Scope and implementation order

The blocking engine and policy model are browser features. Enforcement must work with
Settings and Site controls closed, on single-screen and dual-screen devices alike.
The bottom-screen module host is one surface for managing current-page policies.

Keep the existing Settings page and add global privacy controls to it. A general Settings
redesign is not a prerequisite. Proceed in this order:

1. Define the filtering contract, permission model, precedence, and enforceable limits.
2. Implement and test the engine incrementally, adding global controls to Settings.
3. Build reusable Site controls alongside the engine: a secondary-screen module on
   dual-screen devices and a bottom sheet on single-screen devices.
4. Expand filter syntax and cosmetic filtering after the core is reliable.

A full Settings redesign can be considered separately after these features work.

### Compatibility-first goal

The user reported video playback breaking with the current AdBlock enabled and recovering
when it is disabled. Prioritize understandable permissions and recovery from breakage
over maximizing the number of blocked requests. NoScript-style permissions alone must be
a supported configuration; do not require AdBlock to be enabled alongside them.

Support all four combinations, globally and through per-site overrides:

| AdBlock | NoScript | Behavior |
| --- | --- | --- |
| Off | Off | Neither optional engine filters; ordinary networking and browser safeguards remain |
| On | Off | Ad/tracker filtering only |
| Off | On | Content permissions only; do not silently retain AdBlock rules or ad heuristics |
| On | On | Both engines apply, with independent decisions and exceptions |

Do not promise that NoScript-style permissions will remove every ad or preserve every
site. Provide temporary, scoped exceptions and evidence to help the user recover a page.
See [the current implementation review](adblock_current_implementation_review.md) for
code-level breakage candidates and reproduction fixtures.

## Existing foundation

Reuse the existing integration points while replacing unreliable internals:

- `MainActivity.WebViewClient.shouldInterceptRequest`, domain blocking, first-party
  exemptions, and the existing OkHttp/DoH request path.
- `NetworkManager` source management, downloads, bundled hosts fallback, cache, and updates.
- Settings controls for AdBlock enablement, sources, updates, and clearing lists.
- The tested secondary-display lifecycle and built-in module host.

Replace concurrent mutation of the shared domain `HashSet` with an immutable rule snapshot
published atomically. Audit broad first-party exemptions against intended filtering
behavior rather than silently carrying them into the new engine.

## Global Settings and site overrides

Add a **Privacy & content blocking** section to the existing Settings page:

| Setting | Meaning |
| --- | --- |
| Enable AdBlock by default | Global default for AdBlock; retain source/update management |
| Enable NoScript by default | Global default for sites without an explicit enable/disable override |
| Default content permissions | Script, frame, font, and media decisions when NoScript is active |
| Site permissions | View, edit, and remove saved site and resource-domain overrides |
| Reset temporary permissions | Revoke in-memory exceptions without deleting saved policies |

**Both global toggles are defaults, not unconditional master bypasses.** Label them
“Enable AdBlock by default” and “Enable NoScript by default,” explaining that explicit
site exceptions override them. A global edit affects inheriting sites without erasing
exceptions. Existing `enable_ad_block` becomes the initial global AdBlock default during
migration; sites start in inherit mode. Preserve each user's existing choice.

| Site mode | Effective behavior |
| --- | --- |
| Use global setting | Follow that engine's global default |
| Enable for this site | Apply that engine here even when its global default is off |
| Disable for this site | Skip that engine here even when its global default is on |

Show separate mode controls for AdBlock and NoScript. Both support saved and temporary
site choices. Disabling AdBlock for a site must skip every application-level AdBlock
check on its page requests, including duplicate checks in the OkHttp path. It must not
disable NoScript or silently disable popup/navigation controls. A filtering DNS provider
may still block domains upstream; identify that separately rather than claiming a site
exception can override DNS-provider decisions.

Examples:

- Global **on**, site **inherit**: apply global content permissions.
- Global **on**, site **disabled**: skip NoScript restrictions here; AdBlock still runs.
- Global **off**, site **enabled**: apply NoScript content defaults plus site overrides.
- Site **reset to global**: remove its saved NoScript mode/content/resource overrides and
  active temporary NoScript overrides. It then follows current global settings. Leave
  separate AdBlock exceptions unchanged.
- AdBlock global **on**, site AdBlock **disabled**, site NoScript **enabled**: keep content
  permissions while bypassing AdBlock for the whole current site context, including its
  third-party player/CDN requests.
- AdBlock global **off**, site AdBlock **enabled**: apply AdBlock on that site without
  changing the site's NoScript mode.

Provide a separate “Reset AdBlock for this site” action that removes only AdBlock site
mode, per-request exceptions, and temporary AdBlock overrides. Any combined reset action
must explicitly name both engines. Neither reset deletes global lists or global defaults.

**Proposed rollout defaults:** NoScript remains off for existing users on upgrade to avoid
unexpected page breakage. When enabled, initially block scripts while allowing frames,
fonts, and media unless the user changes those defaults. Offer additional restrictions
explicitly. These are proposed product defaults, not claims that the app reproduces the
NoScript extension's defaults or protection coverage.

## Policy model and precedence

Separate stored overrides from resolved decisions. An omitted field means **inherit**,
not “allow” or “block.” The conceptual model is:

```text
GlobalPolicy
  adBlockEnabledByDefault: Boolean
  noScriptEnabledByDefault: Boolean
  contentDefaults: { script, frame, font, media } -> ALLOW | BLOCK

SitePolicy [topLevelSiteKey]
  adBlockMode: INHERIT | ENABLE | DISABLE
  noScriptMode: INHERIT | ENABLE | DISABLE
  contentOverrides: content type -> INHERIT | ALLOW | BLOCK
  resourceOverrides: resource host + content type -> ALLOW | BLOCK
  adBlockExceptions: explicitly scoped request/host exceptions, separate from content trust

TemporarySitePolicy [tabId + topLevelSiteKey]
  same optional override fields, held only in memory

ResolvedDecision
  action: ALLOW | BLOCK
  source: GLOBAL | SITE | TEMPORARY | FILTER_RULE
  reason + matched rule/policy identifier, where applicable
```

Resolve each engine's mode independently:

1. Explicit temporary site mode.
2. Explicit saved site mode.
3. Global NoScript default.

If NoScript is disabled, skip its content restrictions. Retain stored content overrides for
when NoScript is enabled again. AdBlock remains independent.

Likewise, disabled AdBlock skips its rule evaluation and ad-specific heuristics while
retaining its stored exceptions. A site's policy applies to requests in that page context,
not just requests whose resource host equals the page host. Pass that context to every
enforcement path so a shared OkHttp client cannot lose the resolved site decision.

When enabled, resolve each content permission in this order:

1. Temporary resource-host/content override for this site and tab.
2. Temporary site-wide content override.
3. Saved resource-host/content override for this site.
4. Saved site-wide content override.
5. Global content default.

A temporary site-wide choice therefore deliberately supersedes saved resource exceptions
until revoked or expired. Show the effective value and its source. “Allow scripts” changes
one permission; “Disable NoScript for this site” bypasses all NoScript content categories.
If NoScript is disabled, prompt the user to enable it before editing effective content
permissions, rather than implying those controls are currently enforced.

### Site and resource identity

Use a normalized HTTP(S) top-level **origin** (scheme, normalized hostname, effective port)
as the initial site key. Resource exceptions use normalized exact hostnames and remain
scoped to that site. Allowing `cdn.example.net` on one site must not trust it everywhere.

Normalize case, IDNs, trailing dots, and default ports consistently. Match hostname
boundaries, never substrings. Initial overrides do not implicitly cover sibling subdomains
or all schemes/ports; show their scope in Settings. Broader grouping is a separate feature.

Do not silently auto-trust the top-level site or pre-trust common CDNs: those would
override the user's defaults. Compatibility exceptions must be visible and removable.

### Temporary permissions, reloads, and persistence

- Scope temporary decisions to a stable browser tab ID and site key.
- This lifetime applies independently to both engines' temporary mode overrides and exceptions.
- Preserve them across reloads, same-site navigation, and background/foreground cycles.
- On another origin, the old permissions do not apply. Returning to the original origin
  in the same open tab restores them.
- Expire them on tab close, browser session/process end, or explicit revocation. Do not
  serialize temporary decisions with restored tabs.
- Redirects to another origin resolve that origin's policy and do not inherit the
  redirecting site's temporary trust.
- Publish policy changes before reloading. Do not clear temporary trust indiscriminately
  in `onPageStarted()`.
- Load saved policies at startup and write changes off request-interception threads.
- Incognito starts with a separate in-memory copy of saved settings/policies. Edits there
  remain ephemeral and cannot modify the regular profile's policy store.

## Enforcement contract and WebView limits

`shouldInterceptRequest` is a request-blocking integration point, not a complete execution
firewall. Android documents that it runs off the UI thread, excludes `javascript:` and
`blob:` URLs, and receives only the initial resource URL for redirects. See the
[WebViewClient API reference](https://developer.android.com/reference/android/webkit/WebViewClient#shouldInterceptRequest(android.webkit.WebView,%20android.webkit.WebResourceRequest)).

Prototype enforcement before promising a protection level. Test inline and external
scripts, frames, redirects, workers/service workers, cached resources, and history/session
navigation on real WebView. Record supported behavior and gaps.

- Blocking fetched `.js` files alone does not disable inline scripts or event handlers.
- Treat URL extensions and available request headers as classification hints, not proof.
  Retain an explicit `UNKNOWN` type and classification provenance.
- Never classify the main document as a frame solely because its Accept header is HTML.
- Proposed initial behavior for unknown requests is allow-and-report-unknown; do not
  describe this as strict blocking of all active content.
- For whole-page JavaScript denial, investigate applying
  [`WebSettings.setJavaScriptEnabled`](https://developer.android.com/reference/android/webkit/WebSettings#setJavaScriptEnabled(boolean))
  before a document loads. This is a WebView setting, not a per-resource API. Cover
  redirects, Back/Forward, reload, and tab restore, as well as ordinary navigation.
- A resource-host allowance cannot selectively enable a script while JavaScript is
  disabled for the document. Explain the difference between enabling page scripting
  and allowing an external resource in Site controls.
- Per-host resource permissions do not establish full per-frame/inline execution isolation.
  Do not add permissive HTML rewriting or a new full-network proxy merely to claim
  extension-equivalent behavior.
- Check script-disabled pages against existing DOM link extraction and cosmetic injection.
  Verify or supply fallbacks; do not enable page scripts solely to populate the UI.

Request decisions use immutable filter/policy snapshots without reading View state or
touching UI from request threads. Tag observations with tab/navigation IDs so late
callbacks cannot update the next page's controls. Aggregate events for UI delivery.

## AdBlock engine revamp

### Rule support

Evaluate a maintained filtering engine against a deliberately limited, tested implementation
based on Android support, licensing, resource use, and maintenance. Define a support matrix
before making filter-list compatibility claims.

ABP syntax is not ordinary regex. Anchors, separators, wildcards, request-type options,
domain restrictions, exceptions, cosmetic selectors, and cosmetic exceptions have distinct
meanings. See the [official filter syntax guide](https://help.adblockplus.org/adblock-plus-help-center/how-to-write-filters).

Do not reuse the earlier illustrative `trimStart()` parser or compile arbitrary filter
rules as Kotlin regex. Skip unsupported rules/options with diagnostics instead of
broadening them into unconditional blocks. AdBlock exceptions do not grant script trust.

### Updates and matching

- Reuse source management and the bundled fallback; audit sources against supported syntax.
- Start with a curated compatible baseline. Annoyance, cookie, anti-adblock, and regional
  sources should be explicit opt-ins, with provenance and a usable per-site recovery path.
- Use indexed/compiled rules and host-boundary matching. Do not scan or recompile whole
  lists per request.
- Parse and validate downloads off-thread; atomically publish complete immutable snapshots.
- Cache updates atomically and retain the last known-good source on failure. Track per-source
  success/staleness; failed downloads must not replace good data with empty results or mark
  the failed source freshly updated.
- Define bounded downloads, timeouts, cancellation, cadence, and clear/reset behavior.
  Preserve user settings during migration and version cache/policy schemas.
- Verify cached responses, redirects in the existing proxy, and DoH cannot bypass the
  selected rules. Preserve unrelated networking behavior.

### Cosmetic filtering

Add cosmetic selectors/exceptions after request filtering is reliable. Serialize CSS/JS
payloads safely rather than interpolating selectors into quoted script strings. Persistent
stylesheets already cover later matching elements; use DOM observation only for a
demonstrated need, with bounded work and cleanup.

Report cosmetic-injection limits on script-disabled pages separately from network blocking.
Cosmetic hiding is not request blocking.

## Combined decision flow

```text
Resolve site/tab context and independent effective AdBlock / NoScript modes
  -> Apply document-level settings before navigation where required

For an intercepted request:
  -> Read consistent filter/policy snapshots and request context
  -> Evaluate AdBlock rules and AdBlock-specific exceptions if enabled
  -> Evaluate NoScript permissions if enabled for this site
  -> Block if either engine denies; otherwise continue the existing request path
  -> Record observed host/type, decision, and reason against this navigation
```

Script trust never bypasses AdBlock; AdBlock exceptions never bypass NoScript. Do not
implement a shared “trusted domain → return allow immediately” shortcut. Disabling both
features must not bypass DoH or unrelated request handling.

Separate popup/redirect controls from AdBlock enablement. Automatic cross-origin navigation
is not itself evidence of advertising. Legitimate player, authentication, and payment
flows need explicit navigation semantics and regression tests instead of relying on the
AdBlock toggle as an unrelated navigation gate.

## Settings and reusable Site controls

**Settings** manages browser-wide defaults, lists/updates, and saved exceptions. Extend
the existing page during engine implementation.

**Site controls** manages the current page:

- Site/origin, independent effective AdBlock and NoScript modes, and their policy sources.
- Separate “Use global setting / Enable here / Disable here” controls for both engines,
  with saved or temporary scope.
- Per-content inheritance and scoped resource-host exceptions.
- Observed allowed/blocked domains, counts, and reasons. Describe this as observed
  activity, not an exhaustive inventory of everything a page executes.
- Separate AdBlock controls/stats to avoid accidentally allowing ads when allowing scripts.
- For each blocked request, show the responsible engine, rule/source where known, resource
  host and inferred type, and whether the other engine would also deny it. Allowing one
  layer must not misleadingly imply the request will now load.
- “Temporarily disable AdBlock for this site” as a quick compatibility diagnostic without
  granting scripts. Offer narrow temporary resource exceptions where the engine supports
  them. Do not automatically allow an entire CDN because a video fails.
- Revoke-temporary and reset-site-to-global actions.
- Apply-and-reload: publish the new policy before reload and warn of possible loss of
  unsaved page input. Avoid silently reloading on every dropdown edit.

Reuse one controller/view across a module in the
[bottom-screen host](bottom_screen_plugin_host.md) and a single-screen bottom sheet.
Preserve Presentation theming, deferred show, foreground restoration, and Links behavior.
Define foldable in-window placement during integration.

Extend host services with narrow policy commands, observed request state, and reload
actions as needed, rather than passing in the WebView or Activity. Global controls and
enforcement must work without a secondary display or an open panel.

## Delivery phases and acceptance criteria

| Phase | Deliverable | Acceptance gate |
| --- | --- | --- |
| 1. Contract and prototype | Supported syntax, enforcement limits, policy resolver, defaults/migration choices | Policy tests plus device-backed evidence for script enforcement claims |
| 2. Core and global Settings | Immutable stores, incremental AdBlock replacement, independent global defaults and per-site controls for both engines | Intended compatibility preserved; all four modes, precedence, persistence, concurrent reads, update-failure tests pass |
| 3. Site controls | Shared secondary-screen/single-screen UI, temporary permissions, reload actions | Enforcement works with panel closed; lifecycle, navigation, isolation, device checks pass |
| 4. Filtering expansion | More supported rules, cosmetics, diagnostics, performance tuning | Rule fixtures, page compatibility, resource budgets, failure recovery verified |

Replace the previous 5–6 day estimate with estimates per phase after the prototype and
filtering-engine choice resolve the principal risks.

## Regression and validation plan

Use [the existing test runner and CI](../testing.md). Add deterministic engine/resolver/UI
tests; use instrumentation and local test pages for actual WebView execution/network behavior.

- **Global/site matrix:** each engine's global on/off × site inherit/enable/disable,
  all four effective engine combinations, temporary mode precedence, and global edits
  preserving explicit overrides. Reset one engine without changing the other.
- **Content inheritance:** temporary resource/site, saved resource/site, global fallback;
  per-category allow/block and reset removing active overrides.
- **Independent engines:** script trust cannot bypass ad blocking, AdBlock exceptions
  cannot bypass script denial, and toggling one feature leaves the other effective.
- **Compatibility:** use local player/manifest/segment/iframe fixtures and user-reported
  failing pages. Compare AdBlock on/off with DNS fixed; then compare System Default and
  DoH with policy fixed. Site AdBlock disable must work in both request paths. Ensure
  automatic legitimate navigation is not queued merely because AdBlock is enabled.
- **Identity:** host boundaries, case/IDNs/trailing dots, schemes/ports, sibling subdomains,
  and resource exceptions scoped to their top-level site.
- **Temporary lifetime:** reload, same-site navigation, cross-site navigation/return,
  redirects, Back/Forward, pseudo-tab switches, close/restore, process restart, revoke,
  and background/foreground restoration.
- **Storage/updates:** startup, migration, corrupt files, partial downloads, cancellation,
  last known-good fallback, concurrent reads during snapshot replacement.
- **Request semantics:** main document vs frames, extensionless/unknown types, redirects,
  cache, workers, inline handlers/scripts, document-level JavaScript denial.
- **Privacy/UI:** incognito isolation, stale-page event rejection, event aggregation,
  effective-source labels, no dependency on panel visibility.
- **Device regression:** Links remains functional; Site controls works on Thor and
  single-screen; module switching and foreground restoration do not duplicate observers
  or lose policy. Check foldables separately.

## Decisions to settle before engine implementation

- Choose the filtering implementation and document its supported rule matrix.
- Validate proposed global/content rollout defaults against representative sites.
- Complete the enforcement prototype and record WebView protection boundaries.
- Set resource/update budgets and migration details for existing lists/exemptions.

The global-default/site-override model and engine-first sequence above are the intended
architecture. Remaining implementation choices must not make a Settings redesign or
bottom-screen module work prerequisites for browser-wide enforcement.
