# Browser-engine evaluation for strict script permissions

## Product decision: WebView remains the foundation

Keep Android WebView for the shipping browser. The product priority is a slim, responsive
native browser, preserving the custom Thor dual-screen host, native controls, filtering,
profiles and session behavior. Full NoScript extension parity does not override that goal.

Retain the implemented GeckoView response-policy prototype as isolated, opt-in research.
It is not a migration roadmap or a commitment to shipping extensions. Browser extensions
would not replace our native dual-screen integration or eliminate engine-specific porting
of networking, media, cookies, extraction and session handling.

Continue WebView work on cosmetic selectors/exceptions, compatibility and measured resource
use, while retaining honest whole-page and classified-request NoScript controls. Do not
expand the DoH path into a transparent rewriting proxy to claim stronger execution parity.
Future engine reconsideration requires a separate product decision and comparable device
measurements. The lab's 233.4 MiB minified universal APK includes three ABIs; it is not an
optimized per-device size, and no fair runtime-performance comparison has been completed.

The controlled CSP check passed on Pixel and the current WebView implementation has useful
whole-page and classified-request controls. What is missing is consistent arbitrary-document
policy delivery. Additional CSP string generation will not resolve that API boundary. See
[the delivery investigation](noscript_csp_delivery.md).

| Approach | Fit for the goal | Remaining cost / decision |
| --- | --- | --- |
| Keep current WebView controls | Already implemented and device-tested; preserves current compatibility | Request controls are not selective script execution. Keep as the production baseline. |
| Controlled WebView loader | Can enforce CSP on documents whose complete delivery is owned | A restricted loader could reject unsupported navigation, but POST bodies, redirects/origin fidelity, cookies, frames/cache/workers prevent treating it as a transparent general browser. Do not expand the DoH proxy into this implicitly. |
| GeckoView plus bundled WebExtension | Candidate native response-policy hook while the engine handles navigation/networking | Must prove the relevant APIs in a pinned GeckoView build and validate policy context, cache/workers, performance and all existing integrations. Retained research route; not the production plan. |

Mozilla documents [bundled WebExtensions and native messaging in GeckoView](https://firefox-source-docs.mozilla.org/mobile/android/geckoview/consumer/web-extensions.html).
Firefox's [onHeadersReceived contract](https://developer.mozilla.org/en-US/docs/Mozilla/Add-ons/WebExtensions/API/webRequest/onHeadersReceived)
supports blocking response-header modification, CSP policy intersection, request methods,
frame ancestry and cache metadata. These documented Firefox capabilities motivate the
candidate; they are not evidence that this app has exercised all of them in GeckoView.
The [GeckoView setup guide](https://firefox-source-docs.mozilla.org/mobile/android/geckoview/consumer/geckoview-quick-start.html)
describes embedding, release channels and its process-level runtime lifecycle.

## Prototype boundary

The first standalone prototype is now in
[`experiments/geckoview-policy-lab`](../../experiments/geckoview-policy-lab/README.md).
It pins stable GeckoView 159, has its own Gradle build/application ID, and exercises controlled
CSP/native-transport fixtures. The verified artifact requires compile SDK 37.2, minSdk 26,
and omits 32-bit x86; those changes are isolated from the production app. See its README for
actual test evidence, device instructions and the remaining gates.

Use a separate application ID/module and lab profile, opt-in to build/run. Do not route
normal browsing to it, import browser cookies/history, migrate saved permissions or add
Gecko dependencies to the normal app's runtime as part of the initial experiment.

Before adding the dependency, select a pinned stable artifact from Mozilla's repository
and check its Android SDK/toolchain requirements, ABIs, licensing/notices and availability.
The current app uses minSdk 24, compile/targetSdk 34, Java 17 and four native ABIs. Do not
assume those requirements remain compatible or copy a Nightly version from an example.

That initial artifact check is complete for GeckoView `159.0.20261102144711`: MPL-2.0,
minSdk 26, compile SDK 37.2, and arm64-v8a/armeabi-v7a/x86_64. The independent lab uses
Gradle 9.8.2 / AGP 9.5.0 with Java 17, leaving the production build untouched. Its five JVM
tests and seven real-engine fixtures passed, including a minified-release smoke check.
These results cover the lab's fixed policy and loopback HTTP fixtures; the unproven gates
below still apply. Future artifact upgrades must repeat the compatibility check.

The first lab should prove:

1. A built-in background extension can append an enforcing CSP before document execution,
   retain every publisher policy, and deny inline/events/eval/untrusted scripts while the
   explicitly trusted script runs. Do not enable native messaging from content scripts unless
   a demonstrated integration needs it.
2. Navigation waits for extension installation, API capability checks and policy readiness.
   Missing/failed enforcement must not silently load an allegedly protected document.
3. Native engine handling preserves a real POST body, redirect destination/origin, cookies
   and authentication. Use controlled network fixtures, not a replay proxy.
4. Top-level, nested and cross-origin frames receive the intended origin/tab policy. A
   redirect must resolve the destination policy rather than carry the old site's trust.
5. Cache, Back/Forward, reload, worker/service-worker and private-session cases are tested.
   Label gaps rather than assuming response-header callbacks cover every context.

Only after those gates should the lab receive versioned immutable policy snapshots through
a narrow native-message bridge. Include stable tab/profile identity, revisions, explicit
acknowledgement before navigation, and rejection of stale replies. Existing request-host
Allow entries must not silently become script execution grants.

## Gates for any future migration proposal

Before proposing migration, demonstrate a path for the Rust AdBlock engine and independent
site exceptions, source updates, observed requests, DoH, video/player behavior, fullscreen,
history/session restoration, link extraction and the existing bottom-screen host. The current
MainActivity has direct WebView dependencies, so this is broader than replacing one View.

Measure APK size, cold/private startup, memory with the existing large rule selection,
update responsiveness and engine-update maintenance. Test Pixel and Thor media/login flows,
incognito isolation, foreground/display restoration and secondary-screen module switching.
Do not promise compatibility or a migration date until these results exist.

The remaining Thor UI and DoH compatibility checks for the current CSP/header release can
run alongside the lab evaluation. They do not block read-only research or an isolated lab,
but a successful controlled CSP check alone is not engine-migration acceptance.
