# Opt-in main-browser CSP prototype

This builds on the [controlled document-start experiment](document_start_csp_experiment.md). It is experimental site-scoped script restriction, not a general annoyance filter or verified security boundary. It does not promise to remove Reddit's app prompt without breaking useful features. Browse has no integration or behavior changes.

## Controls

The follow-on [individual inline-script permissions experiment](inline_script_permissions.md) adds selected content hashes to Custom, while keeping Browse unchanged.

Open Settings → Site controls for the top page, then **Experimental main-browser script restrictions**. Every exact HTTP(S) origin starts Off. Select a level and Apply; the existing confirmation/reload flow applies. Reset returns that origin to Off without changing AdBlock, NoScript, playback permissions or another site's experimental level.

| Level | Scripts permitted by the app CSP |
| --- | --- |
| Off | No experimental CSP. Existing browser policies still apply. |
| Block eval and workers | Inline and external scripts remain permitted, including data/blob scripts; string eval and workers are denied. |
| Custom — script permissions | Independent Allow/Block choices for inline scripts (including inline handlers) and top-origin external scripts, plus explicitly selected extra DNS hosts. Eval, workers and objects remain denied. |
| Same-origin external + inline scripts | Inline scripts plus external scripts from the top page's exact origin. Eval, workers and objects are denied. |
| Same-origin external scripts only | Only external scripts from the top page's exact origin; inline scripts and event handlers, eval, workers and objects are denied. |

These describe execution permissions, not download prevention. The lighter level may have no effect on an app prompt. Stronger levels may break sign-in, embeds or page controls. Existing NoScript whole-page JavaScript disable remains stronger; the UI explains when it is active. Existing resource-host allowances do not become CSP execution trust.

Regular settings persist separately from the existing versioned content-policy JSON, using stable enum names and canonical origin keys (up to 64 configured origins). Private mode inherits saved settings when its profile starts, but private edits remain in memory and disappear when that session ends. Experimental origins are managed here, not in the saved NoScript-policy list.

### Custom script permissions

**Edit Custom script permissions** opens a draft editor with separate inline and own-origin checkboxes, saved extra hosts and classified script hosts observed in the current top navigation. Existing Custom configurations without these new fields retain both allowances. New Custom drafts also initially allow both; users can independently disable either. When inline is disabled, inline script tags and inline event handlers are denied. When own-origin is disabled, external scripts from that origin are denied even if its hostname was previously saved as an extra host. That hostname is reserved for the own-origin control and removed from extra-host storage; alternate schemes/ports on that hostname are not granted through this control.

Extra hosts are unchecked unless explicitly saved. Manual DNS-host entry is available when CSP prevents a request from reaching observations. URLs, wildcards, ports, IP literals and directive injection are rejected. Each selected extra exact hostname allows HTTP(S) scripts on any port, subject to browser and publisher restrictions; it does not include subdomains. NoScript request allowances are never promoted automatically. If inline, own-origin and every extra host are disabled, Custom emits `script-src 'none'` while keeping the native JavaScript setting available for application-owned controls.

The editor applies Custom only after Apply and the reload confirmation. Cancel leaves the saved policy unchanged. Saving is guarded against a change of tab or top origin. There are at most 64 selected extra hosts per site, with the complete generated script budget checked before persistence. Malformed saved host arrays grant no additional trust; malformed persisted permission flags deny both permissions rather than silently allowing them. Choices survive switching presets but affect execution only in Custom; Reset/Off clears extra hosts and resets the Custom flags to their initial values. Private changes never persist to the regular profile. Host-only and flag-only edits replace the future-document registration and require reload, just like a level change.

### Reliable feedback boundaries

Each extra-host checkbox explicitly identifies the **draft** Allow/Block permission. The editor shows recorded script-request counts and separate AdBlock/NoScript request-denial counts from the current navigation at the time it opened. These counts can overlap and are not added together. A missing matching navigation reports unavailable evidence; an unrecorded host is not presented as a proven CSP denial. Capped observations are identified. Reopen after reload for fresh evidence.

Saved Custom inline/own-origin choices are summarized separately from draft choices. Policy allowance is not proof of execution: publisher CSP, mixed-content rules and other app policies may still deny a script. A recorded request is not proof that the script ran. Inline execution is explicitly unmeasured; no guessed execution labels, CSP-violation telemetry or page-to-native JavaScript bridge were added. Feedback aggregates already-recorded host/type observations and retains no extra paths, queries or script contents.

## Delivery and navigation

`MainBrowserCsp` is owned only by MainActivity. It uses the same bounded synchronous meta-CSP insertion/cleanup as the controlled diagnostic. A document-start registration contains the complete site map. Saving settings replaces the future-document registration immediately on the UI thread; page-start callbacks are not relied upon to inject an early policy. Navigation selects policy from the destination document's top origin rather than a stale native request-page URL. Registration is removed on Activity destruction.

All HTTP(S) frames beneath a configured top origin receive that top site's CSP. Chromium's `location.ancestorOrigins` supplies the top origin without reading cross-origin DOM; nested frames use the last ancestor. For same-origin levels, a foreign frame can run external scripts hosted on the top site's origin, but cannot gain trust for its own scripts just because it is embedded. An independently configured child site's policy does not override its owner's restriction. Opaque/non-HTTP documents and unavailable ancestry are outside this prototype's coverage.

