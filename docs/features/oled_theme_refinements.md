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

## DNS review — proposal only

The current provider chooser remains the legacy radio-list sheet, with provider
name, description and raw IP addresses. Selecting a provider saves immediately and
then offers a browser restart. Its UI now inherits the accent/black dialog palette,
but its structure and behavior are unchanged in this branch.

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
