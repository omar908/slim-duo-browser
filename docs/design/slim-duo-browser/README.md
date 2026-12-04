# Slim Duo Browser identity

The approved artwork is [the user-edited SVG master](icon-concept-a.svg): a white,
outlined S with paired-panel character on black. Its open ends intentionally follow
the chosen artwork, regardless of the exploratory sheet's "closed outlines" label.
The original expanded path is preserved in the master and Android resources.

## Launcher resources

Run from the repository root after changing the master geometry:

```sh
node scripts/export-launcher-icons.mjs
```

The dependency-free exporter produces:

- Android 7.x/API 24–25 vector fallbacks, including the rounded-square master and
  a circular round-icon variant.
- Android 8+/API 26 adaptive icons with a full-bleed black background and a separate
  transparent foreground. The master path is scaled uniformly around its center;
  its curves and proportions are unchanged.
- Android 13+/API 33 adaptive definitions with a monochrome layer referencing the
  same transparent foreground. Compatible launchers choose themed colors; the black
  tile is not part of the monochrome mask.

The foreground uses 60% of the master's coordinate scale, centered in a 108dp
layer. This keeps the roughly 48×49dp mark inside the circular 66dp safe area rather
than baking the SVG's rounded tile into every launcher shape. See
[Android's adaptive icon guidance](https://developer.android.com/develop/ui/compose/system/icon_design_adaptive).
Generated vectors are committed; Node is only needed to regenerate them, not to
build or run the app. No raster assets or additional runtime libraries are needed.

## Visible name and update compatibility

The application label, empty/unsupported page title fallback and direct-media
"Open in …" action use the shared **Slim Duo Browser** name. Existing activity
labels such as Incognito retain their purpose-specific wording.

This is a branding update, not a new application or storage migration. Preserve:

- Application ID/namespace `com.squirrelly.slimbrowser` and existing activity names.
- The existing release signing key; update in place without uninstalling.
- Provider authority `com.squirrelly.slimbrowser.provider` and external contracts.
- MyAnimeList client registration and redirect
  `com.squirrelly.slimbrowser://myanimelist-auth`.
- Private-session process/action identifiers, WebView profiles and data directories.
- Preferences, database names, cookies, site policies and saved module state.

Internal project/package/style names intentionally keep their existing identifiers.
There is no data-clearing or migration code in this change.

## Validation

Automated coverage checks the application label and stable package/provider/OAuth
entry points, private-session process isolation, and legacy/adaptive/themed resource
selection. Device rendering tests check that the foreground remains hollow, fits
the safe circle and produces the same alpha mask when tinted for themed icons.

Local checks on 2026-12-03 passed the five branding compatibility cases (including
resource selection on API 24, 26 and 33) and the full 521-test JVM suite. The two
API 35 emulator rendering tests passed after adjusting foreground padding; the
actual Android-rendered launcher preview was inspected at 192, 96 and 48 pixels.
An in-place emulator update retained a temporary app-private data marker, which
was removed after verification. This is separate from validating existing user
sessions with the signed release on physical devices.
Final debug/instrumentation and release builds passed, including release vital lint;
the built APK reports `Slim Duo Browser` under the existing package identity.

The user validated the signed release on both Thor and Pixel on 2026-12-03:
the name and icon look correct, existing app data is intact, and the existing MAL
login remains connected. This completes the physical-device gate for BRAND-01.
The following checklist remains useful for future artwork or branding updates;
individual launcher/theme combinations are not separately claimed as tested:

1. Build a fresh signed release using the existing key. Install it over the current
   app; do not uninstall or clear storage.
2. Confirm one existing launcher entry now shows **Slim Duo Browser** and the new S.
   Check its app-drawer label, launcher shape and cold-start appearance.
3. On Pixel, enable themed icons in launcher settings and check the S remains
   recognizable in light/dark themes. Theme availability depends on the launcher.
4. Verify saved tabs/history, Shortcuts, site policies, settings and the existing
   MAL connection remain. Check both regular and private browsing.
5. On Thor, check module opening/restoration and the icon on the launcher(s) used
   for both displays.
