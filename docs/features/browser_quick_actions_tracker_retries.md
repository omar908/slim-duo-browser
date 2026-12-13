# URL copy, Tracker Update affordance, Browse page actions, and API retry

Branch: `codex/url-copy-tracker-update`.

## Browser controls

The main address bar has a Copy current URL icon immediately left of Clear.
It copies the loaded WebView URL, including its query and fragment, rather than
an unsubmitted address/search draft. It does not focus or edit the address field.
Blank pages do not overwrite the clipboard. Regular and incognito browsing share
the implementation with existing link-copy actions; incognito clips are marked
sensitive on Android 13+. Android's clipboard confirmation is used on Android 13+;
older versions get the existing Link copied toast.

Browse has a Page actions (⋮) toolbar button. It invokes the same link-action menu
as a held link using the current lower page URL. No separate action list or setting
is introduced. The loaded page has no literal link label, so Copy link text is not
offered. Existing new/foreground tab, background tab, copy, lower-screen and private
choices follow the shared menu policy. Browse remains open and retains its page
and scroll position when opening above; there is no Open above and close below
option. Blank pages disable the button. The usual navigation/attachment guard
invalidates a stale dialog after the lower page changes or is detached.

## Tracker progress row

The full episode-progress row is still one clickable target. Update is now a small
outlined label at the existing text size, rather than a separate nested button.
Expanded rows show Cancel in that same place. Tapping any part of the expanded
progress row discards the draft, restores the saved count, and collapses the
editor. The old separate Cancel button is removed. Details retain their always-open
episode editor. Saving/completion prompting and retained episode drafts are unchanged.

## One additional API attempt

MAL and Tenrai Catalog use one shared transport policy. Eligible reads, deletes,
and MAL's absolute episode/status PATCH updates may retry once for transient
connection/timeout failures or HTTP 408, 429, 500, 502, 503, and 504. The identical
update payload is replayed; relative increments are never sent to the API.

The usual wait is 250 ms on the existing background worker. Retry-After seconds
or HTTP dates are respected up to two seconds. Longer rate limits are surfaced
without retrying early or holding the Tracker busy for a long sleep. Permanent
4xx errors, malformed JSON, oversized responses, TLS/protocol failures, and
interrupted requests do not retry. OAuth exchange/refresh POSTs are not replayed;
the existing single 401/token-refresh path remains separate.

OkHttp connection retries are disabled for this transport. A per-operation network
budget also counts its built-in HTTP follow-ups, enforcing at most two outgoing
requests for eligible operations and one for OAuth. Retry applies to Tracker APIs,
not WebView browsing, filter downloads, or unrelated networking.

## Verification and device validation

Regression coverage checks current URL versus typed input, clipboard sensitivity,
unchanged focus, Browse's shared callback/retained page and scroll, stale-action
invalidation, disabled empty-page actions, and API retry recovery and limits. A
loopback HTTP fixture covers OkHttp's own 503/Retry-After follow-up behavior.
Existing Tracker interaction coverage exercises Update, increment, Cancel/reset,
and collapsing after saved progress changes.

Validated on Thor and Pixel: all four changes work as expected. Device checks cover
the controls and normal Tracker flows below; retry failure scenarios are verified
by the controlled regression fixtures.

Manual regression checklist:

1. Copy the main URL in regular/incognito mode, including with a typed but unsubmitted
   address. Check the icon fits beside Clear and typing behavior remains normal.
2. Open a Tracker episode row, change the count, then tap the progress text or Cancel
   label. Both should cancel/reset. Repeat Update, Save, and the completion prompt.
3. On Thor Browse, open Page actions, send the current URL to a foreground/background
   top tab, and copy it. Check Browse stays open with its page and scroll unchanged.
4. Use Tracker Home, Search, Discover, details, and progress updates normally. Temporary
   provider errors can recover automatically once; persistent failures still show the
   existing error/fallback UI. Failure cases are covered by controlled local tests.

Local verification: 583 JVM tests passed, the release APK assembled successfully,
and the focused emulator episode-row test passed with real touch input on both
sides of the shared Update/Cancel row. Thor and Pixel validation passed.
