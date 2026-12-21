# Network filtering engine decision

Decision date: 2026-11-03 (evaluation began 2026-11-02). Status: implemented locally; Thor validation pending.

## Choice

Use **Brave adblock-rust 0.13.5**, pinned with a Cargo lockfile, through a small local JNI
bridge. Keep the policy model, per-site overrides, exact HOSTS matcher, source repository,
atomic caches, coordinated updater, bounded diagnostics and existing WebView. Stop expanding
the custom ABP parser as the live engine. It remains as a constrained reference implementation
and its fixtures continue to run.

## Alternatives evaluated

| Option | Fit and tradeoff | Decision |
| --- | --- | --- |
| Extend our Kotlin parser | No native toolchain, but every new syntax/precedence feature becomes our maintenance burden. Its narrow support had rejected full sources, especially exceptions. | Retain exact HOSTS behavior; replace live ABP matching. |
| Brave adblock-rust | Native network engine used by Brave; ABP/uBO features, regex, exceptions and future cosmetics APIs. MPL-2.0. Needs JNI, four ABI builds and explicit native lifetime management. | Selected. |
| Ghostery adblocker 2.20.3 | Maintained MPL-2.0 JS/TS engine. A local prototype ran it in Rhino 1.9.2 interpreter mode after ES5 transpilation, UTF-8 adapters and explicit little-endian typed arrays. Correct block/allow fixtures, but full-list startup cost was too high for our synchronous restoration path. | Not selected for this Android runtime. |
| AdGuard tsurlfilter | Maintained TypeScript engine, GPL-3.0. Requires a suitable JS runtime and adaptation from its browser-extension integration; it does not remove the runtime problem measured above. | Not selected. |
| Adblock Plus Android SDK | Android JNI/WebView integration, GPL-3.0. Its documented SDK WebView also owns interception/cookie behavior and enables JavaScript; that is a wider integration change for our current networking and planned independent NoScript controls. Documentation uses JCenter-era dependency examples. | Not selected. |
| Community adblock-rs-kt-wrapper | MPL-2.0 thin wrapper, but adds an independent wrapper dependency and a JDK/JVM-21 build target. | Use the upstream Rust crate directly with our own narrow bridge; do not import that wrapper. |

License declarations were checked in upstream repositories. This decision records component
licenses; it does not change the app's own licensing. Distribution includes engine/dependency
notices and exact source archive links in Settings → Open source licenses → Native filtering notices. Cargo.lock
pins all native dependency versions and checksums. License supplements identify source-archive
omissions; the notice generator rejects HTML challenge/error pages.

## Measured prototype evidence

Both prototypes used the same downloaded EasyList text (2,049,579 bytes). It is an ignored
evaluation artifact, not a bundled list or a CI network dependency.

- Ghostery/Rhino interpreter: approximately 9.2 seconds to compile the full list on this desktop.
- Native release bridge: approximately 50 ms in the final audit, versus approximately
  0.64 seconds in an unoptimized native build. These are directional desktop measurements,
  not rigorous comparative benchmarks or Thor performance claims.
- The final release audit completed 10,000 known-script network checks in approximately
  102 ms (including conservative unknown-method checks and document allowance lookup).
- The final adapter audit accepted 49,354 network rules, skipped 27,896 non-active/unsupported
  entries, and passed its activation guard. Counts vary as upstream lists change. The guard
  initially found popup/CSP exceptions; excluding those non-installed channels as pairs fixed
  the adapter interpretation without silently dropping resource allow exceptions.

## Adapter contract

`MaintainedFilterRules` combines exact HOSTS rules with an immutable native ABP engine.
Native allow exceptions can override HOSTS blocks across sources. `$badfilter` and `$important`
precedence are evaluated upstream across the complete selected ABP source set. Original source
indices and line numbers are preserved by replacing omitted lines with blanks before compiling.
Native handles are registry IDs backed by Arc/Mutex, never exposed raw pointers. JVM receivers
remain live through JNI calls; explicit close is used for temporary validation engines and
finalization releases superseded snapshot engines after they become unreachable.

