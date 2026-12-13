package com.squirrelly.slimbrowser.ui

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.squirrelly.slimbrowser.ui.bottomscreen.*
import com.squirrelly.slimbrowser.testutil.awaitMainCondition
import kotlinx.coroutines.*
import okhttp3.*
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[33])
class RemoteShortcutCollectionsTest {
    private val context get()=ApplicationProvider.getApplicationContext<Context>()
    @Before fun clear(){context.getSharedPreferences("page_shortcuts",0).edit().clear().commit()}
    private fun collection(url:String="https://search.test/?q={query}",id:String="feed")=
        ShortcutCollection(id,"Fixture",listOf(SharedShortcut("a","Find",url,ShortcutKind.SEARCH,true)))
    private fun install(store:ShortcutStore,source:RemoteShortcutSource,data:ShortcutCollection=collection()) {
        store.applyRemote(store.remotePreview(source,data,"\"v1\"",null))
    }
    private fun response(request:Request,code:Int,text:String="",etag:String?=null)=Response.Builder().request(request)
        .protocol(Protocol.HTTP_1_1).code(code).message("fixture").body(text.toResponseBody())
        .apply{if(etag!=null)header("ETag",etag)}.build()
    @Test fun identicalUrlsAcrossSubscriptionsStayIndependentAndPersist() {
        val store=ShortcutStore(context)
        val a=store.addRemoteSource("https://one.test/list.json")
        val b=store.addRemoteSource("https://two.test/list.json")
        install(store,a);install(store,b)
        assertEquals(2,store.shortcuts.value.size)
        assertEquals(2,store.shortcuts.value.map{it.id}.distinct().size)
        assertFalse("Publisher pin preference must not be adopted",store.shortcuts.value.any{it.pinned})
        val reloaded=ShortcutStore(context)
        assertEquals(2,reloaded.remoteSources.value.size)
        assertEquals(2,reloaded.shortcuts.value.size)
        assertEquals(setOf(a.id,b.id),reloaded.shortcuts.value.map{it.remoteSubscriptionId}.toSet())
    }
    @Test fun updatesPreserveLocalIdPinsAndOrderAndCannotEditManagedDefinitions() {
        val store=ShortcutStore(context)
        store.save(null,"Personal","https://personal.test/")
        val source=store.addRemoteSource("https://one.test/list.json")
        install(store,source)
        val managed=store.shortcuts.value.last()
        store.togglePinned(managed.id)
        assertFalse(store.save(managed.id,"Override","https://override.test/",ShortcutKind.PAGE))
        store.delete(managed.id)
        assertEquals(2,store.shortcuts.value.size)
        val updated=collection("https://new.test/?q={query}").copy(entries=collection().entries.map{it.copy(url="https://new.test/?q={query}",title="New")})
        val current=store.remoteSources.value.single()
        val preview=store.remotePreview(current,updated,"\"v2\"",null)
        assertEquals(1,preview.changed);assertEquals(0,preview.removed)
        assertEquals(managed.url,store.shortcuts.value.last().url)
        store.applyRemote(preview)
        val next=store.shortcuts.value.last()
        assertEquals(managed.id,next.id);assertTrue(next.pinned)
        assertEquals("New",next.title);assertEquals("Personal",store.shortcuts.value.first().title)
    }
    @Test fun disableRetainsCacheAndRemovalModesDoNotTouchOtherSourcesOrPersonalCopies() {
        val store=ShortcutStore(context)
        val a=store.addRemoteSource("https://one.test/list.json")
        val b=store.addRemoteSource("https://two.test/list.json")
        install(store,a);install(store,b)
        val id=store.shortcuts.value.first().id
        store.togglePinned(id)
        store.enableRemoteSource(a.id,false)
        assertEquals(1,store.shortcuts.value.size)
        val reloaded=ShortcutStore(context)
        reloaded.enableRemoteSource(a.id,true)
        assertEquals(2,reloaded.shortcuts.value.size)
        assertTrue(reloaded.shortcuts.value.first().pinned)
        reloaded.removeRemoteSource(a.id,true)
        assertNull(reloaded.shortcuts.value.first().remoteSubscriptionId)
        assertNull(reloaded.shortcuts.value.first().sourceCollectionId)
        assertTrue(reloaded.save(id,"My copy","https://personal.test/"))
        reloaded.removeRemoteSource(b.id,false)
        assertEquals("My copy",reloaded.shortcuts.value.single().title)
    }
    @Test fun malformedIdentityChangesAndStalePreviewsCannotReplaceWorkingData() {
        val store=ShortcutStore(context)
        val source=store.addRemoteSource("https://one.test/list.json")
        install(store,source)
        val current=store.remoteSources.value.single()
        val saved=store.shortcuts.value
        assertThrows(IllegalStateException::class.java){store.remotePreview(current,collection(id="different"),null,null)}
        assertThrows(IllegalStateException::class.java){store.remotePreview(current,collection().copy(invalid=1),null,null)}
        val empty=store.remotePreview(current,collection().copy(entries=emptyList()),null,null)
        assertEquals(1,empty.removed)
        assertEquals(saved,store.shortcuts.value)
        store.enableRemoteSource(source.id,false)
        assertThrows(IllegalStateException::class.java){store.applyRemote(empty)}
        store.enableRemoteSource(source.id,true)
        assertEquals(saved,store.shortcuts.value)
        val fresh=store.remotePreview(store.remoteSources.value.single(),collection().copy(entries=emptyList()),null,null)
        store.applyRemote(fresh)
        assertTrue(store.shortcuts.value.isEmpty())
    }
    @Test fun clientEnforcesHttpsStrictSnapshotsAndIgnoresPublisherPreferences() {
        assertNull(remoteShortcutUrl("http://one.test/list.json"))
        assertNull(remoteShortcutUrl("https://user:pass@one.test/list.json"))
        assertNull(remoteShortcutUrl("https://one.test/list.json#fragment"))
        val source=RemoteShortcutSource("source","https://one.test/list.json","One")
        val text=ShortcutJson.encode("feed",listOf(SavedShortcut("a","A","https://a.test/",true),SavedShortcut("b","B","https://b.test/")))
        val root=org.json.JSONObject(text)
        root.getJSONArray("preferences").getJSONObject(0).put("order",99)
        val client=RemoteShortcutClient(OkHttpClient.Builder().addInterceptor{chain->response(chain.request(),200,root.toString())}.build())
        val data=client.fetch(source).collection!!
        assertEquals(listOf("a","b"),data.entries.map{it.id});assertFalse(data.entries.any{it.pinned})
        val invalid=org.json.JSONObject(text).apply { getJSONObject("collection").getJSONArray("entries").getJSONObject(0).put("url","javascript:bad") }.toString()
        for(body in listOf("not JSON",invalid,"x".repeat(ShortcutJson.MAX_BYTES+1))) {
            val bad=RemoteShortcutClient(OkHttpClient.Builder().addInterceptor{chain->response(chain.request(),200,body)}.build())
            assertThrows(RemoteCollectionFailure::class.java){bad.fetch(source)}
        }
    }
    @Test fun refreshIsManualConditionalAndKeepsSnapshotOnFailure() {
        val store=ShortcutStore(context)
        var requests=0;var code=200
        var last:Request?=null
        val json=ShortcutJson.encode("feed",listOf(SavedShortcut("a","A","https://a.test/")))
        val client=RemoteShortcutClient(OkHttpClient.Builder().addInterceptor{chain->
            requests++;last=chain.request();response(chain.request(),code,json,"\"v1\"")}.build())
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main)
        val controller=RemoteShortcutCollections(store,scope,client)
        try {
            assertEquals(0,requests)
            controller.subscribe("https://one.test/list.json")
            awaitMainCondition{!controller.state.value.busy}
            assertNotNull(controller.state.value.preview)
            assertTrue(store.shortcuts.value.isEmpty())
            controller.applyPreview();awaitMainCondition{!controller.state.value.busy}
            val saved=store.shortcuts.value
            val source=store.remoteSources.value.single()
            assertEquals("\"v1\"",source.etag)
            code=304;controller.refresh(source.id);awaitMainCondition{!controller.state.value.busy}
            assertEquals("\"v1\"",last!!.header("If-None-Match"))
            assertEquals(saved,store.shortcuts.value);assertNull(controller.state.value.preview)
            code=503;controller.refresh(source.id);awaitMainCondition{!controller.state.value.busy}
            assertNotNull(store.remoteSources.value.single().error)
            assertEquals(saved,store.shortcuts.value)
            assertEquals(3,requests)
        } finally {scope.cancel()}
    }
    @Test fun redirectAuthenticationAndRateLimitErrorsAreSurfacedWithoutApplyingData() {
        val source=RemoteShortcutSource("source","https://one.test/list.json","One")
        for(code in listOf(302,401,429,500)) {
            var requests=0
            val client=RemoteShortcutClient(OkHttpClient.Builder().addInterceptor { chain ->
                requests++;response(chain.request(),code,"not a collection")
            }.build())
            assertThrows(RemoteCollectionFailure::class.java){client.fetch(source)}
            assertEquals(1,requests)
        }
    }
    @Test fun rejectedOrCancelledDownloadsNeverApplyAndRemovedSourcesCannotBeRevived() {
        val store=ShortcutStore(context)
        val source=store.addRemoteSource("https://one.test/list.json")
        install(store,source)
        val current=store.remoteSources.value.single()
        val stale=store.remotePreview(current,collection("https://next.test/?q={query}"),null,null)
        store.removeRemoteSource(source.id,false)
        assertThrows(IllegalStateException::class.java){store.applyRemote(stale)}
        assertTrue(store.shortcuts.value.isEmpty())
        assertThrows(IllegalStateException::class.java){store.addRemoteSource("http://one.test/list.json")}
    }
}
