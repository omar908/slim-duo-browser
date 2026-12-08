# Tracker: Search using saved Search shortcuts

The following describes the initially device-validated flow. The current
[compact actions and unified picker](tracker_compact_search.md) supersede the
separate title-selection step and add direct Search access and shortcut creation.

Tap an anime title in Tracker, then **Search using…** in the existing names popup.
Copying a name by tapping its row is unchanged. This shared popup is used in Full
and Minimal mode, list entries and details; no extra permanent action rail or row
height is added.

When multiple names are available, choose one (the primary title is selected by
default), then choose a saved Search shortcut. Pinned shortcuts appear first,
preserving saved order within pinned and unpinned groups. Page shortcuts are not
offered. Empty state explains how to add a template in Shortcuts → Search.

URLs use the existing `shortcutSearchUrl` template validation and query encoding.
The picker re-reads current saved shortcuts before launching, so deleting a shortcut
while its chooser is open cannot launch a stale URL. Canceling never navigates.
Dialogs use the shared black Tracker dialog component, attach to the current
display token, and dismiss with the host. No MAL list/progress changes are made.

The existing Tracker link-opening callback is reused: Thor opens results in Browse
with its return-to-Tracker behavior; a single-screen device opens the result in the
main browser. Tracker remains unavailable in incognito, as before.

Regression coverage checks filtering/order, special-character and Unicode query
encoding, alternate-title selection, cancellation, missing/deleted shortcuts,
detached hosts, and access from shared Full/Minimal/list/details entry rendering.
An instrumented test clicks the complete flow in Activity and Presentation windows.

Thor and Pixel validation passed on December 7, 2026: Search using… works with
custom Search shortcuts. Follow-up feedback found the selected title unclear.
The title picker now uses a shared OLED single-choice adapter with an accent
checkmark and selected-row fill, retaining native checked/accessibility state.
The following shortcut picker also names the chosen title in its heading. The
instrumented flow verifies both the default and changed selection, including the
visible accent/check state, on Activity and Presentation windows.

Local validation passed: all 572 JVM tests, release assembly and vital lint, plus
the instrumented Activity/Presentation flow. Activity interaction uses real touch
input; secondary-display checks exercise dialog actions and verify each window's
display ownership and attached-dialog token. Virtual displays are allowed to finish
mounting before opening dialogs. The selection-visibility follow-up needs a device
spot check; the core Search using… flow is already validated on both devices.

Repeatable physical checks: configure a Search shortcut with `{query}`, select a
Tracker title → Search using…, try an alternate name, and verify the result on
Thor/Pixel. Check copy-name behavior, Cancel, pinned shortcut ordering, and returning
to Tracker with progress drafts unchanged.
