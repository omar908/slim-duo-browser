# Slim Duo Browser

An Android handheld browser focused on a fast, fluid and comfortable browsing experience.

On the AYN Thor, the lower display can host tools such as Links, History, and
Playback while the main page stays on the upper display. On a single-screen
device, browser tools open in a bottom sheet. Website compatibility depends on
the Android WebView installed on the device.

For an installable preview, open [GitHub Releases](https://github.com/omar908/slim-duo-browser/releases)
and download the signed APK from the release assets. Open the APK in Android's
package installer. To update, install the newer release over your current copy
signed with the same key so Android can keep your app data.

Starting with **0.1.2**, you can also use **Settings → Troubleshooting & about →
Check for updates** to download and verify a newer release, then approve its
installation through Android. Install 0.1.2 manually first if you are coming from
an older version. This is an early preview; see the roadmap for ongoing work.

Starting with **0.1.4**, regular browsing also checks for updates once per day
without delaying startup. You can turn this off under Troubleshooting & about;
downloads and installation still need your approval.

Start with the [purpose and principles](docs/purpose_and_principles.md), which describe the
product's enduring beliefs separately from its technical decisions.

See the [product roadmap and backlog](docs/prioritized_backlog.md) for current focus,
deferred capabilities and paused research.

## License

Project-owned code and assets are licensed under [GNU GPL version 3](LICENSE)
(`GPL-3.0-only`).
Bundled dependencies and data retain their own terms. See the
[third-party notices](licenses/android-runtime-notices.txt) and
[native filtering notices](native/filtering/licenses/filtering-notices.txt).

## Technical documentation

- [Testing and validation](docs/testing.md)
- [Tagged APK releases and signing setup](docs/releases.md)
- [App identity and launcher artwork](docs/design/slim-duo-browser/README.md)
- [Built-in filtering and site policies](docs/features/adblock_noscript_webview_spec.md)
- [Bottom-screen module host](docs/features/bottom_screen_plugin_host.md)
- [Reusable Settings module](docs/features/reusable_settings_module.md)
- [History, search and retention](docs/features/history_module.md)
