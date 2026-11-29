# Individual inline-script permissions experiment

This main-browser-only prototype adds content-hash allowances to Custom CSP. Browse and saved element hides are unchanged. It is an allowlist: applying it blocks unselected executable inline blocks and inline event handlers, rather than allowing all inline code except a chosen block.

## Use

Open Settings → Current site → **Individual inline scripts (experimental)** after loading the main page. The scan lists each unique observed executable inline block with its SHA-256 fingerprint, character count, occurrence count and a short preview. Preview opens up to 2,048 characters; returning preserves the draft. Check a block to **allow** it. Previously saved fingerprints that are absent from the current page remain listed so they can be revoked.

The list and preview include local **Pattern hints** for recognizable network, storage, page-element, event-hook, generated-code, analytics and framework markers. Hints scan the entire bounded captured block, including code beyond the preview cutoff. They are keyword matches, not a JavaScript parser or evidence of actual execution. Comments, string literals, overridden APIs and unused code can match. No recognized patterns means unknown, not safe; no hint automatically recommends, selects or blocks a script. Full purpose/dependency inference is outside this experiment. Hints and previews are not persisted or uploaded.

Returning from Preview using Back or system cancellation restores the list's scroll position, row order and checked draft. Clear selections keeps the same rows and position, including saved-only fingerprints that have been unchecked, so rows do not disappear underneath the user. These UI changes do not publish settings until Apply/reload confirmation.

Apply opens the existing reload confirmation. Confirming switches this exact origin to Custom, disables broad inline permission, saves the selected hashes and reloads. Custom's own-origin and selected external-host settings also apply; review **Custom script hosts** if external dependencies stop working. Merely scanning, previewing, cancelling, or clearing the draft does not save settings. Clear selections followed by Apply/reload denies all inline blocks. The existing Reset experimental policy clears the hashes and turns the experiment off; the existing Custom inline switch permits all inline scripts again while keeping dormant selected hashes until reset.

The scan cannot undo code that already executed. Approvals take effect before page code on the next navigation through the existing document-start delivery. Hashes match exact source content, including whitespace and Unicode. Changed blocks need approval again. Scripts removed from the DOM before scanning cannot be listed. Scripts with `src`, JSON/import-map data, event-handler attributes, embedded documents and inaccessible shadow contents are not scanned. Event-handler attributes remain denied in selective mode. This is not a complete execution log, and the interface does not claim that an approved block executed: publisher CSP and other app controls may still deny it.

## Persistence and scope

Only validated SHA-256 hashes and existing policy flags persist. Full script bodies are bounded, hashed in native code, then discarded; previews remain in memory only and may contain page-specific values. Duplicate content is grouped by hash. Regular settings survive restart. Incognito inherits the regular snapshot once and keeps subsequent edits in memory. Reset clears saved allowances. Older settings without hashes remain compatible; malformed stored allowances grant no extra trust.

Limits: 64 observed blocks, 65,536 UTF-16 code units per block, 262,144 total scanned code units, 64 approved hashes per origin, and the existing global document-start script budget. Oversized/unlisted blocks stay denied in selective mode. Omitted blocks are counted. Fingerprints cannot inject CSP syntax. Caller sets and exposed snapshots are copied.

Same- and cross-origin HTTP(S) embedded frames receive the existing owner-origin host/inline restrictions without these new hash allowances. Opaque/inherited documents such as about:blank and srcdoc are not validated by this prototype; no complete frame-isolation guarantee is made. Publisher enforcing CSP remains an additional restriction; report-only policy is not promoted to enforcement. Navigation IDs and tab/origin guards reject stale scans and confirmations, including a same-URL reload. No JavaScript bridge, response-body rewriting, new network interception or scriptlet support is introduced.

## Validation

All 502 JVM tests and 18 emulator instrumentation tests passed, with debug, Android test and release APK builds. The controlled hash fixture verifies approved Unicode content, denied unselected/changed blocks and handlers, hash-free HTTP(S) child-frame policies, publisher denial, scanner exclusions and reset. The native interface test verifies preview/draft retention, deferred publication, Cancel and a stale confirmation after a same-URL new navigation. Thor/Pixel validation is pending; emulator success does not establish compatibility with every site's script dependencies or WebView version.

JVM coverage checks standard hash vectors, bounded/deduplicated parsing, invalid hashes, persistence/private isolation, defensive copies, reset and policy compilation. Controlled WebView coverage checks the earliest approved inline block, denied other blocks/handlers, Unicode, changed content, same/cross-origin frame boundaries, publisher denial, reset and catalog exclusions. Native dialog coverage checks draft retention across preview, Apply/reload confirmation and cancelling cleared selections.

Thor/Pixel gate:

1. Scan a main page and confirm entries, previews and tentative pattern hints are usable. Scroll into the list, preview a block, and return with both the Back button and the system gesture; position, row order and checked choices should remain stable. Repeat after Clear selections. On Thor the interface should stay with Settings on the lower screen; on Pixel it stays in the Settings sheet.
2. Select a small set, Apply/reload, then revisit to confirm checked fingerprints persist. Add needed external hosts separately using existing Custom controls. Expect changed or unknown inline blocks to remain blocked.
3. Verify Clear selections is only a draft until confirmed, Cancel changes nothing, and Reset restores the unrestricted experiment state.
4. Reload/navigate while a scan or confirmation is open: stale results must not apply. Verify private edits do not alter regular settings after ending incognito.
5. Check Browse, saved Reddit hides, media controls and module switching remain unchanged. Real-site functionality is exploratory; no script dependency analysis is performed.

After incorporating content-sheet restoration commit 452d2e3, the combined branch passed all 505 JVM tests, six emulator integration tests (inline hash enforcement, draft/confirmation behavior, and single/secondary-display content hosts), and debug/release builds. The uncommitted prototype was preserved during the PR fix; physical Thor/Pixel retesting remains pending.

Pattern-hint and preview-return verification passed all 506 JVM tests, seven emulator integration tests, and debug/release builds. Coverage includes markers beyond the preview cutoff, lexical false positives, unchanged fingerprints, a longer list returning through both Back paths, stable saved-only rows, cleared drafts without publication, and existing content-host/CSP flows. Physical Thor/Pixel testing remains pending.

Pixel validation: the user confirmed the inline-script interface works, the pattern hints help, and returning from preview preserves the list position. A follow-up Pixel report notes an offset tap target in the inline list; that remains under investigation. Thor validation remains pending.

Pixel follow-up (pending device retest): the inline list and preview now use explicit display-sized editor bounds while retaining their existing attached-window token and private-window protection. This change is scoped to these two editors; module sheets and other dialogs retain their styling. Compact Clear/Apply footer labels keep Cancel visible, with full accessibility descriptions and the existing reload confirmation. The list includes end clearance for its final Preview button and explicit white checkbox labels.

A real pointer-injection emulator regression passed center taps on first, middle, and final entries, Preview/Back, Clear, Apply/reload confirmation, and Cancel. This exercises screen coordinates rather than only programmatic clicks. Follow-up verification passed all 506 JVM tests, eight emulator regression cases (including real pointer input and secondary-display inline-editor token/display/private protection), and debug, instrumentation and release builds. The real pointer case also passed a repeat run. Physical Pixel/Thor retesting is still required.
