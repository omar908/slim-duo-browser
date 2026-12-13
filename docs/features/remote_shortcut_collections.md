# Remote shortcut collections — initial manual-sync implementation

Branch: `codex/remote-shortcut-collections`.

## User flow

Open Shortcuts → Settings → Collections. Add a direct public HTTPS JSON URL.
The app saves the subscription, downloads the file, and presents additions,
updates, and removals. Apply update installs that snapshot; Cancel keeps the
previous definitions. A cancelled first preview leaves an empty subscription
available to refresh later. Each source shows its URL, name, enabled state,
last successful sync, and last error.

Refresh is manual and never runs on browser startup. There is no scheduler or
remote repository discovery in this phase. Use a raw JSON URL (for example a
repository's raw file endpoint), not an HTML repository page. Redirects, HTTP
URLs, URL credentials, and fragments are not accepted. Authentication and browser
cookies are not used; this phase supports public feeds only.

Sources may use the existing version-1 `slim-duo-shortcuts` JSON format documented
in [shortcut_editor_sharing.md](shortcut_editor_sharing.md). Collection IDs and
entry IDs must remain stable across edits. Publisher preferences are ignored:
new managed entries start unpinned; retained entries keep their local IDs, pins,
and positions. New entries append in definition order. Updated titles, URLs,
and kinds are shown in the preview. All removals require Apply, including an
explicit empty snapshot. Invalid individual definitions reject the entire remote
candidate rather than accidentally removing entries skipped by parsing.

## Ownership and removal

Managed entries carry a subscription ID in addition to the collection/entry ID.
Two subscriptions can therefore contain the same collection ID, entry ID, or URL
without being merged. Refreshing/removing one never changes another's entries.
Personal shortcuts retain their existing behavior.

A managed tile has a small sync marker whose accessible label identifies its
collection. Its menu offers Make a personal copy instead of Edit/Delete. Saving
the copy creates an editable local shortcut; cancelling creates nothing. Pins
and ordering remain editable on the managed entry. The store also rejects direct
editing/deletion of managed definitions, so other callers cannot bypass ownership.

Disabling a source hides its managed entries from Pages, Search, and Tracker's
shared Search using picker, retaining their cached content and preferences.
Re-enabling immediately restores the cached version without a network request.
A disabled subscription cannot refresh until enabled.

Remove subscription asks whether to keep cached entries as editable personal
copies or remove that subscription's managed shortcuts. This works even for a
disabled source. Existing personal copies and other sources are unaffected.
When a publisher removes an entry in an approved snapshot, that entry is removed;
if the publisher reintroduces it in a later snapshot it is treated as a new entry.

## Reliability and persistence

The last approved snapshot remains available on download, HTTP, JSON, schema,
identity, or cache-limit failure. Once a source is bound to a collection ID, a
response with a different collection ID is rejected. A stale preview cannot
revive a removed/disabled subscription or overwrite a newer applied revision.
Pins/order changed while a preview is pending are read from the current store at
Apply, so they are preserved.

ETag and Last-Modified validators are saved only with an approved snapshot.
Conditional refreshes may return 304, retaining definitions and recording success.
Cancelling an update does not advance its validators. A 304 without an approved
snapshot is rejected. Downloads and durable source/cache writes run off the UI
thread; source metadata and entries are committed together in one preference
transaction. No source URL or shortcut is executed while syncing.

Each download uses the existing 2 MiB / 10,000-entry JSON bounds, nesting guard,
and strict UTF-8 reader. The aggregate managed cache is capped at 10,000 entries
and 4 MiB of serialized entries, with up to 64 subscriptions. These bounds keep
untrusted feeds from growing the startup cache without limit. The public feed
client has bounded timeouts, follows no redirects, and shares no browser cookie
jar. Sync previews and in-flight UI state are in memory; if the Activity/process
is recreated during a pending operation, refresh again. Approved snapshots and
subscriptions persist across restarts.

File import/export remains the portable definition snapshot flow. It does not
install subscriptions, and importing a file does not start network access.
Exports include currently visible shortcut definitions, including enabled managed
entries, without subscription settings. Personal copies can be exported as normal.

## Verification and manual validation

Regression coverage includes independent identical URLs across sources, durable
cache/metadata, local pin/order/ID preservation, managed write protection,
disable/re-enable, both unsubscribe modes, explicit removal previews, rejected
identities/invalid snapshots, conditional 304 requests, failure retention, stale
previews, public HTTPS validation, publisher preference isolation, and existing
local import/storage compatibility. Emulator coverage exercises managed-copy UI,
refresh/cancel/apply, enable toggles, and keeping personal copies on removal.

Thor/Pixel validation pending:

1. Publish an exported version-1 JSON file at a direct HTTPS URL. Add it in Settings
   → Collections, review the preview, and Apply. Check its Pages/Search shortcuts
   work, including Search using in Tracker.
2. Pin/reorder a managed shortcut. Change a definition at the source while keeping
   its IDs, Refresh, and Apply. Check the title/template changes and local choices
   remain intact. Cancel a preview once to verify the old version stays active.
3. Subscribe to a second URL, including one with identical entries. Disable and
   re-enable one source. Confirm the other collection and personal shortcuts remain.
4. Make a personal copy from a managed tile and edit it. Remove its subscription,
   testing Keep personal copies and Remove collection shortcuts on separate runs.
5. Try an unavailable/invalid source and a publisher removal. Existing shortcuts
   should survive failures; removals happen only after reviewing and applying them.

## Deferred

Scheduled sync, authenticated feeds, source URL editing, and repository catalogs
remain future work. Declarative community-created module packages are a separate
future branch; no executable plugin/module loading is part of this change.

Local verification: all 604 JVM tests passed, two focused emulator tests passed,
and the release APK assembled successfully. Real hosted-feed validation on Thor
and Pixel remains pending.
