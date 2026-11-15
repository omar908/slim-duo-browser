package com.squirrelly.slimbrowser.ui

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.squirrelly.slimbrowser.ui.bottomscreen.ShortcutStore
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ShortcutStoreTest {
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