Supported network matching includes wildcard/URL/path anchors, regex, domain/party scopes,
types, method restrictions, ordinary exceptions, important rules and badfilter. Explicit
`@@...$document` rules are checked against the current page and allow that page's resources;
generic resource allow rules do not automatically become page-wide allow rules. Unknown types
and methods are conservative: a block must survive checks for all possible categories/methods.
Missing/invalid page context does not activate ABP rules; context-free exact HOSTS rules remain.

Popup-only, cosmetic-hide, CSP/header, redirect/replacement, removeparam/rewrite and scriptlet
actions are **not installed** in this slice. Their blocks and corresponding channel exceptions
are omitted together, with skip diagnostics. Mixed unsupported popup/resource exceptions still
reject a source. An unrecognized resource exception, unknown conditional capability or unexpanded include makes the
candidate unsafe: retain its last good source and show the failure. This is not a claim of full
uBO, AdGuard, cosmetics or browser-extension compatibility.

The first-party compatibility exemption is narrowed only for enabled ABP rules: same-site
subresources can now be checked by the native scoped engine. Exact HOSTS rules still cannot
block the site's own page/subresources, and already-loaded main documents keep their previous
compatibility exemption. Site Off, temporary modes and explicit resource exceptions precede
both matchers. Navigation queue behavior is unchanged. NoScript remains inactive.

## Sources and migration

### Thor follow-up: repository line guard

The first device update rejected EasyList and uBlock filters before engine parsing. The native
audit had not exercised repository limits: the saved EasyList had a 4,316-character line, and
the fetched uBlock file a 4,292-character line, exceeding the earlier 4,096-character limit.
The repository accepts up to 65,536 characters/line, 12 MiB/source, 400,000 lines/source,
64 MiB combined source text and a 1,000,000-supported-rule active budget. Unknown validation
counts conservatively fall back to raw line counts. Comments and skipped cosmetic entries
in already validated sources do not consume the network-rule budget. It never splits or truncates a rule. Length
failures report the exact line number, observed length and limit; activation failures report
the first unsupported exception/directive location when available.

An offline full-path audit task now runs refresh plus cold-cache reconstruction, rather than
only native compilation. The saved EasyList passed with 49,354 accepted network rules and
27,896 skipped entries, preserving the original text exactly. The raw uBlock file initially
passed the length gate but was rejected at its first conditional.
The subsequent compatibility work below addresses that separate failure.

### Subscription compatibility follow-up (November 2026)

Built-in subscriptions now use publisher builds rather than source fragments. uBlock Ads and
Unbreak use the official uAssetsCDN compiled lists (includes already expanded); AdGuard Base,
Annoyances, Russian and Spanish/Portuguese use the official Chromium subscriptions. Cookie,
Indian and ABPindo URLs are repaired. Existing selected URLs migrate to their replacements
without enabling other sources; last-good raw caches are carried to replacement IDs and
revalidated before use. The nonfunctional FastForward and Sorrow-San built-in URL
entries are removed; their disk caches are not deleted and custom subscriptions remain supported.

Known `!#if` / `!#else` / `!#endif` expressions support negation, grouping, AND and OR, with
bounded tokens/nesting and original line numbers. The adapter declares Chromium/mobile true;
extension identities, HTML filtering, stylesheet injection and IP-address matching are false.
Unknown capabilities, malformed blocks and active unexpanded includes reject the candidate.
Safari content-blocker affinity hints and decorative comment headings are inert metadata.
No runtime includes are fetched and cached source text remains unchanged.

Redirect-rule exceptions without a replacement, CNAME uncloaking, URL skipping, popunder,
permissions, cookie modification, JS injection and Stealth modifiers are omitted together
with their non-installed blocking/action channels. `$urlblock` is represented as a page-level
network allowance. `$genericblock` selects an engine containing positively page-scoped blocks
and normal exceptions, suppressing generic ABP and exact HOSTS blocks only on matching pages.
Unscoped filtering elsewhere is unchanged. Cosmetic rules and scriptlets are still not installed.

Upstream lacks the strict-party and denyallow scopes used by a few resource exceptions.
Only those exceptions receive a conservative broader allowance: supported URL/type/domain/
method scopes are retained, unsupported constraints removed. Source details report the count
and the limitation explicitly. Blocking rules with these unsupported constraints remain
omitted; arbitrary unknown resource exceptions still reject the source. This can allow extra
requests, and is deliberately not exact uBO parity. Regression fixtures protect these limits.

