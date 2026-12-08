package com.squirrelly.slimbrowser.ui.bottomscreen

import android.view.View
import android.widget.*
import android.view.ViewGroup
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.content.res.ColorStateList
import androidx.appcompat.app.AlertDialog
import androidx.compose.runtime.staticCompositionLocalOf
import com.squirrelly.slimbrowser.ui.OledTheme
import com.squirrelly.slimbrowser.R

internal fun trackerSearchShortcuts(entries: List<SavedShortcut>, title: String): List<SavedShortcut> =
    entries.filter { it.kind == ShortcutKind.SEARCH && shortcutSearchUrl(it.url, title) != null }
        .sortedByDescending { it.pinned }

internal fun trackerShortcutUrl(entries: List<SavedShortcut>, id: String, title: String): String? =
    entries.firstOrNull { it.id == id && it.kind == ShortcutKind.SEARCH }
        ?.let { shortcutSearchUrl(it.url, title) }

internal val LocalTrackerCreateSearchShortcut = staticCompositionLocalOf<() -> Unit> { {} }

internal fun showTrackerSearchShortcuts(anchor: View, anime: TrackedAnime, open: (String) -> Unit,
                                      createShortcut: () -> Unit = {}): AlertDialog? {
    val names = anime.titles
    if (names.isEmpty()) return null
    val builder = moduleAlertBuilder(anchor.context).setTitle(R.string.tracker_search_using)
        .setNegativeButton(android.R.string.cancel, null)
    val context = builder.context
    val density = context.resources.displayMetrics.density
    fun dp(value: Int) = (value * density).toInt()
    val column = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(4), dp(16), dp(8))
    }
    column.addView(TextView(context).apply { setText(R.string.tracker_search_title); setTextColor(Color.LTGRAY) })
    val title: () -> String
    if (names.size == 1) {
        column.addView(TextView(context).apply {
            text = names.single(); setTextColor(Color.WHITE); textSize = 16f
            setPadding(0, dp(12), 0, dp(12))
        })
        title = { names.single() }
    } else {
        val spinner = Spinner(context, Spinner.MODE_DROPDOWN).apply {
            id = R.id.tracker_search_title_selector
            contentDescription = context.getString(R.string.tracker_search_title)
            backgroundTintList = ColorStateList.valueOf(OledTheme.palette(context).ink)
            setPopupBackgroundDrawable(ColorDrawable(Color.BLACK))
        }
        val choices = moduleSingleChoiceAdapter(context, names)
        spinner.adapter = object : ArrayAdapter<String>(context, android.R.layout.simple_spinner_item, names) {
            override fun getView(position: Int, recycled: View?, parent: ViewGroup): View =
                (super.getView(position, recycled, parent) as TextView).apply {
                    setTextColor(Color.WHITE); textSize = 16f; maxLines = 2
                    ellipsize = android.text.TextUtils.TruncateAt.END
                }
            override fun getDropDownView(position: Int, recycled: View?, parent: ViewGroup): View =
                (choices.getView(position, recycled, parent) as CheckedTextView).apply {
                    isChecked = position == spinner.selectedItemPosition
                }
        }
        column.addView(spinner, LinearLayout.LayoutParams(-1, dp(56)))
        title = { names[spinner.selectedItemPosition.coerceIn(names.indices)] }
    }
    val shortcuts = trackerSearchShortcuts(ShortcutStore(context).shortcuts.value, names.first())
    var dialog: AlertDialog? = null
    if (shortcuts.isEmpty()) {
        column.addView(TextView(context).apply {
            setText(R.string.tracker_search_shortcuts_empty); setTextColor(Color.WHITE)
            setPadding(0, dp(12), 0, dp(8))
        })
        builder.setPositiveButton(R.string.tracker_search_create_shortcut) { _, _ ->
            if (anchor.isAttachedToWindow) createShortcut()
        }
    } else {
        val list = ListView(context).apply {
            id = R.id.tracker_search_shortcuts
            adapter = object : ArrayAdapter<String>(context, android.R.layout.simple_list_item_1, shortcuts.map { it.title }) {
                override fun getView(position: Int, recycled: View?, parent: ViewGroup): View =
                    (super.getView(position, recycled, parent) as TextView).apply { setTextColor(Color.WHITE) }
            }
            divider = ColorDrawable(0xFF484C55.toInt()); dividerHeight = dp(1).coerceAtLeast(1)
            setOnItemClickListener { _, _, index, _ ->
                if (!anchor.isAttachedToWindow) return@setOnItemClickListener
                val url = trackerShortcutUrl(ShortcutStore(context).shortcuts.value, shortcuts[index].id, title())
                dialog?.dismiss()
                if (url != null) open(url)
                else Toast.makeText(context, R.string.tracker_search_shortcut_unavailable, Toast.LENGTH_LONG).show()
            }
        }
        val viewport = android.graphics.Rect().also(anchor::getWindowVisibleDisplayFrame)
        val maxHeight = (viewport.height() * .4f).toInt().coerceAtLeast(dp(56))
        column.addView(list, LinearLayout.LayoutParams(-1, minOf(dp(56 * shortcuts.size.coerceAtMost(5)), maxHeight)))
    }
    dialog = showTrackerDialog(anchor, builder.setView(column))
    return dialog
}
