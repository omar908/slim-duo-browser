# Tracker list cache and fixed Home controls

Tracker → Settings → **Cache Tracker lists** is enabled by default. It stores
account-scoped summaries for official MAL Home status lists, title Search, and
Seasonal results. Tenrai Catalog/cast and poster image caching are unchanged.
The toggle controls persisted list snapshots, separately from the existing MAL
membership/progress cache and authentication tokens.

Personal scores and the separate Rated snapshot are covered in
[Tracker ratings](tracker_ratings.md). Older score-less records remain readable
with an unknown score; rating writes update cached values only after confirmation.

## Opening and checking lists

Opening Tracker requires Android's default network to have both internet and
validated connectivity capabilities. A local-only or captive network is not
enough. This system check adds no MAL request before reading a fresh cache.
Without internet, the entry view shows **Internet connection required** and
**Check connection**; cached/account content is not mounted. Reconnecting can
open it automatically.

After admission, a connection drop keeps the same visible content and drafts,
with a connection-loss message. Leaving Tracker (switching modules or closing
its sheet) resets admission, so reopening offline shows the entry message again.
Backgrounding or rotating an existing visit does not discard that visit's rows.
Process restarts start a new admission check. Connectivity callbacks are removed
when the gate is disposed.
New status selections, searches, seasons, and Catalog requests require internet
before replacing rows or hydrating a different persisted list. The cache is not
an offline browsing mode; already-loaded navigation state remains intact.

Saved rows appear before a network refresh completes. On process restart, a
saved account label/list can be displayed after the existing encrypted token is
read; MAL account validation then runs separately. A confirmed account change,
disconnect, or expired authorization clears saved lists. With a temporary network
failure after admission, the saved view remains available with an error and
saved-data label. This is continuity for an already-open online view, rather than
an offline Tracker mode.

The five-minute freshness interval is measured from the last successful first-page
check, not the most recently appended page. Opening/revisiting a stale list or
resuming the visible Tracker checks it once. Fresh lists avoid another list
request. There is no periodic timer, background service, or offscreen full-list
prefetch. With caching disabled, revisits use the network; the current session's
visible results still remain during a request.

Unchanged first-page checks only update freshness and do not show an update
notice. A changed response is staged before the UI decides whether it can apply
safely:

- At the top, without an unsaved episode draft, fresh results can apply directly.
- Progress-only changes can update existing rows in place when there is no draft.
- Added/removed/reordered rows while scrolled, dirty episode drafts, or a hidden
  destination defer application. **Updates available** beside Home's status
  dropdown (or **Updated list available** on other lists) offers the fetched
  snapshot; tapping it applies those results and returns to the top without a
  second request. Returning to a safe view can also apply pending results.

Rows, scroll state, and episode drafts remain while checking. Pagination pauses
while a pending replacement exists, avoiding a mix of old and replacement pages.

## Refresh and writes

Home's Refresh always requests a fresh first page, bypassing freshness and
returning to the top. Explicit title Search also bypasses freshness, and Seasonal
has a refresh icon beside its season label. A successful explicit refresh replaces
only that destination's snapshot and paging cursor; other statuses/queries remain.
A failure keeps saved data and the current view.

A changed background response replaces persisted later pages with the fresh
first page. An unchanged prefix keeps the current contiguous rows/cursor and only
renews freshness, avoiding gaps or a needless reload notice. Safe progress-only
application preserves later rows as well; its disk follow-up cannot overwrite a
newer edit, cache toggle, or account change. Home/title Search retain midpoint
prefetching.

Episode/status/removal actions update list caches only after MAL confirms success.
Known progress is updated across cached results; affected status lists are marked
stale for their next visit. Unsaved drafts and failed writes never become cached
progress.

Network-backed requests check connectivity before starting. Offline saves cannot
change visible/confirmed progress or invoke success callbacks. Reconnecting never
replays an edit; the user must retry it explicitly. There is no pending-edit queue
or synchronization job. The existing bounded retry inside a live request is
unchanged. Disconnecting and cache preferences are local actions and can still
work during connection loss in an admitted visit.

Turning caching off removes the disk snapshots and pending cache updates while
retaining the current view, account connection, and membership cache. Turning it
back on can save the currently known results. Disconnect/account changes clear
both cached lists and the existing membership cache.

