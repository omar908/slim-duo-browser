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

If Gradle fails before running tasks with `Unable to establish loopback connection` and a nested `UnixDomainSockets.connect` / `Invalid argument: connect` error, use:

```powershell
.\scripts\test.ps1 -TcpLoopback -Offline
```

The affected JDK can bind a Unix-domain socket but fails when connecting to it. The optional runner flag points `jdk.net.unixdomain.tmpdir` at a temporary regular file, so binding is unavailable and Java's pipe implementation falls back to TCP loopback. This is specific to the diagnosed startup error, not a general solution for every network failure.

The runner preserves existing `JAVA_TOOL_OPTIONS`, restores them afterward, removes its temporary file, and returns Gradle's exit code. It does not change the app, Gradle wrapper, installed JDK, or global settings. Leave the flag off in environments where Gradle starts normally.

## Current regression coverage

The full debug JVM suite passes: **69 tests across 13 suites, no failures or skips**. The run includes real Android resource processing and Kotlin compilation, superseding the earlier source-only checks.

Recent regressions covered:

- The browser begins below the measured app header with zero, nonzero, and restored-zero system insets. Expanded controls retain their overlay behavior.
- The layout test explicitly remeasures between manual layout passes, reproducing the traversal normally provided by Android's ViewRoot after the margin changes.
- Three background/foreground cycles recreate the bottom window, retain search text, keep the primary bottom sheet hidden, and remove the old module's page observers.
- Removing the secondary display while backgrounded suppresses its window on return; reconnecting it while backgrounded creates a fresh panel on return.
- Module switching, selection restoration/fallback, page delivery, search, loading state, link actions, dismissal cleanup, and cancellation of queued display opening.
- Existing cache snapshots, tab state, extraction parsing, display-mode resolution, list adapters, and single-screen Back handling.

Robolectric coverage does not replace hardware checks. On the Thor, retain checks for correct display placement, touch/search/link interactions, leaving and returning to the app, and display reconnection. Foldable layout behavior and other physical devices require separate device or instrumentation checks.
