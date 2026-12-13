# Shortcuts: page sources and compact search actions

Pages has one **Add ▾** menu:

- **Save main page** prefills the main browser's title and URL. It is disabled
  when the current page is not an HTTP(S) page.
- **Save bottom page** prefills Browse's title and URL. It appears only when
  bottom browsing is supported and has an HTTP(S) page.
- **New shortcut** opens a blank page editor.

Each choice opens the existing editor; saving remains explicit. Search keeps its
direct Add shortcut action for creating a search template. Pinning, reordering,
remote collections, and Settings import/export are unchanged.

The search query has a Paste icon directly beside the field. Below it, one
adaptive row contains labeled Cancel, Paste & Search, and Search buttons. The
row wraps on narrow hosts rather than shrinking touch targets. Paste retains a
48 dp target, accessibility label, long-press tooltip, and immediate press feedback through the shared
`ModuleIconButton`, also used by Tracker actions.

Paste fills the query without navigating. Paste & Search submits the clipboard
text immediately. Empty clipboard feedback, query encoding, keyboard Search,
and Link actions mode retain their existing behavior. Link actions mode omits
Paste & Search. Cancel and submission dismiss the query keyboard.

The shared editor now supports an opt-in Clear text × inside its outline. The
shortcut query enables it only while text is present. Clearing updates the native
text and query state together, retains editing focus, disables empty submission,
and leaves the separate Paste action available. Other fields do not gain a clear
button automatically.

## Regression coverage and validation

`ShortcutSearchActionsTest` checks wide/narrow layout, touch targets, callback
routing, the visible Cancel label, and disabled/Link actions states.
`ShortcutCompactActionsInstrumentedTest` checks source-prefilled and blank page
creation, unavailable sources, Paste, Paste & Search, keyboard submission,
Cancel, and Link actions on the emulator, including Paste placement beside the
native query field and its tooltip.

Local checks: all 608 JVM tests and both focused emulator tests passed. The
release APK assembled successfully.

Validated on Thor and Pixel: the Pages Add dropdown, labeled Cancel button,
field-side Paste icon, and compact search actions work as expected.

Validated on Thor and Pixel: the query-clear control and Browse shared-editor
migration work as expected. The × clears typed/pasted text immediately,
disappears when empty, and allows typing or pasting again without navigating.
Local verification for this refinement: all 610 JVM tests and both focused
emulator tests passed, and the release APK assembled successfully.

Manual regression checklist:

1. In Pages, save the main page, save an available bottom page on Thor, and
   create a blank shortcut. Check the titles and URLs before saving.
2. On Pixel, confirm Save bottom page is absent. Open Add on an empty main page
   and confirm Save main page is disabled while New shortcut still works.
3. Use a Search shortcut: Paste, Paste & Search, keyboard Search, and Cancel.
   Check narrow layouts wrap cleanly and icons remain easy to tap.
4. Long-press a Search shortcut and try Link actions. Smoke-test existing
   sidebar, pin/reorder, and Tracker icon actions.
