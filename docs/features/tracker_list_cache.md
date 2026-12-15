# Tracker list cache and fixed Home controls

Tracker → Settings → **Cache Tracker lists** is enabled by default. It stores
account-scoped summaries for official MAL Home status lists, title Search, and
Seasonal results. Tenrai Catalog/cast and poster image caching are unchanged.
The toggle controls persisted list snapshots, separately from the existing MAL
membership/progress cache and authentication tokens.

## Opening and checking lists

Saved rows appear before a network refresh completes. On process restart, a
saved account label/list can be displayed after the existing encrypted token is
read; MAL account validation then runs separately. A confirmed account change,
disconnect, or expired authorization clears saved lists. With a temporary network
failure, the saved view remains available with an error and saved-data label.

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
  destination defer application. **Updated list available** offers the fetched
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
long-press tooltips. Back to top is disabled at the top. The update notice uses
an additional row only when needed. Pull-to-refresh and a collapsible sidebar
are deferred pending device feedback about the Thor's available space.

## Regression checks and device validation

Coverage includes account isolation, persistence across store instances, default
and disabled settings, five-minute/clock-rollback boundaries, malformed files,
capacity bounds, confirmed progress changes, change detection, draft/visibility
protection, staged/explicit application, unchanged-prefix continuity, pagination
deduplication, and cache preservation after a failed read. Android emulator checks
exercise the real disk store, fixed controls while scrolled, Back to top, status
selection, applying a fetched update, and automatic pagination.

Local verification: all 627 JVM tests and both focused emulator tests passed.
The release APK assembled successfully. Disk-cache tests reuse the repository's
POSIX atomic-file shadow on Windows; the emulator also exercises Android's real
atomic persistence.

Thor and Pixel validation is pending:

1. Open Home, load multiple pages, close/reopen the app, and revisit another
   status. Check saved rows appear promptly and paging continues smoothly.
2. Revisit within five minutes: there should be no list reload. After five
   minutes, revisit or return from the background and check revalidation.
3. Change a list from another MAL client, then revisit while scrolled or with an
   unsaved episode draft. Check the notice, retained rows/draft, and explicit
   application. An unchanged list should not show the notice.
4. Try offline reopening/Refresh, then restore connectivity. Saved results should
   remain until a successful replacement. Try explicit Search and Seasonal refresh.
5. Save episodes/change status/remove a show, then revisit affected lists. Check
   confirmed values, status membership, and no optimistic changes after failure.
6. Toggle caching off and reopen: the connection remains, but lists fetch from
   the network. Reenable, load results, and reopen. Check disconnect/account
   changes do not expose the previous account's saved rows.
7. Scroll Home and switch status/Refresh/Back to top without returning manually.
   Assess the fixed row and occasional update notice on Thor's smaller screen,
   Pixel's sheet, and both Minimal/Full modes.
