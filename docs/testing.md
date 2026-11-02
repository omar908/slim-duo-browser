# Running regression tests

## JVM suite

Use JDK 17 and the Android SDK configured in `local.properties`. The suite uses Robolectric and does not require a connected device:

```powershell
.\scripts\test.ps1
```

The runner invokes `:app:testDebugUnitTest`. Use `-Offline` when all Gradle and test dependencies are already cached. To run a single suite:

```powershell
.\scripts\test.ps1 -TestFilter 'com.squirrelly.slimbrowser.ui.MainActivityHeaderLayoutTest'
```

On other platforms, run `./gradlew :app:testDebugUnitTest` directly. Reports are written to `app/build/reports/tests/testDebugUnitTest/index.html`; machine-readable results are in `app/build/test-results/testDebugUnitTest/`.

## Windows loopback startup workaround

For automated runs, see the [GitHub Actions pipeline](#github-actions-pipeline) below; its Linux runner does not use this Windows-specific workaround.

If Gradle fails before running tasks with `Unable to establish loopback connection` and a nested `UnixDomainSockets.connect` / `Invalid argument: connect` error, use:

```powershell
.\scripts\test.ps1 -TcpLoopback -Offline
```

The affected JDK can bind a Unix-domain socket but fails when connecting to it. The optional runner flag points `jdk.net.unixdomain.tmpdir` at a temporary regular file, so binding is unavailable and Java's pipe implementation falls back to TCP loopback. This is specific to the diagnosed startup error, not a general solution for every network failure.

The runner preserves existing `JAVA_TOOL_OPTIONS`, restores them afterward, removes its temporary file, and returns Gradle's exit code. It does not change the app, Gradle wrapper, installed JDK, or global settings. Leave the flag off in environments where Gradle starts normally.

## Current regression coverage

The debug JVM suite passes **278 tests across 30 suites, with no failures or skips**.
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

[`.github/workflows/tests.yml`](../.github/workflows/tests.yml) defines the **Android tests** workflow. Every branch push and pull request runs the **JVM regression tests** job on Ubuntu 24.04 with Temurin JDK 17, Android platform 34, and build tools 34.0.0. Manual dispatch is also available once the workflow is on the repository's default branch.

The job runs `bash ./gradlew --no-daemon --stacktrace :app:testDebugUnitTest` using the checked-in Gradle wrapper. Bash handles the wrapper's non-executable file mode. The Android SDK comes from the runner setup, so CI does not require a checked-in `local.properties`, emulator, signing keys, or the local Windows workaround.

It also runs `:app:assembleDebugAndroidTest` to compile the instrumentation APK and catch
device-test API/type errors. This compiles those tests; it does not execute them.

The [Gradle setup action](https://github.com/gradle/actions/blob/main/docs/setup-gradle.md) caches Gradle dependencies and validates wrapper JARs. Pull requests only read the cache. The workflow grants read-only repository contents access, cancels older runs for the same ref, and limits jobs to 20 minutes. A failed test fails the job.

HTML reports and JUnit XML results are uploaded as **jvm-test-reports**, including on test failures, and retained for 14 days. Find them under the workflow run's **Artifacts** section. If setup fails before reports exist, the upload step warns rather than obscuring the original failure.

The workflow will start running after it is pushed. Making **JVM regression tests** a required merge check is a separate repository ruleset/branch-protection setting; this file does not change those settings. Device instrumentation and Thor hardware checks remain separate from this JVM pipeline.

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
paths. Those need additional device fixtures before live enforcement is enabled.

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
   Text/rule budgets are enforced, but cached compilation currently runs synchronously.
8. In private browsing, source controls should be read-only. After changing sources in
   regular browsing, restart the private process to load the new shared cache/selection.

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
