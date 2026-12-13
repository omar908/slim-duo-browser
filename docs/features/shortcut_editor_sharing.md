# Shortcut editors and portable JSON collections

## Editor foundation

Shortcuts now uses `ModuleTextField` / `ModuleInlineEditText`, extracted from the
working native Tracker field. `TrackerTextField` remains a compatible wrapper using
the same implementation. Text changes propagate immediately, including deletion
to an empty value. A same-text model rebind does not reset the native caret or
replace its in-flight IME composition. Input type, keyboard action, labels, and
submission callbacks are configurable. The input connection retains idle tracking.

The fields request both `NO_FULLSCREEN` and `NO_EXTRACT_UI`, so a keyboard should
keep editing in the app rather than show its own extracted fullscreen editor.
Keyboard implementations can still differ; this needs Thor/Pixel validation.

Search template editing offers **Insert {query}**, inserting at the native caret
or replacing a selection. Duplicate tokens are rejected. The **Expand template
editor** action opens a shared OLED dialog with a multiline native field, Insert,
Apply, and Cancel. This is app-owned space, not a customization of the keyboard.
Apply updates the draft; Cancel leaves it unchanged. Save still validates that a
Search template has exactly one placeholder in a query-parameter value.

The normal edit form scrolls through the shared module list while Save/Cancel
remain outside the scrolling content, helping keep the form usable with a keyboard.

## Import/export

Shortcuts offers **Import JSON** and **Export JSON** under its sidebar Settings entry. Export
contains all Pages and Search shortcuts, with their order and pins; it excludes
icons, browser history, accounts, tokens, and other app settings. The file naturally
contains the URLs/templates the user saved, including any query parameters.

Android's document picker selects the source/destination without broad storage
permissions. Reads, parsing, and writes run off the UI thread. An Activity-registered
coordinator works for both the Thor host and the Pixel sheet. A retained ViewModel
keeps an import preview or export snapshot through Activity rotation. If Android
kills the process while the export picker is open, retry export; pending file
contents are intentionally not written into the Activity Bundle.

Import validates the file before showing a preview. The preview lists additions
and counts duplicates, conflicts, and invalid definitions. Confirmation only adds
new entries, rechecking against the current store. Existing definitions, local
pins, and existing relative order are not overwritten. Incoming pins and order
apply to new entries. Cancel writes nothing. Incognito neither exposes Shortcuts
nor launches these file operations.

Files are capped at 2 MiB, 10,000 definitions, and 32 nested levels; fields have
length limits. Unsupported versions/root formats are rejected. Malformed individual
definitions, duplicate entry IDs, unknown kinds, non-HTTP(S) pages, and invalid
Search templates are skipped and counted. Oversized/invalid UTF-8 inputs fail
before mutation. The final merge is persisted as one store update.

## Version 1 format

```json
{
  "format": "slim-duo-shortcuts",
  "version": 1,
  "collection": {
    "id": "stable-collection-id",
    "name": "My shortcuts",
    "entries": [
      {
        "id": "stable-entry-id",
        "kind": "search",
        "title": "Example search",
        "url": "https://example.com/search?q={query}"
      }
    ]
  },
  "preferences": [
    { "entryId": "stable-entry-id", "pinned": true, "order": 0 }
  ]
}
```

Definitions and device preferences are separate. Each local store gets a stable
export collection ID. Imports receive new local IDs and retain their source
collection/entry IDs. Reimporting that identity is idempotent; changed definitions
are reported as conflicts, never silently replaced. Multiple collections can
coexist even if their entry IDs overlap. Identical kind/URL entries are deduplicated.

These identities are also used by remote collections. The initial remote subscription flow is now documented in
[remote_shortcut_collections.md](remote_shortcut_collections.md). Automatic scheduled
updates remain deferred. Import never fetches a URL or executes content from a collection.

## Verification and manual gate

Local regression coverage includes portable round trips, order/pins, persistence,
reimport idempotence, conflicts, multiple collections, current-store revalidation,
malformed/oversized/deep files, and UTF-8 validation. Document-picker tests exercise
preview-before-merge, export, cancellation, and incognito blocking. Native editor
tests cover clearing, same-text rebind/caret stability, IME flags, and insertion.

The focused emulator test verifies live InputConnection deletion before Done,
query insertion, keyboard submission, expanded-editor selection replacement, and
an actual touch on Apply.

User validation confirmed that native editing feels substantially better and JSON
import/export work as intended. Requested follow-up refinements are inline query
insertion and more compact navigation/file-action placement.

Manual regression checklist:

1. Edit existing Page/Search fields, delete all text, and type again. Confirm updates
   appear immediately and keyboard submission/cursor behavior stay sensible.
2. Insert {query} at the caret; try the expanded editor, selection replacement,
   Apply, and Cancel. Check it fits with the keyboard and remains OLED black.
3. Export Pages + Search to a JSON file. Import it and inspect the preview; existing
   shortcuts should be duplicates. Import a small collection with new entries,
   confirm their pins/order, restart, and reimport to check idempotence.
4. Cancel the file picker and import preview; neither should change shortcuts.
   Check Tracker text editing still works and private Shortcuts stays unavailable.

Local verification: all 594 JVM tests passed and the release APK assembled
successfully. The focused emulator editor test passed. User validation also confirmed the
native editor and import/export behavior.

The subsequent sidebar and remaining module input migration are described in
[shortcut_sidebar_shared_inputs.md](shortcut_sidebar_shared_inputs.md).
Remote subscriptions use separate ownership and review rules; see
[remote_shortcut_collections.md](remote_shortcut_collections.md).