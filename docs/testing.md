# Running regression tests

## Cross-site cookie probe

`CrossSiteCookieProbeTest` runs against synthetic HTTPS sites. It compares native
WebView cookie access with the app's DNS-over-HTTPS request proxy, using an
in-memory OkHttp response so no traffic reaches the fixture domains. It checks
that WebView defaults to blocking third-party cookie access, the proxy sends
and stores no cross-site cookies, and proxied first-party cookies still work.
The `Cookie probe` output reports the observed behavior.

Run it with the normal instrumented runner for regular browsing. For the
incognito process, build the test APK with
`./gradlew -PincognitoCookieProbe=true :app:assembleDebugAndroidTest`,
install that test APK, and run the same test class with AndroidJUnitRunner.
The output includes the process name. This checks cookie handling within each
process. It does not exercise incognito exit and restart.

For physical-device validation, use a non-System Default DNS provider to exercise
the proxy. Check that a site login survives navigation and that inline and
fullscreen video play. Repeat in regular and incognito browsing, then compare
with System Default if a site behaves differently.

## Installing a signed release on the Thor

Generate the signed release APK in `app/release` using the same signing key as the installed app.
Connect the Thor, accept its USB debugging prompt, and run from the repository root:

```powershell
.\scripts\install-thor.ps1
```

CMD and Git Bash on Windows can use the launchers below. Both call the same PowerShell script
and accept the same arguments, including `-WhatIf`, `-Serial`, and `-ApkPath`.

```bat
scripts\install-thor.cmd
```

```bash
bash scripts/install-thor.sh
```

The script reads `app/release/app-release.apk`, finds the authorized Thor even when an emulator
is also connected, and updates it with `adb install -r` to preserve app data. It finds ADB through
PATH, the project SDK configuration, or the Android SDK environment variables. A failed update
exits with an error.

Use `-WhatIf` to check the selected APK and device before installation. Supply `-ApkPath` for
another signed APK or `-Serial` to explicitly select a device:

```powershell
.\scripts\install-thor.ps1 -WhatIf
.\scripts\install-thor.ps1 -Serial 55142efa -ApkPath .\app\release\app-release.apk
```

## JVM suite

Gradle test tasks use one worker with a 1 GiB Java heap and recycle that worker
after 40 test classes. The policy is centralized in `app/build.gradle.kts`, so
local JVM runs, main CI and tagged-release tests share the same resource limits.
Worker retirement bounds accumulated Android/Compose sandbox state across the
growing Robolectric suite. Gradle's daemon heap is configured separately.

The first v0.1.4 main run completed 695 tests but failed one with
`OutOfMemoryError: Java heap space`, also reported by OkHttp's task-runner thread.
Its JUnit report contained a heap-exhaustion failure rather than an assertion
mismatch. The explicit worker budget and bounded lifetime address this CI
resource failure while keeping every test enabled.
The local full-suite rerun passed all 695 tests with the new worker policy.

Use JDK 17, Rust 1.99.1 and the Android SDK configured in `local.properties`. The suite uses
Robolectric plus a real host JNI library and does not require a connected device:

```powershell
.\scripts\test.ps1
```

The runner invokes `:app:testDebugUnitTest`. Use `-Offline` when all Gradle and test dependencies are already cached. To run a single suite:

```powershell
.\scripts\test.ps1 -TestFilter 'com.squirrelly.slimbrowser.ui.MainActivityHeaderLayoutTest'
```

On other platforms, run `./gradlew :app:testDebugUnitTest` directly. Reports are written to `app/build/reports/tests/testDebugUnitTest/index.html`; machine-readable results are in `app/build/test-results/testDebugUnitTest/`.

### Native filtering prerequisites

Install Rust 1.99.1 (minimal profile). APK builds additionally need Android NDK 29.0.14206865
and Rust targets `aarch64-linux-android`, `armv7-linux-androideabi`, `i686-linux-android`, and
`x86_64-linux-android`. `native/filtering/rust-toolchain.toml` pins the compiler. Gradle
builds the real host JNI library automatically for JVM tests and the four libraries for APKs.
Use `cargo test --locked --manifest-path native/filtering/Cargo.toml` for native bridge tests.

For Windows, the project provides an isolated GNU toolchain without requiring MSVC:

```powershell
powershell -ExecutionPolicy Bypass -File scripts/setup-filtering.ps1
```

