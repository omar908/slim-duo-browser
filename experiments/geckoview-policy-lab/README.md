# GeckoView policy lab

**Research only:** Android WebView remains VBrowser's production foundation. This lab is
retained for optional policy-delivery experiments, not as an engine-migration roadmap.
See the [product decision](../../docs/features/browser_engine_evaluation.md).

A separate experimental app for evaluating native response-policy hooks. It is **not** the
VBrowser browsing engine and does not import VBrowser policies, cookies, history or filter
caches. The production Gradle settings do not include this standalone build.

## Pinned environment

Evaluated on 2026-11-04 against Mozilla's stable Maven artifact:

| Component | Lab |
| --- | --- |
| App ID / label | `com.squirrelly.vbrowser.geckolab` / VBrowser Policy Lab |
| GeckoView | `159.0.20261102144711` |
| Build tooling | Gradle 9.8.2, Android Gradle Plugin 9.5.0, Java 17 |
| Android SDK | Compile API 37.2, min API 26, target API 34 |
| Gecko native ABIs in this artifact | arm64-v8a, armeabi-v7a, x86_64; no 32-bit x86 |

GeckoView's AAR metadata requires compile API 37.2. These requirements are deliberately
isolated from VBrowser's existing minSdk 24 / compileSdk 34 and Gradle/Kotlin setup. The lab
has no Kotlin source/plugin configuration, although the engine has Kotlin/AndroidX runtime
dependencies. This is not a production SDK, ABI, target-SDK or engine-migration decision.

## Build

The first build needs network access to Gradle, Google/Maven Central and Mozilla's repository,
plus an Android SDK with the required platform/build tools and accepted SDK licenses.
GeckoView is a substantial native dependency; allow time and disk space for the first build.
Do not open this directory as a module of the normal app; open it as a separate project or
use the commands below.

From the repository root on Windows:

```powershell
.\scripts\gecko-lab.ps1 -TcpLoopback
```

The helper copies the existing root `local.properties` only when the lab has no SDK config;
both files remain ignored. `-TcpLoopback` is the existing scoped JDK socket workaround;
omit it on machines without that issue. After dependencies are cached, add `-Offline`.
The helper scopes/restores JAVA_TOOL_OPTIONS and returns Gradle's exit code.

For a minified release build:

```powershell
.\scripts\gecko-lab.ps1 -TcpLoopback -Offline -Tasks assembleRelease
```

On other hosts, configure `ANDROID_HOME` or the lab's ignored `local.properties`, then use
`bash ./gradlew testDebugUnitTest assembleDebug assembleDebugAndroidTest` from this directory.
The lab wrapper pins and verifies its own Gradle distribution independently of the root wrapper.

The measured universal debug APK is 255.2 MiB and the minified unsigned release is 233.4 MiB,
including all three packaged ABIs. These are initial lab artifacts, not a production-size
estimate or an optimized per-device package. Native engine distribution size remains an
explicit evaluation cost.

## Install and run

Install the debug APK alongside VBrowser; it has a different package/signature namespace:

```powershell
adb install -r experiments/geckoview-policy-lab/build/outputs/apk/debug/GeckoViewPolicyLab-debug.apk
adb shell am start -n com.squirrelly.vbrowser.geckolab/.LabActivity
```

Wait for **Policy ready**, then tap **Run fixture suite**. Expected result: **COMPLETE 7/7 passed**.
The report is selectable for copying. Repeat the suite, fully close/reopen the lab, and repeat
on Pixel and Thor. If it fails, capture the report and `GeckoPolicyLab` / Gecko Logcat entries.
This initial lab is single-screen; it does not exercise Thor's production companion host yet.

The engine needs a different native runtime than Android WebView. A successful WebView CSP
diagnostic does not establish that these GeckoView fixtures pass on a particular device.

## What the suite proves

