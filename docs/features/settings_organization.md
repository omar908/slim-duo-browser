# Settings organization

## Scope

The `codex/settings-organization` follow-up reorganizes existing controls without
changing preference keys, policy defaults, profile isolation, or reload behavior.
Current site remains a sibling tab within the Settings module. The five general
Settings destinations are dedicated pages with a visible parent-category Back button
that follows the category navigation stack.

| Group | Contents | Advanced |
| --- | --- | --- |
| Blocking & privacy | Redirect protection, image blocking, Ads, Scripts, site settings and exceptions, clear browsing data | AdBlock rule reset and custom source management; NoScript content defaults |
| Browsing & network | Playback without a page tap, DNS provider | Custom DoH URL and DNS connection check |
| Appearance & screens | Theme, idle timeouts and idle content | None initially |
| Modules | Default module, organize/pin launcher; Shared header: Clock and Battery; History settings, MyAnimeList Tracker settings | History load batch; battery estimation method and positive-current handling |
| Troubleshooting & about | Request counters/trace, controlled-response and document-start CSP checks, battery diagnostics, licenses and app version | The diagnostic destination is already technical |

Filter lists retains enable/disable controls and update status. Its Advanced
entry provides custom URL creation/removal and detailed source information.
Clearing browsing data remains explicit; no settings migration clears cookies,
History, rules, cache or Tracker credentials.

## Shared entry points

- The clock long-press and central Clock editor share `ModuleDisplayPreferences`.
- Battery long-press and central Battery editor share the same refresh/method/sign
  preferences. Central battery diagnostics uses the host's existing battery
  controller so ongoing samples/comparisons are the same as the header shortcut.
- History's overflow shortcut and Modules → History settings call the same
  `showHistoryOptions` editor with the same activity-scoped History session. Opening
  preferences does not enter History or reset its retained navigation state.
- Modules → MyAnimeList Tracker settings opens the existing Tracker settings
  destination, retaining the same presentation/account actions and private-mode
  unavailability. It does not introduce a second token store or account editor.
- Default module writes the same `ModulePreferences` value as the header shortcut.
  Organize & pin opens the existing launcher grid, preserving its editing behavior.
- Current-site policies and their Apply/reload flow are retained. General Settings
  and Current site stay separate scopes; opening categories does not change policy.
- Compatibility Settings activities retain general settings. Module-specific
  actions are disabled there with an explanation because those activities have no
  module host; normal browser Settings supports all module entry points.

No empty settings pages are created for modules with no preferences. Playback
controls, shortcut editing, selection/deletion and search filters remain actions
inside their modules rather than becoming general settings.

## Validation

Automated checks cover central/header battery preference round trips, clock values,
category navigation without preference mutations, Advanced reachability, central
History sharing the same session/store as its shortcut, and existing policy,
incognito, reload notice, contrast and host behavior.

Physical-device checks are pending:

1. Thor and Pixel: navigate all five groups and Back; switch Current site and back.
2. Change clock seconds and battery refresh centrally, then verify long-press menus
   reflect them; change through long-press and reopen central editors.
3. Open central History settings, change remember-position/load batch and verify
   History's own overflow editor. Confirm retention still requires destructive
   cleanup confirmation when applicable.
4. Open Tracker settings centrally; verify Minimal/Full and account actions remain
   available in the same view. Check incognito does not expose the regular account.
5. Change the default module; verify the header default indicator. Open organization
   and confirm pinning and reordering use the existing launcher.
6. Verify Ads updates and source selection, Advanced custom URLs, DNS custom URL,
   and the reload notice work with existing values. Use disposable data for resets.
7. While a battery comparison is running, enter Troubleshooting → Battery diagnostics
   and confirm it sees the same run as the header long-press.

Back navigation is owned by the single-screen dialog, which asks the active module
whether it has local navigation to consume before dismissing. The secondary-display
host does not register this dialog callback, preserving the top video's Back action.
The Settings activity compatibility entry has its own local Back handler.

On 2026-12-05, four targeted emulator checks passed: category/native Back and the
clock shortcut round trip, compact-sheet reverse scrolling and reopening Links,
secondary-display settings dialogs/lifetime cleanup, and History Advanced options,
pagination and retained context. Physical Thor/Pixel validation remains pending.

Final verification also passed all 555 JVM tests and debug, instrumentation and
release builds (including release vital lint). Regression coverage adds central/
header default-module round trips and central History session sharing, along with
the clock/battery preference contracts. `git diff --check` is clean.

## Entry clarity follow-up

General Settings pages and Clock/Battery/Idle editors now use `SettingsEntries` for
inset theme-aware separators and consistent spacing. A control and its supporting
help text share one entry; separators appear between entries rather than splitting
help from the control. Collapsed Advanced containers retain their visibility rules.

The original relocation of redirect protection and image blocking inserted both
switches at the same position, reversing them and placing redirect help beneath
Block images. Explicit ordering and a regression now keep redirect protection and
its help together before the separate image setting.

Theme remains available at Appearance & screens → Appearance & display → Theme. It
still persists `theme_mode` and applies AppCompat night mode; this follow-up does
not remove it or move clock/battery preferences. Clock and Battery now live under Modules → Shared header, with no extra submenu level. Appearance & screens retains Theme and Idle. Physical-device validation of the entry layout is pending.

Verification: focused Settings regressions, three emulator navigation/scrolling/
secondary-display checks, and debug/instrumentation/release builds pass. Regression
coverage explicitly checks redirect-help association, separate image entries,
collapsed containers, spinner labels, and retained Theme access.

Shared-header placement verification: focused Settings tests and debug,
instrumentation and release builds pass. The updated emulator navigation/native
Back/clock-shortcut check passes with Clock entered from Modules. The new placement
and separators still await physical Thor/Pixel validation. Accent customization is
only a proposal; this work does not change theme modes, accent colors or backgrounds.

## OLED visual follow-up

The next branch adds shared OLED accent presets and selective preference separators,
replacing the overly broad divider policy while retaining the five-group structure
and shared entry points. See [OLED refinements](oled_theme_refinements.md) for scope,
manual validation and the DNS chooser proposal. Device validation remains pending.