### Startup, settings and regular-session restoration

Validation-only passes parse and collect metadata without building matching engines. Identical
source content reuses its validation result, and identical active records reuse their engine.
Cold startup restores a verified compiled snapshot when its raw-content fingerprint matches;
cache misses validate and compile off the UI thread. Both paths hold the first navigation
until ready. See [startup architecture and measurements](filter_startup_performance.md).
Settings initializes asynchronously; list toggles build
one replacement in the background while requests and status readers retain the published
snapshot. Incognito reader recompilation also runs off the UI thread in IPC message order.
Large source sets still cost CPU and memory; responsiveness and total load time need Thor checks.

Local validation passed 319 JVM tests and 6 Rust regressions, plus debug, instrumentation-APK
and minified release builds. All 23 current remote built-ins passed individual repository
refresh and cold-cache reconstruction; combined activation passed with 741,958 supported rules
from 37,525,225 downloaded bytes. This is desktop validation, not a Thor timing/memory benchmark.
The release APK includes all four native ABIs and filtering license notices. Device tests were
compiled; the updated release still needs the Thor checks in the testing guide.

Regular tabs restore from disk when memory is empty even if Android supplies an Activity saved
state Bundle after process death. Requested URLs are persisted before a delayed initial load;
late WebView teardown callbacks cannot overwrite the saved page with `about:blank`. Regular
mode restores the selected tab, while private sessions continue to start fresh after process death.

### Android heap crash and recovery follow-up

Emulator Logcat confirmed an `OutOfMemoryError` during update publication: the JNI source
payload's combined Gson tree/string attempted a 53,477,384-byte allocation on a 192 MiB Java
heap. Reopening repeated compilation from the already downloaded cache. Navigation and filter
controls waited for initialization, explaining the blank page and disabled Settings controls.
Desktop source audits had not exercised this Android heap limit.

Source strings now pass directly through JNI arrays, retaining original source IDs and line
numbers. No combined source JSON or Java list of every source line is constructed. Only small
native decisions/metadata use JSON. HOSTS uses a sorted exact-match index with compact source/
line arrays rather than a full ABP rule object and collection per hostname; domain, alias,
normalization and exception precedence remain covered by regressions. Cache reads/writes and
SHA-256 durability checks stream rather than building extra complete JSON/byte copies.
Identical downloaded text reuses the published engine even when freshness timestamps advance.

Cold-load memory failures publish a visible degraded state and finish initialization so users
can browse, change source selection, clear rules or retry. An update memory failure retains
previous active rules, reports failure and does not advance their freshness. The source cache
is preserved for retry. Settings displays the health warning; browsing shows a recovery notice
when rules are unavailable. Recovery must not resurrect a cleared/stale generation.

Device regression coverage includes approximately 30 MiB of repeated raw-source input and an
explicitly opted-in test using the emulator's existing cached selection: cold initialization,
Force Update, page navigation and enabled Settings controls. The opt-in test preserves app data
and performs an actual source update. On November 3, 2026, the user confirmed that the updated
build works on Pixel 8 Pro. Thor validation of this memory-recovery follow-up remains pending.

Local follow-up validation passed 326 JVM tests and 6 Rust tests. On the API 33 x86_64 emulator
that reproduced the crash, both the large-source device test and the existing-cache/update/UI
test passed; a fresh-process rerun passed as well. Java heap readings were 71,870,128 bytes
after cached startup and 102,634,944 after update against a 201,326,592-byte limit (samples,
not peaks). Some individual source updates still reported failures; completing this memory
regression does not claim every subscription updated successfully.

The final emulator update reported three separate transport failures: AdGuard Base,
Annoyances and Russian returned Android TLS `BAD_DECRYPT` read errors. These were download
failures, with no new filter-allocation crash or unavailable-engine health warning. Other
sources remained active (664,134 supported rules in that sample). Physical-device comparison
is needed before treating this emulator TLS behavior as a general source/downloader defect.

