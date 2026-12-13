package com.squirrelly.slimbrowser.ui

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.squirrelly.slimbrowser.ui.bottomscreen.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ShortcutJsonTest {
    private val context get() = ApplicationProvider.getApplicationContext<Context>()
    @Before fun clear() { context.getSharedPreferences("page_shortcuts",0).edit().clear().commit() }
    private val sample = listOf(SavedShortcut("page","Page","https://example.test/path",true),
        SavedShortcut("search","Find","https://example.test/?q={query}",false,ShortcutKind.SEARCH))
    @Test fun roundTripSeparatesDefinitionsFromPreferencesAndPreservesOrder() {
        val json=ShortcutJson.encode("collection",sample)
        val root=JSONObject(json)
        assertFalse(root.getJSONObject("collection").getJSONArray("entries").getJSONObject(0).has("pinned"))
        val decoded=ShortcutJson.decode(json)
        assertEquals("collection",decoded.id)
        assertEquals(listOf("page","search"),decoded.entries.map{it.id})
        assertEquals(listOf(true,false),decoded.entries.map{it.pinned})
        assertEquals(ShortcutKind.SEARCH,decoded.entries[1].kind)
        assertEquals("https://example.test/?q={query}",decoded.entries[1].url)
    }
    @Test fun importIsDurableIdempotentAndPreservesExistingPreferences() {
        val store=ShortcutStore(context)
        store.save(null,"Mine","https://mine.test/")
        val original=store.shortcuts.value.single()
        store.togglePinned(original.id)
        val collection=ShortcutJson.decode(ShortcutJson.encode("remote-one",sample))
        assertEquals(2,store.previewImport(collection).additions.size)
        assertEquals(1,store.shortcuts.value.size)
        assertEquals(2,store.importCollection(collection).additions.size)
        val reloaded=ShortcutStore(context)
        assertEquals(listOf("Mine","Page","Find"),reloaded.shortcuts.value.map{it.title})
        assertTrue(reloaded.shortcuts.value.first().pinned)
        assertEquals(2,reloaded.importCollection(collection).duplicates)
        assertEquals(3,reloaded.shortcuts.value.size)
        assertEquals("remote-one",reloaded.shortcuts.value[1].sourceCollectionId)
        assertEquals("page",reloaded.shortcuts.value[1].sourceEntryId)
        assertEquals(store.collectionId,reloaded.collectionId)
    }
    @Test fun conflictsNeverOverwriteAndConfirmationRechecksCurrentEntries() {
        val store=ShortcutStore(context)
        val collection=ShortcutJson.decode(ShortcutJson.encode("remote",sample))
        store.importCollection(collection)
        val changed=collection.copy(entries=collection.entries.map{it.copy(url=it.url+"changed")})
        assertEquals(2,store.previewImport(changed).conflicts)
        assertTrue(store.importCollection(changed).additions.isEmpty())
        assertEquals(sample.map{it.url},store.shortcuts.value.map{it.url})
        val own=ShortcutJson.decode(ShortcutJson.encode(store.collectionId,store.shortcuts.value))
        assertEquals(2,store.previewImport(own).duplicates)
        assertEquals(2,store.previewImport(own.copy(entries=own.entries.map{it.copy(title="Changed")})).conflicts)
        val fresh=collection.copy(id="another",entries=listOf(SharedShortcut("new","Later","https://later.test/",ShortcutKind.PAGE,false)))
        assertEquals(1,store.previewImport(fresh).additions.size)
        store.save(null,"Later","https://later.test/")
        assertEquals(1,store.importCollection(fresh).duplicates)
    }
    @Test fun malformedDefinitionsAreCountedAndUnsafeKindsAndUrlsAreNotImported() {
        val root=JSONObject(ShortcutJson.encode("remote",sample))
        val entries=root.getJSONObject("collection").getJSONArray("entries")
        entries.put(JSONObject().put("id","bad").put("title","Bad").put("kind","page").put("url","javascript:alert(1)"))
        entries.put(JSONObject().put("id","bad-kind").put("title","Bad").put("kind","unknown").put("url","https://example.test/"))
        entries.put(entries.getJSONObject(0))
        val decoded=ShortcutJson.decode(root.toString())
        assertEquals(3,decoded.invalid)
        assertEquals(2,decoded.entries.size)
        assertEquals(0,ShortcutStore(context).shortcuts.value.size)
    }
    @Test fun unsupportedVersionsOversizedAndDeepFilesFailBeforeMutation() {
        val valid=ShortcutJson.encode("remote",sample)
        assertThrows(IllegalArgumentException::class.java){ShortcutJson.decode(JSONObject(valid).put("version",2).toString())}
        assertThrows(Exception::class.java){ShortcutJson.decode("not json")}
        assertThrows(IllegalArgumentException::class.java){ShortcutJson.decode(valid+" trailing junk")}
        assertEquals(2,ShortcutJson.decode("\uFEFF"+valid).entries.size)
        assertThrows(IllegalArgumentException::class.java){ShortcutJson.decode("[".repeat(40)+"]".repeat(40))}
        assertThrows(IllegalArgumentException::class.java){ShortcutJson.read(ByteArray(ShortcutJson.MAX_BYTES+1).inputStream())}
        assertThrows(Exception::class.java){ShortcutJson.read(byteArrayOf(0xc3.toByte(),0x28).inputStream())}
        assertTrue(ShortcutStore(context).shortcuts.value.isEmpty())
    }
    @Test fun filesFromSeparateCollectionsMergeWithoutIdCollisions() {
        val store=ShortcutStore(context)
        val first=ShortcutJson.decode(ShortcutJson.encode("first",sample.take(1)))
        val second=first.copy(id="second",entries=first.entries.map{it.copy(title="Second",url="https://second.test/")})
        store.importCollection(first);store.importCollection(second)
        assertEquals(2,store.shortcuts.value.map{it.id}.distinct().size)
        assertEquals(listOf("first","second"),store.shortcuts.value.map{it.sourceCollectionId})
    }
}
