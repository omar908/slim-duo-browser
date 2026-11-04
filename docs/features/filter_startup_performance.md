# Filter startup performance

With 664,134 rules selected, repeated source validation and engine construction dominated
cold startup. Incognito storage preparation took only 0–1 ms. Moving compilation off the
UI thread kept controls responsive but still delayed the first navigation.

## Compiled snapshot cache

The regular process now saves a disposable compiled snapshot in `files/filter_compiled_v1`.
It includes the maintained engine's resource and document-exception engines, optional
generic/scoped document engines, compact exact HOSTS arrays, and source reports. Raw source
caches remain authoritative. This does not add new filtering syntax or change policy precedence.

Startup hashes the actual raw source content, ordered source selection, formats, bundled
status, adapter/engine version, APK update time and process bitness. A matching manifest
and verified payload hashes allow restoration without source validation or compilation.
Native payloads also undergo the upstream deserializer's format/checksum checks. A missing,
changed, corrupt or incompatible artifact falls back to the existing guarded validation and
compilation path. Clear's tombstone is checked before restoration and clearing rules also
removes compiled artifacts.

Payload writes use atomic replacement, with the manifest committed last under a cross-process
file lock. Optional cache failures do not discard healthy active rules. Only one snapshot is
kept (about 64 MB for this selection); raw source files are retained separately. Memory
exhaustion continues through the existing recovery path.

Incognito can read the shared public-rule artifact but never writes it. The artifact contains
static filter data and source metadata, with no browsing URLs, request trace, site policies
or private history. A private cache miss builds in memory; opening the regular browser first
prepares the shared cache.

The first launch after installation/update, a source change or cache loss can still rebuild.
A loading overlay shows the current stage and per-source progress. The first navigation
continues to wait for filtering initialization/recovery. The spinner is indeterminate during
native engine work rather than displaying an estimated percentage.

## Measurements and validation

API 33 x86_64 emulator, 192 MiB Java heap, same 664,134 rules and preserved app data:

| Measurement | Previous cold startup | Compiled cache hit |
| --- | ---: | ---: |
| Regular filter preparation | 18.143 s | 1.256 s |
| Regular first visible page from Activity creation | 19.350 s | 2.224 s |
| Fresh incognito filter preparation | 18.337 s | 4.647 s |
| Fresh incognito first visible page | 19.201 s | 5.648 s |

These are individual emulator observations, not device guarantees. The first cache build took
17.204 s, including 0.501 s to save it. Incognito left artifact sizes/timestamps unchanged.
An Activity reopened inside an existing private process is a different, faster case and is
not counted as a fresh-process measurement.

Validation: 332 JVM tests, 8 Rust tests, debug/release APK builds, and an opt-in Android test
with the existing large selection. Coverage includes native/HOSTS round trips, exception
decisions and locations, content changes with identical length/timestamp, selection/version
invalidation, corrupt payload fallback, Clear tombstones, private read-only behavior, current
download timestamps, and loading-overlay recovery. The large-selection device test verifies
unchanged rule counts/decisions with zero validation and compilation on the second load.
An actual minified release UI smoke check restored all 664,134 rules with no validation or
compilation, preparing filters in 1.858 s and showing the first page in 2.418 s.

To run the opt-in device test on an emulator already configured with more than 100,000 rules
(install the debug and debug Android-test APKs first):

```sh
adb shell am instrument -w -e class com.squirrelly.slimbrowser.privacy.FilterStartupInstrumentedTest -e useExistingFilterCache true com.squirrelly.slimbrowser.test/androidx.test.runner.AndroidJUnitRunner
```

The test preserves selection and performs no downloads. Use a test device/profile; the
instrumentation runner restarts the app process. It is skipped without the opt-in argument.

For Thor/Pixel validation, install once and let the first rebuild finish. Fully close and
reopen the regular browser, then open a fresh private process. Compare startup, blocking,
saved site overrides and playback with the same sources. Change a source and repeat; Clear
must remain cleared after restart. Watch `BrowserStartup` Logcat entries for stage durations,
rule counts and `restored=true`; these diagnostics do not log visited URLs.

The user confirmed this implementation works on both AYN Thor and Pixel, with much faster
startup. The numerical timings above remain emulator measurements.
