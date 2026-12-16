# Tracker personal ratings and Rated view

Personal ratings are editable in show details and the existing completion prompt.
List rows show the personal score as **★ 8**, or **★ —** for an unrated/unknown
score; this is independent of MAL's community mean and content classification.
List scores are display-only and remain part of the existing metadata row in
Minimal and Full. Catalog rows use the account-scoped MAL progress cache when a
personal score is known.

## Shared rating editor

Details exposes **Your score** for an entry already on My List. It opens the
shared native rating picker with Unrated (0) and whole scores 1–10. Save sends
only `score`; it does not send an episode count or status. Cancel, unchanged
selection, and stale/disconnected account/entry guards do not send a write.
The picker reuses the shared OLED dialog and single-choice dropdown styling.

When a confirmed episode increase reaches the known total, the completion prompt
includes the same picker, marked optional. Its default is **Keep current rating**.
Choosing a score sends `status=completed` and `score` together in one request;
keeping the current rating sends only the completion status. Choosing Later or
Cancel leaves the confirmed episode progress intact and writes neither status
nor rating.

A rating write is confirmed only when MAL returns the requested score and valid
list membership/progress. Missing or different confirmation is a failure, with no
success callback or optimistic cache update. Unknown scores remain distinct from
explicit zero. Existing internet-required entry, no offline edit queue, and
bounded live-request retry behavior continue to apply.

## Rated sidebar destination

The new star destination **Rated** uses the official user's anime-list endpoint:

- `sort=list_score`, which orders personal scores descending.
- No watch-status filter: Watching, Completed, On hold, Dropped, and Plan to Watch
  can all appear when rated.
- The same 25-entry page size and midpoint prefetch as Home.
- Positive scores are shown; an explicit zero ends further pagination, even if
  MAL provides a next-page URL. No next page also ends pagination.
- A missing/invalid personal score is an error rather than a zero-score cutoff.

The header states **Highest rated first**, with Refresh and Back to top. There
are no A–Z/recently-updated sorting modes. Equal scores retain MAL's order while
paging. Rated keeps its own rows, cursor, cached snapshot, and scroll position;
changing destinations or opening details does not replace Home's selected status.
The sidebar remains scrollable with full 48 dp targets in short module hosts.

The existing five-minute account-scoped list cache now accepts Rated snapshots
and persists personal scores in all MAL summaries. The membership/progress cache
also stores scores; older records load with unknown score rather than zero.
Confirmed writes update score displays in known results. Rated reorders/removes
known entries and is marked stale after a write; returning to it rechecks the
first page rather than trusting a cursor from before a rating change. Disconnect,
account isolation, cache disable, pending-update protection, and explicit refresh
follow the existing cache policy. Background freshness checks validate the first
page; Refresh resets the paged snapshot when a complete rebuild is needed.

## Regression coverage

Tests cover descending-score requests across all statuses, explicit-zero cutoff,
continued pagination, missing scores, score-only/clear/combined completion writes,
confirmation failures and range checks, cancel/stale dialog guards, optional
completion selection, score-cache migration and persistence, Rated membership and
ordering updates, account isolation, and rejection of malformed Rated snapshots.
The controlled emulator flow covers the star destination, list score text,
retained Rated scroll, and both native picker paths.

Local verification: all 640 JVM tests and the focused emulator ratings test
passed. The release APK assembled successfully. Live MAL account validation on
Thor and Pixel remains pending.

## Thor and Pixel validation pending

1. In details for an existing My List entry, change the score, return to the list,
   and check the score display. Reopen the app and check it persists. Verify MAL's
   website shows the saved value.
2. Try Cancel, reselecting the existing score, and Unrated. Confirm episode count
   and watch status stay unchanged for score-only writes.
3. Increase an episode count to its known total. In the completion prompt, test
   Keep current rating, a new rating, Unrated, and Later. Confirm the episode
   progress remains saved and status/rating change only on confirmation.
4. Open Rated. Check shows from different statuses appear highest-score-first,
   paging continues smoothly, zero-score shows do not appear, and loading stops
   after the last rated show. Test empty Rated as applicable.
5. Open details and return; switch modules/destinations and return. Check separate
   Home/Rated state and Rated scroll retention. Change or clear a rating and
   revisit Rated, then try Refresh.
6. Check the picker/dropdown readability, sidebar fit, and compact list metadata
   on Thor and Pixel, both Minimal and Full. Try an offline save and verify it
   is rejected without a confirmed score change or later replay.

Poster-grid presentation is documented in [Tracker poster grid](tracker_poster_grid.md); rating writes and Rated ordering remain shared with rows.
