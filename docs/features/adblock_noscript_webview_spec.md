# AdBlock & NoScript — Built-in Filtering and Site Policies

The [opt-in main-browser CSP prototype](main_browser_csp_prototype.md) adds experimental per-origin restriction levels, Custom selected script hosts with independent inline/own-origin controls, recorded request feedback, and reset, with navigation/frame regressions. Live validation of the new Custom controls is pending; Browse and existing NoScript permissions remain unchanged.

> **Status:** The maintained AdBlock engine, source compatibility fixes, memory recovery,
> startup caching and release session restoration are implemented. The user confirmed the
> latest startup and session fixes on AYN Thor and Pixel; AdBlock/source updates were also
> validated in the preceding device iterations. Queue On/Off is not an established filtering defect.
> Whole-page NoScript was verified by the user on Pixel. The current follow-up adds content
> defaults, classified-request host/type permissions and observed resource hosts, with explicit
> request-versus-execution limits, also confirmed working by the user on Pixel. NoScript
> remains off by default. See the current rollout below.
> Cosmetic filtering is an unscheduled candidate. Deeper selective-script/worker isolation
> is deferred; GeckoView evaluation is paused. See the [product backlog](../prioritized_backlog.md).
> The [CSP delivery follow-up](noscript_csp_delivery.md) adds a strict-policy research compiler,
> explicit delivery gates, a DoH CSP-header preservation fix and a device-runnable offline check.
> It does not enable strict host execution permissions on arbitrary pages.
> **Purpose:** Revamp built-in ad/tracker filtering and add NoScript-style content
> permissions, with global defaults and site-level overrides.

## Current product direction and cross-cutting requirements

The [purpose and principles](../purpose_and_principles.md) guide this work. The
[prioritized product backlog](../prioritized_backlog.md) governs the next steps: everyday
browsing UX, unexpected redirects/popups, second-screen refinement, then site recovery and
control clarity. The existing WebView app is the improved, working baseline.

Reliability and performance apply to every implementation step and acceptance gate. Preserve
filtering correctness, site compatibility, responsive browsing, session behavior and incognito
isolation throughout. Validate specific risks and demonstrated regressions with appropriate
tests and device checks; these requirements are not a separate final optimization phase.

Retain current whole-page JavaScript and classified-request controls with their documented
limits. Deeper NoScript execution enforcement is deferred, not a prerequisite for UX work or
redirect fixes. Cosmetic filtering remains a candidate subject to benefit and effort review;
scriptlets are not an automatic follow-up commitment. GeckoView research is paused, with its
isolated lab and findings retained on `codex/geckoview-policy-lab`. WebView remains the
production foundation. Resume engine evaluation only through explicit reconsideration after
the active work is addressed.

The historical phases and investigation entries below retain technical context. Unfinished
capabilities in those plans do not override the current backlog or imply scheduled work.

## Implementation progress

The [reusable Settings module](reusable_settings_module.md) now hosts browser-wide Settings
and Current site controls on the secondary display or a manually opened single-screen sheet.
Normal Settings navigation no longer opens a separate Activity; compatibility Activities
share the same content. The user validated the migration on Thor and Pixel. Follow-up fixes
for Pixel sheet scrolling and Links reopening pass emulator checks and await Pixel confirmation.
Settings segmentation and theme consistency were user-validated on Thor/Pixel. A persistent
reload notice, preserving the exit reload/cancel fallback, is the next device gate; see the
Settings module document. Friendly presets remain later work.

### Current rollout and remaining work

The implementation has followed the engine-first sequence rather than completing each phase
as one indivisible release:

| Phase | Implemented | Remaining |
| --- | --- | --- |
| 1. Contract/prototype | Immutable policy model, precedence, durable encoding, independent engines; real-WebView inline/external prototype executed | Deeper execution-enforcement research deferred; retain documented boundaries |
| 2. Core/Settings | Maintained network engine, independent modes, source updates/recovery; NoScript page scripts, content defaults and classified-request permissions | Stronger selective execution deferred; maintain current supported behavior |
| 3. Site controls | Shared Thor module/Settings sheet, saved/temporary choices, separate resets, confirmed reload, bounded observed hosts and exact-host/type editing; Pixel verified | Thor-specific panel/display validation |
| 4. Filtering expansion | Broader exception-aware engine, source compatibility, bounded diagnostics, memory recovery, compiled startup cache | Cosmetics are a candidate; scriptlets unscheduled; reliability/performance apply across all work |

