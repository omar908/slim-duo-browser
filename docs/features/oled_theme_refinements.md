# OLED theme refinements

Branch: `codex/oled-theme-refinements`, based on merged main.

## Shared appearance

Appearance & screens → Appearance & display → **Accent color** replaces the old
System/Light/Dark selector in the shared Settings UI. Presets are Blue (default),
Green, Purple and Amber. The preference is app-wide, including regular and private
UI; it does not affect the isolation of browsing data, policies or Tracker accounts.
Existing legacy theme preferences are retained without a destructive migration.

`OledTheme` owns the persisted preset, native theme overlay, and palette values.
Settings/native module contexts use OLED-dark resources while retaining their base
Context/Activity ownership. Compose's shared module theme observes the same setting.
Native Settings controls update in place; choosing an accent does not recreate the
Activity, navigate the page, or restart the video. The module host and module content
use black backgrounds even when the device uses a light system theme.

Backgrounds remain #000000. Accent colors apply to interactive states and selected
containers, rather than tinting the entire surface. Body/help text remains neutral.
Destructive actions retain error colors; semantic Playback/mute and default-module
indicators retain their meaning. Web pages, posters, video, brightness, volume and
filtering policies are not restyled or modified.

Shared dialog contexts and builders receive the preset too, including custom dialog
content and filter/DNS list accents. Content-host bottom sheets retain their host
theme contract; they are not replaced with the alert-dialog overlay.

## Settings hierarchy

`SettingsEntries` keeps a preference and its help together. It draws a subtle inset
line only when one preference directly follows another preference. It uses spacing
around headings and outlined action/navigation buttons, with no redundant divider
around those elements. Collapsed sections continue to honor visibility. This applies
to the general Settings pages and the shared Clock/Battery/Idle editors.

## DNS review at the validated preset checkpoint

At the preset-validation checkpoint, the provider chooser was the legacy radio-list sheet, with provider
name, description and raw IP addresses. Selecting a provider saves immediately and
then offers a browser restart. Its UI now inherits the accent/black dialog palette,
and its structure and behavior were unchanged at that checkpoint. The follow-up below replaces its presentation.

Suggested follow-up for discussion:

- Present providers in the current Settings page pattern with one scrollable list,
  clear selected-state feedback, and compact name/description rows.
- Move technical endpoint/IP details into an expandable details area; retain Custom
  DoH URL and connection checks under Advanced.
- Clarify saved versus active state and restart requirements. The existing prompt
  says Apply Changes even though the selection was already saved. Do not alter DNS
  routing/restart behavior as an incidental styling change.

## Validation checklist

1. Thor and Pixel: select each accent, check active/pressed/disabled controls, then
   switch through Links, Tabs, History, Playback, Shortcuts and Tracker.
2. Backgrounds stay black; body text and destructive/semantic colors stay readable.
   Check while Android's system theme is light as well as dark.
3. Return to Settings and restart the app; the chosen accent persists. Private mode
   shares the UI accent without exposing regular account/history/policy data.
4. Keep a top video playing while changing accents below. Confirm no browser reload,
   Activity recreation or loss of Playback/Browse state.
5. Compare Blocking & privacy, module settings and Clock/Battery/Idle editors: help
   belongs to the right control, with no lines around headings or outlined actions.
6. Check dropdowns/dialogs and their custom content for contrast and correct hit areas.
7. Inspect DNS provider presentation, but use disposable sessions if changing DNS:
   its existing restart flow has not been redesigned.

Automated regression coverage includes preset persistence/fallback, native/dialog
palette agreement, contrast for all four presets, black surfaces under both system
modes, destructive/disabled states, selective separators/help grouping, and selecting
an accent without Activity recreation. Physical validation remains pending.

Verification: all 562 JVM tests pass, as do debug, instrumentation and release
builds including release vital lint. Four targeted emulator checks pass across the
final runs: actual-touch accent selection without Activity recreation, native Back
and the clock shortcut, compact Settings reverse scrolling/reopening, and secondary-
display dialog cleanup. The popup-selection check uses actual touch coordinates
because this emulator's popup rows don't expose an accessibility click action.
Thor and Pixel validation of the appearance remains pending.

## Thor and Pixel validation

The user confirmed on 2026-12-05 that the shared accent presets and refined Settings
separators work on both Thor and Pixel. This validates the preset/OLED refinements
above; DNS chooser changes and custom-color editing are subsequent work and have
not yet been device-validated.

## Follow-up: in-page DNS and custom color editor

This follow-up is not yet Thor/Pixel-validated.

DNS now presents its providers directly inside the DNS Settings page using a shared
`SettingsChoiceRow`. The whole row is selectable; the checked radio and selected
border identify the saved provider. The selected label says **Saved provider**, not
active provider. Raw endpoint/bootstrap information lives under Advanced → Provider
details. Custom DoH editing and the connection test remain under Advanced.

Choosing a different provider still saves immediately, matching the previous
behavior. The confirmation now says **DNS settings saved** and explicitly explains
that restarting is required to use it consistently for all traffic. Later preserves
the saved selection without restarting. DNS routing and client caching are unchanged.
The connection check is labeled as testing the current connection rather than
claiming to validate a newly saved provider before restart. Previously saved custom
providers remain selectable after switching to a built-in provider, and their URL
is retained when reopening the editor.

Accent color → **Custom color…** opens a draft-only editor with a saturation/value
square, hue slider, hex field and live control preview. The visual picker and hex
field update each other. RGB hex accepts #RRGGBB or shorthand #RGB, with or without
#. Partial/invalid input stays editable and cannot be applied. Cancel leaves the
stored preference unchanged; only Apply saves. Presets remain available and switching
to one does not discard the last custom color.

The exact requested RGB value is saved as hex. A shared readable palette derives
accent and selected-container colors for black backgrounds. Very dark colors are
lightened for readable contrast; the preview explicitly shows the applied hex when
it differs from the chosen color. The background remains opaque black and destructive
colors keep their semantic role. Both Compose and native controls use this palette;
native attached windows/controls are rebound when displayed without changing the
Activity or browser document.

Additional device checks:

1. Choose a DNS provider, inspect its selected row, choose Later, reopen Settings and
   verify persistence. Re-selecting the already saved provider should do nothing.
2. Inspect Provider details and custom URL editing under Advanced. Switch between a
   saved custom provider and a built-in one without losing the custom URL.
3. Open Custom color, drag the square/hue slider and edit hex. Verify both directions
   stay synchronized, including deleting/replacing a previously filled hex field.
4. Cancel a draft, then Apply another. Check restart persistence and switching back
   to presets. Compare native buttons/checkboxes/dialogs and Compose module controls.
5. Try a dark color and inspect the readable-color preview. Confirm pitch-black
   backgrounds, destructive colors, video playback and module state remain intact.

Follow-up verification: the full JVM suite and debug/instrumentation/release builds
pass, followed by focused picker-to-hex regression checks. Six targeted emulator
checks pass: custom hex Apply/Cancel without Activity recreation, in-page DNS
selection with Later, preset switching, native Back/clock access, compact scrolling,
and secondary-display dialog cleanup. The old DNS-sheet test now checks the Provider
details dialog, preserving its display-token and lifetime assertions. The picker
check waits for the menu callback's saved value before asserting selection.

Device validation confirmed the latest changes work on December 5, 2026. The
[complete instrumented audit](instrumented_test_suite.md) subsequently passed
89 cases with two explicit dataset-dependent skips and no failures; all 568 JVM
tests and release checks passed. The audit also repaired navigation-policy and
display-teardown regressions uncovered by running the entire suite.