CSP is additive to publisher policy. Resetting does not loosen an already loaded document: reload is required. Back/Forward in a session that has used the experiment performs a fresh reload after traversal, including after reset, to avoid leaving an old policy on the restored page. A registered document also reloads on persisted `pageshow`. This can cost scroll/form state and does not establish that no cached-document JavaScript executes before restoration callbacks; back/forward-cache enforcement remains a limitation. Sessions that never use the experiment retain existing history behavior.

An unsupported provider or failed native registration pauses main-browser JavaScript and displays a notice when experimental settings are configured. There is no late fallback. Reset configured experimental origins to return to normal behavior. Existing whole-page NoScript is still respected. General strict browsing remains gated in `CspDelivery`.

## Regression coverage and device gate

JVM coverage checks persistence/reset, origin separation, private isolation, immutable snapshots, levels, bounds, frame-owner selection and confirmation/reload behavior without changing existing policies. Native WebView fixtures use the actual live delivery class to exercise levels, same/cross/nested frames, cross-site isolation, a JavaScript document redirect, history traversal, reload, reset, disposal and publisher denial. Existing seven-case document-start diagnostics remain covered separately.

Controlled tests do not certify actual HTTP redirect chains, POST/auth flows, service-worker-managed pages, cached restoration timing, sandbox/opaque frames or every provider. No response proxy, browser engine, dependency or request blocker was added.

Custom control verification passed 304 selected JVM tests and 12 emulator instrumentation tests, plus debug/release builds. Coverage includes persistence/isolation/migration, malformed flags, request-feedback scoping, all four inline/own-origin combinations in same/cross/nested frames, selected-host execution, denied subdomains, flag-only and host-only registration changes, reset and publisher restrictions. The actual host editor is tested for flag confirmation, cancellation, tab/origin changes and reset. Physical validation of the new controls remains pending.

### Thor/Pixel test

1. Install the usual signed release. Confirm normal top browsing and bottom Browse work with experimental restrictions Off.
2. On Reddit, disable any existing whole-page NoScript block for this test. Try the experimental levels from lightest to strongest, Apply/reload each time. Record whether the prompt disappears, scrolling/taps recover, and content/navigation still work.
3. Repeat on Anikoto: test starting a video, player controls and navigation. Stronger same-origin restrictions may intentionally deny third-party player scripts. Check Playback module controls too.
4. Navigate to an unconfigured top site, then Back/Forward. Check origin scoping. Reset/reload and verify normal behavior returns. Experimental history reload may reset scroll/form state.
5. Fully close/reopen: regular choices should persist. Private edits should not alter regular choices and should disappear after ending incognito.
6. Confirm Browse retains its existing scripting behavior, even on a site restricted on top. Re-run **Check document-start CSP** and share the provider version alongside live-site results.
7. For Custom, visit/reload with Off or Block eval and workers to gather script-host observations. Open the host editor, select a needed extra host, Apply and confirm reload. Test functionality, then uncheck it and confirm reload to compare. Try manual entry, Cancel, restart persistence and Reset. Record which hosts restore functionality and whether the unwanted prompt also returns.
8. Independently test inline Allow/Block and own-origin Allow/Block, keeping extra-host choices fixed. Confirm Apply/reload is needed, Cancel does not change flags, regular choices survive restart and private edits remain isolated. Try both off with no extra hosts. Compare Reddit interaction and Anikoto playback, then Reset to recover.

The user validated that the new Custom controls work as intended; the device was not specified in that report. The Reddit app prompt still blocks browsing. This confirms the control behavior, not a Reddit workaround.

## Reddit follow-up research

Review of upstream evidence found that Reddit app-prompt workarounds combine multiple mechanisms. The maintained [uBlock Other Annoyances rules](https://github.com/uBlockOrigin/uAssets/blob/master/filters/annoyances-others.txt) contain Reddit-specific element hiding, scroll/pointer restoration, targeted script URL blocks and scriptlets. General script-host permissions do not implement those repairs.

The [uAssets Reddit nuisance issue](https://github.com/uBlockOrigin/uAssets/issues/32706) documents failed attempts where hiding the banner still left scrolling blocked, and reports of inconsistent reproduction. An [AdGuard report](https://github.com/AdguardTeam/AdguardFilters/issues/227495) also identifies a mobile app-upsell element and notes that desktop mobile-UA testing alone is not sufficient to reproduce that report. These are leads, not proof that a particular rule fixes the user's current variant.

Recommended next investigation: inspect the exact blocked page in the actual Android WebView, identify the prompt/backdrop and interaction locks, and compare those with maintained rules before building a narrowly scoped, reversible main-browser repair. Do not blanket-disable touch handlers or keep broadening CSP levels to chase this prompt. Preserve ordinary Reddit navigation and intentional dialogs. The earlier discarded cosmetic attempt does not establish that a correctly matched interaction repair will fail. Browse remains outside this investigation. No new Reddit repair was implemented in this commit.

The next isolated prototype is the [temporary element inspector](element_inspector.md), with on-demand picking, structural diagnostics, preview hiding and limited root-lock repairs. It saves no rules and requires live device validation before claiming a Reddit fix.
