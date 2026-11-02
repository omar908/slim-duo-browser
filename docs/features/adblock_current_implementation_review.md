# Current AdBlock Compatibility Review

## Remediation progress

The findings below describe the audit baseline before the live policy integration.
The working-tree follow-up now addresses:

- Finding 3: navigation queuing has a separate setting and ignores embedded-frame loads;
  search exemptions now match hostname boundaries.
- Finding 4: one site-aware WebView gate precedes native/DoH handling, and the duplicate
  context-free OkHttp blocker is removed.
- Finding 6: the list-size-dependent substring matcher is removed.
- Findings 1–2: the live constrained compiler preserves supported paths/options and allow
  exceptions. Unsupported network exceptions reject a candidate rather than disappear.
- Finding 7: smaller hosts-based defaults apply when no selection exists, saved choices
  migrate, and the bundled baseline can be disabled independently.
- Finding 8: immutable snapshots and atomic original-rule caches per source retain last
  good data on failure. Clear/selection/cancellation races have regression coverage.
- Finding 9 (queue heuristic): video eligibility uses scoped rule decisions rather than
  URL substring guesses. Proxy header behavior is unchanged.
- Site-level AdBlock recovery is available through Settings and the secondary-display
  Site controls module, with saved/temporary scope and an AdBlock-only reset.