| Fixture | Evidence required |
| --- | --- |
| basic | Trusted external script runs; inline/event-handler/untrusted/eval execution fails; untrusted script never reaches the server |
| publisher | Publisher `script-src 'none'` remains effective; no trusted script fetch |
| multiple | Two original publisher CSP headers retain their intersection after the app policy is appended |
| frames | Same-origin frame and nested frame each allow their trusted external script and deny inline code |
| post | A real native form POST arrives with its exact encoded body and a fresh run nonce |
| redirect | A real 302 is followed to another origin; final location is correct and the first host's cookie is not forwarded |
| cookies | Native Set-Cookie / Cookie round-trip preserves the fresh fake HttpOnly cookie |

Fixtures are served by a bounded Java HTTP server bound to IPv4 loopback on a random port.
`127.0.0.1` and `localhost` form distinct fixture origins. Their HTTP allowance is scoped in
the lab network-security config. There is no response replay proxy, HTML rewriting, public
URL field, real login, production profile import, or user-supplied content.

The built-in background extension registers a fail-closed request boundary before its
native handshake. It accepts only the configured loopback hosts/port and appends CSP to
main/subframe responses without replacing publisher headers. Native navigation has the same
authority boundary and waits for a versioned configuration/nonce acknowledgement and a
registered header hook. The bridge is background-only: no native messaging permission for
content scripts. Its configuration contains fixture metadata, not real browser policies.

The native receive payload is JSON; for this pinned build the reply uses `GeckoBundle`, as
required by its callback serialization. An initial JSONObject reply failed the readiness
gate; it did not fall back to loading unprotected fixtures. The corrected bridge was tested
on real GeckoView. Bump the bundled extension's version when its assets change so
`ensureBuiltIn` updates the installed copy in a retained lab profile.

The fixture server and runtime live for the lab process, supporting Activity recreation.
Session/Activity callbacks detach on destruction; ending the app process releases the server.
The lab keeps its own Gecko profile and fake fixture cookies. Elapsed time in the report is
suite time, excluding runtime/extension startup. It is not a cold-start or large-rule benchmark.

## Automated checks

The helper builds the test APK too. On a test device:

```powershell
adb install -r experiments/geckoview-policy-lab/build/outputs/apk/androidTest/debug/GeckoViewPolicyLab-debug-androidTest.apk
adb shell am instrument -w -e class com.squirrelly.vbrowser.geckolab.PolicyLabInstrumentedTest com.squirrelly.vbrowser.geckolab.test/androidx.test.runner.AndroidJUnitRunner
```

One device test drives all seven cases in the actual engine. JVM tests cover the fixture
transport and native authority/readiness boundary. This is a separate test application;
the production CI workflow does not automatically build or run this opt-in experiment.

## Initial verification

Five lab JVM tests passed. The API 33 x86_64 emulator passed all seven actual-Gecko fixtures
through the device test, and the minified release UI independently reported **7/7 passed**.
The minified release also passed all seven again after a full process stop with its retained
lab profile/installed extension, exercising a fresh bootstrap port and acknowledgement.
Debug, instrumentation and release builds (including release lint/R8) passed through the
standalone wrapper/helper. The existing production test runner also passed its 361 JVM tests.
Its build scripts, app source and engine dependencies are unchanged.

Pixel/Thor execution of this separate lab is the next checkpoint. The seven cases establish
only the controlled behaviors listed above, not migration readiness.

## Explicit remaining gates

This does not yet establish TLS/secure-cookie behavior, HTTP authentication, uploads,
different policies after redirects, cross-origin frames, cached pages/Back/Forward,
workers/service workers, extension-process recovery or private sessions. Every initial
fixture uses no-store responses. It also does not integrate Rust AdBlock, source updates,
DoH, observed-resource controls, the real policy store, playback/fullscreen, link extraction,
production session restoration or dual screens.

After hardware acceptance, expand those fixtures, then evaluate a revisioned policy bridge,
real integration performance/APK size and engine-update maintenance before considering any
production engine abstraction or migration. See the
[engine evaluation](../../docs/features/browser_engine_evaluation.md) for the full acceptance gates.
