# Tracker compact actions and unified Search picker

Tracker list entries (Home, Search, Discover and Now Playing, Full and Minimal)
use two action rows: **MAL | Info**, then **Reddit | Search**. Each action has a
48 dp target, shared immediate feedback and a long-press tooltip. The group is
96 dp tall; entries still grow for long titles and episode controls. Empty entry
space continues to open details. Details now reuse the same paired layout, with Info disabled because the show is
already open.

The icon and names popup open the same picker. It displays the primary title by
default, with an alternate-title dropdown above the Search shortcut list. The
dropdown uses the shared OLED selection checkmark/fill. A single name appears as
plain text. Tapping a shortcut searches immediately with the displayed title; no
separate title-confirmation step remains. Copying names in the original popup is
unchanged.

Pinned shortcuts come first, retaining saved order within groups. Page shortcuts
are excluded. Existing template validation/encoding, current-shortcut revalidation,
Cancel, window ownership and host-detach cleanup are reused. The list is bounded
and scrollable. The existing Tracker URL callback opens Browse on Thor or the main
browser on a single screen. No MAL progress is written by these actions.

## Empty state

With no valid Search shortcuts, the picker explains how to create one and offers
**Create Search shortcut** and Cancel. A shared module service opens Shortcuts on
Search directly in its blank template editor. The single-screen service wrapper
forwards the capability just like the Thor host. The request is consumed once;
existing editor Save/Cancel behavior is reused. Tracker's module-owned details,
navigation and episode drafts are retained. Return via the module launcher.

## Regression and device gate

Validated on Thor and Pixel: paired icons, the shared search picker, compact entries
and the Update flow work and feel good. Coverage includes paired-list and paired-details geometry, shared
icon/popup access, title dropdown changes, ordering/encoding, Cancel, deletion and
detach safety, editor routing, one-shot requests, and retained Tracker details and
drafts. Instrumented checks use real Activity taps plus Presentation dialog actions
and verify display/window tokens and dropdown selection styling.

On Thor/Pixel:

1. Inspect Full/Minimal lists for the paired order, no overlaps, comfortable targets,
   and normal details/empty-space navigation.
2. Open Search from its icon and the title popup, switch title variations, and use
   pinned/unpinned shortcuts. Check Cancel and copy-name behavior.
3. With no Search shortcuts, create one from the empty state. Check the Search
   template editor opens directly, Save/Cancel works, and returning to Tracker
   preserves the show, list position and unsaved episode draft.

Local verification: all 573 JVM tests passed, the release APK assembled successfully,
and two focused instrumented tests passed on the emulator (shared search picker
and completion prompt). Layout coverage includes narrow entries and visible episode editors in details.

## Compact episode updates

List entries show saved episode progress with **· Update** instead of an always-open
editor. Tapping the row expands the existing minus/count/plus controls, difference,
and Save. Cancel restores the saved count and collapses the editor. A successful
progress change collapses it too. Navigation retains episode drafts; when the row
is collapsed, pending input and its difference remain visible. Details keep the
editor open. The list omits the duplicate episode total from title metadata when
it already appears in the progress row, and reduces surrounding vertical padding.
Long titles and narrow widths can still make a row taller than the icon group.

Manual regression checklist: compact Full/Minimal lists, Update, +/- and Save, Cancel,
completion prompt, and switching views with an unsaved episode draft.

The compact editor's expand, increment, Cancel/reset, and saved-progress collapse
sequence passed its focused emulator instrumented test. Compact entry density and the Update flow were subsequently validated on both Thor and Pixel.

Final local check after compacting entries: 573 JVM tests passed and the release
APK assembled successfully.

## Consistent titles and detail actions

On `codex/tracker-entry-consistency`, list titles reserve two lines and truncate
with an ellipsis. The name popup still offers the full title and alternative names;
show details keep the full title visible. Text continues to respect font scaling.
This stabilizes title height; metadata, narrow widths, accessibility text sizes,
and expanded episode editors can still increase the overall entry height.

Details use the same MAL/Info and Reddit/Search rows as lists. Info is visibly
dimmed and disabled in details. The same shared action buttons and layout serve
both locations. Narrow Full-mode entries use the smaller poster width so the
paired actions leave enough room for episode editing.

Validated on Thor and Pixel: the two-line list titles and paired icons in details
look good. The title/detail follow-up is device-validated.

Local verification for the title/detail follow-up: 574 JVM tests passed and the
release APK assembled successfully. Native Android text-rendering coverage checks
two-line wrapping/ellipsis, reserved title height, full names in the popup, and
uncapped details. Shared action tests verify paired geometry, disabled Info in
details, and narrow episode editor space in Full and Minimal mode.

The later compact outlined Update/Cancel affordance is described in
[browser_quick_actions_tracker_retries.md](browser_quick_actions_tracker_retries.md).
It reuses the full progress row as the single expand/cancel target.