Proxy header/redirect issues and full request diagnostics remain unresolved in
the live path. The constrained compiler is deliberately not full ABP/uBlock compatibility:
large sources can be rejected and their reason is shown in Manage Sources. The new
source pipeline still requires real-network/player and startup-performance validation on Thor.
The user has verified saved site-policy persistence and
working per-site AdBlock overrides in the updated release APK on physical AYN Thor;
see [the manual checklist](../testing.md#live-adblock-integration-manual-check).

Code citations in the audit below refer to the original baseline, not necessarily current
line locations after those changes.

## Scope and evidence

This reviews the current `NetworkManager`, WebView interception/navigation, and Settings
paths to inform the [replacement spec](adblock_noscript_webview_spec.md). It does not
change application behavior.

The user reported **video playback breaking with AdBlock enabled and recovering when
AdBlock was disabled**. No exact page, request trace, active source set, or DNS selection
was supplied. The findings below identify concrete code defects and plausible causes;
they do not establish which request broke that particular player.

A standalone JVM probe invoked the actual compiled `NetworkManager` parser and matcher
with synthetic inputs. It confirmed the rule-scope loss, discarded exception, and
list-size-dependent substring behavior described below. Probe files are ignored build
outputs under `app/build/adblock-review`; no live browsing data or network requests were
used. Other findings are source review, not device reproductions.

## Highest-priority findings

### 1. Scoped rules become entire-host blocks — P1

**Code:** [NetworkManager.parseHostsStream](https://github.com/omar908/VBrowser/blob/3b7946d/app/src/main/java/com/squirrelly/slimbrowser/network/NetworkManager.kt#L400), lines 400–415.

The parser removes everything after `$`, then removes paths and ports. It retains only
a hostname, discarding conditions such as resource type, first/third-party scope, and
the page-domain restriction. For example:

```text
Input:  ||cdn.example.com/ads.js$script,domain=publisher.example
Stored: cdn.example.com
```

Requests for that host's legitimate player scripts, manifests, and media segments may
therefore be blocked, including on unrelated sites. The probe confirmed that this input
becomes `cdn.example.com` and `shouldBlock("cdn.example.com")` returns true.

**Required change:** retain supported rule semantics in a proper rule model or skip
unsupported rules. Never approximate a narrowly scoped rule with a broader host block.

### 2. Compatibility exceptions are discarded — P1

**Code:** [NetworkManager.parseHostsStream](https://github.com/omar908/VBrowser/blob/3b7946d/app/src/main/java/com/squirrelly/slimbrowser/network/NetworkManager.kt#L387), lines 387–388.

All `@@` exception rules are skipped. Loading an “Unbreak” source therefore cannot
restore requests through its exception rules. This combines with finding 1: broad
blocks survive while the instructions intended to permit required resources disappear.

The probe supplied the scoped block above together with
`@@||cdn.example.com^$domain=publisher.example`; the host remained blocked.

The [official ABP guide](https://help.adblockplus.org/adblock-plus-help-center/how-to-write-filters)
documents request options and exceptions as part of matching behavior, not metadata
that can safely be dropped.

**Required change:** implement exception precedence within AdBlock. Keep those exceptions
independent from NoScript trust and explain the matched source/rule in diagnostics.

### 3. The AdBlock switch also blocks unrelated navigation — P1

**Code:** [MainActivity.shouldOverrideUrlLoading](https://github.com/omar908/VBrowser/blob/3b7946d/app/src/main/java/com/squirrelly/slimbrowser/ui/MainActivity.kt#L608), especially lines 623–646.

After its search-site/same-host checks and direct-video special case, the navigation
callback queues cross-host navigation whenever AdBlock is enabled and the current
WebView hit-test type is not a link/image-link. This does not require an ad-rule match.
It uses hit-test state rather than the request's gesture information.

A script-driven handoff to another player/login origin can therefore be intercepted
even when no blocked host is involved. Disabling AdBlock disables this navigation gate
as well, making this a strong candidate for the reported on/off playback difference.
An actual affected page is needed to establish whether this path is involved.

**Required change:** separate popup/redirect policy from AdBlock mode, with explicit
navigation context. Cover legitimate cross-origin player/auth flows and unsolicited
popup behavior separately; do not simply remove navigation safeguards.

### 4. DoH adds a second blocker that ignores the first-party exemption — P1

**Code:** [MainActivity interception](https://github.com/omar908/VBrowser/blob/3b7946d/app/src/main/java/com/squirrelly/slimbrowser/ui/MainActivity.kt#L505), lines 505–522;
[OkHttp interceptor and proxy](https://github.com/omar908/VBrowser/blob/3b7946d/app/src/main/java/com/squirrelly/slimbrowser/network/NetworkManager.kt#L450), lines 450–502.

The WebView layer explicitly permits first-party resources, but an enabled non-system
DNS selection sends GET requests through an OkHttp client whose interceptor blocks the
same hostname without any top-level page context or first-party exemption. The OkHttp
interceptor can also block the main document if its host is listed.

Consequently, the same policy can behave differently under System Default and DoH.
Future per-site overrides would also fail if only applied to the WebView layer.

**Required change:** resolve each request's site policy once and carry it into every
filtering path. Establish one consistent AdBlock decision; changing DNS should not
silently change application-level exception behavior.

## Additional confirmed defects and compatibility risks

### 5. Proxied redirects become errors — P1, separate networking defect

**Code:** [OkHttp construction](https://github.com/omar908/VBrowser/blob/3b7946d/app/src/main/java/com/squirrelly/slimbrowser/network/NetworkManager.kt#L486), lines 486–487;
[response conversion](https://github.com/omar908/VBrowser/blob/3b7946d/app/src/main/java/com/squirrelly/slimbrowser/network/NetworkManager.kt#L577), lines 577–595.

OkHttp redirect following is disabled, but `proxyRequest` forwards the resulting 3xx
status into `WebResourceResponse`. Android explicitly disallows 3xx response status
codes there. The constructor exception is caught and converted into a 503 DNS/Proxy
Error. See [Android's response contract](https://developer.android.com/reference/android/webkit/WebResourceResponse#WebResourceResponse(java.lang.String,%20java.lang.String,%20int,%20java.lang.String,%20java.util.Map%3Cjava.lang.String,%20java.lang.String%3E,%20java.io.InputStream)).

This is a concrete problem for qualifying proxied redirect responses, including possible
media/CDN and authentication handoffs. It is **not sufficient by itself to explain an
AdBlock-only on/off difference**, because turning AdBlock off does not disable DoH proxying.

**Required change:** design supported redirect handling without losing policy, cookies,
origin/security semantics, or the user's DNS choice. Add local-server redirect fixtures.

### 6. Small lists use substring matching — P2

**Code:** [NetworkManager.shouldBlock](https://github.com/omar908/VBrowser/blob/3b7946d/app/src/main/java/com/squirrelly/slimbrowser/network/NetworkManager.kt#L430), lines 430–447.

When the list contains fewer than 100 entries, `host.contains(domain)` becomes an
additional blocking rule. A list containing `tracker.example` blocks the unrelated
`nottracker.example.org`. At 100 or more entries, this same request is no longer blocked.
The standalone probe confirmed both outcomes. The bundled list is small enough for
this branch to matter before larger downloaded lists are loaded.

**Required change:** consistent exact/hostname-boundary matching independent of list size.
Test unrelated suffixes, true subdomains, case/IDNs, and transitions across the threshold.

### 7. Defaults combine many sources while updates always restore the baseline — P2

**Code:** [default sources and enablement](https://github.com/omar908/VBrowser/blob/3b7946d/app/src/main/java/com/squirrelly/slimbrowser/network/NetworkManager.kt#L122), lines 122–148 and 185–201;
[update baseline](https://github.com/omar908/VBrowser/blob/3b7946d/app/src/main/java/com/squirrelly/slimbrowser/network/NetworkManager.kt#L270), lines 270–286.

New configurations enable every built-in source, including annoyance, cookie, regional,
and anti-adblock lists, despite the parser supporting only a small subset of their
syntax. Updates also unconditionally merge `assets/hosts.txt`, so disabling downloaded
sources cannot remove baseline entries through source selection alone.

The baseline contains broadly used service hosts such as `graph.facebook.com` and
`connect.facebook.net`. They may serve unwanted tracking or required functionality;
their presence alone does not prove the reported playback failure.

**Required change:** curate supported defaults, make optional categories opt-in, expose
baseline provenance/controls, and add site-level recovery instead of indiscriminate
whole-service exceptions.

### 8. Rule updates are not atomic and lose per-source recovery — P2

**Code:** [shared set](https://github.com/omar908/VBrowser/blob/3b7946d/app/src/main/java/com/squirrelly/slimbrowser/network/NetworkManager.kt#L111);
[download/update](https://github.com/omar908/VBrowser/blob/3b7946d/app/src/main/java/com/squirrelly/slimbrowser/network/NetworkManager.kt#L266), lines 266–320.

Request threads read a mutable `HashSet` while update/clear paths mutate it without
synchronization. Updates publish via `clear()` then `addAll()`, permitting transient
partial rule sets and exposing the small-list substring branch. There is no consistent
snapshot for a page's decisions. Concurrent iteration can also fail.

Downloads rebuild one merged set; individual source failures are swallowed, then the
merged cache and update timestamp are replaced. This can drop an unavailable source
instead of preserving its last known-good rules, losing blocking effectiveness. A failed
source is not independently tracked as stale.

**Required change:** immutable atomically published snapshots and last known-good caches
per source. Test failure/cancellation and concurrent requests during replacement.

### 9. Proxy request metadata and media heuristics need separate fixtures — P2, hypotheses

**Code:** [proxy headers](https://github.com/omar908/VBrowser/blob/3b7946d/app/src/main/java/com/squirrelly/slimbrowser/network/NetworkManager.kt#L529), lines 529–537;
[MainActivity.isAdUrl](https://github.com/omar908/VBrowser/blob/3b7946d/app/src/main/java/com/squirrelly/slimbrowser/ui/MainActivity.kt#L653), lines 653–667.

For headers missing from WebView requests, the proxy synthesizes document/navigation
fetch metadata even for scripts, API calls, and media requests. Server-side checks may
react differently to those requests. This is a compatibility risk requiring request
traces, not a demonstrated cause of the user's playback problem.

Separately, `isAdUrl` uses hostname decisions plus substring heuristics such as `/ad/`
and `adservice` to decide which detected videos enter the queue. That can suppress a
legitimate video from the queue. This helper does **not** by itself block the resource
in `shouldInterceptRequest`; distinguish queue visibility from actual player failure.

**Required change:** test media discovery independently from request blocking and verify
proxy metadata against actual request types. Never fix a false positive by silently
allowing every video request or trusting an entire CDN.

## Diagnostic and implementation priorities

1. Capture an affected page's top-level origin, navigation events, player/manifest/segment
   requests, matched block/source, active lists, and DNS selection. Avoid logging cookies,
   authorization headers, or raw signed media URLs by default.
2. Compare AdBlock on/off with DNS held fixed, then System Default/DoH with policy held
   fixed. Separate navigation-queue events, actual filter blocks, and proxy errors.
3. Fix parser scope/exception handling and duplicate enforcement before adding more lists.
   Prototype supported rule semantics or select a maintained engine.
4. Separate navigation policy, implement independent per-site modes, and preserve policy
   across all request paths. Keep NoScript-only use viable.
5. Add deterministic fixtures for scoped ABP rules/exceptions, shared player CDNs,
   legitimate cross-origin navigation, small-list matching, DoH consistency, redirects,
   and concurrent updates. Run them through the existing CI.

Application fixes and those regression tests are follow-up implementation work; this
review records evidence and a plan rather than changing filtering behavior yet.