The R8 release was separately installed with a local test signature and checked through its
actual UI: cold navigation, Settings controls, Force Update and a second cached restart passed.
The unchanged debug instrumentation runner cannot instrument the minified release because its
target-library dependencies are obfuscated/removed; its missing `androidx.tracing.Trace` error
was a test-harness failure, not a recurrence of the filter allocation crash. Release UI checks
therefore ran without that runner. The emulator is returned to the debug build afterward.

New configurations enable bundled HOSTS, Peter Lowe, AdAway and EasyList. Existing explicit
selections—including the earlier migrated three-source defaults—are preserved. Existing users
enable EasyList in regular Settings → Manage Custom Rules, then Force Update. Private Force
Update uses the same regular-process writer and selected source set, then reloads its own
snapshot. Clear tombstones and source disable/restart behavior are unchanged. Cached source
text is revalidated with the maintained engine on compiled-cache misses; verified matching
compiled snapshots can be restored directly. The legacy flattened cache is still not imported.

Native load/compile failure rejects the affected source instead of flattening it or bypassing
the exception guard. Runtime native errors are surfaced in Settings and allow affected requests:
applying a HOSTS block after an exception lookup fails could reintroduce overblocking.
Request tracing retains its host-only policy and can show native source/
line matches. Diagnostics may lack a precise source location if upstream optimization fuses rules.

## Builds and validation gate

On November 3, 2026, Thor release validation confirmed that EasyList updates successfully
after the source line-limit fix and that adblocking works. Issues with other lists remain
open for follow-up; this result does not establish compatibility with every source.

Gradle builds a real host JNI library for JVM tests and Android libraries for arm64-v8a,
armeabi-v7a, x86 and x86_64. Toolchain: Rust 1.99.1 and Android NDK 29.0.14206865, minimum
native API 24. Android links use 16 KiB maximum page alignment; compressed JNI packaging avoids
AGP 8.2's uncompressed-library ZIP alignment limitation. No native binaries are checked
in. CI installs the pinned toolchain/targets and runs Rust plus native-backed JVM regressions,
then compiles device tests. The local Windows toolchain is isolated under `.tools/rust`,
outside Gradle build outputs, so Clean Project does not delete Cargo or Rust. Run
`powershell -ExecutionPolicy Bypass -File scripts/setup-filtering.ps1` once, then Sync Gradle
in Android Studio. The script verifies the official installer checksum and installs the
pinned GNU host toolchain and all four Android targets without changing global PATH.

Thor must validate native loading/R8, startup and update responsiveness, video playback and
login compatibility, same-site scoped filtering, cross-source allow rules, saved site Off after
restart, incognito updates, display restoration and the actual affected pages. Keep System
Default DNS for the first comparison, then repeat with the selected DoH provider.

WebView still does not expose a complete frame/initiator tree or every service-worker/redirect
request. Matching uses the current top-level page as source context; this is not full extension
frame-context parity. The existing DoH proxy response/header issues are separate. Cosmetics,
scriptlets and NoScript adapters remain subsequent work after this device gate.

## Primary sources

- [uBlock conditional and modifier syntax](https://github.com/gorhill/uBlock/wiki/Static-filter-syntax)
- [uBlock official subscription catalog](https://github.com/gorhill/uBlock/blob/master/assets/assets.json)
- [AdGuard published subscription catalog](https://filters.adtidy.org/extension/chromium/filters.json)
- [AdGuard page exception and modifier semantics](https://adguard.com/kb/general/ad-filtering/create-own-filters/)
- [Brave engine and feature documentation](https://github.com/brave/adblock-rust)
- [Brave MPL-2.0 license](https://github.com/brave/adblock-rust/blob/master/LICENSE)
- [Ghostery engine](https://github.com/ghostery/adblocker)
- [Ghostery license](https://github.com/ghostery/adblocker/blob/master/LICENSE)
- [Rhino releases and runtime changes](https://github.com/mozilla/rhino/releases)
- [AdGuard tsurlfilter](https://github.com/AdguardTeam/tsurlfilter)
- [AdGuard license](https://github.com/AdguardTeam/tsurlfilter/blob/master/LICENSE)
- [Adblock Plus Android integration](https://github.com/adblockplus/libadblockplus-android)
- [Community Brave Android wrapper](https://github.com/mlm-games/adblock-rs-kt-wrapper)
