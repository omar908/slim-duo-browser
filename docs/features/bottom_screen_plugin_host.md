# Bottom Screen Plugin Host

## Scope

The secondary display hosts trusted, compiled-in UI modules. Links and Settings are
registered in `MainActivity`. Adding another module does not require changing display
detection, Presentation theming, or foreground restoration. The user verified saved site
policy persistence and per-site AdBlock overrides in the updated release APK on Thor.

The built-in modules run in process. The exported Content Provider and page broadcasts provide a separate companion-app interface with their own permission model. Single-screen devices open the shared module host in a bottom sheet through Modules or a dedicated tool shortcut. Current site is inside Settings. Close tools, Back or dismissal closes the host and its observers. Foldable in-window placement retains the existing Link Navigator UI. See the [shared Settings implementation](reusable_settings_module.md).

## Site controls window recovery

An API 33 emulator virtual display reproduced the edit crash: `AlertDialog.Builder.show()`
used a normal application window (type 2) with a Presentation window context (type 2030),
causing `IllegalArgumentException: Window type mismatch`. Merely rendering the panel or
testing it inside an Activity does not exercise this failure.

All Site controls confirmation, content and host-permission editors now use an attached
dialog with the mounted panel's window token. This keeps the dialog on the correct display
and preserves its themed context. Private editors also set `FLAG_SECURE`. Editors are
dismissed when the module closes. See Android's
[window type and token contract](https://developer.android.com/reference/android/view/WindowManager.LayoutParams).

The user confirmed the dialog-ownership fix works on Thor. The subsequent
[Settings module migration](reusable_settings_module.md) reuses this groundwork and has its
own device gate; that confirmation does not validate the newer migration.

Local validation: 361 JVM tests, debug/instrumentation builds and the minified release build
passed. The new real-window host tests cover virtual-display confirmation/cancellation,
nested editing, secure private dialogs, cleanup and single-screen reopening. Existing
foldable test setup now installs its WindowInfoTracker override before Activity creation;
host-routing checks invoke the entry handler independently of menu animation timing.

## Architecture

```mermaid
flowchart TD
    WebView[MainActivity / top-screen WebView] -->|loading, extracted content, failure| State[BottomScreenViewModel / BrowserPageState]
    Display[DisplayModeHelper] -->|secondary display| Window[BottomScreenPresentation]
    Window --> Host[BottomScreenModuleHost]
    Registry[MainActivity module registry] --> Host
    Host --> Links[LinkNavigatorModule]
    Host -. additional registrations .-> Future[Future modules]
    State --> Services[BottomScreenServices]
    Services --> Links
    Services --> Future
    Links -->|openUrl| WebView
    Future -->|openUrl| WebView
```

Source files live in `app/src/main/java/com/squirrelly/slimbrowser/ui/bottomscreen/`:

| Component | Responsibility |
| --- | --- |
| `BottomScreenModule` | Stable ID, localized title resource, and view creation contract |
| `BottomScreenServices` | Read-only observable page state and `openUrl(url)` action |
| `BrowserPageState` | Metadata, copied link list, and `IDLE` / `LOADING` / `READY` / `FAILED` status |
| `BottomScreenViewModel` | Activity-scoped latest page state and selected module ID |
| `BottomScreenModuleHost` | Registry validation, tool selector, mounting, and per-module lifecycle |
| `BottomScreenPresentation` | Explicitly themed secondary-display window and deferred show/cancellation |
| `LinkNavigatorModule` | Existing link layout, adapter, search, loading state, and navigation binding |
| `SettingsModule` / `SettingsContent` | Shared browser-wide Settings, Current site section, updater and dialog ownership |
| `SiteControlsView` | Existing independent engine controls, scoped policies and observed resources inside Settings |

The selector is hidden with one registered module. With multiple modules, the toolbar shows the active title and opens a shared grid of icon-and-label tiles. Opening the grid retains the active module's mount. Selecting another tile closes the grid and replaces the mount. IDs must be nonblank and unique, and an unknown saved ID falls back to the first registered module. The Thor and single-screen sheet expose the same module IDs. Selecting Browse on one display explains that it requires a second display.

Thor and Pixel testing confirmed that the shared grid opens and switches modules on both display configurations. The release build and targeted host, presentation, and sheet tests passed.

**Reorder** in the launcher lets you select a module tile and tap its destination. The saved order applies to both hosts and is independent of the startup default. New modules are appended to a saved order.

Long press a module tile to pin or unpin it. The launcher and Shortcuts use the same pinned grid layout, with a full-width divider between pinned and regular tiles. Each row belongs to one section, and reordering stays within that section.

Thor and Pixel testing confirmed separate pinned and regular rows in the launcher and in both Shortcuts tabs, plus module pinning and reordering. The release build and targeted module-host and shortcut tests passed.

Thor and Pixel testing confirmed the standalone Tracker tile, saved tile reordering, and battery display in the updated header.

Site controls receives an injected profile command facade, observable tab/page context, and
a reload callback. It does not own the WebView. Its view has a per-mount lifecycle and is
disposed on unmount or sheet dismissal. The module currently edits AdBlock modes only;
NoScript enforcement remains gated. See [the blocking spec](adblock_noscript_webview_spec.md).

## Browser data and actions

`BottomScreenServices.page` is `LiveData<BrowserPageState>`. New active observers receive the latest state, so a module can populate immediately after selection or foreground restoration. New navigation clears the previous page content and publishes `LOADING`. Successful JavaScript extraction updates the existing cache and publishes `READY`. Main-frame load/HTTP errors, empty extraction results, and extraction parse errors publish `FAILED`. Subresource errors do not publish page failures.

Metadata includes URL, title, language, word count, and the existing body preview (up to 500 characters). Extraction currently examines at most 200 anchors. These are the same extraction limits as before; this interface does not provide the complete DOM or a continuous stream of DOM mutations. The Links button still requests live extraction for pages that change after their initial load, publishing a loading status while retaining the current data until the result arrives.

`openUrl(url)` delegates nonblank URLs to the top WebView's existing navigation path. Modules receive neither the WebView nor the Activity. All module creation, page publication, and navigation calls run on the main thread. Move expensive module work off that thread and cancel it when the supplied lifecycle is destroyed.

The built-in state belongs to the host Activity and does not query the exported provider. Existing incognito extraction/broadcast rules are unchanged; this work does not add incognito integration or broaden external content access.

## Lifecycle and dual-screen guarantees

Preserve these parts of the hardware-verified approach:

1. `DisplayModeHelper` discovers a non-default display dynamically. Secondary-display mode takes priority over foldable mode.
2. `MainActivity.onStart()` starts detection and recreates the secondary host when returning to an existing Activity. `onStop()` dismisses it, clears the reference, and stops detection.
3. `BottomScreenPresentation` uses `Presentation(outerContext, display, R.style.Theme_SlimBrowser)` and posts `show()` to the next main-thread loop. The posted show checks that the Activity is at least `STARTED`; dismissal also cancels that callback.
4. Modules inflate using the Presentation's themed display context. They do not create or manage their own secondary windows.
5. Each mount receives a separate `LifecycleOwner`: it becomes `STARTED` while the Activity is visible and `DESTROYED` when switched away or the host closes. Observers registered with that owner are removed on unmount, preventing old panel views from accumulating across foreground cycles.
6. Selected module ID and Link Navigator query survive Presentation recreation through Activity-scoped ViewModels. View instances are rebuilt; arbitrary module view state is not automatically retained. ViewModel state survives configuration changes, but selection/query persistence across process death is not implemented.

The Link Navigator keeps its existing grouped list and filter. Its drag handle and close button stay hidden on the dedicated bottom display, and link taps continue to load the top WebView. The in-window navigator stays hidden in secondary-display mode.

## Adding a module

Implement `BottomScreenModule`, add a string resource for its title, and register an instance in `MainActivity.bottomScreenModules`. For example, a reading-information module can consume the existing word count without new extraction code:

```kotlin
class ReadingInfoModule : BottomScreenModule {
    override val id = "reading-info"
    override val titleRes = R.string.bottom_screen_reading_info // Add this resource.

    override fun createView(
        context: Context,
        parent: ViewGroup,
        lifecycleOwner: LifecycleOwner,
        services: BottomScreenServices
    ): View = TextView(context).apply {
        services.page.observe(lifecycleOwner) { page ->
            text = when (page.status) {
                BrowserPageState.Status.LOADING -> "Loading…"
                BrowserPageState.Status.FAILED -> "Page unavailable"
                BrowserPageState.Status.IDLE -> "Open a page"
                BrowserPageState.Status.READY -> "${page.metadata.wordCount} words"
            }
        }
    }
}
```

The example's display text should also move into string resources in a real module. Register it alongside Links:

```kotlin
listOf(LinkNavigatorModule(linkNavigatorViewModel), ReadingInfoModule())
```

Use the provided lifecycle owner for page observation and lifecycle-aware work. Keep durable module state in an Activity-scoped ViewModel supplied when constructing the module, as Links does. Do not retain the display context, view, or mount lifecycle owner beyond that mount. Add new browser capabilities to `BottomScreenServices` deliberately rather than passing the Activity to modules.

## Validation

Automated coverage includes registry selection/fallback, switching modules, observer removal, background delivery suspension, action routing, and secondary-window recreation on the same Activity. The Link Navigator module test checks shared data, search restoration, loading state, and link taps through the host services. The existing Link Navigator tests continue covering search/grouping/navigation behavior. Presentation tests also cover cancellation of queued show and disposal of page observers on dismissal.

The initial refactor was checked with an offline Kotlin type-check because Gradle startup was blocked by a Java Unix-domain socket error. A scoped TCP loopback fallback now lets Gradle run normally: the full JVM suite passes, including these module-host tests, real resource processing, and application/test compilation. See [Running regression tests](../testing.md) for commands, the optional Windows workaround, and coverage details.

The user confirmed that this plugin-host refactor works on physical AYN Thor hardware, following the earlier confirmations of the link-only Presentation and foreground fix. This confirms the refactor's working Thor behavior without implying that every regression scenario below was exercised.

For future regression checks: launch, check top/bottom placement, search and tap a link, switch apps and return repeatedly, and confirm the retained query and restored panel. With a second module registered, also switch tools during page loading and verify that only the selected tool updates. Recheck single-screen sheet dismissal and foldable layout behavior separately.

## Future extensions

Separately installed plugins still require discovery, permissions/user consent, a versioned external contract, supported browser actions, and a policy for which app owns the secondary window. This built-in module interface does not grant arbitrary external apps access to the host or load their code.

## Playback prototype

Playback checks the top-screen WebView while the module is mounted. It prefers a
playing HTML video, including video in an open shadow root or an embedded frame.
When WebView supports document-start scripts and frame messaging, the prototype
asks each frame to inspect its own document. Only status is reported to the app,
and commands go back to the selected frame. The controls toggle playback and
seek ±10 seconds within the available seek ranges. Pages with JavaScript disabled
remain unavailable. Switching tools stops status checks and clears the selected
frame without sending a pause command.

On Thor, start an HTML video, select Playback, and check pause, resume and both
seek directions. While the video is playing, switch to Links, then Settings
without changing anything, then back to Playback. Check that the top video kept
playing and the controls still reflect it. The timeline previews the requested time during a drag and seeks on release. Use the ±1-second buttons for fine adjustments, and select 1×, 1.5×, 2×, 3×, or 4× from the speed menu. The timeline uses the available seek range.

Thor validation on anikototv.to confirmed play/pause, ±10-second seeking, and continued playback when switching modules.
The Thor also validated timeline scrubbing, ±1-second seeking, and speed changes.
Thor testing confirmed fullscreen entry and exit and pull-down fine scrubbing.
If prompted when entering fullscreen, tap the video itself on the top screen.
During a scrub, the timeline shows the target time and the signed offset from
the playback position at the start of the drag.

Thor testing confirmed top-screen brightness, media volume, and the larger scrub preview.

Thor testing confirmed the 5% brightness and media volume wheels and the floating scrub overlay.

Thor testing confirmed the horizontal brightness and media volume wheels, their divider, and mute and unmute for the active video.

Thor testing confirmed that site controls remain visible in fullscreen and verified the rounded Playback buttons and mute color.

Thor testing confirmed the Playback diagnostics frame counter reset and the horizontal brightness and media volume wheels. The wheels scroll continuously and snap to 5% steps. Reset frame counters starts a new count for comparison while buffered time remains a live reading.

## Tabs and History

Tabs and History use the shared host on the Thor bottom screen and in the single-screen bottom sheet. History pilots Compose with Material 3 and confirms site deletion inside the module window. Thor testing confirmed both modules and successful History deletion. The emulator smoke test confirmed both modules open in the bottom sheet.

## Compose Playback

Playback uses the shared Material 3 Compose theme for its controls and diagnostics. The timeline and percentage wheels are embedded Android Views. Thor testing confirmed the speed menu, fullscreen, fine scrubbing, diagnostics reset, and centered selection through 100% on both wheels.

Thor testing confirmed that the larger timeline touch area is easier to grab and that Playback shows the remaining time alongside elapsed and total time.

Thor testing confirmed the larger Play/Pause button, evenly spaced seek buttons, speed between the time readouts, and the Brightness & volume button alongside Fullscreen and Mute.

Thor testing confirmed that the separate Brightness and Volume buttons each open their corresponding wheel.

Thor testing confirmed the wider Speed button and the filled states for open Speed, Brightness, and Volume controls.

## Shared controls and startup preference

Playback, Tabs, and History use the shared Compose `ModuleButton` for action-button pressed fills. Playback's custom Play/Pause and Mute controls reuse the same feedback state. Settings retains native buttons with pressed-fill colors in its shared action style. Persistent filled states still indicate open menus or active controls, while ordinary taps briefly show feedback.

The shared module header includes a device-format clock, battery status, and a Default button with a circled checkmark. The module selector shows a down arrow and uses a consistent width across modules. The header stays on one row with a percentage-only battery display when the estimate does not fit. The dedicated display uses pure black for the header and launcher background. Selecting Default saves the current module as the startup default for future browser sessions. The top-bar Modules button opens the session's last active module, starting with the default on a fresh launch. Dedicated tool shortcuts continue to open the requested module. The preference is shared between regular and incognito windows.

Thor and Pixel testing confirmed the single-row header, the percentage-only fallback when the battery estimate does not fit, and the down arrow on the module selector. The release build and all 12 targeted tests passed.

Connecting power replaces the discharge estimate with a charging icon beside the percentage. When an unplugged estimate does not fit, tapping the percentage shows the full estimate in a brief popup below the header.

Thor and Pixel testing confirmed the charging icon and the temporary estimate popup. The release build and targeted battery and module-host tests passed.

Thor and Pixel testing confirmed that the estimate popup is centered beneath the percentage. The popup shifts horizontally only when needed to stay on-screen. Targeted tests cover centering and both screen edges.

Thor testing confirmed the Quality selector and initial Playback button feedback. Quality choices are exposed for compatible JWPlayer instances in the selected video frame. Thor testing confirmed the expanded shared feedback, header clock, and startup-default preference. Debug and instrumentation APK compilation and targeted host, Settings, and lifecycle regression tests pass. The host regression verifies saving the default and retaining it when selecting another module.

Thor testing confirmed the Quality selector, expanded button feedback, shared clock, and persistent startup-default module selection.

Thor testing confirmed instant touch feedback and the green/gray default checkmark. Shared Compose buttons now observe touch-down immediately without consuming the gesture, retaining a brief fill after release for quick taps. The header uses a separator and circled checkmark, green for the startup default and gray otherwise. Accessible default labels and selection state remain available.

The default selector also displays Default beside the checkmark, sharing its existing click target and accessibility description.

## Playback gesture policy

**Settings → Browsing → Allow playback without a page tap** is enabled by default. In **Site controls → Media playback**, choose the global setting, allow playback without a page tap, or require a page tap. Apply and reload to use the new policy. The top-level origin determines the WebView policy for the page and its embedded players. Incognito can adjust the policy for its session without saving those changes to the regular profile.

On the Thor, Anikoto started with sound when playback without a page tap was allowed, and the Playback module could still pause and resume after entering fullscreen. Changing the user agent alone did not affect initial mute, so the user-agent experiment was removed. Fullscreen entry can still ask for a tap on the video.

## Captions and battery status

Thor testing confirmed that Playback's **CC** menu works and that the shared bottom-screen header shows battery percentage and estimated time remaining while unplugged. The CC menu sits between Speed and Skip Scene and supports caption and subtitle tracks exposed by JW Player or the active HTML video.

The shared header separates the clock, battery and Default control with pipes and uses the same text size for each. The battery estimate uses the remaining charge and either reported average current or smoothed live current. When those readings cannot produce an estimate, it uses the observed percentage drop while the host is active. That fallback needs at least ten minutes of readings and a drop of two percentage points. The Thor test confirmed an estimate appeared, without identifying which source supplied it.

Thor testing confirmed the one-line battery readout and the `(draw)` label while unplugged. The estimate is dimmed beside the percentage when both fit. On narrow headers, the percentage is shown first and a tap switches between it and the estimate with its source. The Thor also confirmed that the estimate disappears while charging and returns after unplugging.

The host refreshes when Android reports a power connection change. While active and unplugged, it checks every five seconds by default. Long-press the battery to select Live (one second), five, ten, thirty, or sixty seconds. Both header pipes have equal padding on either side.

Thor testing confirmed Live refresh and the 30-second battery-current diagnostic. Long-press the battery to start the sample, adjust playback or brightness while it runs, then open **Battery sample results**. The Thor reported instantaneous readings of 1,177,394 µA at 1.0 seconds and 987,695 µA at 6.0 seconds. Android did not supply an average-current value for either sample. These readings show that instantaneous current changed during the sample. They do not establish the device's underlying sampling rate.

Thor testing confirmed that **Smoothed live current** works with positive readings enabled and that **Show seconds** works from the clock's long-press menu. **Compare battery estimates** shows the configured method and refresh interval alongside the raw and smoothed readings. One Thor comparison reported 5,745,868 µAh remaining, −496,960 µA instantaneous current, and no reported average. The selected estimate used a smoothed draw of 689,329 µA and displayed about 500 minutes remaining.

Opening the estimate-method submenu could mistakenly set a zero-second refresh interval. Menu navigation now leaves the timer alone, and only supported interval choices can change it. A Thor retest confirmed that the crash no longer reproduced after the fix.

Thor testing confirmed the padded battery time format. Hours and minutes both use two digits, such as `01h 05m`, and the header uses equal-width digits to reduce layout shifts.

The battery long-press menu offers a 20-minute comparison while unplugged. It samples current and charge every five seconds and feeds the same readings to both smoothed live estimates, with positive current allowed or rejected. The report shows predicted and measured percentage drop over the intervals each method covered, plus coverage for the run. The comparison can be finished early from the menu.

The first Thor comparison ran for 20 minutes and measured a one-percentage-point drop. Both modes predicted a 2.7-point drop with 100% coverage. Accepting positive current made no measurable difference in this run. The predicted drop exceeded the displayed drop by 1.7 points, and a single one-point battery reading change provides limited evidence about longer-run accuracy.

The report also shows the total drop in Android's remaining-charge reading in µAh. For each mode, it compares charge predicted from smoothed current with the device-reported charge drop over the same covered intervals. Missing charge readings appear as **Unavailable**.

The second Thor run validated the µAh readout over 20 minutes. The displayed battery level fell by 1.0 percentage point, and Android's remaining-charge reading fell by 91,034 µAh. Both positive-current modes covered 100% of the run and predicted the same drop of 2.5 percentage points and 180,736 µAh. The charge prediction exceeded the device-reported drop by 89,702 µAh, about 98.5%. The gap also appears in the charge readings, so rounding the displayed percentage alone cannot explain it. This run does not establish whether the difference comes from the current readings, remaining-charge readings, or how the app converts current samples into charge drop.

A third Thor run measured a 2.0-point drop and 100,352 µAh over 20 minutes. Both smoothed-current modes covered the full run and predicted 2.7 points and 196,596 µAh. In the separate forward comparison over the final 10 minutes, the charge counter reported 50,892 µAh of drain. Observed charge predicted 49,462 µAh, an underestimate of 1,430 µAh (2.8%). Both smoothed-current forecasts predicted 96,130 µAh, an overestimate of 45,238 µAh (88.9%). Observed charge was closer in that forward window. Positive-current acceptance again made no difference.

Automatic starts with smoothed live current and prefers the charge trend once the latest rolling five minutes show a measurable drop. The charge trend interpolates the window boundary between nearby readings when the sampling interval does not land exactly on it. If the charge trend becomes unavailable, Automatic falls back to smoothed live current when possible, then reported average current or observed percentage drop. The estimate method is saved. Calibration readings are in memory and reset when the module host stops or the device is plugged in. The 20-minute comparison still captures its forward forecast at the 10-minute mark. Thor testing validated the shorter trend window.

## OLED backgrounds and screen idle mode

In dark mode, the module and Settings backgrounds use pure black. **Settings → Appearance → Module display** groups the clock, battery, and idle preferences. Clock and battery long-press shortcuts edit the same preferences.

The main screen and the dedicated bottom screen track inactivity independently. The bottom timeout defaults to Off. The main screen follows the bottom timeout by default and can use a separate setting, including Off. The timeout choices are 5, 10, and 30 seconds, or 1, 2, 5, and 10 minutes. Main-screen idle uses the Playback detector for inline and fullscreen video, including supported embedded frames. Playing video defers idle by default, and detected paused video can idle in fullscreen. **Allow main screen to idle during video playback** overrides this behavior. The idle screen can show a clock with optional seconds, battery percentage, both, or neither. The readouts start centered and shift together every 30 seconds with a 2.2-second transition. The interval gives the readouts time to sit still between moves.

Thor testing confirmed that the lower screen goes idle during top-screen playback and that tapping it restores the same module. The idle overlay keeps the module host attached, so battery comparison sampling can continue through idle. A regression test verifies that the wake tap does not activate the control underneath.

### Playback and keyboard idle follow-up

The Playback module now wakes a covered main screen before sending a Play/Pause
command when **Allow main screen to idle during video playback** is off. The cover
makes the underlying browser invisible, so waking must not depend solely on a later
renderer status poll. Existing playback checks still defer idle while video is playing
and allow paused playback to idle after the timeout. Enabling the setting preserves
the option to control playback while the top screen stays idle.

Keyboard input also counts as activity when Android shows its fullscreen extracted
editor. Shared native input connections report composing/committed text, deletion,
selection, context-menu and editor actions. Compose module fields report their input
updates through a shared callback. Native module/dialog editors, address bars, and
webpage fields use the same display-scoped routing. No text is stored by this routing.
Only an attached editor's own active display is woken/reset; an open but untouched
keyboard does not indefinitely suppress idle. Detached editors cannot wake a display.

Verification passed all 509 JVM tests, three emulator instrumentation tests, and
debug, instrumentation and release builds. Coverage includes the actual main-Activity
Playback wake callback with the playback-idle setting both ways, pending idle-check
invalidation, composing/deleting/Done through a real secondary-display input
connection, timer independence, and controlled inline/cross-origin Playback actions.
Thor/Pixel validation is pending for this follow-up.
Device checks: use a short timeout, pause a video and let the top screen idle, then
resume through Playback. With idle during playback disabled, the top screen should
wake and stay awake during playback (inline and fullscreen). With it enabled, a
Playback command should not wake it. While typing, composing, or deleting in a
fullscreen keyboard editor, its owning display should remain awake without waking
the other screen. Stop typing and confirm the normal idle timeout resumes. Repeat
with a module field and the top address bar/page input, and check private-mode input.

Thor testing also confirmed that the browser startup background is pure black. The launch window and the filter-loading overlay both use `#000000`.

## Independent bottom-screen Browse

The Browse prototype uses a separate WebView in the dedicated display host. It has its own address bar and Back and Forward history. Long-press a link on the top screen and choose **Open link on bottom screen** to open it below. The lower WebView applies the browser's filtering and site policies to its own page, and Playback continues to target the top WebView.

Thor testing confirmed that the top video keeps playing when opening a lower link and that Browse retains its page and scroll position across module switches. The lower WebView is retained for the life of the dedicated presentation. A regression test verifies that switching modules reuses the same WebView, URL, and scroll position.

Long-pressing a link in Browse offers the same four actions as the top browser. **Open in a new tab** selects and loads a tab on the top screen. **Open in a background tab** adds a top-screen tab and loads it when selected. **Copy link** copies the destination, and **Open link on bottom screen** navigates Browse. The **×** next to **Go** clears the lower page and its navigation history. The release build and targeted tests passed. Thor testing confirmed that both tab actions use the top-screen tab list and that the close control clears the lower page.

Both screens also offer **Copy link text** when WebView supplies a nonblank label. Thor testing confirmed that it copies the label on both screens. The clipboard regression test checks that copying the text and copying the destination produce distinct results.

**Open link in incognito** is available from regular browsing on both screens. It foregrounds the private activity and opens the destination in a new active private tab on both cold and warm launches. The handoff supplies only the destination URL as page data. **Copy link text** trims leading and trailing whitespace while preserving the text between them. Targeted regression tests cover the URL-only handoff, private tab selection, and trimmed clipboard text. Thor testing confirmed that the handoff opens a new active private tab and that copied link text has its extra whitespace trimmed.
## Shared History and saved-page Shortcuts

Both regular browser screens record visits in the same History list and retain separate Back and Forward stacks. Incognito uses its existing private History. Long press a History entry or tap **Link actions** to open the browser's shared link menu. **Copy link text** copies the saved page title. The menu offers **Open link on bottom screen** when Browse is available. The module host confirms link actions on its own screen, including when the main screen is idle.

Browse also applies the session's enabled, exact-origin saved element hides and
interaction/scroll repairs. Selection and editing stay on the main browser. Store
changes update Browse's future-document handler without reloading its current page;
reload/navigate the lower page to apply changed rules. Module switches retain the
page, and closing it releases its handler/subscription. Private-session edits stay
isolated. See [saved actions in Browse](element_inspector.md#applying-saved-actions-in-browse)
for behavior, regression coverage, and the device checklist. Experimental NoScript/CSP
permissions remain main-browser-only.

Thor testing confirmed shared History and the saved-page Shortcuts grid. Tap a tile to open below, or long-press for Open above, Edit, Pin or Unpin, and Delete. Saved labels and URLs persist. The icon cache reuses favicons supplied by either regular WebView during browsing and uses a generic fallback when an icon is missing. Incognito displays an unavailable message and does not load saved shortcuts.

Long-pressing a saved page opens the shared link menu alongside its shortcut actions. For search shortcuts, choose **Link actions** and enter a query to use the shared menu on the resulting URL.

**Reorder** uses the launcher interaction. Select a shortcut, then tap its destination in the same pin group. **Pages** and **Search** keep separate saved orders, and pinned shortcuts appear first.

Thor and Pixel testing confirmed that Shortcuts reordering works in both tabs and keeps pinned shortcuts first. The release build and targeted shortcut and module-host tests passed.

Thor and Pixel testing confirmed the shared Shortcut actions and History feedback. Testing also confirmed readable Exit Incognito dialog actions, a distinct reload banner, and that opening private Settings with unchanged filter rules does not prompt for a reload. The release build and targeted regression tests passed.

## MyAnimeList Tracker

**MyAnimeList Tracker** is a standalone module in the launcher. Its browser-owned Android Custom Tab uses the authorization-code flow with PKCE and returns to Tracker through `com.squirrelly.slimbrowser://myanimelist-auth`. The client ID identifies the app, and the token exchange and refresh use no client secret. Access and refresh tokens are encrypted with Android Keystore and kept in the regular browser's local app storage. **Disconnect** clears the local connection.

**Watching** reads the account's Watching list. **Search & add** searches MyAnimeList by title and can add an entry as Watching. **Update episodes** saves the entered episode count for the selected title and displays the count returned by MyAnimeList. List reads begin when Tracker opens. Episode updates require an explicit save.

Thor testing verified sign-in and immediate token refresh with the newly registered Android client. A second Thor test verified the Custom Tab handoff, Watching, title search, adding an entry, saving episode counts, and remaining connected after fully closing and reopening the app. Mocked API tests cover the token requests, Watching and search responses, and the distinct add and episode-update payloads. The release build and targeted tests passed.

Tracker offers text-first **Minimal** and poster-based **Full** views with the same **Watching**, **Search**, and **Discover** actions. Watching sorts by the most recently updated entry. The episode controls stage a count and show the difference from the saved count before sending an explicit update. Discover starts with the current season by popularity and loads the season's pages before applying the selected genre. Search and Discover support **Add as Watching** and **Plan to Watch**, and opening a title shows its details.

Thor testing confirmed that a staged episode count survives a switch between Minimal and Full, and that returning from details preserves the Discover genre filter and scroll position. The release build and targeted tests passed, including mocked seasonal pagination, show details, and list updates.

Tracker retains its selected tab, open show, filters, scroll positions, and episode drafts across module switches and backgrounding within the same browser session. Thor testing confirmed that Tracker resumes where it was left and that prefilled text fields show edits while typing. Show details also supports list status changes and a separate **Remove from My List** action with confirmation.

Tracker's **Home** tab groups the list status selector and Refresh list above the entries. Tapping the title opens a list of names that can be copied individually. Full view opens a larger poster with pan, pinch zoom, and double-tap zoom at the tapped point. The **Info** button and unused tile space open details, and **MAL** opens the show's website in Browse where available. Staged episode differences and Save fit on the episode row when space permits. The removal button opens a confirmation dialog.

**Search** provides title, studio, and voice actor lookup, and details can open related results by genre, studio, character, or voice actor. **Discover** switches between Seasonal browsing through MyAnimeList and Catalog browsing through Tenrai. Cast and catalog reads use [Tenrai's public API](https://api.tenrai.org/documentation) without sending MyAnimeList credentials. The TrackerCatalog interface keeps provider requests and response parsing separate from Tracker and uses MyAnimeList IDs for entries and cast. To switch providers, implement that interface and replace the adapter selected by MyAnimeListTracker. A failed lookup offers Retry and a link to the corresponding page on MyAnimeList. Search, list status, and progress use MyAnimeList directly. Expanded information and cast stay open when Tracker is remounted within the browser session.

Thor testing confirmed the Tracker Home and detail refinements and playback-aware main-screen idle. The release build and targeted battery, Tracker, and idle tests passed.

Thor and Pixel testing confirmed the dark-mode dialog surfaces, shared History link actions, and Tracker title copying. Thor testing also confirmed that each display can idle and wake independently. The release build and 18 targeted tests passed.

Thor testing confirmed that the **Watching** tab dropdown switches between Watching, Completed, On hold, Dropped, and Plan to Watch. Refresh and pagination use the selected status, and each list is sorted by its most recent updates.

Thor validation confirmed that Tenrai Catalog search and cast lookups work in Tracker.

Tracker stores confirmed MyAnimeList list status and episode progress locally by account ID. Opening a show, loading a My List page, or making a confirmed list edit updates the cache. A show missing from a page keeps its last known progress. Catalog uses the cached status and count by MyAnimeList anime ID, and shows a question mark when membership is unknown. The cache survives restarts and is cleared on disconnect, account change, or session expiry.

Thor validation confirmed direct Catalog searches by anime title, studio, and voice actor, including selecting studio and actor results.

Thor validation confirmed that official MAL Search updates Catalog progress, Tracker's search field reflects edits, and Full mode shows character and voice actor portraits.

Tracker keeps the native search editor above the scrolling MAL Search and Catalog results. It requests inline keyboard editing. Episode counts use a Compose field, and Thor testing confirmed they stay visible after scrolling away and back. The removal confirmation and show names dialogs use a pure-black background with a thin white border. The names list uses inset dividers.

### Now Playing prototype

Tracker's **Now Playing** action requests a snapshot from the primary browser page. The browser reads the page title, up to four H1 headings, Open Graph title, Media Session title, and selected-item text. Playback status uses the existing frame-aware controller. Detection runs when requested and supports ordinary sites without site-specific selectors.

Tracker suggests cleaned titles and an episode hint when the page explicitly names an episode. The title can be edited before searching the official MAL API. The user selects the matching show and saves episode progress through the existing controls. Detection never writes progress. MAL authorization and account data stay in Tracker.

A paused video, inaccessible frame, missing metadata, or disabled JavaScript can reduce the available clues. Page titles remain available as a fallback, and the user can enter a title. Embedded player metadata can be generic, and sequels or similarly named shows need confirmation. Scripts read only a small set of public page metadata and do not inspect the complete page body.

For Thor validation, play an Anikoto episode above, open Tracker below, and tap Now Playing. Check the suggested title and episode, edit the title if needed, search, and open the correct show. Confirm that progress remains unchanged until Save. Repeat with another site and after navigating to another episode.
The module host explicitly forwards Now Playing inspection to its browser services. Regression coverage invokes inspection through the mounted module's services, and Android coverage opens Tracker through the host on primary and secondary displays. This covers the forwarding path used by the release APK.

Thor Logcat identified a ClassCastException in the initial release's Now Playing service route. The host now explicitly forwards inspection, and the host-level regression reproduced the missing implementation before the fix. Thor testing confirmed the corrected Now Playing action opens successfully.

Tracker's navigation prototype uses a 48 dp vertical rail with Home, Search, Discover, Now Playing, and Tracker settings. Discover uses a compass icon. The current destination has a filled background, and long-pressing an icon shows its label. The rail scrolls when the available height cannot fit all five actions.

Tracker settings contains the shared Minimal/Full choice and account Disconnect action. The same navigation and core actions apply to both modes and both display hosts. Search input stays above the scrolling results, while episode hints scroll with the relevant results and details. Navigation retains queries, list positions, and unsaved episode drafts. Opening a destination from the rail returns to its list.

Thor and Pixel testing confirmed the vertical sidebar prototype, including navigation, Tracker settings, and the compact content layout. Now Playing, shared Minimal/Full controls, and the existing Tracker actions are validated on both devices. The release build, 31 targeted JVM tests, and three Android integration tests passed.

The unified Search/Discover prototype keeps title search on the official MAL API and resolves studio and voice actor names through Tenrai. Each lookup type retains its own input, filters, results, and scroll position within the browser session. Entry shortcuts open Search with a labeled context and a return action that restores the originating entry and lookup snapshot.

Discover has a compact Seasonal/Catalog switch. Seasonal filters expose season and genre. Catalog initially browses popular entries and supports genre and airing-status filters. Genre options load from Tenrai when filters are first opened. Active filters appear as removable chips. Seasonal and Catalog retain independent filters, results, pagination, and scroll positions.

Thor and Pixel testing confirmed unified Search, Discover filters, and retention of queries, filters, results, and scroll positions across view and module switches.

### Related shows and episode discussions prototype

Show details request `related_anime` from the official MAL API. **Related seasons & shows** lists the relationship label and title, including sequels, prequels and other relationships supplied by MAL. Selecting one opens the existing details view and fetches its own current My List status. Add to Watching, Plan to Watch, progress, status and removal continue to use the existing explicit actions. Opening a relationship never changes My List. Back restores the source entry's information expansion, scroll position and unsaved episode draft, then refreshes its account data. The detected Now Playing episode is not applied to a related show.

Full mode shows a 48 × 72 dp poster beside each related title and relationship. It uses the existing asynchronous, cached poster loader, falls back to the large image URL when the medium URL is absent, and reserves a placeholder when an image is missing or cannot load. Minimal mode stays text-only. The entire row retains the same open-details action in both modes.

**Reddit discussion** opens a confirmation with an editable episode number. The initial value uses the detected Now Playing episode when available, then saved watched progress, then episode 1. It does not assume the next episode has been watched. Confirming searches r/anime using the primary MAL title followed by `episode X discussion`, with community scope and relevance ordering. No generated alias group, exact title phrase, Boolean operator or required flair is added. This is a browser search, not a verified direct thread link; title variants and season-versus-absolute episode numbering can require adjusting the search. The dialog states this explicitly. It makes no Reddit API calls, requires no additional credentials and never updates MAL progress. On Thor the existing URL route opens Browse below, leaving top playback intact; on a single screen it opens in the main browser.

The community's [published flair definitions](https://github.com/r-anime/public-wiki/blob/main/subreddit_information_and_rule_reasoning.md) identify Episode as the discussion-thread flair. Reddit's [search documentation](https://support.reddithelp.com/hc/en-us/articles/19696541895316-Available-search-features), reviewed November 20, 2026, supports title/flair fields, quoted field phrases, uppercase Boolean operators and parentheses. The original query used documented syntax, but its exact-title and mandatory-flair constraints could exclude relevant threads. This is a likely constraint issue rather than evidence that those operators are unsupported. The simpler query follows the user's successful Thor search. Direct Reddit results could not be fetched from the development environment, so live result relevance still requires device validation. Exact-thread resolution remains a possible follow-up if a reliable mapping becomes available.

Thor testing confirmed the related-show prototype works, including the Full-mode posters.

The original multi-alias Reddit lookup had mixed results on Thor. Simplifying the generated query to the first show name followed by `episode X` found the intended discussion. Thor testing of the revised build confirmed the simpler generated search finds the intended thread. Pixel validation remains pending. Automated URL tests validate construction, not Reddit's search results.

Pixel validation remains pending. Open an entry with known sequels, open one, add it explicitly if desired and return to verify the original scroll position and draft. Confirm an existing related entry shows its own saved progress. Check both Minimal and Full, module switches and a show without relationships. Check Reddit cancellation and ensure neither opening a relationship nor Reddit changes progress. Repeat Reddit result validation on both devices after refining the query.

Automated validation passed with 43 targeted JVM tests, debug/release builds and three Android integration tests. Coverage includes malformed/duplicate/self relationships, bounded relationship parsing, independent membership and explicit additions, source navigation/draft restoration, episode validation and encoded Reddit search. The Android tests exercise the attached Reddit confirmation on normal and Thor-sized secondary-display hosts. Now Playing detection and episode inference are unchanged.

The poster/plain-query revision passed 45 targeted JVM tests, debug/release builds and three Android integration tests. New rendering regressions check Full mode's poster placeholder, Minimal mode's text-only layout and the shared open-details action. Search regressions cover the single primary title, whitespace normalization, punctuation/Unicode URL encoding and editable episode confirmation. Android navigation checks now wait for Compose actions to appear after a destination change, resolving a frame-timing failure observed during this run. Physical Thor validation passed for poster rendering and the revised Reddit lookup; Pixel validation remains pending.

The next revision adds a compact **Reddit** action to list entries in both Full and Minimal, including Home, Search and Discover results. It opens the same attached episode confirmation as details, without opening the entry or changing an episode draft. Now Playing title-search results can supply the detected episode; other results use saved progress, including account-scoped cached progress for Catalog entries, then episode 1 when unknown. The generated query now ends in `episode X discussion`. The previously validated `episode X` query remains the baseline for comparing live search relevance.

**Remove from My List** is now under the **Show actions** (⋮) overflow at the right of the details header. It appears only for entries on My List and is disabled while an account request is in progress. The menu item is red and opens the existing attached, show-named confirmation explaining removal of saved progress and rating. Cancel and opening the menu make no account changes. The separate Remove button beneath the detail controls has been removed.

Thor testing confirmed Reddit quick access and the details Remove overflow menu work as expected. Pixel validation remains pending. For remaining validation, try Reddit from Home, Search/Now Playing and Discover in both modes, check the initial episode and confirm the query ends in `discussion`. Verify opening Reddit does not save a pending episode draft or enter show details. In details, open ⋮, select Remove, then cancel; verify the entry remains. If testing confirmation, use an expendable list entry. Check that unlisted entries have no Remove overflow and repeat dialogs on the bottom display while top playback continues.

This revision passed 50 targeted JVM regressions, debug/release builds and three Android integration tests. Coverage verifies list quick access in Full/Minimal, detected/saved/cached episode defaults, preservation of unsaved episode drafts, query construction, hidden/disabled removal controls and explicit named confirmation/cancellation. Emulator tests open the overflow and cancel the removal dialog on primary and Thor-sized secondary displays without making account writes. The expanded fixture waits for composition before exercising its actions.

The shared Reddit action now uses a 28 dp Reddit icon within a 56 × 48 dp touch target, with the accessible label **Reddit discussion**. Material 3's existing plain-tooltip component shows that label on long press. Long press does not navigate or open episode confirmation; a normal tap dismisses the tooltip and opens the existing confirmation. The same component appears below MAL in the right-hand action rail of both list entries and show details, in Full and Minimal. The separate Reddit content button beneath the details entry has been removed. Details retain the detected episode hint when available, and list results retain their saved/cached episode defaults.

Thor testing confirmed the Reddit icon and long-press tooltip work in both lists and details. Pixel validation remains pending. In Full and Minimal, check that lists and details each show one Reddit icon below MAL. Hold the icon to check the tooltip and release without opening a dialog. Tap it to verify the episode confirmation, then check the existing Reddit search and cancellation. Verify the details content has no duplicate Reddit button and that progress remains unchanged until explicitly saved.

The icon/tooltip revision passed 52 targeted JVM regressions, debug/release builds and three Android integration tests. Entry tests cover the shared rail in list/detail and Full/Minimal combinations, episode defaults, and long press without navigation or progress edits. Emulator coverage confirms the tooltip appears on the module's primary or Thor-sized secondary display, followed by the episode confirmation and existing overflow behavior. Test fixtures now await initial browser navigation before loading controlled content and keep browser chrome attached while asynchronous WebView callbacks finish.

### Cast placement and return from Browse

Expanded characters and voice actors now appear directly after the cast toggle, before Related seasons & shows. While cast is being fetched, that location shows a local spinner and **Loading characters & voice actors…**. Empty results, retry and MAL fallback stay in the same section, so the response does not appear beyond the related-show list. Collapsing cast leaves related shows available.

Browse has a shared **Return to [module]** shortcut for pages handed off by a module. The browser captures the source module before selecting Browse; Tracker, Shortcuts and other registered modules use the same route. The shortcut is a compact, one-use chip before the history arrows. It is consumed before returning to the source module, leaving no gap when Browse is reopened. An unconsumed chip remains available on the empty black landing state after × closes the page. Following links, typing a new URL, using Back/Forward and switching modules retain an unconsumed source. A fresh handoff replaces it; a page opened from the top screen clears an unrelated previous source. Browse cannot be its own return destination. This source is held only in the current browser session and is cleared when Browse is disposed.

Return selects the source module without navigating or interrupting the top page. Tracker retains its existing details, query, scroll and episode-draft state across that switch. The existing Open Shortcuts action remains available on Browse's empty landing state.

Thor testing confirmed cast placement and Return to MyAnimeList work as expected. For future regression checks, open cast for an entry with several related shows and confirm loading/results appear immediately below the toggle. From a Tracker entry, open MAL or Reddit below, follow a link, and use Return to MyAnimeList Tracker to check the same entry and draft. Repeat after closing the lower page with × and after switching modules or leaving/reopening the app without terminating it. Open a shortcut below to check its source label, then open a lower page from a top-screen link to ensure a stale Tracker return action is cleared. Keep a video playing above throughout these checks.

Validation passed with 56 targeted Tracker/Browse JVM regressions, debug/release builds and three Android host integration tests. Cast tests verify expanded results and local loading precede related shows, and collapsed cast leaves related shows available. Browse tests exercise the generic source label/callback, retained lower page and source across host remounts, return after page closure, internal navigation, replacement/clearing on new handoffs, invalid URLs and prevention of a return to Browse itself. The Android controlled-page fixture stops initial page loading after its navigation job finishes, avoiding dependence on startup-page network progress. Physical Thor validation passed for cast placement and the Tracker return flow; Pixel validation of the shared cast layout remains pending.

The unified Search/Discover release build passed with 35 targeted JVM regressions and three Android integration tests covering normal and Thor-sized secondary displays. Live Tenrai genre retrieval and combined genre/airing filtering were also verified.

### Shared dialog construction and content palette

App-owned alert dialogs use `moduleAlertBuilder`; popup editor sheets (DNS and filter sources) use `moduleSheetDialog`. Both live in `ModuleMaterialTheme.kt` and share the explicit black background/light-text dialog palette, independent of system day/night mode. Create custom views and inflate dialog layouts/rows using the returned dialog/builder context, or `moduleDialogContext`, rather than the Activity's ordinary page context. Preserve each caller's window attachment, dismiss lifecycle and incognito secure flags.

The audit covers Inspector, Site controls, Settings alerts and editor sheets, link actions, Incognito exit, detected-media prompts, legacy History confirmation dialogs, battery diagnostics, and existing Tracker dialogs. The module host, standalone Site controls and legacy History details are content sheets, not popup editors. They use `moduleContentSheetDialog`, which preserves the caller's original bottom-sheet theme without the popup overlay. Their content keeps its original contexts and colors. Platform-owned permission prompts, keyboard UI, external player/browser UI and website-rendered modals are outside these factories.

`DialogArchitectureTest` centralizes constructors and explicitly protects those three content-host paths from popup styling. `ModuleDialogThemeTest` exercises custom text/editors, inflated filter-source content, buttons and sheet backgrounds in light and dark configurations. Existing device tests retain coverage for attached dialog ownership and secure private editors.


The sheet-style correction restores only the module host, standalone Site controls and legacy History details. Popup alerts, DNS/filter-source editor styling and the inspector/hide-limit improvements remain intact. Light/dark regressions compare content-sheet attributes with the original framework bottom sheet and exercise the actual module and Site controls entry points. Physical Pixel/Thor retesting is pending.

Sheet restoration verification passed all 501 JVM tests, four emulator host/dialog tests, and debug, Android test and release APK builds. The emulator checks cover single-screen Site controls/module switching and attached Settings confirmations on a simulated secondary display. Physical device validation remains pending.

## Tracker completion prompt

The shared episode controls in Minimal and Full offer **Mark Completed** after a
successful manual progress increase reaches the show's known positive episode total.
The prompt names the show and confirms the saved count (for example, 12/12). Progress
is already saved before the prompt opens. **Not now**, Cancel, or dismissing the
prompt leaves that count and the existing status intact.

Accepting sends a separate status-only MAL update through the existing save/cache/list
path; it does not resend or change the episode count. Only the explicit episode Save
flow can offer the prompt: drafts, list/detail refreshes, unknown totals, counts below
the total, already-completed entries, and already-at-total progress do not prompt.
Server-confirmed counts that differ from the requested total do not prompt either.
The existing shared black popup host keeps the confirmation on the current display.
Before showing or accepting, the account, saved membership/progress and busy state are
checked. A detached module cannot open the dialog. If the status write fails, normal
Tracker error handling applies and the previously saved episode progress is retained.

Verification passed all 516 JVM tests, six combined emulator tests (completion on a
secondary display plus the prior Browse, input and Playback fixtures), and debug,
instrumentation and release builds. Completion coverage includes known/unknown totals,
confirmed versus unconfirmed progress, failed saves, decline/cancel, status-only
acceptance, stale-state rejection, and dialog window ownership. No real MAL account
or list was used by these tests. Thor/Pixel validation is pending. Device gate:
in either Minimal or Full, save progress from below a known total to that total.
Confirm the named prompt appears after saving. Decline once and verify count/status
persist, then test acceptance on an appropriate entry and check Completed plus the
unchanged episode count, including after Refresh/reopening. Verify lower counts,
unknown totals, already-completed shows, and staging without Save do not prompt.
Test from both the Home list and show details, with existing episode drafts and
module switching preserved. These are real MAL writes; use entries you intend to
update, or restore their previous progress/status afterwards.

## Vidstack quality support (Gotaku investigation)

On 2026-11-29 the emulator loaded `https://gotaku.to/title/2esjnq` and observed a
cross-origin `gotakuplay.nl` embed using Vidstack's `<media-player>`. Its public quality
list exposed 360p, 720p and 1080p. Playback previously discovered quality only through
JW Player, explaining why this player's quality choices were unavailable in the module.

The frame-local controller now also reads the owning Vidstack player's documented
[`qualities` API](https://vidstack.io/docs/player/api/video-quality/). It uses
`toArray()`, each quality's `selected` setter, and `autoSelect()` where available.
It does not scrape menu text, rewrite media URLs, access private streaming-engine
internals, or add Gotaku-specific selectors. STATUS only reads choices. Read-only,
loading, unsupported and single-quality lists remain unavailable. There are at most
16 menu choices including Auto, and selection is checked against the exposed list.
An active quality outside that bounded list does not falsely highlight another item.
Existing JW Player support remains first in the quality detection path. The subsequent
[fullscreen and rendering investigation](playback_rendering_investigation.md) adds
Vidstack-aware fullscreen separately and records the still-open Thor frame-drop issue.

Playback diagnostics also exposes the manual **Fix Stutter** resume recovery action.
It inspects the main browser's active video across frames, asks before resetting
recognized video-specific resume data, and reloads without clearing cookies or
other videos. It is available across sites, with explicit unsupported/no-position
feedback rather than broad storage deletion. Browse remains outside this recovery
path. Thor validation on 2026-12-03 confirmed smooth playback returns, including
after seeking back. See the investigation document for detection bounds and
additional checks for other players.

The production controller script was evaluated in the live emulator player: it read
Auto/360p/720p/1080p, switched 1080p to 720p, and restored 1080p. A subsequent live
check used the actual Playback module menu to select 720p, enable Auto, and restore
1080p; inspection of the owning site's player confirmed each choice. Controlled emulator
coverage passed for inline/same-origin video, JW Player cross-origin quality/captions
and playback actions, and Vidstack cross-origin quality selection. The Vidstack fixture
checks owning-player selection, Auto restoration, read-only/loading lists, invalid
indexes, bounded choices, unchanged position and continued playback. All 516 JVM
tests, three Playback emulator tests, and debug/instrumentation/release builds passed.
Thor/Pixel validation remains pending. On device, use
Playback → Quality on the supplied page, switch between manual choices and Auto,
and verify selection follows the site's player while playback/seek/mute/fullscreen
and module switching remain usable. Server/player changes may expose different APIs.

### Combined user validation — 2026-11-30

The user confirmed all changes on `codex/tracker-playback-idle-refinements` work as
intended: playback wake, fullscreen keyboard activity, Browse saved hiding rules and
scroll repairs, the MAL completion prompt, and Vidstack quality support. The device
was not specified in this report. This supersedes the pending device gates above for
these five changes. The user clarified that GitHub Actions has no unresolved pipeline
issue; CI availability is limited by exhausted Actions minutes. The recorded passing
local and emulator results do not claim that a new CI run passed.

## History refinement checkpoint

The shared History module preserves domain groups and collapsible title sections.
It now has per-domain search, individual/multi-select deletion with session-only
undo, retained activity/navigation state, and accurate full-history queries with
explicit pagination. History's overflow menu controls page batches and optional retention
caps; existing history remains unlimited unless the user chooses a cap. Profile
isolation and private-session cleanup remain in place. See [History refinement](history_module.md)
for behavior, migration details and the device checklist. On 2026-12-04 the user
validated the History changes on Pixel, including the global-search crash fix;
Thor validation remains pending.

The follow-up overflow menus and optional remember-position setting await physical
device validation on both devices. Reopening defaults to the domain overview;
background/display restoration preserves context. The shared host distinguishes
intentional module departures from lifecycle teardown without changing other
modules' state policies.

The compact one-use navigation follow-up and its pending device validation are
documented in [browse_navigation_return_chip.md](browse_navigation_return_chip.md).
Start a fresh module handoff for each return-action regression case.