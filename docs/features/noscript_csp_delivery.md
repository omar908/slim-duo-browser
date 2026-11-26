# Selective script execution: CSP delivery investigation

The [document-start CSP experiment](document_start_csp_experiment.md) passed all seven controlled cases on Pixel. Its offline diagnostic is separate from the response-header check below. The [opt-in main-browser prototype](main_browser_csp_prototype.md) now exposes experimental restriction levels, pending live Thor/Pixel validation. Neither diagnostic unlocks general strict browsing.

The [request/host controls](noscript_host_permissions.md) were confirmed working on Pixel.
This follow-up builds a bounded strict-policy compiler, an explicit delivery capability gate,
more WebView fixtures, and a device-runnable offline check. Strict execution permissions are
still unavailable for arbitrary browsing pages. Existing saved policies keep their current
request-level meaning; no migration silently enables page scripts.

## Implemented

`StrictScriptPolicy.propose` produces a research plan for a NoScript-enabled HTTP(S) origin
whose effective page SCRIPT baseline is Block. It resolves saved/temporary exact-host SCRIPT
Allow entries using the existing precedence. Temporary site category restrictions can remove
saved host allowances; other tabs/sites do not inherit temporary trust. The plan does not
automatically trust self, sibling subdomains or CDNs.

The CSP permits only explicit DNS hosts over HTTP/HTTPS and any port (matching the existing
resource-host model), with no wildcard subdomains, inline/event-handler permission or eval
permission. It explicitly denies workers and objects and restricts base URLs. Host sources
are validated canonical DNS names, sorted deterministically, limited to 256 hosts and a 32 KiB
header budget. Unsupported IP literals, permissive script baselines and over-budget plans
are unavailable rather than silently truncated or widened. BrowserNoScriptPolicy does not
consume this plan to enable live page scripts.

`CspDelivery.check` accepts only a declared controlled GET document with a successful terminal
response, identical original/final URL, no observed redirect chain and no worker/cache delivery.
Native WebView and the existing DoH proxy are explicitly unavailable as general strict-policy
delivery paths. This checks fixture metadata; it is not proof of end-to-end delivery by itself.

Settings → **Check selective script support** runs `CspScriptProbe` in a separate synthetic
WebView. Every request receives a local response, including unexpected targets. It uses fixed
`.invalid` hosts, not browsing URLs, cookies, saved permissions or page content. It changes no
policy or history, starts no source update and persists no result. The probe has a ten-second
deadline, cancels on dismissal/destruction and releases its WebView. It is available with
NoScript off and in private Settings. A pass means controlled-response CSP works on that
installed WebView; it does not unlock strict browsing or certify cache/worker/frame coverage.

The probe checks the trusted external script, an inline execution marker, an event handler
and an untrusted external script. The trusted script cannot mask earlier inline execution
by simply overwriting the title. Separate instrumentation fixtures also apply policy to a
same-origin child response, attempt a worker, preserve publisher denials, and distinguish
report-only policy from enforcement. No worker fetch was observed in those controlled tests;
existing service workers and arbitrary cached contexts remain unproven.

## Live DoH header correction

The existing proxy joined repeated CSP fields with semicolons. That makes separate policies
look like duplicate directives inside one policy and can weaken their intended intersection.
`WebResponseHeaders.combine` now combines CSP and CSP-Report-Only with commas, preserving
independent policy boundaries and case-insensitive header identity. A research app policy is
appended through the same helper, never substituted for publisher policy. Report-only fields
remain report-only. Cookie synchronization and the existing handling of other repeated
headers are preserved; this is not a general cookie/proxy redesign.

The WebView fixtures verify that a publisher `script-src 'none'` still wins over a separate
trusted-host allowance, including differently cased headers. See the
[CSP multiple-policy contract](https://www.w3.org/TR/CSP3/#multiple-policies).

## Why arbitrary-page strict mode is still gated

- The native WebView path supplies no response-header mutation hook in this integration.
- [WebResourceRequest](https://developer.android.com/reference/android/webkit/WebResourceRequest)
  provides URL/method/headers and navigation flags, but not request bodies. Recreating POST
  requests would lose information.
- [WebResourceResponse](https://developer.android.com/reference/android/webkit/WebResourceResponse)
  cannot synthesize normal 3xx redirects. Following redirects in another client and returning
  final HTML under the initial document URL is not an equivalent origin/history/cookie model.
- Cached documents, every frame and previously registered worker contexts need consistent
  policy delivery before strict execution claims. A passing isolated CSP probe does not supply it.

The existing proxy remains GET-only and DNS-selected; it is not promoted into a universal
strict loader. Do not enable stronger trust only for DoH users, temporarily enable scripts
to inject a meta policy, rewrite arbitrary HTML or switch the app to a new full proxy merely
to make a strict-mode toggle appear functional.

The next architecture decision is a supported response/extension policy integration in a
browser engine versus a deliberately scoped controlled loader with explicit unsupported
navigation behavior. Either requires cookie/auth, POST, redirects, cache, frame and worker
fixtures and compatibility review before replacing the working browsing path. Cosmetics
remains an independent later filtering phase; this investigation does not implement it.

## Device gate

1. On Pixel and Thor open Settings → **Check selective script support**. Record pass/failure;
   dismiss, reopen and repeat in private Settings. Existing browsing/policies must remain intact.
2. With DoH selected, check the previously affected video/login pages.
   Publisher CSP is now preserved more faithfully, so a page may expose an existing publisher
   restriction previously lost in conversion. Compare System Default without changing policy.
3. Confirm whole-page NoScript, classified host permissions and AdBlock remain independent.
   On Thor verify Settings/dialog placement and foreground/display restoration.

The synthetic probe and publisher-policy fixtures run with:

```sh
adb shell am instrument -w -e class com.squirrelly.slimbrowser.privacy.CspScriptHostPrototypeTest,com.squirrelly.slimbrowser.privacy.CspScriptProbeInstrumentedTest com.squirrelly.slimbrowser.test/androidx.test.runner.AndroidJUnitRunner
```

Run alongside the existing WebViewPolicyPrototypeTest and NoScriptNavigationInstrumentedTest
for the broader regression set. These cases do not establish support for arbitrary server
redirects, form submissions or existing service-worker execution.

Local validation passed 361 JVM tests, all twelve WebView regressions on the API 33 emulator,
and debug/device-test/minified release builds. The release Settings check passed twice with
dismiss/reopen and return to browsing; its result and scrollable layout were visually checked.
An initial headless emulator graphics failure also blacked out the Android launcher; software
rendering corrected that test-environment issue. The user confirmed the diagnostic passes on
Pixel, reporting trusted external script execution with inline, event-handler and untrusted-host
scripts denied. Thor-specific validation and the DoH video/login compatibility smoke check
remain follow-ups; this does not validate strict execution permissions on ordinary websites.
