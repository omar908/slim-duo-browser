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
notices and exact source archive links in Settings → Filtering engine licenses. Cargo.lock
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
reject a source. An unrecognized resource exception or conditional list directive makes the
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
The repository now accepts up to 65,536 characters/line while retaining 6 MiB/source,
150,000 lines/source and the aggregate budgets. It never splits or truncates a rule. Length
failures report the exact line number, observed length and limit; activation failures report
the first unsupported exception/directive location when available.

An offline full-path audit task now runs refresh plus cold-cache reconstruction, rather than
only native compilation. The saved EasyList passed with 49,354 accepted network rules and
27,896 skipped entries, preserving the original text exactly. The fetched uBlock file passed
the length gate but was rejected for an unsupported conditional directive at line 19. That
separate compatibility guard remains intentional; this adapter does not implement all uBO
list preprocessing or scriptlets. Use EasyList for this validation, not the complete uBlock list.

New configurations enable bundled HOSTS, Peter Lowe, AdAway and EasyList. Existing explicit
selections—including the earlier migrated three-source defaults—are preserved. Existing users
enable EasyList in regular Settings → Manage Custom Rules, then Force Update. Private Force
Update uses the same regular-process writer and selected source set, then reloads its own
snapshot. Clear tombstones and source disable/restart behavior are unchanged. Cached source
text is revalidated with the maintained engine; the legacy flattened cache is still not imported.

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
then compiles device tests. The local portable Windows toolchain is isolated under app/build.

Thor must validate native loading/R8, startup and update responsiveness, video playback and
login compatibility, same-site scoped filtering, cross-source allow rules, saved site Off after
restart, incognito updates, display restoration and the actual affected pages. Keep System
Default DNS for the first comparison, then repeat with the selected DoH provider.

WebView still does not expose a complete frame/initiator tree or every service-worker/redirect
request. Matching uses the current top-level page as source context; this is not full extension
frame-context parity. The existing DoH proxy response/header issues are separate. Cosmetics,
scriptlets and NoScript adapters remain subsequent work after this device gate.

## Primary sources

- [Brave engine and feature documentation](https://github.com/brave/adblock-rust)
- [Brave MPL-2.0 license](https://github.com/brave/adblock-rust/blob/master/LICENSE)
- [Ghostery engine](https://github.com/ghostery/adblocker)
- [Ghostery license](https://github.com/ghostery/adblocker/blob/master/LICENSE)
- [Rhino releases and runtime changes](https://github.com/mozilla/rhino/releases)
- [AdGuard tsurlfilter](https://github.com/AdguardTeam/tsurlfilter)
- [AdGuard license](https://github.com/AdguardTeam/tsurlfilter/blob/master/LICENSE)
- [Adblock Plus Android integration](https://github.com/adblockplus/libadblockplus-android)
- [Community Brave Android wrapper](https://github.com/mlm-games/adblock-rs-kt-wrapper)