The [NoScript host permissions and observations](noscript_host_permissions.md) follow-up was
confirmed working on Pixel. Thor-specific panel/display validation remains open.
The [CSP support check and DoH compatibility checklist](noscript_csp_delivery.md#device-gate)
retains its validation instructions; Pixel passed the controlled CSP check. Outstanding
compatibility checks remain relevant to changes touching those paths.
The earlier [whole-page script slice](noscript_script_control.md) passed its emulator cases,
minified release UI check and the user's Pixel check. The follow-up keeps that strong page
switch while adding explicitly labelled request controls. A CSP research fixture demonstrates
selective scripts in controlled responses; it is not a production arbitrary-page solution.
It uses WebView's whole-page JavaScript setting; it is not extension-equivalent per-frame
or per-host script isolation. Frame/font/media/host controls apply to classified intercepted
requests only; unknown requests are allowed by NoScript. AdBlock remains independent.
Stronger script-policy delivery is deferred; cosmetics are not an automatic next phase.

The investigation entries below retain historical evidence and superseded device gates;
the status and rollout table above describe the current implementation.

### Maintained network engine

The [engine decision](filter_engine_decision.md) compares expanding the custom parser with
Brave, Ghostery, AdGuard and Adblock Plus integrations. **Brave adblock-rust 0.13.5** is selected
and compiled from locked sources through a small local JNI bridge. The live compiler is
`MaintainedFilterRules`; `DomainFilterRules` remains the exact HOSTS matcher and constrained
reference implementation. Rules now support broader wildcard/path/regex semantics, cross-list
exceptions, important rules, badfilter and explicit document allowances through upstream code.

Same-site subresources can use enabled ABP rules, while broad HOSTS rules retain their own
first-party exemption. Site Off and explicit policy exceptions precede both matchers. Unknown
types/methods remain conservative. Non-installed channels are skipped together with their
corresponding exceptions; unsupported resource exceptions/directives still reject a candidate
and retain last-good data. Queue behavior, cosmetics, scriptlets and NoScript are unchanged.

Existing source choices are preserved. To test this upgrade, enable **EasyList** in regular
Settings → Manage Custom Rules and Force Update. New configurations include EasyList with the
three earlier HOSTS defaults. The decision doc records the four-ABI build, distribution notices,
prototype results and next device gate. No claim is made that all visible ads will disappear.

### Current device investigation

The next pair of supplied request traces had the same 10,127 rules: bundled 24,
Peter Lowe 3,563, AdAway 6,540 (two skipped lines). The complete queue-Off upload
retained 200 entries: 176 FIRST_PARTY with shadow ruleBlocked=false, 22 NO_MATCH,
and two FILTER_RULE matches for the bundled analytics rule. The queue-On upload
was truncated after 154 complete entries, despite its header reporting 200:
131 FIRST_PARTY with shadow ruleBlocked=false, 22 NO_MATCH, and one match for the
same analytics rule. Neither retained portion contained navigation events. The
captures had already dropped their earliest 64/66 events before export.

The shadow checks narrow the diagnosis: removing the first-party exemption would
not block those retained first-party requests with the current rules. Missing rule
coverage remains a concrete limitation; the trace does not establish which unmatched
request produced an ad, nor show inline content or cosmetic-selector coverage. There
is no retained evidence of the queue changing a request's filter decision. Repeated
first-party traffic can evict more useful startup/navigation events from the ring;
future trace refinement should aggregate repetition or reserve navigation/block events.
The truncated queue-On upload cannot support whole-capture count comparisons. Do not
add blanket host blocks or broaden first-party enforcement based on these captures.

The subsequent controlled Thor comparison used 10,127 loaded rules and global AdBlock On
in both runs. Queue Off: observed 216, blocked 2, no match 57, first-party bypass 157.
Queue On: observed 296, blocked 2, no match 58, first-party bypass 236. Both runs reported
zero disabled-policy, site-exception or unsupported-URL decisions; ads were visible in both.
The supplied On value of 69 rules evaluated is inconsistent with blocked + no match = 60;
the Settings implementation computes that sum from one captured counter map. The other On
counts sum to 296. Do not infer an additional nine evaluations from this discrepancy.

These observations do not show the queue disabling AdBlock. They show identical matched
block counts with most observations bypassing rules through the preserved first-party
exemption. That exemption includes main documents and same-host/subdomain resources; its
counts are not counts of ads. Remaining evaluated requests overwhelmingly did not match.
The constrained engine also lacks cosmetics/scriptlets and does not provide full ABP source
compatibility. Rule count alone does not establish coverage of the site's actual ad requests.
Without identifying those requests, neither the exemption nor missing rules is established
as the cause of a specific visible ad. Resource counters do not describe queue callbacks or
every popup/redirect. The next investigation should capture bounded, ephemeral request-host,
type, decision and source diagnostics, omitting queries/headers, before changing enforcement.

Incognito Force Update was disabled to avoid competing cache writers. It is now routed through
the coordinated updater described below; actual cross-process behavior awaits Thor validation.

### Bounded tracing and coordinated updates

Settings → **Request trace** starts an opt-in capture for that profile. `RequestTrace` retains
the newest 200 entries, reports dropped entries, and expires the capture after ten minutes
(expiry is enforced on reads/records). Start replaces the previous capture; Stop pauses it;
Clear erases it. Process death erases it, and ending a private session explicitly clears it.
No trace is saved to disk or sent over IPC/network. Copy is a user action that exports the
displayed text to the clipboard; copied text may outlive the private session.

Entries contain page/resource **hosts only**, resource type, resource decision or navigation
action, and matched-source label/line. Paths, queries, fragments, credentials, headers and raw
rule IDs are never retained. Source labels contain the list host plus a short stable hash of
its ID, distinguishing lists without exporting source paths/tokens. Hosts are length-bounded.
Resources skipped by the first-party exemption get an opt-in **shadow rule evaluation**;
navigation proposals also get shadow evaluations labelled allowed/queued/video action. Shadow
matches never change enforcement and must not be read as actual blocked requests. NO_MATCH
resource decisions can also include supported allow exceptions; source/line identifies these.
Trace headers include active counts and sanitized source status/skip counts.

`FilterUpdateClient` binds regular and private Settings to the non-exported, default-process
`FilterUpdateService`. Only the regular process downloads and writes shared source caches;
direct private-process writer calls remain rejected. Automatic and manual updates use the
same synchronized NetworkManager job. Concurrent callers join it, receive progress/completion,
and can cancel that shared job. Observers detach on Activity destruction/binder death; late
replies are ignored. Completion also handles cancellation before the coroutine body starts.
The binding keeps the owner process important while Settings is open; updates are not a
scheduled/background-work guarantee after callers close or the app is killed.

Private completion/status replies include the writer's selected source IDs and per-source
reports. The private process reloads validated disk records into its own immutable snapshot,
without writing source preferences or private/site policy. Writer failure diagnostics survive
the reload when cached timestamps match; local corrupt-cache diagnostics take precedence.
Regular Settings already shares the writer's memory and does not reload stale IPC metadata.
Source selection/clear/automatic-update controls remain regular-only. Loaded pages require
reload to use newly fetched resources. JVM Messenger tests simulate caller boundaries; actual
Binder process death, lifecycle behavior and real network updates require the next Thor check.

The user clarified that the queue-setting issue affects in-page ads and popups/redirects
on `https://anikototv.to` and other sites. The subsequent uncommitted navigation-filter
experiment passed synthetic regressions but did not restore device blocking: the user
reported ads appearing with either queue setting, despite AdBlock showing On and no
source errors. That experiment is reverted to the committed `0ddbdcc` filtering behavior,
whose queue-disabled behavior the user had found stable. This is a baseline restoration,
not a claim that the underlying queue/device issue is fixed.

`AdBlockDiagnostics` adds passive, thread-safe counts to each regular/private profile.
Settings displays actual resource observations, blocked/filter-evaluated requests, no-match,
disabled-policy, site-exception, first-party and unsupported-URL decisions. Counters contain
no URLs/headers, are not persisted, and last only for the profile's process session. They
do not change a filter decision, source selection, policy or navigation. Counts are cumulative,
not a per-page inventory, and do not establish whether a blocked request was an advertisement.
Use these together with Rules Loaded and source reports to diagnose the next Thor reproduction
before changing enforcement again. No cause for the full device symptom is yet established.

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
`MaintainedFilterRules` with the full URL, top-level page and conservative resource classification.
The first-party compatibility exemption is retained for HOSTS/main documents; scoped ABP rules
can evaluate same-site subresources. Unknown resource types remain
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
disableable. With no saved selection, defaults are bundled hosts, Peter Lowe, AdAway and EasyList;
annoyance, regional and ABP lists remain available as opt-ins. Private processes read cached
sources and request updates through the regular-process service; they cannot directly write,
clear or change shared configuration. Opening private Settings or completing its Force Update
reloads the writer's selected cached sources. Changes made elsewhere are not continuously
broadcast to closed Settings/private browsing; reopen Settings to synchronize the snapshot.

Manage Sources shows per-source state, supported/skipped counts and failure/fallback details.
The downloader accepts HTTPS, requires HTTP success, rejects HTML/empty or unusable lists,
decodes strict UTF-8 and caps downloads at 12 MiB per source. Limits are 40 active sources,
400,000 lines/source, 65,536 characters/line, 64 MiB combined source text and a
1,000,000-supported-rule active budget (raw line count if validation metadata is unavailable).
Attempts have a 30-second call timeout and daily automatic retry backoff. Startup restores a
verified compiled snapshot keyed to raw content and engine/app version, falling back to
validation and compilation on a miss. Initialization and source-selection changes run off
the UI thread; the first navigation waits for filtering, with staged loading feedback.
See [startup performance](filter_startup_performance.md) for cache safety and measurements.
Large-list startup time, memory use and real player compatibility require device validation.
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

**NoScript whole-page script control is implemented in the current slice**, off by default.
Global and origin/tab modes apply before app loads, reloads, history transitions and allowed
main-frame navigation; page-start callbacks re-resolve the destination. Site controls reuses
the existing panel/sheet and keeps independent Apply/Reset actions. Content defaults and
exact-host/type permissions now gate classified requests, while per-host script execution
isolation remains pending. See the rollout documents for evidence and limits.

The JVM suite includes the real host JNI library and covers policy/filter and live integration cases, source failure recovery,
durable cache reconstruction, selection migration and clear/cancellation races.
`WebViewPolicyPrototypeTest` adds three instrumentation cases for whole-document script
denial and external-request blocking versus inline execution. The instrumentation APK
compiles, and all three cases now pass on the API 33 emulator. This establishes only the
tested inline/external behavior. Broader phase-1 claims remain gated by the additional
navigation fixtures and device evidence. See [testing instructions](../testing.md#privacy-policy-and-enforcement-prototype).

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

### Constrained reference compiler support matrix (historical phase-1 scope)

This table describes the retained reference compiler. The live ABP adapter now follows the
[maintained engine contract](filter_engine_decision.md#adapter-contract).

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

The Reddit cosmetic-filtering experiment was unsuccessful on the reported Thor prompt and was discarded. The [main-browser document-start CSP experiment](document_start_csp_experiment.md) evaluates granular execution enforcement as a separate research path, without changing live permissions or lower-screen Browse.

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

### November 2026 compatibility and responsiveness follow-up

The [engine decision](filter_engine_decision.md#subscription-compatibility-follow-up-november-2026)
records repaired publisher subscriptions, strict conditional preprocessing, page-level network
exceptions, explicitly reported conservative exception scopes, and retired broken URL entries.
Raw content fingerprints and compiled payload integrity are checked before restoration;
cache misses require raw validation. Validation avoids constructing throwaway matching
engines; unchanged content and snapshots are reused. Startup, source toggles and incognito
snapshot reloads compile off the UI thread. The first page waits for validated filtering.
Regular selected-tab restoration now covers process death with a saved Activity Bundle and
ignores teardown callbacks; incognito remains ephemeral. Thor validation of update success,
startup/toggle responsiveness, navigation restoration and playback remains required.

The Android heap follow-up removes combined JNI source JSON, materialized Java line lists and
the per-host full rule graph. Streaming cache I/O and a compact exact HOSTS index reduce peak
Java allocations. Startup/update memory failures now expose recovery controls and retain prior
rules where available. See the engine decision's Android heap section and device regression
instructions; desktop list compatibility alone does not establish device memory safety.
