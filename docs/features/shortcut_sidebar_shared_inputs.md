# Shortcuts sidebar and shared module inputs

This follow-up on `codex/shortcut-editor-sharing` builds on the validated native
editor and JSON sharing foundation.

## One editor implementation

Links search and the Tracker episode count now use `ModuleTextField`, joining
Shortcuts, Tracker search, and History search. The native implementation remains
centralized in `ModuleTextField.kt`; `TrackerTextField` is a compatibility wrapper.
Links keeps live filtering and a Search keyboard action. Clearing a prefilled
query restores all links immediately.

The episode editor keeps its 56 dp height, compact width, centered numeric text,
10-character limit, red error outline above the episode total, and Done keyboard
action. Native input filtering rejects letters and limits length before the draft
callback, avoiding a mismatch between visible text and rejected model input.
The ± controls, pending difference, Save, completion prompt, and cancellation
behavior are retained. Same-text rebinding still preserves the native caret and
IME composition. Both shared keyboard flags avoid the separate fullscreen/extracted
keyboard editor. The configured action is read through updated state so a reused
editor does not retain a stale action callback.

## Shortcuts navigation

Pages and Search now use a compact left sidebar, with Settings at the bottom.
The rail and its action component are shared with Tracker: 48 dp targets, selected
fill, immediate press feedback, accessible tab labels, and long-press labels.
The rail can scroll in a short host. Existing Tracker destinations are unchanged.

Import JSON and Export JSON are under Shortcuts → Settings. Neither is repeated
above the Pages/Search grids. Add, save-lower-page, reorder/pin controls, and the
existing shortcut menus remain with the active grid. Import preview/busy states
complete before changing sidebar destination, preventing ambiguous file actions.
Each Pages/Search section retains its own draft and query while moving around the
sidebar. The Tracker Create Search shortcut entry point still selects Search and
opens its blank editor. Incognito continues to show its unavailable message.

## Inline query insertion

The normal Search template field has an 80 dp `{query}` button directly on its
right, at the same height as the field. Its accessibility label remains Insert
{query}. It inserts at the native caret or replaces selected text, and is disabled
when a token already exists. The field keeps the remaining width and scrolls long
URLs horizontally. Expand template editor remains available below; its multiline
editor and Insert/Apply/Cancel flow are unchanged.

## Verification and device validation

Regression coverage includes live Links filtering/clearing, numeric keyboard and
length/letter filtering, narrow Tracker editor width, existing paired actions and
Tracker shortcut creation. Emulator coverage exercises Settings-only file actions,
right-side token-button geometry, insertion, draft retention across sidebar
sections, Save, and the episode Update/Cancel flow with native keyboard editing.

Validated on Thor and Pixel: the shared editor migrations, Shortcuts sidebar,
and inline {query} insertion work as expected.

Manual regression checklist:

1. Search Links, clear an existing query, and use the keyboard Search action.
2. Edit episode counts in Full/Minimal mode, use ±, Save/Cancel, and scroll away/back.
   Check the value stays visible and keyboard Done/validation behave normally.
3. Switch Pages/Search/Settings in Shortcuts. Confirm file actions are only in
   Settings, both grids still support pin/reorder, and drafts survive switching.
4. Create/edit a Search template. Insert {query} from its right-side button, including
   with text selected. Check field/button fit with the keyboard, Save/Cancel, and
   the expanded editor. Smoke-test Import/Export from Settings.

Local verification: all 596 JVM tests passed, two focused emulator tests passed,
and the release APK assembled successfully. The emulator checks include rapid
name/template edits, sidebar draft retention, inline insertion geometry, native
episode input, and Update/Cancel. Thor and Pixel validation passed.
