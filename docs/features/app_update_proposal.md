# In-app updates: discussion draft

No updater is implemented by this work. First choose official release channels:
direct signed APKs (for example GitHub Releases), Google Play, or both.

## Common experience

Start with **Check for updates** under Settings → Troubleshooting & about. Show the
installed and available versions, release notes, download size, and an explicit
Download/Install action. Let the user continue browsing/watching while downloading;
never force an install or interrupt playback. A later opt-in periodic check can
reuse the same updater. Keep downloads and release metadata out of browsing history.

Keep the existing application ID and release signing identity so updates preserve
app data and integrations. The current build still declares versionCode 1 and
versionName 1.0; official releases need increasing versionCode values and explicit
version names. Securely back up the release signing key before release automation.

## Direct APK distribution

A small release-provider adapter can fetch trusted HTTPS release metadata and a
signed APK, stream it to private storage, then invoke Android's installer after
user confirmation. Preflight the package ID, versionCode, compatible SDK/ABI, and
signing certificate/lineage before offering installation. A checksum detects a
damaged download; it does not replace signature authentication. Handle cancellation,
network loss, permission denial, and interrupted installs without losing app state.

Use public official release endpoints without embedding repository credentials.
Separate stable releases from optional prerelease builds. Manual signed APK upload
can be the first release process; signing keys do not need to move into CI merely
to support update checks. No installer permissions or release workflows are added
before this design is agreed.

## Google Play distribution

Use [Play In-App Updates](https://developer.android.com/guide/playcore/in-app-updates)
for the Play-distributed build. Prefer its flexible flow for normal updates.
Direct APK self-update behavior must not be assumed suitable for the Play build;
review distribution policy and separate channel capabilities before release.

Android's [signing guidance](https://developer.android.com/studio/publish/app-signing)
explains signing continuity and sharing signing identity across stores. Plan this
before opting into Play App Signing if cross-channel updates are desired.

## Decisions still open

- Official distribution channel(s) and first version/release naming.
- Manual-only checks initially versus opt-in automatic checks later.
- APK asset layout (universal or per-ABI) and stable/prerelease availability.

After agreement, implement this on its own branch with upgrade tests from a prior
signed release, validating preserved settings, history, session state, and MAL login.
