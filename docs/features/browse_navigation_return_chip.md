# Browse navigation and one-use return chip

Branch: `codex/browse-navigation` (renamed from the unused declarative-module branch).

Browse now uses the same `ic_arrow_back` / `ic_arrow_forward` vector assets and
borderless selectable background as the main browser. Its native icon controls
have 48 dp targets, Back/Forward accessibility labels and tooltips, and a dimmed
disabled state. They still navigate only the retained lower WebView's history.

The former full-width Return to module row is replaced by an outlined pill at the
left of the navigation strip, before Back/Forward. It uses a small back icon and
module caption. Tracker's compact caption is Tracker; the full destination name
remains in the accessibility label and long-press tooltip. The chip has a 48 dp
minimum target and a 112 dp maximum width, with a single-line ellipsis.

Tapping consumes the source before invoking module navigation. Switching back to
Browse, navigating internally, or rebuilding the host cannot revive a consumed
chip. A fresh valid module handoff arms a new chip. Following links, typing, and
using history retain an unconsumed source. Closing the page with × also preserves
an unconsumed source so the user can still return from the empty landing state.
A top-screen/unowned handoff clears the old source; invalid URLs do not alter it,
and Browse cannot be its own return destination. Full disposal clears the source.

The navigation layout skips a GONE chip entirely: Back moves to the left edge,
Forward sits immediately after it, and the address field gets the recovered space.
No placeholder width or empty return row remains. All common controls stay in one
48 dp row when the address can retain at least 96 dp. On narrower widths, the
address and Go use a second compact row instead of squeezing the address field;
the return/history/page-actions/close controls stay above it. This changes only
native chrome, without reparenting the editor or replacing the WebView.

## Verification and device gate

Regression coverage checks consumption, repeated clicks, fresh handoffs, stale
source clearing, invalid/self sources, host rebuilding, page clearing, and retained
URL/scroll. Geometry tests at 320, 360, 480, and 800 dp verify chip bounds, shared
arrow assets, 48 dp targets, address space, and Back's left-edge placement after
consumption. Long captions retain their complete accessible destination.

The controlled emulator navigation test uses intercepted HTML, real Back/Forward
and chip taps, checks lower-page history and scroll retention, then checks that a
fresh handoff creates a new one-use chip. Existing Browse saved-action tests also
run to protect document filtering and host retention.

User validation confirmed the Browse navigation works as expected.

Manual Thor regression checklist: open MAL/Reddit below from Tracker, follow links, use the
history arrows, tap the chip, and reopen Browse. It should retain the lower page,
show no chip, and place Back at the left edge. Send another page from Tracker or
Shortcuts to check the new caption and fresh chip. Try long module names, × before
using Return, Page actions, and address entry; keep video playing above throughout.

Pixel: the normal Browse module remains second-display-only. Verify its existing
availability notice and unchanged main-browser navigation; the emulator fixture
exercises the lower navigation at narrow widths independently of that restriction.

Automatic Tracker pagination is documented in [Tracker automatic pagination](tracker_auto_pagination.md).
Persistent list caching and declarative module packages remain separate work.

## Shared address editor

Browse's address bar now uses `ModuleInlineEditText`, the native editor behind
the shared module fields, instead of the older plain idle-aware EditText. It
requests inline keyboard editing (no fullscreen/extracted editor), keeps URI
input and select-all-on-focus, and retains keyboard Go and URL/search handling.
Incognito also keeps the no-personalized-learning flag. Website-owned form fields
remain controlled by WebView.

Regression tests cover the shared editor type, normal/private keyboard flags,
URI input, and Go navigation for addresses and search text. Validated on Thor
and Pixel: the shared Browse address editor works as expected. Local verification
for this migration and the query-clear refinement: all 610 JVM tests and both
focused emulator tests passed, and the release APK assembled successfully.

Local verification: all 606 JVM tests passed, three focused emulator tests passed,
and the release APK assembled successfully. User device validation passed for the Browse navigation changes.
