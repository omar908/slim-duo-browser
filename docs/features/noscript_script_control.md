# NoScript: whole-page script control

This records the first live slice, subsequently confirmed by the user on Pixel. For the
current content controls, host inventory and selective-script investigation, see
[NoScript host permissions](noscript_host_permissions.md). Pending items below describe this
first slice; the follow-up documents what is now implemented and its limits.

This is the first live NoScript enforcement slice. It builds on the existing policy model
and shared Site controls, independently of AdBlock. It is off by default for existing and
new profiles. It is not a complete NoScript extension implementation.

## Available controls

- Settings: **Enable NoScript by default (block page JavaScript)**.
- Site controls on Thor or in the Settings sheet: inherit/enable/disable NoScript for the
  exact current HTTP(S) origin, saved or only in the current tab until it closes.
- Separate Apply-and-reload and Reset NoScript actions. Reset removes only this engine's
  saved and temporary overrides; AdBlock modes/exceptions remain intact.
- Status shows the resolved mode, its global/saved/private/temporary source, and the
  page script permission that will apply on reload.

Regular choices use the existing explicit policy encoding and durable save-before-publication
path. Incognito starts with its own copy and keeps edits in memory. Temporary choices retain
the existing tab/origin lifetime and never serialize with restored tabs. Neither the queue
setting nor AdBlock enablement affects the script permission.

Global changes prompt for reload on return to the browser only when the current page's
effective script permission changes. Cancel leaves the loaded document in its current state;
the new policy applies on the next navigation/reload. Site edits retain origin/tab guards and
confirmation before publication/reload.

## Enforcement and limits

`BrowserNoScriptPolicy` resolves the document SCRIPT permission without a resource hostname.
An individual resource-host allowance must never enable JavaScript for the whole page.
MainActivity applies the result through `WebSettings.javaScriptEnabled` before app loads,
reloads, Back/Forward and allowed top-level WebView navigation. Page-start callbacks resolve
the destination again as a fallback. Queued proposals and embedded-frame navigation must
not change the top-level page's setting.

The setting covers the entire WebView document and its frames. A site allowance therefore
permits scripts in that page's embedded content too; it does not grant narrowly scoped script
trust. Frame/font/media controls, resource-host editing, worker/service-worker isolation,
observed permission inventory and cosmetic filtering remain pending. Existing stored content
defaults/site-wide SCRIPT overrides participate in resolution; this slice exposes mode
controls, not additional content editors. Other stored categories/resource exceptions are
not claimed as live NoScript enforcement.

This does not clear or retroactively undo scripts that already ran. Script trust does not
bypass AdBlock and disabling AdBlock does not enable scripts. Cached pages, real server
redirects, form POSTs, worker activity and different installed WebView versions still need
additional evidence; do not describe this as a comprehensive execution firewall.

Android documents the whole-WebView setting and the navigation callback limitations:
[WebSettings](https://developer.android.com/reference/android/webkit/WebSettings#setJavaScriptEnabled(boolean)),
[WebViewClient](https://developer.android.com/reference/android/webkit/WebViewClient#shouldOverrideUrlLoading(android.webkit.WebView,%20android.webkit.WebResourceRequest)).

Links extraction is intentionally skipped while page JavaScript is disabled. The browser
publishes basic URL/title metadata, clears extracted links, stops loading placeholders and
shows an unavailable notice in both Links layouts. It does not temporarily enable scripts
to populate a panel. Late extraction results from another URL or a now-disabled document
are ignored. A script-free extraction fallback remains future work.

## Validation gate

Run the real-WebView tests on a test emulator/device with debug/test APKs installed:

```sh
adb shell am instrument -w -e class com.squirrelly.slimbrowser.privacy.WebViewPolicyPrototypeTest,com.squirrelly.slimbrowser.privacy.NoScriptNavigationInstrumentedTest com.squirrelly.slimbrowser.test/androidx.test.runner.AndroidJUnitRunner
```

The navigation suite wraps the actual Activity client to serve synthetic HTTPS fixture
content without internet requests. Production navigation callbacks/settings remain active.
It restores the saved tabs/policy choices after its fixture. Use a test profile: fixture
navigation can still affect ordinary session history. These tests are separate from JVM CI.

Local validation passed all six WebView cases on the API 33 emulator: the original three
prototypes, whole-page denial of inline/external/event/frame scripts followed by a site-Off
reload, an allowed-page script redirect to a denied origin, and Back/Forward across different
origin policies. The fixture waits for the initial blank document to finish before changing
policy, so its callbacks cannot race with the synthetic navigation. This does not exercise
a real HTTP server redirect. The minified release UI also passed global enable, confirmed
reload and the Links unavailable notice, followed by restoring the original Off default.

JVM coverage adds independent engine combinations, saved/temporary origin/tab precedence,
resource trust not enabling whole-page scripts, effective reload detection, global Settings
independence, persistence/private isolation, queued/frame navigation, separate reset actions,
stale confirmations and Links notice cleanup. All 342 JVM tests and the debug/release/device-test
builds passed. Rust code is unchanged in this slice.

Thor/Pixel acceptance before the next enforcement slice:

1. With NoScript Off, confirm current browsing, video playback, Links and AdBlock behavior.
2. Enable NoScript globally; accept reload. Check a script-driven page no longer runs as
   before, and that Links shows its explicit unavailable notice rather than a loading loop.
3. Disable NoScript for that site and reload: script behavior/Links should return while
   AdBlock remains active. Repeat global Off with NoScript enabled for one site.
4. Try temporary site choices, same-origin paths, another origin, Back/Forward, reload,
   tab switching/closing, background/foreground and full app restart. Saved choices survive;
   temporary choices disappear on process end. Include redirects and login/player flows.
5. Repeat with queue On/Off. Queued navigation must not alter the current page's script mode.
6. Edit NoScript in incognito and end the private session; regular choices must be unchanged.
7. On Thor, switch Links/Site controls and background/return. Single-screen Settings sheet
   and the second-screen host must offer the same independent controls without stale actions.

After acceptance, continue with conservative classified-request content enforcement and its
observed-resource UI, extending device evidence before offering per-host permissions. Cosmetic
selectors/exceptions remain a distinct later AdBlock phase.
