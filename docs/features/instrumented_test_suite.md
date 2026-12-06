# Instrumented regression suite

## Verified full result — December 5, 2026

The final unfiltered emulator run completed all 91 discovered cases: **89 passed,
2 explicitly dataset-dependent skips, 0 failures**, in 411.457 seconds. The strict
runner exited successfully. Raw output is in
`app/build/reports/instrumented-local/20261206-012500-UTC/runner.log` (UTC timestamp).
The final full JVM run passed **568 tests across 88 suites**; release assembly and
vital lint also passed. These results include the fixes described below and the
pending DNS/custom-accent changes.

## What CI currently checks

The current GitHub workflow runs JVM and native-engine regressions and compiles the
instrumented APK. It does **not** execute instrumented tests on an emulator. A
successful CI build therefore does not establish that these runtime tests pass.

## Complete local run

Use a dedicated emulator; these tests create/delete fixture browsing data and alter
settings during their setup/cleanup. Select the serial explicitly:

```powershell
$env:JAVA_HOME = 'C:/Program Files/Java/jdk-17'
.\scripts\test-instrumented.ps1 -Serial emulator-5554 -Offline -TcpLoopback
```

The script builds/install-updates the debug APKs and runs AndroidJUnitRunner with
**no class filter** by default. It saves raw results under
`app/build/reports/instrumented-local/<timestamp>-UTC/runner.log` and checks both the
JUnit result and the completed-test counts. `am instrument` itself may return exit
code zero even when tests fail; the script returns failure in that situation.

`-ClassFilter <fully-qualified-class[#method]>` explicitly runs a subset and labels
it as such. Do not describe that result as a complete instrumented run.

This path also works when Gradle's connected-test task cannot run offline because
its UTP host plugin is not cached. It executes the same instrumented APK/runner;
it does not replace instrumented tests with JVM tests.

## Explicitly opt-in dataset checks

Two tests require a previously captured large filter-cache dataset and are skipped
by the normal suite:

- `FilterStartupInstrumentedTest.existingLargeSelectionRestartsFromCompiledRulesWithIdenticalDecisions`
- `FilterCacheRecoveryInstrumentedTest.existingCacheRestartsUpdatesAndLeavesBrowsingAndSettingsUsable`

Use `-UseExistingFilterCache` only on a prepared test device with that dataset. The
recovery test also exercises source updating. Report those skips separately rather
than claiming the dataset checks passed on an unprepared emulator.

## Full-suite audit and repairs

The initial complete run discovered 91 tests: 84 passed, five failed, and two were
skipped for the explicit dataset requirement. Targeted checks had missed these
failures.

- Three broadcast tests used legacy receiver registration rejected by Android 14+.
  They now explicitly preserve the original public broadcast-listener semantics.
  Successful-page callbacks use an intercepted local fixture instead of a public
  website; failure uses a refused loopback connection instead of a slow external
  timeout. Broadcasts are filtered by the expected fixture URL.
- History selection checks read stale accessibility snapshots. They now request
  fresh snapshots on supported Android versions and tap the visible control,
  exercising the actual touch path instead of relying on cached accessibility
  actions. Existing selection/deletion/Undo assertions remain intact.
- Navigation coverage exposed a real request-policy race. A late completion from
  the old document could overwrite a prepared Back/Forward destination before its
  earliest external script request, producing a NoScript 403 on an allowed site.
  The main browser now preserves its pending destination until WebView starts or
  commits it. A JVM regression also checks that normal later same-origin URL updates
  still synchronize after the pending navigation completes.
- Synthetic NoScript resources use unique per-fixture URLs and no-store responses,
  avoiding cross-test code/cache reuse without weakening script-execution checks.
- A later full run exposed a second-display teardown crash: Activity cleanup had
  already unregistered the battery header's receiver before Presentation dismissal.
  Registration and explicit teardown now use the application context consistently.
  The existing virtual-display Site controls test exercises this teardown path.
- Queued display events are ignored after a listener stops or is replaced, and
  Activity destruction defensively stops display monitoring. A JVM regression
  checks both stale event delivery and continued delivery to the current listener.

The fixes do not change Broadcast export behavior in the app, History deletion
semantics, Browse policy handling, or the explicit opt-in dataset requirements.
A physical spot check of Back/Forward between sites with differing NoScript/site
policies should accompany the current DNS/custom-accent validation.
