# Playback fullscreen and Thor frame-drop investigation

## Vidstack fullscreen follow-up

Vidstack quality support did not add fullscreen targeting. The existing controller
recognized legacy player wrappers but not `<media-player>`, so Vidstack fell back
to requesting fullscreen on its raw `<video>`. That can exclude the site's controls
and expose provider/native video UI instead. This was a pre-existing gap exposed
when testing the newly supported player, rather than a quality-selection side effect.

The controller now prefers the owning Vidstack instance's documented
[`enterFullscreen('media')` API](https://vidstack.io/docs/player/api/fullscreen/),
keeping its layout and fullscreen state together. If that API is absent, it requests
fullscreen on the owning `<media-player>` element. Vidstack focus targets that
wrapper rather than the raw video. Existing JW Player/legacy wrappers, bare-video
fallback, tap-to-retry behavior, and Android's existing fullscreen exit remain in
place. It does not force native video controls on or off. Browser user-activation
requirements still apply; a module action cannot manufacture a trusted page tap.

Verification passed 516 JVM tests, four emulator Playback tests, and debug,
instrumentation and release builds. The controlled coverage includes Vidstack's
`media` target through cross-origin and open-shadow paths, element fallback without
the Vidstack method, existing legacy wrappers, bare video, and the previous quality,
captions and playback behaviors. Physical device validation of fullscreen remains
pending: enter/exit repeatedly on Gotaku, check that site controls remain accessible,
and repeat with the previously working JW Player site.

## Thor frame drops: observations, not a concluded cause

The user reports video stutter that stops during gentle scrolling and returns after
scrolling stops. It occurs regardless of the selected module, and has occurred at
multiple resolutions; the connected test clip happens to expose only one resolution.
The user confirmed that Playback dropped-frame diagnostics match the visual symptom,
while buffered video remains around 20 seconds.

Read-only device inspection and local Perfetto captures on 2026-11-30 found:

- Android 13/API 33. The active system WebView provider reports
  `com.android.webview` version `109.0.5414.123`; this differs from the newer emulator
  provider. The version difference is a candidate comparison, not proof of a bug.
- Both displays configured for 60 Hz. Initial thermal status was 0 (no reported
  thermal throttling). This is a snapshot, not proof that throttling never occurs.
- Hardware H.264 decoding (`c2.qti.avc.decoder`), with the traced frame dimensions
  1920×1080. The app manifest enables hardware acceleration; the code audit found no
  forced software layer or application refresh-rate override.
- Two stationary/scrolling comparisons reproduced the difference. In the detailed
  pair, approximately 15-second samples recorded 368 versus 0 dropped frames using
  Chromium's `VideoFramesDropped` numeric count. Hardware output and video-frame
  submission continued at approximately 24 frames/second in both samples. These
  counters describe different pipeline stages and must not be added into a presumed
  percentage of encoded frames lost.
- Separate one-second clock samples showed a middle CPU-cluster median of 1.6512 GHz
  stationary versus 2.7072 GHz during scrolling. GPU clocks stayed at 401 MHz; the
  other CPU-cluster medians did not change. Input-triggered boosting is correlated
  with the improvement, but scrolling also changes composition and rendering work.

Chromium's [video renderer](https://chromium.googlesource.com/chromium/src/+/refs/heads/main/media/renderers/video_renderer_impl.cc)
emits the dropped-frame counter used above. A drop notification does not by itself
identify whether decoding, presentation timing, composition, or app/device scheduling
caused the loss. The buffered-video observation argues against network starvation in
this reproduction. Different portions of the playing clip were sampled, so these
are not identical-segment benchmark runs.

The release APK and active clip were left installed; no provider update, device
performance setting, forced-redraw loop, or speculative rendering workaround was
applied. Raw device traces/logs remain local under the ignored `.tools/runtime-repro`
directory. They are not committed, and no stream URLs or credentials are recorded
in this document.

### Higher performance profiles did not resolve it

The user reported stutter in Standard, Medium (reported around 2.48 GHz), and High
(reported around 3.19 GHz). A subsequent high-performance stationary capture observed
CPU clusters at 2.016/2.8032/3.1872 GHz and GPU at 615 MHz at capture start. It still
recorded 270 single-frame drop notifications over approximately 15 seconds, with
372 submitted frames over 15.47 seconds. These are different clip intervals, not
a measured improvement percentage. Higher clocks alone therefore did not reproduce
the scrolling fix; the input-boost correlation is insufficient as a causal diagnosis.
The profile was changed by the user, not by the diagnostic tools.

### Chrome comparison in Standard mode

The user opened the same video link/server in Chrome, reported no stationary stutter,
and switched back to Standard performance. Chrome's active player was inspected
through its debug endpoint without navigating the page. A 10-second sample measured
240 additional total video frames, zero dropped frames, 1920×1080 video, uninterrupted
playback, and approximately 27–29 seconds buffered. Eight one-second clock samples
showed 2.016/2.7072/1.8432 GHz CPU clusters and 401 MHz GPU. This confirms the user's
visual comparison but does not establish identical execution paths across browsers.

Chrome's installed update reports version 158.0.8127.42; the system WebView provider
still reports 109.0.5414.123. A legacy system Perfetto configuration did not collect
Chrome video events, so its empty dropped-frame query is **not** treated as evidence
of zero drops. The numeric Chrome result above comes from the active video's
`getVideoPlaybackQuality()` before/after sample instead. Only the affected page's
video was sampled; no browsing session was modified. The temporary local debug port
was removed after sampling.

### Minimal WebView and targeted resume comparison

A separate, local WebView Render Lab APK reproduced stationary stutter using the
Thor's existing provider, without SlimBrowser's modules, filtering or idle overlays.
Force-stop/reopen and cache clearing did not resolve it. The user reported smooth
first playback after clearing lab storage, with stutter returning on subsequent
playback. This makes SlimBrowser's surrounding UI unnecessary to reproduce the
symptom; it does not establish the precise engine or player defect.

Inspection identified episode-specific local resume records in the Anikoto page
and its Megaplay frame. A lab-only reset clears the matching video's resume records
before reloaded site scripts read them, preserving cookies, preferences and other
episodes. On 2026-12-02 the user confirmed this reset worked, and playback remained
smooth after seeking back to the previous position. Eleven scoped-storage lab tests
passed. These findings support investigating the player's automatic resume path;
they do not prove a universal cause or fix for all players.

The lab source/APKs remain local under ignored `.tools/runtime-repro`. No resume
reset, provider update or bundled engine is included in this production change.
The follow-up on `codex/playback-fix-stutter` implements the agreed manual
**Fix Stutter** recovery action; the user validated production integration on Thor
on 2026-12-03: it restores smooth playback, including after seeking back.

## Manual Fix Stutter recovery

Open **Playback → Show diagnostics → Fix Stutter**. The action is available on
every HTTP(S) site with JavaScript and document-start support; there is no site
allowlist. Detection is intentionally narrower than availability:

- Generic local/session storage records must identify the exact active video source
  URL. Supported JSON records have `src`, `url` or `videoUrl` plus numeric
  `currentTime` or `position`. Numeric keys must use `resume:`, `resume_`,
  `position:`, `position_`, `currentTime:` or `currentTime_` followed by that full
  HTTP(S) source URL. No title-based or time-like-key guessing is performed.
- The lab-validated Megaplay-style recipe requires agreement between the live
  player's ID, its `/stream/s-…/<ID>/…` path, and its video container. It resets
  only `vc_<ID>_time`, regardless of the player's hostname.
- Structurally identified Anikoto-style companion records are paired with the
  selected frame's exact URL and episode/server identity. Only the matching
  episode's position and queued progress entry are reset; other shows are kept.

Inspection does not write storage. Unknown players, recognized records with no
saved position, and ambiguous video selection produce distinct feedback. Multiple
playing videos or duplicate selected-frame URLs are refused. Storage inspection
is bounded: at most 256 keys per store, 16 KiB per generic record, a 128 KiB shared
generic read budget and 32 reset operations per document. Oversized companion
records and malformed companion data are refused.

After the shared black confirmation dialog, identity is inspected again. If the
page, video or records changed, the operation stops. Otherwise an ephemeral
document-start plan resets only the matching documents on reload, before player
scripts read resume data. Each document preflights its operations before writes.
Acknowledged documents are retired immediately; later reloads do not keep resetting
progress. Navigation away, **Stop pending reset**, activity destruction or a
two-minute timeout removes pending work. Stopping cannot undo writes already
applied, and failure/timeout feedback states this explicitly.

Cookies, player preferences and unrelated video records are kept. Server-synced
resume history is not modified and may restore progress independently. No resume
plans are persisted, no storage is uploaded, and no redraw loop, provider change
or bundled engine is introduced. Recovery belongs to the main browser only;
Browse does not install its bridge or reset scripts. Normal and incognito activity
instances keep separate, memory-only recovery state.

### Regression coverage and Thor validation

The same 21 storage cases run in Node (`node scripts/test-playback-resume.mjs`) and
in the Android WebView test engine. CI runs the Node cases alongside JVM tests.
Controlled cross-origin instrumentation verifies both documents reset before their
readers, other episodes/preferences remain, cancellation is read-only, a stale
review cannot authorize reset, and the reset is one-shot. Existing Playback tests
cover frame controls, quality and fullscreen alongside this change.

Local verification on 2026-12-02 passed: all 516 JVM tests; all 21 storage cases
in Node and WebView; six emulator instrumentation tests (two recovery tests and
four existing Playback tests); debug, instrumentation and release builds, including
release vital lint. These local results are separate from GitHub Actions results.

On 2026-12-03, the user confirmed **Fix Stutter** restores smooth playback on Thor,
including after seeking back to the previous position. This validates the recovery
for the tested player; it does not establish a universal fix for every stutter cause
or storage format. Additional coverage to retain when testing other players:

1. Use a signed release, reproduce stationary stutter on the same Anikoto episode
   and server, and leave cache/storage intact.
2. Open Playback diagnostics, tap **Fix Stutter**, and first cancel. Confirm the
   video keeps its position. Repeat and choose **Reset and reload**.
3. Start the same player if needed. Confirm recovery reports completion, playback
   starts at the beginning and stays smooth while stationary for 20–30 seconds.
4. Seek back to the previous position and check it remains smooth. Check that
   preferences, another episode's resume, and subsequent normal resume still work.
5. Try another player. Unsupported feedback is expected when it lacks a recognized
   exact-video record; report the site/player so detection can be extended safely.

Any later
rendering fix needs measured evidence and regression checks; resolution reduction is
not a satisfactory root-cause fix, and continuous invalidation is not enabled as a
default workaround. The frame-drop issue remains open.
