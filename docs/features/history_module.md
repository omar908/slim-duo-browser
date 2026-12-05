# History refinement

History retains the two useful levels of grouping: exact host/domain groups, then
collapsible title sections within their entries. Title section extraction keeps
its original separator/two-word rules. Regular browsing on both displays continues
to share History; private history remains in its separate session database.

## Browsing and search

- Tap a domain to open its entries. Search that domain by title or URL, or return
  to global search across titles, URLs and domains. Wildcards such as `%` and `_`
  are treated literally. The shared inline editor avoids fullscreen-extracted IME
  desynchronization and counts typing as activity.
- Domain counts and latest-title previews consider all saved rows, not only the
  latest 500. Search no longer stops at 200 results.
- Queries run off the UI thread and load in batches with a visible count and
  **Load more**. Keyset cursors use time plus ID (or domain for domain groups), so
  equal timestamps do not repeat/skip a batch. Stable row/header keys preserve
  anchors when pages merge into title sections.
- The default batch is 100. **History → gear → Load batch** offers 50, 100 or 200.
  Loading more appends the next batch; it does not reread every preceding batch.
  Changes from either browser invalidate and refresh the loaded window.

## Deletion and undo

**Actions → Delete history entry** deletes one entry after confirmation. **Select
entries** enables checkboxes and row selection. **Select loaded** selects only the
currently loaded results, including collapsed sections—not every unloaded match.
The toolbar confirms the selection count before deletion. Shared link actions
remain available through Actions/long-press.

Deleting a domain group removes all its history, including entries outside the
current search. Confirmations name the domain/scope. Website cache, cookies,
login state, site storage and saved policies are kept. Optional site-data cleanup
is the separate DATA-01 roadmap item, not part of this change.

The latest deletion offers **Undo** and **Dismiss** in a persistent feedback bar.
Undo survives switching modules, closing/reopening the sheet, foreground changes
and activity recreation. A later deletion replaces the previous undo opportunity.
The backup remains in memory only and is discarded when dismissed or the activity
session finishes; it is not restored after process death or a cold start.

Deletion uses exact row IDs. Undo restores original titles/timestamps/IDs but
never overwrites a newer visit to the same URL. Clearing all history invalidates
previous undo backups, including when another helper performs the clear. Explicit
retention cleanup also invalidates old backups. Regular/private databases cannot
accept each other's undo tokens. Mutations are serialized per database across
helpers, awaited before reporting success, and transactional. Closing a private
session closes all its retained helpers before the database is removed, preventing
late queued writes from recreating private history.

## Storage limits

History stores one latest visit per unique URL, not every historical visit. The
old implementation's 500/200 limits were display/query limits; its storage was
uncapped. **Unlimited remains the default**, so installing the update does not
silently remove existing history.

**History → gear → Saved page limit** offers Unlimited, 10,000, 50,000 and 100,000
pages. 50,000 is the suggested heavy-use preset, not a measured universal optimum.
Size depends on URL/title lengths. Choosing a cap that removes existing records
requires a separate confirmation explaining permanent oldest-first cleanup.
Subsequent visits maintain the selected cap. This retention cleanup is not
undoable; ordinary entry/domain deletion is. Private settings are separate from
regular settings and persist only numeric options, not private navigation data.

Schema version 2 only adds query indexes. Version-1 data is retained, with no
DROP TABLE migration. Legacy activity query methods also lose their old hidden
500/200 cutoffs; the shared module uses paged methods.

## Retained navigation and lifecycle

An activity-scoped model owns the session rather than the disposable module view.
It retains domain choice, global and per-domain queries, selection, loaded windows,
collapsed sections, scroll positions and undo across module/presentation changes
and activity recreation. Lifecycle-scoped change collection stops when unmounted
or backgrounded; there is no history polling loop.

Regular navigation metadata is additionally written to Android saved state when
provided by the activity: it can restore domain/query/collapse/scroll context after
process recreation. Only a bounded set of recent domain contexts is serialized;
queries and collapsed-header metadata are bounded, and detail metadata has a 48KiB
budget. Entries, selected IDs and undo data are excluded. Private navigation never
enters this saved-state provider. A fully new activity without restored state
starts at the domain overview. Initial data loads happen before measuring a
restored list, so an empty first frame cannot clamp its saved scroll position.

## Validation gate

Local verification on 2026-12-03 passed all 544 JVM tests, including 23 new
History storage/navigation cases, plus five emulator instrumentation tests: three
History interaction tests and two existing shared-sheet checks. The interaction
coverage exercises real editing, per-domain search, title collapse, single and
multi-select deletion/undo, paging, configurable batch/cap controls, scroll
retention and module/sheet recreation. Debug, instrumentation and release builds
passed, including release vital lint. The shared-sheet regression now explicitly
chooses Links after reopening tools, matching the existing last-used-module launcher
behavior rather than its obsolete always-open-Links assumption.

On 2026-12-04 the user confirmed the History refinements work on Pixel and that
global search no longer crashes after the follow-up fix. Thor validation remains
pending. Retain this checklist for device and future regression testing:

1. Open a domain, confirm title grouping remains useful, collapse a section and
   search within the domain. Clear/edit an existing query, including with the IME.
2. Load more results, scroll down, switch modules, close/reopen the Pixel sheet,
   background/foreground and rotate where available. Check context/scroll retention.
3. Delete one entry through Actions, then select several loaded entries and delete.
   Undo both; verify a newly revisited URL keeps its newer progress/title.
4. Delete an entire test domain, undo it, then confirm clearing all history prevents
   an earlier undo from resurrecting records. Check private history stays separate.
5. Change the load batch through the gear. Review retention choices; use disposable
   history if testing a lower cap, since confirmed retention cleanup is permanent.
6. Confirm top-screen playback continues and the shared Pixel sheet still scrolls
   correctly. Link actions retain their existing destinations and bottom feedback.

### Pixel global-search crash follow-up (2026-12-04)

The user reported that search from the domain overview crashed on Pixel while
search inside a domain worked. A new emulator regression reproduced a main-thread
`NullPointerException` in Compose's `OnPositionedDispatcher.dispatch` when entering
global search. The database query was not the failing path.

Changing the query queued `scrollToItem(0)` in the activity-owned scope before the
new global-search list had completed its first layout. This could reenter layout
positioning. Query changes now replace that query's scroll state with a fresh state
at the top, rather than forcing a remeasurement. Moving only the text cursor keeps
scroll state, and clearing global search preserves the domain overview's position.
There is no Compose dependency upgrade or database/data change in this fix.

The previously crashing emulator scenario passes after the change. Regression
coverage includes entering/editing/clearing global search, rapid query changes,
empty/whitespace queries and no-match results, alongside existing per-domain search.
Follow-up verification passed all 545 JVM tests, six emulator UI/shared-sheet tests
(including the new global-search case), and debug/instrumentation/release builds
with release vital lint. On 2026-12-04 the user confirmed global History search no
longer crashes on Pixel. Thor validation of the History refinement remains pending.
