package com.squirrelly.slimbrowser.ui

import android.os.Looper
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.appcompat.app.AlertDialog
import com.squirrelly.slimbrowser.R
import com.squirrelly.slimbrowser.ui.bottomscreen.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class TrackerSearchShortcutsTest {
    @Test fun choicesReusePinnedOrderAndRejectPagesAndInvalidTemplates() {
        val entries = listOf(
            SavedShortcut("page", "Page", "https://example.test/"),
            SavedShortcut("first", "First", "https://example.test/?q={query}", kind = ShortcutKind.SEARCH),
            SavedShortcut("bad", "Bad", "javascript:{query}", kind = ShortcutKind.SEARCH),
            SavedShortcut("pin", "Pinned", "https://example.test/?q={query}", true, ShortcutKind.SEARCH),
            SavedShortcut("last", "Last", "https://example.test/?q={query}", kind = ShortcutKind.SEARCH))
        assertEquals(listOf("pin", "first", "last"), trackerSearchShortcuts(entries, "Show").map { it.id })
        val name = "日本語 & sequel #2 + O'Brien"
        val result = trackerShortcutUrl(entries, "first", name)!!.toHttpUrl()
        assertEquals(name, result.queryParameter("q"))
        assertNull(result.fragment)
        assertNull(trackerShortcutUrl(entries, "page", name))
        assertNull(trackerShortcutUrl(entries, "missing", name))
        assertNull(trackerShortcutUrl(entries, "bad", name))
        assertNull(trackerShortcutUrl(entries, "first", "  "))
    }

    @Test fun alternateTitleUsesExistingSearchAndCancelDoesNotOpenAnything() = withHost { anchor ->
        val store = ShortcutStore(anchor.context)
        assertTrue(store.save(null, "Search", "https://example.test/?q={query}", ShortcutKind.SEARCH))
        val anime = TrackedAnime(42, "Primary", 12, 3, "watching", 2026, alternatives = listOf("Alternative & sequel"))
        var opened: String? = null
        showTrackerSearchShortcuts(anchor, anime) { opened = it }
        var dialog = latest()
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertNull(opened)
        showTrackerSearchShortcuts(anchor, anime) { opened = it }
        dialog = latest()
        dialog.listView.performItemClick(dialog.listView.getChildAt(1), 1, 1)
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        dialog = latest()
        assertNull(opened)
        dialog.listView.performItemClick(dialog.listView.getChildAt(0), 0, 0)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("Alternative & sequel", opened!!.toHttpUrl().queryParameter("q"))
        assertEquals(3, anime.watched)
    }

    @Test fun missingDeletedAndDetachedShortcutsNeverNavigate() = withHost { anchor ->
        val anime = TrackedAnime(42, "Primary", 12, 3, "watching", 2026)
        var calls = 0
        showTrackerSearchShortcuts(anchor, anime) { calls++ }
        assertEquals(anchor.context.getString(R.string.tracker_search_shortcuts_empty),
            latest().findViewById<android.widget.TextView>(android.R.id.message)!!.text.toString())
        latest().dismiss()
        val store = ShortcutStore(anchor.context)
        store.save(null, "Search", "https://example.test/?q={query}", ShortcutKind.SEARCH)
        showTrackerSearchShortcuts(anchor, anime) { calls++ }
        val chooser = latest()
        store.delete(store.shortcuts.value.single().id)
        chooser.listView.performItemClick(chooser.listView.getChildAt(0), 0, 0)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(0, calls)
        store.save(null, "Search", "https://example.test/?q={query}", ShortcutKind.SEARCH)
        showTrackerSearchShortcuts(anchor, anime) { calls++ }
        val detached = latest()
        (anchor.parent as android.view.ViewGroup).removeView(anchor)
        assertFalse(detached.isShowing)
        assertEquals(0, calls)
    }

    private fun latest() = ShadowDialog.getLatestDialog() as AlertDialog
    private fun withHost(block: (FrameLayout) -> Unit) {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup().visible()
        try {
            val activity = controller.get()
            activity.getSharedPreferences("page_shortcuts", 0).edit().clear().commit()
            val anchor = FrameLayout(activity)
            activity.setContentView(anchor)
            block(anchor)
        } finally { controller.pause().stop().destroy() }
    }
}