Run this once, then Sync Gradle in Android Studio and build normally. The script verifies the
official Rust installer checksum and installs the pinned compiler plus all Android targets in
ignored `.tools/rust`. This directory survives both Gradle `clean` and Android Studio Clean
Project. No global PATH or user Rust settings are changed. Re-running setup is supported.
Android NDK 29.0.14206865 must also be installed through SDK Manager.

Gradle prefers this project toolchain, otherwise checks the user's Cargo installation and PATH.
An explicit `-PfilterCargo=<absolute-cargo-path>` overrides detection. Missing Cargo produces an
actionable prerequisite error. Other platforms can use their normal Rust installation.

Dependency notices are packaged and available through Settings → Open source licenses → Native filtering notices.
When updating Cargo.lock, generate `cargo metadata --locked --format-version 1`, then run
`scripts/generate-filtering-notices.ps1 -MetadataPath <metadata.json>` and review supplements.
No filter lists or browsing traces are bundled with the new engine. The evaluation audit CLI
can inspect a separately downloaded source via `cargo run --release --locked --manifest-path
native/filtering/Cargo.toml --example audit -- <list-path>`; it is not a CI network fixture.

## Windows loopback startup workaround

For automated runs, see the [GitHub Actions pipeline](#github-actions-pipeline) below; its Linux runner does not use this Windows-specific workaround.

If Gradle fails before running tasks with `Unable to establish loopback connection` and a nested `UnixDomainSockets.connect` / `Invalid argument: connect` error, use:

```powershell
.\scripts\test.ps1 -TcpLoopback -Offline
```

The affected JDK can bind a Unix-domain socket but fails when connecting to it. The optional runner flag points `jdk.net.unixdomain.tmpdir` at a temporary regular file, so binding is unavailable and Java's pipe implementation falls back to TCP loopback. This is specific to the diagnosed startup error, not a general solution for every network failure.

The runner preserves existing `JAVA_TOOL_OPTIONS`, restores them afterward, removes its temporary file, and returns Gradle's exit code. It does not change the app, Gradle wrapper, installed JDK, or global settings. Leave the flag off in environments where Gradle starts normally.

## Complete instrumented suite

Use a dedicated emulator and specify its serial explicitly:

```powershell
.\scripts\test-instrumented.ps1 -Serial emulator-5554 -Offline -TcpLoopback
```

This builds and installs the APKs, then runs AndroidJUnitRunner without class filters.
It checks the JUnit result and accounts for every discovered test, rather than trusting
ADB's process exit code. Logs are saved under `app/build/reports/instrumented-local/`.
The two existing-cache stress tests require an explicit prepared dataset and opt-in;
normal runs report them as skipped. See [full-suite details and repairs](features/instrumented_test_suite.md).

CI currently compiles the instrumented APK but does not execute these runtime tests.
A targeted class run or successful compile is not a complete instrumented-suite pass.

## Current regression coverage

The latest full debug JVM run passes **568 tests across 88 suites, with no failures or skips**.
It includes real Android resource processing and Kotlin compilation,
superseding the earlier source-only checks. See the current results under
`app/build/test-results/testDebugUnitTest/`.

Recent regressions covered:

- The browser begins below the measured app header with zero, nonzero, and restored-zero system insets. Expanded controls retain their overlay behavior.
- The layout test explicitly remeasures between manual layout passes, reproducing the traversal normally provided by Android's ViewRoot after the margin changes.
- Three background/foreground cycles recreate the bottom window, retain search text, keep the primary bottom sheet hidden, and remove the old module's page observers.
- Removing the secondary display while backgrounded suppresses its window on return; reconnecting it while backgrounded creates a fresh panel on return.
- Module switching, selection restoration/fallback, page delivery, search, loading state, link actions, dismissal cleanup, and cancellation of queued display opening.
- Existing cache snapshots, tab state, extraction parsing, display-mode resolution, list adapters, and single-screen Back handling.

Robolectric coverage does not replace hardware checks. On the Thor, retain checks for correct display placement, touch/search/link interactions, leaving and returning to the app, and display reconnection. Foldable layout behavior and other physical devices require separate device or instrumentation checks.

## GitHub Actions pipeline

[`.github/workflows/tests.yml`](../.github/workflows/tests.yml) defines the **Android tests** workflow. Only pushes to `main` run the **JVM regression tests** job on Ubuntu 24.04 with Temurin JDK 17, Android platform 34, and build tools 34.0.0. Manual dispatch is also available once the workflow is on the repository's default branch.

The job runs `bash ./gradlew --no-daemon --stacktrace :app:testDebugUnitTest` using the checked-in Gradle wrapper. Bash handles the wrapper's non-executable file mode. The Android SDK comes from the runner setup, so CI does not require a checked-in `local.properties`, emulator, signing keys, or the local Windows workaround.

It also runs `:app:assembleDebugAndroidTest` to compile the instrumentation APK and catch
device-test API/type errors. This compiles those tests; it does not execute them.

The pipeline now installs Rust 1.99.1, the four Android Rust targets and NDK 29.0.14206865.
It runs the Rust bridge tests with locked dependencies before the JVM tests. Gradle builds
the host JNI library for actual native-backed tests and builds/package-checks Android libraries
for arm64-v8a, armeabi-v7a, x86 and x86_64 when compiling the device APK. No prebuilt native
binaries are checked in. First native builds require crates.io access; subsequent builds use
Cargo's cache. Gradle `--offline` does not itself put Cargo offline.

The [Gradle setup action](https://github.com/gradle/actions/blob/main/docs/setup-gradle.md) caches Gradle dependencies and validates wrapper JARs. Pull requests only read the cache. The workflow grants read-only repository contents access, cancels older runs for the same ref, and limits jobs to 20 minutes. A failed test fails the job.

HTML reports and JUnit XML results are uploaded as **jvm-test-reports**, including on test failures, and retained for 14 days. Find them under the workflow run's **Artifacts** section. If setup fails before reports exist, the upload step warns rather than obscuring the original failure.

The workflow runs after merging/pushing to `main`, or by manual dispatch. Feature
branch pushes and PR updates do not start it. Local checks provide pre-merge
validation; do not require this post-merge job as a PR merge check. Repository
rulesets are separate and are not changed by this workflow. Device instrumentation
and Thor hardware checks remain separate from this JVM pipeline.

Gradle's basic cache retains `~/.gradle/caches` and wrapper distributions. A separate
cache now retains `~/.m2/repository/org/robolectric`, where Robolectric downloads its
Android runtime jars. Its key tracks test/build changes, with an OS-scoped fallback
so existing runtimes survive source changes and newly needed versions can be saved.
Main/manual runs can write caches. Robolectric explicitly uses
`https://repo.maven.apache.org/maven2` rather than its default `repo1.maven.org`.
This addresses the observed HTTP 429 setup failures without retrying or masking
failed test assertions. Cold caches still require Maven availability.

## Privacy policy and enforcement prototype

The `privacy` JVM suites cover 36 combinations of independent global/site modes plus
temporary overrides, content precedence, canonical identity, persistence/migration,
incognito isolation, resets, concurrent snapshot reads, scoped rule matching, and
compatibility exceptions. Run just these suites with:

```powershell
.\scripts\test.ps1 -TcpLoopback -Offline -TestFilter 'com.squirrelly.slimbrowser.privacy.*'
```

With a connected test device/emulator, run the real-WebView prototype:

```powershell
.\gradlew.bat :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.squirrelly.slimbrowser.privacy.WebViewPolicyPrototypeTest
```

On machines affected by the documented socket startup issue, use the same scoped Java
TCP fallback when invoking device Gradle tasks. A healthy development environment does
not need it. Running connected instrumentation installs the debug/test APKs; use a test
device/profile. The three synthetic-page cases verify JavaScript enabled/disabled before
load and prove that denying an external script request does not deny inline execution.
They never request real site content. They are a first enforcement probe, not evidence
for complete NoScript parity or coverage of redirects, workers, cache, or all navigation
paths. Those need additional device fixtures before expanding enforcement claims.

All three prototype cases passed on the API 33 emulator. The next live slice and its
production-Activity navigation fixtures are described in
[NoScript script control](features/noscript_script_control.md), including the Thor/Pixel
acceptance checklist and explicit limits. Run both classes after installing debug/test APKs:

```sh
adb shell am instrument -w -e class com.squirrelly.slimbrowser.privacy.WebViewPolicyPrototypeTest,com.squirrelly.slimbrowser.privacy.NoScriptNavigationInstrumentedTest com.squirrelly.slimbrowser.test/androidx.test.runner.AndroidJUnitRunner
```

The whole-page slice was subsequently verified on Pixel. The
[content/host follow-up](features/noscript_host_permissions.md) adds the real production
request gate to the Activity fixture, an external-host block/allow test, and a separate CSP
research fixture. Run all eight cases with debug/test APKs installed:

```sh
adb shell am instrument -w -e class com.squirrelly.slimbrowser.privacy.WebViewPolicyPrototypeTest,com.squirrelly.slimbrowser.privacy.NoScriptNavigationInstrumentedTest,com.squirrelly.slimbrowser.privacy.CspScriptHostPrototypeTest com.squirrelly.slimbrowser.test/androidx.test.runner.AndroidJUnitRunner
```

The CSP cases prove selective external-script execution only in locally supplied responses;
it is not enabled on arbitrary browsing pages. The follow-up checklist covers the live
request controls, host inventory, independent denials, persistence and private isolation.

The [CSP delivery follow-up](features/noscript_csp_delivery.md) expands this to four CSP
compiler/header fixtures plus the production offline probe. Add
`com.squirrelly.slimbrowser.privacy.CspScriptProbeInstrumentedTest` to the class list above
to run all twelve WebView cases. The targeted five-case command and manual device gate are
in that document. JVM suites cover strict-policy precedence/budgets, unsupported delivery
paths, CSP header preservation and report-only separation.

The device-test APK compiled successfully locally. It also required fixing the existing
foldable fixture to use the installed Window testing 1.2 API (computed window bounds).
No connected device/emulator was available to execute instrumentation in this phase.

The user subsequently confirmed that the build retains existing behavior on physical
AYN Thor hardware. The WebView enforcement prototype still requires its own instrumented
test run; the compatibility confirmation does not establish new enforcement coverage.

## Live AdBlock integration manual check

The latest debug APK is at `app/build/outputs/apk/debug/app-debug.apk`. The live integration
includes AdBlock site policies, shared controls and validated original-rule source snapshots.
It does not activate NoScript.

1. On Thor, confirm the host selector has **Links** and **Site controls**. Switch between
   them, tap links, and leave/return to the app with each module selected.
2. On a site with third-party video, set **Disable for this site**, choose temporary or
   saved scope, then apply/reload. Check playback and confirm other sites keep their policy.
3. Turn the global AdBlock default off in Settings, enable it for one site, and verify
   only that site's applicable third-party resources are filtered. Sources remain manageable.
4. Check saved policies across app restart. Temporary policies should survive reload and
   backgrounding, but expire on tab close or process restart. Reset only AdBlock without
   changing the other engine's stored settings.
5. Repeat the policy/playback checks using System Default DNS and the selected DoH provider.
   Upstream filtering DNS can still block hosts; an application exception cannot override it.
6. Check **Queue automatic cross-site navigation** separately from AdBlock. Embedded player
   frames should not enter the top-level queue. Legitimate user link navigation should work.
7. On single-screen, open Settings → **Site controls**, use the sheet, and verify apply/reset
   confirmation, cancellation, and reload behavior. Also check saved-site editing.
8. In private mode, change AdBlock/navigation/site choices, leave private mode, and confirm
   the regular profile's privacy choices are unchanged. Other legacy Settings areas have not
   been migrated to the new profile model in this change.

New JVM integration coverage includes current-site request interception, absence of a
duplicate OkHttp blocker, independent navigation policy, Settings persistence, temporary
expiry, private-profile isolation, source-update eligibility, shared-view confirmation,
stale-page protection, and observer disposal. These tests do not execute real DoH requests
or real video players; those are hardware/network checks above.

NoScript remains visibly unavailable pending the instrumented WebView checks. Request
diagnostic inventories, narrow resource editors, cosmetics, and existing DoH redirect
conversion issues are still follow-up work.

## Validated filter sources manual check

### Investigation build after the unsuccessful navigation experiment

The latest navigation-filter experiment was reverted after the user reported ads/popups
and redirects appearing with both queue settings. Filtering/navigation again follows the
committed `0ddbdcc` baseline. No root cause for the device symptom has been established.

Settings now shows **Request diagnostics (this process session)**. Counters are passive,
per-profile and in-memory; no URLs, cookies or headers are stored. They count resource-gate
decisions, not ad inventories, and are cumulative until that profile/process ends.

For the next Thor check:

1. Install the updated signed release without clearing app data. Leave sources, DNS and
   site policies unchanged. Let any source update finish.
2. Start a fresh app process with the queue disabled, reload the affected site and reproduce
   the ads. Open Settings and record Rules Loaded plus every diagnostic counter.
3. Repeat from a fresh process with the queue enabled, using the same site, sources, DNS
   and site policy. Capture the counters again. Also confirm whether the previously stable
   queue-disabled behavior has returned.
4. A zero observed count suggests no resource-gate traffic; many disabled-policy/exception
   decisions indicate bypasses; zero rule matches with active rules suggests coverage/context
   needs investigation. None of these alone proves a cause. Report the exact numbers.

Regressions cover concurrent counter updates, immutable snapshots, separate profile counters,
recording real WebView block/bypass decisions and displaying the same counters in Settings.

Thor feedback: the user reports the filtering build works, but AdBlock appears effective
only with automatic cross-site navigation queuing disabled. This is an open device issue,
not intended coupling. The request-gate regression now checks both queue settings on a
stable page. Follow-up needs an affected URL and reproduction across real redirects/queue
actions, comparing final origin and policy with DNS and source selections held constant.

Use a signed release APK from the current source, retaining app data so the migration is
exercised. The local release build is unsigned; build/sign it through the usual workflow.

1. Confirm saved site policies still exist and an Off site plays video while the global
   default is On. Repeat after fully closing/reopening. Check Links/Site controls and
   background/foreground restoration on Thor's second display.
2. Open Settings → Manage Sources. Existing explicit selections should remain; with no
   saved selection, defaults are Bundled baseline, Peter Lowe and AdAway. Force Update,
   reopen Manage Sources, and inspect supported/skipped counts and failures. Full ABP/uBlock
   lists may be rejected because unsupported allow exceptions cannot safely be discarded.
3. Test a previously broken player with AdBlock On and Off using System Default DNS first,
   then the preferred DoH provider. Compare unrelated sites and per-site overrides. A
   filtering DNS provider can still block a host outside the application's policy gate.
4. Disable sources, including the bundled baseline, reload the page, then fully restart.
   Disabled-source rules must stay inactive. Re-enable a source and Force Update to restore
   rules if no validated cache exists. Source changes do not automatically reload pages.
5. Force Update while offline: last good rules must remain active, failures must be visible,
   and Last Updated must not advance. Restore connectivity and retry.
6. Clear rules during an update, then fully close/reopen. The count must stay zero: neither
   a late update nor automatic startup may restore the baseline. A manual update or explicit
   source selection change resumes filtering. Also cancel an update and toggle a source
   while downloading; stale results must not restore disabled rules.
7. Check startup/Settings responsiveness with the normal lists and any larger opt-in lists.
   Text/rule budgets are enforced; compiled-cache restoration or fallback compilation runs
   off the UI thread and gates the first navigation. Follow the
   [startup validation procedure](features/filter_startup_performance.md) for cold regular/private
   processes, cache invalidation and stage diagnostics.
8. In private browsing, source selection/clear controls remain read-only; Force Update
   is supported through the coordinated regular-process service. Reopen private Settings
   after changing sources elsewhere to synchronize the private snapshot.

## Request tracing and incognito updater validation

### Maintained-engine Thor gate

The initial update build's 4,096-character line guard rejected real EasyList/uBlock lines.
The corrected build raises that bounded cap to 65,536 and adds long-domain-scope refresh/
cold-cache tests plus precise oversize errors/last-good retention coverage. After updating
the release, retry Force Update without clearing data. EasyList passed the full repository
audit locally; publisher-built uBlock lists now support bounded conditional preprocessing; unresolved includes and unknown capabilities remain rejected.

To audit a separately downloaded list through the same repository/cache path, run:

```powershell
.\gradlew.bat :app:auditFilteringSource '-PfilterSource=app/build/engine-evaluation/easylist.txt'
```

This opt-in task does not download a list or run in the normal test suite. It reports rejection
reasons, and for accepted sources verifies text preservation and cold-cache reconstruction.
Use the Windows loopback environment workaround above if Gradle cannot start on that JDK.

1. Build/sign the latest release and retain app data. In regular Settings → Manage Custom
   Rules, enable EasyList and Force Update. Existing selections are intentionally preserved;
   the engine upgrade alone does not opt existing users into a new list.
2. Wait for completion. Confirm EasyList has accepted network rules and Settings shows
   **Brave adblock-rust 0.13.5** as the active engine. A HOSTS-only label means no ABP source
   is active. Many skipped EasyList lines are cosmetics/inactive channels, not failed downloads.
3. Use the same affected pages with global On, then saved site Off. Test scripts/video players,
   login, in-page ads, ordinary links and queue On/Off. Fully restart and verify saved policies,
   loaded rules and native engine status. Initial comparison should use System Default DNS.
4. Test incognito Force Update, return to the page and reload without restarting the private
   process. Check partial/offline failure diagnostics and last-good data. Confirm source choices
   and private site policies stay separate from regular policies.
5. Recheck Thor display placement, Links/Site controls and leaving/returning to the app. Note
   cold-start/Settings/update responsiveness with EasyList enabled and any native-load errors.
6. If coverage is still missing, capture a short trace after updates finish and copy before
   restarting. Same-site resources may now show actual native rule matches; cosmetics and
   popup-only rules remain inactive, so visible ad removal is not guaranteed.

`NativeFilteringInstrumentedTest` adds two device cases for packaged-ABI matching and concurrent
JNI calls. They compile locally but have not executed without a connected device. Together with
the three existing WebView policy prototype cases, they can run using `connectedDebugAndroidTest`.

Build/sign the release through the usual workflow; the local release output is unsigned.
Keep existing app data. The instrumentation APK compiles, but JVM IPC tests do not establish
real Binder/process or Thor WebView behavior.

1. With updates finished and DNS/sources/site policy held constant, start a fresh app process.
   Set queue Off. Open Settings → Request trace → Start new capture. Return to the affected
   page, reload, then repeat the clicks/playback that show ads or redirects.
2. Open Request trace → Stop capture, reopen it and Copy the report. Copy exports hostnames
   to the clipboard only at your request. Do not restart before copying: traces are memory-only.
   Repeat from a fresh process/capture with queue On and the same page/actions.
3. Reports contain at most 200 newest events (plus dropped count) and expire ten minutes after
   Start when accessed. FIRST_PARTY + ruleBlocked=true is an exemption gap candidate; NO_MATCH
   with no source suggests no matching rule; a false rule result with source/line may be an allow
   exception. Navigation shadow matches are diagnostic only. No in-page ad removal is promised.
4. In incognito Settings, wait for the updater connection, then Force Update. Check progress,
   completion/partial-failure status, Rules Loaded and source diagnostics. Return to the page
   and reload. The private snapshot should update without restarting the private process.
5. Open regular Settings while a private update runs: it should join/show the same update,
   not start another writer. Cancel from either caller and confirm both leave updating state.
   Retry offline: last-good data must remain, and failures should remain visible privately.
6. Leave/destroy Settings during an update, then reopen. Check reconnect/status, retry and
   absence of late UI callbacks. A process kill may interrupt an update; atomic caches and
   last-good recovery must still work after relaunch. Closing Settings does not guarantee
   that a background update will finish.
7. Check that private policy/trace changes do not alter regular policy or trace. End private
   browsing: its trace must disappear. Source files are intentionally shared public filter data.
   Thor display placement and foreground restoration should remain unchanged.

Regression coverage includes ring capacity, expiry, redaction, concurrency, immutable snapshots,
actual WebView block/first-party shadow decisions, queue-action tracing, dialog controls, private
session cleanup, IPC joins/cancel/detach, early cancellation, reader reload without preference
writes, incognito button routing, and propagation of last-good failure diagnostics.

Regression coverage includes scoped script rules allowing unrelated player/media requests,
allow exceptions through the actual WebView request gate, source selection migration,
baseline disable/restart, atomic disk-cache round trips, corrupt manifests, last-good
recovery, partial failure, empty/HTML/overlong inputs, failed cache writes and queued/running
clear/cancellation/selection races. Instrumentation is compiled separately; these JVM cases
do not execute real WebView networking or measure Thor startup performance.

Disk-cache tests use `PosixAtomicFileShadow` to model Android's replacement rename on the
host filesystem. Android's `AtomicFile` uses `File.renameTo`; on Windows this does not
overwrite an existing target as it does on Android/Linux. The shadow changes that primitive
only; real cache JSON, file I/O, synchronization, reconstruction and clear logic still run.
Production writes fsync and verify the committed bytes before acknowledging success.

### Site override / cold restart follow-up

The user tested the updated release APK on physical AYN Thor hardware and confirmed
that saved site policies persist and per-site AdBlock overrides work. Retain the checks
below for future regressions; this confirmation does not imply every listed scenario
or the separate NoScript instrumentation prototype was exercised.

After installing the updated build, re-add an exception if it was already lost:

1. Let the page finish redirecting/loading. Verify Site controls' displayed origin matches
   the final visible page (including HTTPS and any `www` host).
2. Leave **Only in this tab** unchecked, select **Disable for this site**, and apply/reload.
   Regular mode should show **Off · saved site policy**; private mode explicitly shows
   **private-session site policy** and does not persist changes after the private session.
3. With the global default still on, check the previously failing video page and confirm
   the origin appears in Settings → Saved site policies.
4. Fully close/reopen, return to that same origin, and check the saved row, Off status,
   and playback again. Test another site to ensure its default remains on.

New regressions reproduce the old redirect-origin mismatch, ignore late old-origin
callbacks, preserve confirmed choices through same-origin URL changes, and load saved
exceptions after reconstructing the profile. Persistence tests also verify that a legacy
preferences rewrite cannot delete the new authoritative policy file and that failed
durable writes are not published as saved. These do not prove the exact on-device cause;
if playback still differs from global-disable behavior, capture the affected URL and DNS
choice before changing rule scope or broadening an exception.

### Subscription compatibility, responsiveness and session restoration gate

After installing the updated release on Thor:

1. Open regular Settings and Force Update. Existing subscription selections should migrate to
   repaired URLs. Check Base, Russian, uBlock Ads/Unbreak, EasyPrivacy, German, cookie, Indian,
   ABPindo, 1Hosts Lite and OISD individually; inspect any failure and compatibility notes.
   Cosmetic/action skips are expected and do not mean cosmetic filtering is installed.
2. Compare cold startup and opening Settings with the same selected sources. Toggle a cached
   list off/on: controls should remain responsive while the replacement compiles. Reload the
   page to compare blocking. Repeat private Force Update and watch responsiveness.
3. Test the same affected page with queue off and on, including playback and saved site Off.
4. Open two regular tabs, select the first, navigate to a distinct path, then background and
   kill the process. Reopen from the launcher: the selected tab and URL should restore.
   Repeat closing normally and reopening. Check incognito starts fresh and saves no tab URLs.
5. Background/reopen on Thor and confirm the companion display still returns correctly.

Automated coverage includes a deliberately blocked cache read during a UI list toggle:
compilation must run off main, old rules/status stay readable, and completion updates controls.
Process-death Bundle and late WebView teardown callback regressions cover regular restoration.
The offline source auditor accepts a file or a directory of `.list` files, detects HOSTS/ABP,
and exercises repository refresh plus cold-cache reconstruction for each source. Download
public sources separately; the audit itself performs no network I/O.

### Android memory-crash regression

`FilterCacheRecoveryInstrumentedTest.largeRawSourcesCompileWithoutACombinedJavaJsonAllocation`
exercises roughly 30 MiB of source input on the device heap. It does not download sources.
The regular JVM suite also simulates cold-load/update `OutOfMemoryError`, checks retained rules,
clear/retry recovery, unchanged-download engine reuse, compact HOSTS matching and a usable
browser/Settings after failed initialization.

To reproduce against an emulator's existing cached selection, install the app and test APKs,
then explicitly opt in (this updates the selected sources and opens the regular browser):

```powershell
adb shell am instrument -w -e class com.squirrelly.slimbrowser.privacy.FilterCacheRecoveryInstrumentedTest -e useExistingFilterCache true com.squirrelly.slimbrowser.test/androidx.test.runner.AndroidJUnitRunner
```

The existing-cache case is skipped by default. It requires a large previously selected dataset,
does not clear app data, and checks initialization/update health plus page loading and enabled
Manage Sources, Force Update and Clear controls. `VBrowserFilterMemory` Logcat entries record
Java heap usage/limit, rule count and source failure count at cold load and after update.
Those are point-in-time measurements, not peak-memory benchmarks. Repeat after process death
to ensure cached updates cannot recreate the startup blank screen.

## Release session restoration

Regular tab restoration reads the existing list-shaped JSON as a concrete `Tab[]` class.
The previous anonymous `TypeToken<List<Tab>>` lost its generic signature under R8, throwing
on release startup and falling back to Google despite saved tabs. Debug-only tests could
not detect that shrinker failure. The storage schema is unchanged; incognito stays ephemeral.

`MainActivitySessionRestoreTest` covers a cold launcher start from existing JSON, selected
tab restoration with an Android saved Bundle, and ignored teardown callbacks. Also test a
minified release APK: open two different pages, select one, fully stop the app, then launch
without an external URL. The selected page and tab count must survive. Repeat after a swipe
from Recents; an intentional new tab should still start at the default page. Check Logcat
for restoration exceptions. Tabs already overwritten by a previous fallback cannot be recovered.

Local validation passed 333 JVM tests and the release APK build. A minified release emulator
smoke check opened `https://example.com/session-restore-check`, fully stopped the process,
and launched with MAIN/LAUNCHER and no data URL. The browser restored example.com with no
TypeToken restoration exception. The user also confirmed the fix works on AYN Thor and Pixel.

## APK updates

APK updates have JVM regressions in `ReleaseUpdateClientTest`,
`ApkUpdateDownloadTest` and `ApkUpdateVerifierTest`. They cover version metadata,
private-feed fallback, checksum failure, cancellation, size limits, allowed HTTPS
hosts, package/version mismatch and signer-set mismatch. Run
`com.squirrelly.slimbrowser.network.ApkUpdateInstrumentedTest` on an emulator to
exercise actual APK signature verification (including tampered and differently
signed APKs) and the restricted installer FileProvider. Its alternate signing key
is generated only for the test and deleted afterwards. See [Releases](releases.md)
for the signed Thor/Pixel end-to-end update checklist.

`StartupUpdateChecksTest`, `StartupUpdateUiTest` and `StartupUpdateNoticeTest`
cover the persisted daily attempt limit, concurrent starts, offline/private-feed
failures, private exclusion, opt-out during a request, manual checks while disabled,
non-blocking browser use, host recreation and review routing into the existing
Settings updater. Robolectric Activity tests use `NoNetworkTestApplication` so
startup/manual checks never contact GitHub; the checker tests supply controlled
responses. `StartupUpdateInstrumentedTest` checks actual notice-text and Later
touch targets with application services temporarily replaced by local fixtures.

`PendingUpdateInstallTest` covers returning from installation permission without
downloading again, foreground/profile guards, re-verification, expired/missing/
already-installed files, invalid paths, changed pending requests and read-only
installer URI grants. On Thor/Pixel, revoke the app's unknown-source installation
permission before testing a newer signed APK: download, choose Install, grant
permission and return. Android's installer should open without another network
download. Cancel once and repeat, deny permission once, and verify normal browsing,
manual checks and module switching remain usable. For startup checks, verify the
regular-only daily notice, Later, notice review, opt-out and silent offline startup.

## Site controls host regression

On a single-screen device, open the browser controls and choose the existing Links entry.
The sheet has a module selector: choose Settings, then Current site to exercise the same UI
used on Thor. The browser Settings entry opens that module directly. Use an HTTP(S) page;
controls are unavailable for pages without a site origin.
Check apply/cancel/reset for AdBlock and NoScript, content and host-permission editors,
switching back to Links, closing/reopening the sheet and background/foreground behavior.
Private changes must remain ephemeral. The [Settings module migration](features/reusable_settings_module.md)
includes a separate device checklist for browser-wide controls and deferred reload behavior.
For the Pixel follow-up, scroll well down Settings, release your finger, then start a fresh
downward finger swipe to return toward earlier settings: the content should scroll without
dragging the sheet. At the top, normal sheet dismissal remains available. Close Settings and
open Links: Links must be selected, not the previously used Settings module. Repeat with
Current site and reopen Settings to verify the tool entry points select their own content.

For Settings organization, check that category headers expand/collapse without changing any
preferences. Open the relevant category to find its controls; request counters/tracing and
the CSP support check are under Diagnostics and licenses. Test light and dark themes, including
Current site, nested DNS/source dialogs and disabled private controls. Selected Settings/Current
site tabs must remain distinguishable. After expanding several categories, repeat the fresh
reverse-scroll check and close/reopen Links to protect the Pixel sheet fixes.

For the persistent reload notice, change a setting that affects the current HTTP(S) page.
The notice must remain visible above either Settings section without closing the module.
Reload from the notice: verify changed behavior on the page, a cleared notice and an open
module. Change again and leave without reloading: check Reload/Cancel fallback. Cancel and
reopen Settings; the notice must still be present. Also check reverting edits, manual reload,
navigation, image blocking and filter-source updates. Repeat the shared UI/policy flow in
incognito, ensuring private choices do not persist into regular browsing.

`SiteControlsHostTest` uses a real emulator virtual display to reproduce the Presentation
window-type mismatch and validate dialog attachment, policy confirmation, cancellation,
nested content editing and dismissal cleanup. It also checks single-screen module switching
and reopening. With debug and Android-test APKs installed:

```sh
adb shell am instrument -w -e class com.squirrelly.slimbrowser.ui.SiteControlsHostTest com.squirrelly.slimbrowser.test/androidx.test.runner.AndroidJUnitRunner
```

Thor release validation is still required: edit from the physical bottom screen, confirm
that dialogs appear there, verify settings take effect after reload, and check module
switching and foreground restoration. Emulator coverage does not replace that device check.
