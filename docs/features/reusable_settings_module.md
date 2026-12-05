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

Global policy changes do not reload during editing. A persistent notice outside the scrolling
content shows when the current document needs a reload, across Settings and Current site.
The explicit Reload page action keeps the module open on both devices and warns about unsaved
page input. Confirmed Current site Apply/reset actions also reload without closing the module.
Leaving Settings with pending changes retains the existing reload-or-cancel confirmation.
Cancel keeps the settings saved and the notice pending; it does not mark the document as
using them. Repeated foreground callbacks do not repeatedly prompt for the same pending state.
Returning from background while Thor Settings remains visible does not reload the document.

The notice compares current effective policy, image-loading preference and filter-engine
identity with the document's navigation/reload baseline. Engine identity is weakly referenced
so tracking a pending reload does not retain an old large engine. Manual reload/new navigation
updates the baseline; reverting effective changes can clear the notice. This does not claim
that all request filtering waits for reload: subsequent requests can already use new rules.
Data-saver and history actions retain their browser return handling. Compatibility Activities
continue using the existing reload-request handoff.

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
   Check the persistent notice, reload while keeping Settings open, then change again and
   leave to check the fallback prompt. Cancel and reopen: the notice must remain pending.
3. Apply/reset saved and temporary Current site choices. Confirm reload and persistence,
   follow a different page/tab and verify Current site follows it.
4. Open Manage Sources, DNS/custom DNS, saved policies and content editors; verify window
   placement and that nested dialogs work. Check Force Update and private source restrictions.
5. Close/reopen, switch modules, background/foreground and change theme. Check Links and
   screen restoration, no leftover dialogs and private-session isolation.

The initial migration reused the global Settings list. SITE-01 organization is a separate
follow-up below; friendly presets remain SETTINGS-02.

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

## Shared regular/private UI

Persistent-notice validation passed 369 JVM tests, 13 emulator regressions and the release
build. A controlled WebView fixture verifies script behavior changes after the notice action
while Settings remains open. Device validation of this reload-flow follow-up is pending.
Unconfirmed Current site drafts retain their existing Apply confirmation; simply editing a
dropdown is not treated as a saved global change.

`IncognitoActivity` inherits the same browser Settings entry and module registry. Both normal
and compatibility Settings paths use `SettingsContent`; there is no separate legacy private
layout. The private process/profile preserves ephemeral policy choices and restrictions on
source mutations. The user subsequently confirmed the categorized UI also works in incognito;
the initially reported difference could no longer be reproduced. No distinct UI bug was found.

## Settings organization and visual consistency

SITE-01 groups the existing controls into expandable cards: Browsing, Ad blocking, Scripts
and content, Site policies, Appearance, DNS, Browsing data, and Diagnostics and licenses.
Sections start collapsed for a compact overview. More than one section can be open.
Headers expose expanded/collapsed state to accessibility services. Controls remain mounted
with their existing IDs and behavior; expansion does not change policies or reload pages.
Section expansion resets when the Settings module is destroyed.
The single-screen tool selector and close icon share a compact toolbar. The Settings module
uses that host close action rather than a second close button inside its browser-wide content.

Rule counts/update health stay with Ad blocking. Detailed request counters, tracing and the
controlled CSP check move into Diagnostics. Current site uses separate AdBlock, NoScript
and observed-resource groups, retaining effective-source labels and saved/temporary controls.
Browser-wide and Current site tabs show an explicit selected state. Theme choices stack
vertically so the controls fit narrow displays and larger text.

`SettingsUi` supplies a local light/dark theme overlay, shared foreground/surface/accent colors,
readable disabled labels and consistent action styles. It applies to content, Current site
and nested dialogs without changing WebView or Links styling. Private scope uses a text
notice instead of forcing a dark surface under a light theme. Source/DNS dialog accents and
source deletion icons follow the selected theme as well.

This adds organization, not intensity presets or an Advanced mode. Those remain a later
design task. Recheck category discoverability, light/dark themes, narrow Thor layout and
Pixel scrolling/return behavior before accepting this UI follow-up.

Validation for this follow-up: 366 JVM tests (including category/policy invariance and
light/dark text contrast), 12 combined emulator regressions, and debug/instrumentation/release
builds passed. The compact sheet was visually inspected in both emulator themes. The user confirmed the new organization works on Thor and Pixel.

## Five-group Settings follow-up

The `codex/settings-organization` follow-up replaces the historical expandable-card
layout above with five category destinations: Blocking & privacy, Browsing & network,
Appearance & screens, Modules, and Troubleshooting & about. Current site remains its
sibling tab. Relevant technical controls move under local Advanced sections.

Existing stores, defaults, policy behavior and shortcut entry points are retained.
Central module settings route to existing editors/controllers rather than duplicate
preferences. See [Settings organization](settings_organization.md) for the complete
map, shared-entry contracts and pending Thor/Pixel checklist.
