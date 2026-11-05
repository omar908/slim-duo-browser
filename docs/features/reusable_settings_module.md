# Reusable Settings module

## Scope

This implements roadmap item SETTINGS-01 on top of the working module host and the
Thor-validated Site controls dialog fix. It moves existing capabilities into a shared
presentation; visual redesign, organization/presets and Advanced options remain separate
roadmap work.

The browser's Settings button selects the Settings module. Thor displays it on the bottom
screen while the top browser stays visible. Single-screen devices open it manually in the
shared bottom sheet. Foldable in-window Links placement remains unchanged; Settings opens
in the module sheet there. The module selector contains Links and Settings, replacing the
separate Site controls registration.

Inside Settings, **Settings** contains browser-wide controls and **Current site** contains
the existing site controls. Current site follows the browser's active page/tab. AdBlock and
NoScript remain independent; existing saved/temporary scope, source update restrictions and
incognito policy behavior are retained.

## Architecture and ownership

- `SettingsContent` owns the existing settings view, actions, updater connection, coroutine
  scope and nested dialogs, without owning an Activity or browser View.
- `SettingsModule` hosts browser-wide content and `SiteControlsView` under its mount lifecycle.
  It receives the profile, observable page context and narrow close/return callbacks.
- `SettingsActivity` and `IncognitoSettingsActivity` remain compatibility entry points using
  the same content. Normal browser Settings navigation no longer starts these Activities.
- The host owns placement and module selection. Closing Settings returns Thor to Links or
  dismisses the single-screen sheet. Switching modules destroys the Settings mount, cancels
  its work, closes dialogs and disconnects the updater reader; it does not cancel the shared
  coordinated update solely because the UI closed.

All nested Settings windows use the owning top-level window token and attached-dialog type,
including nested sheets on a Presentation. Using the application window token avoids an
unsupported subwindow-of-subwindow attachment. Private dialogs set `FLAG_SECURE`.

Global policy changes preserve the existing apply/reload confirmation when returning to
browsing, rather than reloading during edits. Confirmed Current site edits request a reload
for the matching page context and close Settings. Leaving Settings reuses the same browser
preference/reload handling used when returning from compatibility Activities. Data-saver and
history actions are also applied on return. Returning from background while the Thor Settings
module remains visible does not prematurely apply a pending document reload.

Selected module identity survives host recreation through the existing ViewModel. The
internal Settings/Current site section and unconfirmed editor drafts are not persisted across
module destruction. Saved policies and source configuration use their existing stores.

## Validation and device gate

Regression coverage includes the existing settings, private-profile, source-update and
policy suites; shared-sheet routing without an Activity launch; deferred reload on return;
virtual-display Settings/DNS dialogs; nested site editors; cleanup and host switching.

Local validation, including the single-screen follow-up, passed 364 JVM tests, 12 combined
emulator tests (host, real scrolling, foldable and NoScript navigation), and
debug/instrumentation/minified-release builds. The user validated the initial migration on
Thor and Pixel; the user also confirmed the subsequent sheet fixes work on Pixel.

On Thor and Pixel, validate:

1. Open Settings from browser controls. Confirm bottom-screen placement on Thor and a manual
   sheet on Pixel. Switch between Links, Settings and Current site.
2. Change global AdBlock/NoScript choices. Editing must not unexpectedly reload the page.
   Return to browsing and confirm the existing reload prompt and its Cancel behavior.
3. Apply/reset saved and temporary Current site choices. Confirm reload and persistence,
   follow a different page/tab and verify Current site follows it.
4. Open Manage Sources, DNS/custom DNS, saved policies and content editors; verify window
   placement and that nested dialogs work. Check Force Update and private source restrictions.
5. Close/reopen, switch modules, background/foreground and change theme. Check Links and
   screen restoration, no leftover dialogs and private-session isolation.

The global Settings list is intentionally reused. Its segmentation, text/theme consistency
and friendly presets remain SITE-01/SETTINGS-02 rather than being folded into this migration.

## Single-screen follow-up

The user validated the migration on Thor and Pixel, then reported two Pixel sheet issues:
scrolling back toward earlier settings could drag/dismiss the sheet, and opening Links after
Settings did not select Links. Settings and Current site now use nested-scrolling containers
so the sheet can delegate gestures to scrolled content. Explicit Links/Settings entry points
select the requested module, including when a sheet is already open; they do not blindly
restore the last tool or dismiss/recreate the window just to switch tools.

Regression coverage includes real touch swipes after scrolling the settings list, sheet
state during the fresh reverse gesture, Settings-close-to-Links reopening, and switching an
existing sheet back to Settings. Recheck these fixes on Pixel; swipe-to-dismiss at the top
of content, Back and Close tools remain available.
