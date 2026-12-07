# Delayed unwanted navigation investigation

## Live observation — December 6, 2026

Inspected the user-reproduced ReelFren watch page through the emulator's debug
WebView DevTools endpoint. Inspection was read-only: no taps, reloads, navigation,
handler invocation, or DOM changes. Existing navigation behavior is unchanged.

The page contains a `div#safePopupArea` covering the entire viewport (approximately
411 × 862 CSS pixels). It is fixed at the top-left, with z-index 999999, opacity
0.01, transparent background, and pointer events enabled. Hit tests at the center
and four corners all found this element above the player/page. It has a click
listener, not a visible ad or ordinary anchor.

The associated inline script:

- Creates the overlay after page load unless a first-party cooldown cookie is set.
- On click, calls `window.open` for an external advertising URL on `hai8g.com`,
  requesting a new window, then sets the cooldown and removes the overlay.
- Uses a 500-second cookie lifetime and checks every two seconds whether the
  cookie has disappeared; if so, it recreates the overlay.
- Attempts to focus an opened popup at 300 ms intervals until its focus/closed
  conditions stop the loop.

This explains the apparent delay/random recurrence and why an invisible tap can
lead to unwanted navigation. It establishes the page's attempted popup behavior;
we did not click it to establish how this WebView maps that request to a window or
same-page navigation, nor follow the advertising redirect chain. Other advertising
scripts are present, so this is not proof that all unwanted behavior shares one
source.

## Implications and next validation

The tap is real user activation, even though the target is deceptive. Removing the
stale-hit-test gesture fallback alone would not reliably stop this mechanism.
Blanket rejection of all gesture-driven external navigation would break normal
links, authentication, and other expected behavior.

The narrowest first test is an existing exact-origin saved hide for
`div#safePopupArea` on this site. Hiding instead of removing leaves the element in
the DOM, so this script's existence check does not continually recreate it. This
uses the existing saved-action foundation without changing navigation policy or
introducing a global transparent-overlay heuristic. It has not yet been applied
or validated on the live page.

The user also reported unresponsive fullscreen controls. At inspection time the
video was paused and no DOM fullscreen element was reported. The overlay blocks
normal-page player hit targets, but its responsibility for the fullscreen symptom
is not yet confirmed. Validate fullscreen separately after suppressing the overlay.

## Fullscreen reproduction

The user confirmed that an existing saved hide addresses the invisible overlay on
Pixel. On the emulator, we temporarily hid only that overlay in the live document
to isolate fullscreen, then tapped the site's own Full Screen button.

The site fullscreens its raw `video` and enables native controls. The video retains
computed `pointer-events: none` in fullscreen. Center hit tests return HTML instead
of the video, and real taps on the visible native Play and Exit fullscreen buttons
do not activate them. This reproduces the reported failure with the ad hidden.

A temporary inline `pointer-events: auto !important` on just the fullscreen video
changed hit testing to VIDEO. Real taps then successfully started playback
(`paused: false`, advancing current time) and exited fullscreen using the native
button (`document.fullscreenElement` cleared). This supports a fullscreen-only
hit-testing repair, rather than changing navigation policy or assuming an app
focus problem. The test override was removed after exit and playback paused.

Any app implementation should apply only when the fullscreen element is a video
with disabled hit testing, restore its owned override on exit/navigation, and leave
custom player-container fullscreen behavior intact. Controlled regression coverage
is needed before introducing such a compatibility repair.

During the diagnostic experiments, no persistent site rules or app behavior changes were made. Live emulator page
changes above were temporary diagnostic experiments; the ad was left hidden in
that document to avoid accidental ad activation.

## Automatic fullscreen input repair

The main browser now installs `FullscreenVideoInputRepair` before navigation. A
small document-start script runs locally in each document, including cross-origin
player frames, on providers supporting document-start injection. A main-document
fallback is installed at page completion and custom-view entry for older providers.
The repair never enables JavaScript, stores site settings, or changes navigation
decisions. Browse is unchanged.

On fullscreen change, the script intervenes only if the actual fullscreen element
is a VIDEO with computed `pointer-events: none`. It temporarily sets just that
element's pointer-events to `auto !important`. It does not fullscreen a different
element, enable controls, change focus, or touch videos inside a fullscreen custom
player wrapper. Already-interactive fullscreen videos are unchanged.

On exit, switching fullscreen elements, pagehide, or explicit cleanup, the script
restores the original inline pointer-events value and priority. Stylesheet-driven
values resume naturally when the override is removed. Other inline styles are
preserved; a newer conflicting player-owned pointer-events value is not overwritten.
Empty style attributes created by the repair are removed after forcing Chromium's
lazy inline-style serialization to synchronize. Pageshow rechecks fullscreen state
for restored documents; repeated installation is idempotent. There is no polling
or whole-page mutation observer.

`FullscreenVideoInputRepairTest` covers exact restoration, normal raw videos,
custom wrapper players, conflicting player style changes, video switching,
pagehide/pageshow, same- and cross-origin player frames, disabled JavaScript, and
real fullscreen entry/exit through MainActivity with video hit-testing assertions.

Local verification passed: all 10 focused fullscreen/Playback instrumented tests,
all 569 JVM tests, release assembly, and vital lint. The controlled real-fullscreen
test confirms the video becomes a hit-test target and its original important
pointer-events value returns on exit. This is focused device coverage, not a full
instrumented-suite run.

Thor and Pixel validation passed: ReelFren fullscreen controls work, and existing
players on other sites continue to work. The user also tested additional sites
successfully. Repeatable physical-device checks:

1. On ReelFren, retain the saved hide for the invisible ad, then use the site's
   fullscreen button. Verify native Play/Pause, seek, and Exit fullscreen respond.
2. Exit and confirm the site's normal inline controls still work. Repeat entry and
   exit, and try the Playback module's fullscreen action as well.
3. Check an existing custom player such as Anikoto or Vidstack/Gotaku: its own
   controls should remain intact, including after entering/exiting from Playback.
