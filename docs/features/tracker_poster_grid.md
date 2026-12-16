# Tracker poster grid prototype

Tracker lists offer a remembered Rows/Grid menu. Grid is a vertical poster layout
shared by Home, Rated, Search, and Discover. Minimal/Full still controls row and
details presentation independently.

Each poster shows episode progress at the top left and personal score at the top
right. Unknown progress or score uses an em dash; an unknown episode total uses
`?`. Poster and badge taps open details. The two-line title overlay keeps the
existing title actions, including copy and Search using. Editing progress and
ratings remains in details.

Tracker Settings offers Auto columns or a maximum of two to six columns. Auto
adapts to available width; a manual maximum also reduces in narrow windows.
The Rows/Grid menu shows matching icons and marks the current choice with an
accent background and checkmark. Column density stays visible but disabled in
Rows mode; switching back to Grid preserves the previous density choice.
Settings shows the current layout name beside its icon. The list toolbar uses
the same layout component with the optional label hidden to save space.
Layout and density persist across app restarts. Rows and grids retain separate
scroll positions, with grid positions separated by destination and column count.
Changing account clears retained navigation as before.

Grid rows reuse the module scroll container and existing poster loader. Midpoint
prefetch counts shows within each visible row, preserving automatic pagination
without introducing a second scrolling container. Cache and network policies are
unchanged. Horizontal paging and fixed row counts are outside this prototype.

## Verification

All 646 JVM tests and all three focused emulator tests pass; the release APK assembles. Focused tests cover layout
persistence, adaptive density, separate navigation positions, and midpoint
prefetch within grid rows. Emulator coverage checks tile actions, badge spacing,
layout switching, and scroll retention alongside existing pagination behavior.

## Thor and Pixel validation pending

1. Open Tracker and select Grid from the layout icon menu on Home. Check episode
   progress at top left, score at top right, and two-line titles.
2. Tap a poster or badge to open details, then return. Tap its title and check the
   existing title actions instead. Check long titles and unknown scores/progress.
3. Scroll through Home, Rated, Search, and Discover; verify more results load
   automatically where available and filters continue working.
4. Switch destinations, modules, and Rows/Grid, then return. Check each retained
   position. Reopen the app and confirm the selected layout is remembered.
5. In Tracker Settings try Auto, two, and six maximum columns. Check narrow Pixel
   sheets adapt down and badge/title taps remain usable. Try Minimal and Full;
   their row/details behavior should remain unchanged.

Home keeps Updates available immediately after the status dropdown when present,
with Refresh, Back to top, and the layout selector grouped at the right.
Grid density has a two-column minimum; an older
one-column preference is treated as two.
