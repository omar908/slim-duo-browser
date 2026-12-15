# Tracker automatic pagination

Home's selected MAL status list, official title Search, and Tenrai Catalog
results now fetch the next page when the second half of the latest fetched batch
becomes visible. All three paged sources request 25 shows at a time: normally
prefetch starts at show 13, then 38, then 63. The trigger uses actual response
IDs, so smaller batches use their own midpoint rather than the whole list's.
This replaces the normal Load more buttons in Minimal and Full on both module
hosts. Official title Search now retains its query and next offset instead of
discarding paging after its first response. Seasonal browsing keeps its existing
complete-season loading and local genre filtering.

Existing rows, drafts, and scroll state remain while a request is running.
New pages append with ID deduplication, and their confirmed MAL membership and
progress still update the account-scoped progress cache. The existing shared
busy state prevents concurrent Tracker requests; the panel's progress indicator
continues to show activity. No full-list prefetch or persistent list cache is
introduced.

`TrackerAutoPagination` observes the lazy list viewport using stable show keys,
so headers do not affect the trigger. Its request guard permits each cursor
once per source/refresh. Source identity includes account, selected status or
query/filter, and a refresh revision. Recomposition and other busy operations
cannot repeat a request, while refreshing the same query can paginate anew.
Appending a page whose final rows are outside the viewport waits for scrolling.
A short list that fits the viewport can load another page automatically.

Failures retain the loaded rows and stop automatic loading. Home/title Search
offer Retry at the end; Catalog keeps its existing Retry/Open on MAL fallback.
Retry is explicit and uses the retained cursor. Existing one-retry API handling
remains in effect within each request. A missing next cursor stops loading.
Opening details, changing modules, and changing list/filter destinations retain
their existing navigation behavior.

Official MAL results now also support [persistent list caching](tracker_list_cache.md).
Cached page IDs and cursors retain midpoint prefetching; a pending list replacement
pauses pagination until it is applied.

## Regression coverage

- Request-gate tests cover viewport eligibility, duplicate cursors, busy/failure
  states, empty/end states, accounts, status changes, refresh revisions, and
  midpoint selection for consecutive, short, empty, and duplicate-containing batches.
- Mocked official API tests verify title query/offset propagation, next/end
  cursors, and membership/progress on later pages.
- A controlled emulator list checks viewport loading, append without eager
  fetching, duplicate prevention, and stopping at the final page.

Local verification: all 614 JVM tests and the focused emulator pagination test
passed. The release APK assembled successfully.

## Thor and Pixel validation

Validated on Thor and Pixel: automatic pagination and midpoint prefetching work
as expected, with lists loading smoothly while scrolling.

Manual regression checklist:

1. In Home, choose a status with more than 25 shows. Scroll down across several
   pages; check rows append without Load more, repeats, or jumping to the top.
2. Open a show and return; switch modules and return. Check your position and
   any episode draft remain. Refresh and scroll again, then change status.
3. Search an anime title with many matches. Scroll past the initial results.
   Try a different search, then repeat the same search.
4. Try Discover Catalog and studio/voice actor lookup results with multiple
   pages. Change filters and verify the correct results continue loading.
5. Disconnect networking near the end of a list: loaded rows should remain and
   repeated requests should stop. Reconnect and use Retry to continue.
6. Check short/final lists stop cleanly, in both Minimal and Full.