## Storage

Versioned JSON contains list summaries, cursors, first-page check times, and
account identity. It contains no tokens, poster bytes, or scripts. Explicit JSON
field names keep the format stable in signed/minified release builds. Atomic
writes use the app's no-backup private directory, on the IO dispatcher. The store
is bounded to 24 destinations, a 16 MiB file, and 10,000 rows per restored
snapshot. Corrupt/incompatible snapshots are cache misses, and an optional cache
write failure does not turn a confirmed MAL action into a failure.

## Compact Home navigation

The existing sidebar stays intact. Home now has a fixed row above its scrolling
entries: **Watching ▾** (or the selected status), Refresh, and Back to top. Status
switching no longer requires scrolling to the first entry. Refresh and Back to
top use shared 48 dp icon buttons, press feedback, accessibility labels, and
long-press tooltips. Back to top is disabled at the top. When results are pending,
**Updates available** follows the status dropdown in that same adaptive row.
All controls stay on one line when they fit; narrow hosts wrap without shrinking
touch targets, keeping Refresh and Back to top together. Pull-to-refresh and a collapsible sidebar
are deferred pending device feedback about the Thor's available space.

Home's inline update-action refinement passed all 642 JVM tests and the focused
emulator cache/control test; the release APK assembled successfully. Coverage
checks wide-row placement, narrow wrapping, 48 dp touch targets, busy/absent
notice states, action routing, and applying the fetched snapshot. Thor and Pixel
validation of this header layout remains pending.

## Regression checks and device validation

Coverage includes account isolation, persistence across store instances, default
and disabled settings, five-minute/clock-rollback boundaries, malformed files,
capacity bounds, confirmed progress changes, change detection, draft/visibility
protection, staged/explicit application, unchanged-prefix continuity, pagination
deduplication, and cache preservation after a failed read. Android emulator checks
exercise the real disk store, fixed controls while scrolled, Back to top, status
selection, applying a fetched update, and automatic pagination.

Local verification: all 630 JVM tests and three focused emulator tests passed.
The release APK assembled successfully. Disk-cache tests reuse the repository's
POSIX atomic-file shadow on Windows; the emulator also exercises Android's real
atomic persistence.

Connectivity coverage includes validated versus local/captive network status,
offline save/status/search rejection without changing rows or progress, no replay
after reconnection, blocked entry, retained composition/drafts during connection
loss, reentry after leaving, and callback cleanup. The Tracker mount owner uses
STARTED visibility; revisit checks follow that lifecycle rather than requiring
an unsupported RESUMED mount state.

User device validation passed for the online-entry policy: requiring internet
to open Tracker, retaining visible content after connection loss, and rejecting
offline changes without replay. The validation report did not specify a device.

Manual regression checklist for Thor and Pixel:

1. Open Home, load multiple pages, close/reopen the app, and revisit another
   status. Check saved rows appear promptly and paging continues smoothly.
2. Revisit within five minutes: there should be no list reload. After five
   minutes, revisit or return from the background and check revalidation.
3. Change a list from another MAL client, then revisit while scrolled or with an
   unsaved episode draft. Check the notice, retained rows/draft, and explicit
   application. An unchanged list should not show the notice.
4. Leave Tracker and try reopening offline: expect Internet connection required.
   Reconnect and open a saved list, then disconnect while viewing it: rows/drafts
   should remain. Try Refresh or saving an episode: expect an error and no
   confirmed change. Try selecting a different status or submitting a new search:
   expect the existing rows to remain with a connection error. Reconnect and
   verify no edit is replayed; retry explicitly.
   Also try explicit Search and Seasonal refresh.
5. Save episodes/change status/remove a show, then revisit affected lists. Check
   confirmed values, status membership, and no optimistic changes after failure.
6. Toggle caching off and reopen: the connection remains, but lists fetch from
   the network. Reenable, load results, and reopen. Check disconnect/account
   changes do not expose the previous account's saved rows.
7. Scroll Home and switch status/Refresh/Back to top without returning manually.
   Assess the fixed row and occasional update notice on Thor's smaller screen,
   Pixel's sheet, and both Minimal/Full modes.
