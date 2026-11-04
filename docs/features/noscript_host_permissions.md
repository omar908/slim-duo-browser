# NoScript content controls and observed resource hosts

The [CSP delivery follow-up](noscript_csp_delivery.md) now records the strict-policy compiler,
delivery limitations, publisher-policy header fix and offline device check. The request
controls below retain their established behavior and remain distinct from execution trust.

This follows the [whole-page script slice](noscript_script_control.md), which the user tested
on Pixel and confirmed disables JavaScript. The current slice adds independent global content
defaults, saved/temporary site and exact-host/type overrides, and a current-navigation resource
inventory. It does not claim extension-equivalent selective script execution.

## Controls and precedence

Settings → **NoScript content defaults** configures scripts, frames, fonts and media when the
NoScript global default is enabled. NoScript remains off on migration; its initial content
defaults remain SCRIPT Block and other categories Allow. Existing explicit choices are retained.

Site controls (Thor module or Settings sheet) adds **Content permissions…** and
**Saved / temporary host permissions…**. Each editor offers inherit/remove, Allow or Block,
saved or only in this tab, with confirmation before publishing/reloading. The latter list
allows removing host overrides even after a reload clears the observed inventory. Enable
NoScript for the site before editing content permissions. Nothing automatically trusts the
page host or its CDNs. Resource-host matching is exact and remains scoped to the page origin.

The existing resolver defines the order: temporary host/type, temporary site category, saved
host/type, saved site category, global category. Inherit removes the selected override at the
selected saved/temporary scope. A temporary site category intentionally supersedes saved host
exceptions. Reset NoScript clears its overrides without changing AdBlock.

Page scripting resolves SCRIPT without a resource hostname and applies the whole-WebView
setting. A host Allow cannot turn on page scripts. When page scripting is allowed, classified
external script requests can be blocked individually, while inline scripts/event handlers
remain allowed. This is a request filter, not a script execution allowlist. A strict
default-deny-script/allow-trusted-host-only workflow is not implemented by these controls.

## Request gate and observation

Both engines read one immutable policy snapshot per request, before native networking or the
existing DoH proxy. AdBlock and NoScript are evaluated independently; either can deny. A
NoScript Allow does not bypass a matching AdBlock rule. Main documents are not treated as
frames. Unknown content remains allowed by NoScript; it still goes through AdBlock/networking.
Media denied by the gate is not automatically added to the detected video queue.

The classifier preserves its existing destination/header/extension behavior and now reports
the evidence. Resource rows identify explicit destination hints, URL-extension inference or
UNKNOWN, rather than asserting that every request's true type is known. Frame controls only
cover recognized frame requests; HTML Accept alone is not evidence of a frame. Blob/data
media, inline resources, cached/worker execution and later redirect targets are not covered.

`ObservedResources` retains at most 128 host/type/evidence aggregate rows for the current
tab/navigation (64 initially rendered, blocked rows first, with Show all for the remainder). It counts observations, AdBlock
denials, NoScript denials, overlapping denials, and omitted observations. Last-decision
details include policy source and sanitized filter-source/line information. Counts do not
describe page execution or prove an allowed resource loaded successfully.

Only exact hosts, canonical page origin, tab/navigation identity, enums and aggregate counts
are retained. No paths, credentials, queries, fragments, request headers or raw rules are
stored, persisted, copied automatically or sent over IPC. Bounded opt-in Request trace now
includes the independent NoScript decision too. The current inventory requires no trace
capture and is separate from its ring buffer.

All mutation is synchronized. Request callbacks schedule a coalesced UI publication at most
once per 500 ms; they never access Views. New navigation/reload/tab context clears the inventory.
Process-wide unique navigation IDs reject late old-Activity requests, and an observed-row
editor rejects confirmation after its navigation is replaced. Settings displays observations
only for the matching current origin/tab; saved unrelated sites have none. View observers and
dialogs are released on closure; private-session exit clears both pending publications and
inventory. NoScript enforcement works with all panels closed.

## Selective script execution investigation

