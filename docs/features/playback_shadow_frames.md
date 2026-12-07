# Playback discovery inside shadow-root frames

## Miruro investigation

The supplied Miruro Overgeared episode used a `strmcx-embed` custom element with an
open shadow root containing a cross-origin `strm.cx` iframe. That frame held a
ready, playing HTML video and Vidstack controls. The native frame-local Playback
bridge was installed, but the main page reported `window.frames.length === 0` and
had no light-DOM iframe elements.

Playback already scans open shadow roots for videos and frames. However, its
status-probe broadcast and intermediate-frame relay enumerated only
`window.frames`. The embedded controller therefore never received a probe and
could not become the selected Playback target. This is a generic frame-discovery
gap, not a Miruro hostname exception or unsupported video format.

## Repair

A shared child-frame discovery function combines `window.frames` with iframe/frame
elements found in the current document and accessible open shadow roots. A Set
deduplicates Window references. Both top-page probe dispatch and intermediate-frame
relay use the same function, supporting nested shadow-root embeds and dynamically
replaced players without a page reload.

Existing frame-source checks, per-probe tokens, HTTP(S) origin checks, state
selection, fixed commands, and frame reply routing remain unchanged. No browser
navigation, page styling, player configuration, or security policy is changed.
Closed shadow roots remain inaccessible through this discovery path.

## Verification

- Eleven focused device tests passed: the fullscreen repair tests plus Playback
  regressions for ordinary frames, nested cross-origin shadow-root frames, player
  replacement, and Vidstack/legacy fullscreen behavior. The shadow-frame fixture
  exercises the existing Play/Pause, seeking, speed, mute, quality, captions,
  fullscreen, and Skip Scene assertions through the shared test flow.
- The full JVM suite passed 569 tests; release assembly and vital lint passed.
- On the live Miruro episode in the updated emulator build, Playback detected the
  timeline, captions, quality, and Skip Scene controls. Module Play changed the
  frame video to `paused: false`; +10 seconds changed position from 122 to 132;
  module Pause changed it back to `paused: true`.

Pixel validation passed: the user confirmed Miruro Playback controls work as
expected. Repeatable physical-device checks: start the same episode/server, open Playback, check
Play/Pause, seeking, speed, mute, captions/quality where offered, and fullscreen.
Change server or episode and verify the replacement player is detected. Check an
existing non-shadow embed as a compatibility spot check. These device results are
focused coverage, not a complete instrumented-suite run.
