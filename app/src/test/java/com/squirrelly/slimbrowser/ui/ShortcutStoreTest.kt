package com.squirrelly.slimbrowser.ui

import android.content.Context
import android.graphics.Bitmap
import androidx.test.core.app.ApplicationProvider
import com.squirrelly.slimbrowser.ui.bottomscreen.ShortcutStore
import com.squirrelly.slimbrowser.ui.bottomscreen.ShortcutKind
import com.squirrelly.slimbrowser.ui.bottomscreen.shortcutSearchUrl
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ShortcutStoreTest {
    @Test fun tileOrderPersistsSeparatelyForEachTabAndPinGroup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = ShortcutStore(context)
        fun add(title: String, kind: ShortcutKind = ShortcutKind.PAGE): String {
            val url = if (kind == ShortcutKind.SEARCH) "https://example.com/search?q={query}" else "https://example.com/"
            assertTrue(store.save(null, title, url, kind))
            return store.shortcuts.value.last().id
        }
        val pageA = add("Page A")
        val searchA = add("Search A", ShortcutKind.SEARCH)
        val pinA = add("Pin A")
        val pageB = add("Page B")
        val searchB = add("Search B", ShortcutKind.SEARCH)
        val pinB = add("Pin B")
        store.togglePinned(pinA)
        store.togglePinned(pinB)

        store.move(pageB, pageA)
        store.move(searchB, searchA)
        store.move(pinB, pinA)
        val moved = store.shortcuts.value
        store.move(pageB, pinB)
        store.move(searchA, pageA)
        store.move(pinB, "missing")
        assertEquals(moved, store.shortcuts.value)

        val restored = ShortcutStore(context).shortcuts.value
        fun visible(kind: ShortcutKind) = restored.filter { it.kind == kind }.sortedByDescending { it.pinned }.map { it.id }
        assertEquals(listOf(pinB, pinA, pageB, pageA), visible(ShortcutKind.PAGE))
        assertEquals(listOf(searchB, searchA), visible(ShortcutKind.SEARCH))
    }

    @Test fun faviconIsAvailableImmediatelyFromMemory() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = ShortcutStore(context)
        val icon = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
        assertNull(store.memoryIcon("https://icons.example/saved"))
        val revision = store.iconRevision.value

        store.cacheIcon("https://icons.example/visited", icon)

        assertSame(icon, store.memoryIcon("https://icons.example/saved"))
        assertEquals(revision + 1, store.iconRevision.value)
        assertNull(store.memoryIcon("https://another.example/saved"))
    }

    @Test fun iconsSurviveStoreRecreationAndStayVisibleAfterFreshnessWindow() = runBlocking<Unit> {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val url = "https://icons.example/page"
        coroutineScope {
            ShortcutStore(context, this).cacheIcon(url,
                Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888))
        }
        val cached = java.io.File(context.cacheDir, "shortcut-icons").listFiles()!!.single()
        assertTrue(cached.setLastModified(System.currentTimeMillis() - 73 * 60 * 60_000L))
        val reopened = ShortcutStore(context)
        assertNull(reopened.memoryIcon(url))
        val restored = reopened.loadIcon(url)
        assertNotNull(restored)
        assertSame(restored, reopened.memoryIcon(url))
        assertNull(reopened.loadIcon("https://another.example/page"))
    }

    @Test fun searchTemplatePersistsAndTreatsInputAsASingleQueryValue() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = ShortcutStore(context)
        val template = "https://example.com/search?q={query}&fixed=1"
        assertFalse(store.save(null, "Invalid", "https://{query}.example.com/search", ShortcutKind.SEARCH))
        assertFalse(store.save(null, "Invalid", "https://example.com/search?{query}=1", ShortcutKind.SEARCH))
        assertTrue(store.save(null, "Search", template, ShortcutKind.SEARCH))
        val restored = ShortcutStore(context).shortcuts.value.single()
        assertEquals(ShortcutKind.SEARCH, restored.kind)
        assertNull(shortcutSearchUrl(restored.url, "  "))
        assertEquals("https://example.com/search?q=A%26B%20%23%20%E6%97%A5&fixed=1",
            shortcutSearchUrl(restored.url, " A&B # 日 "))
    }

    @Test fun pinnedEditsPersistAndDeletedOrUnsupportedEntriesDoNotReturn() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = ShortcutStore(context)
        assertFalse(store.save(null, "Unsupported", "javascript:alert(1)"))
        assertTrue(store.save(null, "Original", "https://example.com/first"))
        val saved = store.shortcuts.value.single()
        store.togglePinned(saved.id)
        assertTrue(store.save(saved.id, "  Edited  ", "https://example.com/second"))

        val restored = ShortcutStore(context)
        assertEquals(saved.copy(title = "Edited", url = "https://example.com/second", pinned = true),
            restored.shortcuts.value.single())
        restored.delete(saved.id)
        assertTrue(ShortcutStore(context).shortcuts.value.isEmpty())
    }
}