| Approach | Evidence / limitation | Decision |
| --- | --- | --- |
| Whole-WebView JavaScript setting | Already tested on Pixel; denies page and frame JavaScript together | Keep as the strong whole-page option |
| Request interception + exact host/type permissions | Production gate; can deny intercepted script requests, but not inline code, blob URLs or later redirect destinations | Ship with request-level labels and unknown-type reporting |
| Document-start JavaScript / runtime hooks | AndroidX runs before page JS where supported, but the DOM may not exist; this is an injection API, not an execution policy API | Do not use DOM patching or late meta injection as a security guarantee |
| CSP on a controlled document response | Real WebView research fixture verifies trusted external host runs while inline/event/other-host script does not | Promising enforcement primitive; research only until response delivery is consistent |

Android's documented interception and document-start contracts support these boundaries:
[WebViewClient](https://developer.android.com/reference/android/webkit/WebViewClient#shouldInterceptRequest(android.webkit.WebView,%20android.webkit.WebResourceRequest)),
[WebViewCompat](https://developer.android.com/reference/androidx/webkit/WebViewCompat#addDocumentStartJavaScript(android.webkit.WebView,%20java.lang.String,%20java.util.Set%3Cjava.lang.String%3E)).
[CSP delivery](https://www.w3.org/TR/CSP3/#policy-delivery) describes response-header and meta policies.

`CspScriptHostPrototypeTest` returns local HTTPS fixture responses with an enforcing CSP
header. With JavaScript enabled, the trusted external script executes; inline/event scripts
and the other external host do not. This proves the primitive for that controlled response,
not delivery on arbitrary browsing pages or protection of their frames/workers.

There is no general native-response-header mutation point in the current WebView integration.
The DoH proxy can return headers, but enabling stronger permissions only with a particular DNS
mode would be inconsistent. A production CSP rollout needs a separate design/prototype for
all relevant document/frame responses, server redirects, cache/service-worker paths, POST
bodies, cookies/authentication, response streaming/charset, existing CSP preservation and
policy migration. Do not create a full proxy or rewrite HTML merely to claim NoScript parity.
An alternative engine/runtime would likewise be a separate architecture decision.

## Next device validation

1. With NoScript Off, verify the previous browsing/AdBlock/Links/startup behavior on both
   devices. Confirm global and saved site settings still survive full restart.
2. Enable NoScript and use content defaults/site permissions to change media or fonts.
   Check the observed evidence and denial counts; compare with Allow after reload. An
   UNKNOWN request is expected to remain allowed by NoScript, not to become a guessed frame.
3. Tap a controlled host row and try Block/Allow/inherit, saved and temporary. Test another
   site/subdomain, Back/Forward, tab close, reload and process restart. Use the saved-host
   list to remove an override after it disappears from observations.
4. Allow page scripting and block a classified external script host. Inline scripts should
   remain active. Block page scripting again: host Allow must not enable page scripts.
5. Compare independent AdBlock/NoScript denials. Allowing one layer must not bypass the other.
   Repeat with queue On/Off and System Default/DoH; test video/login compatibility.
6. On Thor switch modules, background/return and reconnect displays. On Pixel exercise the
   Settings sheet. Check that lists stay responsive and stale confirmations do nothing.
7. Repeat in incognito. End the session: inventory/temporary choices disappear and regular
   saved defaults/host permissions remain unchanged.

Device fixtures are in `NoScriptNavigationInstrumentedTest` and `CspScriptHostPrototypeTest`;
the original prototype remains in `WebViewPolicyPrototypeTest`. These use synthetic responses
and do not establish exhaustive cache/worker/server-redirect behavior. Use a test profile:
the production Activity fixture can leave ordinary history entries although saved tab/policy
choices are restored afterward. Device tests remain separate from JVM CI.

Local verification: 352 JVM regressions passed, all eight WebView cases passed on the API 33
emulator, and debug/device-test/minified release APKs built. Coverage includes content/host
precedence and persistence, private isolation, independent dual denials, bounded concurrent
aggregation, sensitive-data exclusion, stale-navigation rejection, dialog confirmation,
observer cleanup and the CSP research boundary. A minified release UI smoke check applied
a temporary media Block with reload, displayed the observed inventory, removed the override
through Inherit and restored the original NoScript Off default. The user confirmed this
slice works on Pixel. Thor-specific panel/display validation remains open.
