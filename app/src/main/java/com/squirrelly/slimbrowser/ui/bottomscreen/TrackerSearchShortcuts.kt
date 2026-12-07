package com.squirrelly.slimbrowser.ui.bottomscreen

import android.view.View
import android.widget.Toast
import com.squirrelly.slimbrowser.R

internal fun trackerSearchShortcuts(entries: List<SavedShortcut>, title: String): List<SavedShortcut> =
    entries.filter { it.kind == ShortcutKind.SEARCH && shortcutSearchUrl(it.url, title) != null }
        .sortedByDescending { it.pinned }

internal fun trackerShortcutUrl(entries: List<SavedShortcut>, id: String, title: String): String? =
    entries.firstOrNull { it.id == id && it.kind == ShortcutKind.SEARCH }
        ?.let { shortcutSearchUrl(it.url, title) }

internal fun showTrackerSearchShortcuts(anchor: View, anime: TrackedAnime, open: (String) -> Unit) {
    val names = anime.titles
    if (names.isEmpty()) return
    fun chooseShortcut(title: String) {
        val shortcuts = trackerSearchShortcuts(ShortcutStore(anchor.context).shortcuts.value, title)
        val builder = moduleAlertBuilder(anchor.context).setTitle(anchor.context.getString(R.string.tracker_search_using_title, title))
            .setNegativeButton(android.R.string.cancel, null)
        if (shortcuts.isEmpty()) {
            showTrackerDialog(anchor, builder.setMessage(R.string.tracker_search_shortcuts_empty))
            return
        }
        showTrackerDialog(anchor, builder.setItems(shortcuts.map { it.title }.toTypedArray()) { _, index ->
            if (!anchor.isAttachedToWindow) return@setItems
            // Re-resolve against current settings: do not launch deleted or stale templates.
            val url = trackerShortcutUrl(ShortcutStore(anchor.context).shortcuts.value, shortcuts[index].id, title)
            if (url != null) open(url)
            else Toast.makeText(anchor.context, R.string.tracker_search_shortcut_unavailable, Toast.LENGTH_LONG).show()
        })
    }
    if (ShortcutStore(anchor.context).shortcuts.value.none { it.kind == ShortcutKind.SEARCH }) {
        showTrackerDialog(anchor, moduleAlertBuilder(anchor.context).setTitle(R.string.tracker_search_using)
            .setMessage(R.string.tracker_search_shortcuts_empty).setPositiveButton(android.R.string.ok, null))
    } else if (names.size == 1) chooseShortcut(names.single())
    else {
        var selected = 0
        val builder = moduleAlertBuilder(anchor.context).setTitle(R.string.tracker_search_title)
        showTrackerDialog(anchor, builder
            .setSingleChoiceItems(moduleSingleChoiceAdapter(builder.context, names), selected) { _, index -> selected = index }
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.tracker_search_choose_shortcut) { _, _ -> chooseShortcut(names[selected]) })
    }
}
