# Document-start CSP experiment

This is main-browser policy research following the unsuccessful Reddit cosmetic-filtering experiment. The cosmetic code was discarded and the stale branch deleted. Browse has no integration with this experiment. NoScript's live whole-page/request permissions and the strict-delivery gate remain unchanged.

## Delivery being evaluated

The Chromium branch of NoScript combines declarative request rules with document-side CSP enforcement; it does not rely entirely on response-header mutation. Its [DNR implementation](https://github.com/hackademix/noscript/blob/main/src/bg/DNRPolicy.js) and [document CSP helper](https://github.com/hackademix/nscl/blob/main/content/DocumentCSP.js) motivated this investigation. This implementation is original application code and does not import an extension or library.

`DocumentStartCsp` registers precomputed, exact-origin policy data using AndroidX `addDocumentStartJavaScript` before navigation. Its synchronous script creates missing HTML/head nodes as needed, inserts an enforcing CSP meta element, and removes the temporary nodes. There is no asynchronous policy fetch, mutation-observer enforcement, native JavaScript bridge, late injection fallback or response proxy. Removing the meta element does not remove an already applied document policy; dynamic-inline and eval fixtures test that persistence.

Only HTML documents at explicitly registered origins receive a policy. Child documents at those origins are included; other origins are not silently trusted or claimed as protected. Existing publisher CSP remains in force. The compiler rejects unavailable plans, empty maps, more than 64 origins, individual policies over 32 KiB and generated scripts over 256 KiB. Closing registration removes its script handler.

The experiment requires document-start support. An unsupported provider reports UNAVAILABLE and does not substitute a later callback. Only the synthetic diagnostic WebView has JavaScript explicitly enabled; no browsing WebView or saved policy is changed.

## Device-runnable diagnostic

Settings → Diagnostics → **Check document-start CSP** is available in debug and release builds, including private Settings. This is separate from the older **Check selective script support** response-header probe.

The new probe runs in an isolated WebView, using fixed `.invalid` fixture hosts. Every intercepted request receives a local response, including unexpected URLs. Documents carry no app response-CSP header. The two publisher-policy cases supply only the publisher's denial/report-only header. There are no account requests, policy writes, storage grants or app-history entries.

The matrix contains:

| Case | Required outcome |
| --- | --- |
| Unrestricted control | Earliest inline script, event handler, trusted/untrusted external scripts, dynamic inline script, eval and blob worker all run. |
| Document-start restriction | Trusted external script runs; each restricted execution marker remains absent; blob worker creation is denied; document content remains. |
| Repeated navigation | Restriction remains effective on another controlled document. |
| Same-/cross-origin child documents | Both explicitly registered child origins receive their own restriction and retain readable content. |
| Publisher denial | App allowance cannot weaken publisher `script-src 'none'`. |
| Report-only | Publisher report-only policy is not converted into an enforced denial. |
| Registration removal | A subsequent unrestricted document can execute again. |

The probe has a 30-second deadline, ignores stale evaluation callbacks and closes its WebView when dismissed or disposed. Its result is selectable and includes provider name/version. Cancellation is covered by instrumentation. Diagnostic markers describe fixed fixture code; they are not a trusted report from arbitrary websites.

## Execution is different from download prevention

Initial emulator testing on `com.google.android.webview 156.0.8078.47` blocked the earliest inline script, event handlers, untrusted external execution, dynamic inline execution, eval and a blob worker while allowing the trusted source. It also observed an untrusted script fetch whose code did not execute. AndroidX promises injection before page JavaScript, not necessarily before speculative loading.

Consequently, an observed fetch is a NOTE in this execution diagnostic, not a failure or a claim that network blocking occurred. The fixture returns the actual untrusted script payload even when requested, so an empty/blocking response cannot mask an execution-policy failure. Request filtering remains a separate layer for performance and network control.

## Boundaries and next gate

A pass establishes controlled HTML execution behavior on that provider. It does not certify arbitrary browsing, HTTP redirects, POST/auth flows, existing service workers, back/forward-cache restoration, opaque/about/srcdoc documents or all worker/frame variants. The worker control uses an offline blob worker; it does not certify interception of worker network traffic. The fixture uses no-store responses and a no-cache WebView. General strict browsing remains gated in `CspDelivery`.

This mechanism could support capability presets and contextual permissions without site-specific overlay selectors. It cannot distinguish an unwanted app prompt from useful features inside the same permitted script bundle. Actual Reddit compatibility and the design of aggression levels are subsequent work.

## Thor/Pixel validation

Local verification: 279 selected privacy, Settings and Site controls JVM tests passed; seven emulator instrumentation tests passed, covering the seven-case matrix, cancellation and existing header-based CSP regressions. Debug, Android test and release APK builds succeeded. The repeated-navigation cases retain the same registration until the unrestricted removal control.

1. Build/install the usual signed release. Open Settings → Diagnostics → **Check document-start CSP**.
2. Expect seven PASS cases and a final **Document-start CSP passed all 7 controlled cases** result. Notes about untrusted fetches are distinct from execution failures.
3. Copy the report, including the WebView provider version, or report FAIL/TIMEOUT/UNAVAILABLE verbatim. Check the rendered fixture content still appears.
4. Dismiss and reopen the diagnostic. Close it while running and verify normal browsing/Settings remain usable and saved NoScript choices remain unchanged.

Pixel validation passed on `com.google.android.webview 158.0.8127.46`: all seven controlled cases passed, including registration removal. Restricted execution stayed blocked despite observed untrusted fetch counts of 1 in the initial restriction case, 1 after repeated navigation, 3 across the child-document case and 1 in the report-only case. These are download observations, not execution failures.

Anikoto was open when the diagnostic was run; the diagnostic itself used isolated local fixtures. This validates controlled delivery on the Pixel provider, not live Anikoto compatibility. Thor validation remains pending. No changes have been made to lower-screen Browse.

The next step is an opt-in, main-browser-only live prototype with explicit policy levels and per-site reset. Before enabling it, cover navigation and policy lifecycle behavior (including redirects, reloads, history restoration and child frames), preserve publisher restrictions and keep unsupported-provider behavior explicit. Then validate useful-site behavior and prompt suppression on Reddit and Anikoto; a controlled pass alone does not establish either result.
