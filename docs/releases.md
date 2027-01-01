# APK releases

The first released preview was **0.1.0**, tagged `v0.1.0`. **0.1.2** (code 4) adds
the in-app updater and is the baseline for testing subsequent public updates.
Install it manually when upgrading from 0.1.0 or 0.1.1, which lack the updater.
**0.1.4** (code 6) adds daily startup checks and retains a verified APK through
Android's installation-permission screen. These changes take effect after 0.1.4
is installed; an update initiated by 0.1.3 still uses 0.1.3's installer flow.
`version.properties`
is the source of truth for Android's display version and integer update code.
The first release uses code 2, above the historical development APK code 1.
The application ID stays `com.squirrelly.slimbrowser`, preserving data and
integrations when updating an installation signed with the same key.

## One-time signing setup

Use the existing Android Studio release keystore so CI APKs can update existing
installs. Do not create a new key per workflow run or use the debug key.
From PowerShell with JDK 17 and an authenticated GitHub CLI:

```powershell
.\scripts\setup-release-signing.ps1 -Keystore 'C:\path\to\existing-release.jks'
```

The command securely prompts for the alias and passwords, validates the keystore,
and sends four repository Actions secrets directly through stdin:

- `ANDROID_KEYSTORE_BASE64`
- `ANDROID_KEY_ALIAS`
- `ANDROID_KEYSTORE_PASSWORD`
- `ANDROID_KEY_PASSWORD`

Passwords are not command arguments, chat messages, or tracked configuration.
GitHub Settings → Secrets and variables → Actions is an alternative for entering
the same values. Keystore base64 is secret material, not encryption. Never commit
it. Back up the keystore and passwords offline; losing the signing identity can
prevent future updates. Android Studio's remembered password is not exported by
this script. Recover it through your credential-management process if necessary.

## Cut a release

1. Update both values in `version.properties`: a stable `major.minor.patch` name
   and a strictly increasing `versionCode` for each release.
2. Merge and pull `main`, then wait for its Android tests to pass.
3. Tag the tested main commit and push the tag:

   ```bash
   git switch main
   git pull --ff-only origin main
   git tag -a v0.1.4 -m "Slim Duo Browser 0.1.4"
   git push origin v0.1.4
   ```

`.github/workflows/release.yml` runs only for version tags or a manual retry of
an existing tag. It rejects mismatched version/tag pairs and commits outside
`main`, runs native/JVM/playback regressions, compiles device tests, and builds a
minified universal release APK for ARM64, ARMv7, x86 and x86_64.

The workflow aligns, signs and verifies the APK, checks its application ID and
versions plus all four filtering libraries, then uploads the verified files.
Signing credentials are available only to the signing/check steps; the temporary
keystore is removed on exit. No unsigned or debug APK is published as a release.
Gradle dependencies and Robolectric runtimes reuse the existing CI cache scheme.

The publish job alone has repository write permission. It creates a draft,
uploads the complete assets, and publishes it. Failed upload/publish runs can be
retried against the draft; an already published release is never overwritten.
Do not move released tags. Fix the problem in a new version instead.

## Downloads and verification

The GitHub Release contains:

- `Slim-Duo-Browser-v0.1.4.apk`: the installable signed universal APK.
- `.apk.sha256`: SHA-256 checksum with its filename.
- `.json`: version, Android version code, commit, application ID and APK checksum.
- `signing-certificate.txt`: the public signing certificate fingerprint and
  APK signature verification report.

The certificate fingerprint identifies the signer; a checksum alone does not
prove who produced an APK. Android checks the signing identity when updating.
The repository is currently private, so release downloads require repository
access. Publishing a release does not make the repository or APK publicly visible.

## Source and licenses

Release notes link to the matching source tag and build instructions. Make the
corresponding source, including the build scripts and pinned dependency
information, available to APK recipients at no additional charge. The APK includes the app license
and third-party notices under **Settings → Troubleshooting & about → Open source
licenses**.

When Android dependencies change, refresh `licenses/android-runtime-notices.txt`
from `./gradlew :app:dependencies --configuration releaseRuntimeClasspath` and
check the resolved artifacts for license and attribution notices. For changes to
the Rust dependencies, regenerate the native notices as described in
[Testing](testing.md).

Install over the existing release APK to preserve data. Never uninstall merely
to bypass a signature mismatch; investigate which key signed each build first.
Use `scripts/install-thor.ps1 -ApkPath <downloaded-apk>` for USB installation.

## Checking for updates

Open **Settings → Troubleshooting & about → Check for updates**. The check runs
on demand and compares the installed Android version code with metadata for the
latest public GitHub Release. While the repository is private, use **Open GitHub**
and sign in with an account that has repository access to view the signed APK.

For an available public release, choose **Download update**. The download is
user-initiated, displays progress, and can be cancelled. Closing Settings cancels
an active download. Updates never use browser cookies or embedded GitHub tokens;
private releases still require the **Open GitHub** browser fallback. Making the
repository public is a separate maintainer decision.

Before **Install update** is offered, the app checks the release SHA-256 checksum,
verifies the APK signature using Google's `apksig` library, and checks that the
package ID, version name and version code match the release. The APK must be newer
than the installed version and use exactly the same signing certificates as the
installed app. Debug builds cannot install APKs signed with the release key.
Signing-key rotation is deliberately unsupported in this first implementation.
The checksum detects a corrupted download; the installed signing key is the
independent trust anchor. No signing identity from release metadata is trusted.

The app rechecks verification before every installer handoff. On Android 8 or
later, allow installation from Slim Duo Browser when prompted. From 0.1.4,
returning to the app re-verifies the cached
APK and opens Android's installer, even if Settings closed while granting permission.
The user-approved handoff survives Activity recreation/process restart for up to
24 hours; it stores only a bounded cache filename, release identity/checksum and
regular/private owner. A denied permission leaves it pending, and repeating the
same update flow reuses that APK. Missing/expired/already-installed or malformed
records are discarded; explicitly cancelling the app's install confirmation clears
its pending request, while the module closing for system permission preserves it.
Failed verification cannot launch the installer. Android
performs the final verification and asks for consent. Updating in place keeps app
data; never uninstall to bypass a signature error.

APKs are streamed into app-private cache with a 256 MiB limit and a five-minute
download timeout. Only HTTPS GitHub and its release-asset hosts are accepted,
including redirects. Failed/cancelled partial files are removed. Verified files
are shared through a read-only, temporary FileProvider grant restricted to the
update directory. Files older than 24 hours are removed on the next download;
Android may also reclaim this cache. There are no automatic installs, persisted
download jobs or periodic background requests. Only a previously approved
installer handoff is retained across process death; interrupted downloads are
still cancelled and must be started again.

### Daily startup checks (0.1.4)

Published 0.1.2 and 0.1.3 support manual checks. Version 0.1.4 additionally
enable **Check for updates on startup** under **Settings → Troubleshooting & about**.
Opening/returning to the regular browser starts a separate IO task, at most once
per rolling 24 hours across restarts. Attempts are recorded before the request,
including offline/failing attempts, to avoid repeated requests on every reopen.
Clock rollback permits a fresh attempt rather than suppressing checks indefinitely.

Neither filter initialization nor page navigation awaits this task. Only a newer,
valid release produces a small notice after navigation is released and the browser
is foregrounded outside fullscreen. Tap the notice to open the shared Settings
updater and recheck manually; **Later** or its 12-second timeout dismisses it.
The app retains an undismissed result through Activity recreation/backgrounding,
and defers the notice during fullscreen. Disabling startup checks cancels the
active check and clears its notice. Manual checks bypass the daily gate and work
with this switch off. Download/install still require explicit user actions.

Automatic checks never run from incognito. Its Settings displays the app-wide
switch read-only and retains manual checks. Failures, unavailable/private feeds,
rate limits and malformed metadata stay silent during startup. Only public release
metadata is requested; browser cookies and page information are not sent.

Validation before publishing: install an older signed updater build and publish
a newer release with its APK and JSON metadata. Check progress, cancellation,
unknown-source permission, installer confirmation, retained data and account login
on Thor and Pixel. An equal/newer installed build must not offer a download.
The repository and releases are public. Anonymous downloads, checksums and signing
identity were verified for 0.1.2 and 0.1.3. The user reported that the Pixel's
0.1.2 → 0.1.3 in-app update worked, apart from having to repeat the download after
the first unknown-source permission grant. The 0.1.4 permission-return fix
above addresses that interruption; its physical retest remains outstanding.

Pre-release verification passed all 695 JVM tests, seven emulator update/Settings
regressions and minified release assembly. Native touch checks wait for visible,
stable control bounds before clicking; the original click constraints remain in
place. Physical startup-notice and permission-return validation on Thor/Pixel is
still required using a newer signed APK. Published v0.1.3 remains unchanged.
