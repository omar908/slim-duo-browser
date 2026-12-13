package com.squirrelly.slimbrowser.ui

import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.compose.ui.semantics.*
import androidx.lifecycle.MutableLiveData
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.ActivityTestRule
import com.squirrelly.slimbrowser.R
import com.squirrelly.slimbrowser.ui.bottomscreen.*
import kotlinx.coroutines.*
import okhttp3.*
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RemoteShortcutCollectionsInstrumentedTest {
    @get:Rule val rule=object:ActivityTestRule<MainActivity>(MainActivity::class.java) {
        override fun getActivityIntent()=android.content.Intent(android.content.Intent.ACTION_VIEW,android.net.Uri.parse("about:blank"))
    }
    private val instrument=InstrumentationRegistry.getInstrumentation()
    private fun main(action:()->Unit)=instrument.runOnMainSync(action)
    private fun settle(){instrument.waitForIdleSync();android.os.SystemClock.sleep(200);instrument.waitForIdleSync()}
    private fun nodes(node:SemanticsNode):List<SemanticsNode> = listOf(node)+node.children.flatMap(::nodes)
    private fun views(view:View):List<View> = listOf(view)+if(view is ViewGroup)(0 until view.childCount).flatMap{views(view.getChildAt(it))}else emptyList()
    @Test fun managedCopiesRefreshPreviewToggleAndKeepCopiesWorkThroughSettings() {
        val activity=rule.activity
        val prefs=activity.getSharedPreferences("page_shortcuts",0)
        val previous=prefs.getString("entries",null);val oldSources=prefs.getString("remote_sources",null)
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main)
        lateinit var store:ShortcutStore
        lateinit var host:androidx.compose.ui.platform.ComposeView
        lateinit var controller:RemoteShortcutCollections
        var actions=emptyList<ModuleLinkAction>()
        main {
            prefs.edit().remove("entries").remove("remote_sources").commit()
            store=ShortcutStore(activity)
            val source=store.addRemoteSource("https://feeds.example.test/list.json")
            val data=ShortcutCollection("fixture","Fixture",listOf(SharedShortcut("a","A","https://example.test/a",ShortcutKind.PAGE,false)))
            store.applyRemote(store.remotePreview(source,data,null,null))
            val client=RemoteShortcutClient(OkHttpClient.Builder().addInterceptor { chain ->
                Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                    .body(ShortcutJson.encode("fixture",listOf(SavedShortcut("a","B","https://example.test/b"))).toResponseBody()).build()
            }.build())
            controller=RemoteShortcutCollections(store,scope,client)
            val module=ShortcutsModule({store},false,{"Top" to "https://top.test/"},{null},activity,remote={controller})
            host=module.createView(activity,FrameLayout(activity),activity,object:BottomScreenServices {
                override val page=MutableLiveData(BrowserPageState())
                override fun openUrl(url:String)=Unit
                override fun showLinkActions(url:String,text:String?,anchor:View,extra:List<ModuleLinkAction>,feedback:(Int)->Unit){actions=extra}
            }) as androidx.compose.ui.platform.ComposeView
            activity.findViewById<FrameLayout>(R.id.container).addView(host,FrameLayout.LayoutParams(-1,-1))
        }
        fun snapshot():List<SemanticsNode>{
            settle();var result=emptyList<SemanticsNode>()
            main {val owner=host.getChildAt(0);val semantics=owner.javaClass.methods.first{it.name.startsWith("getSemanticsOwner")}.invoke(owner) as SemanticsOwner;result=nodes(semantics.rootSemanticsNode)}
            return result
        }
        fun click(id:Int){
            val text=activity.getString(id)
            val node=snapshot().single{n->n.config.getOrNull(SemanticsActions.OnClick)!=null &&
                (n.config.getOrNull(SemanticsProperties.ContentDescription)?.contains(text)==true || n.config.getOrNull(SemanticsProperties.Text)?.any{it.text==text}==true)}
            main{node.config[SemanticsActions.OnClick].action!!.invoke()}
        }
        fun waitForSync(){repeat(40){if(!controller.state.value.busy){settle();return};android.os.SystemClock.sleep(100)};fail("Collection operation did not finish")}
        try {
            val tile=snapshot().single{it.config.getOrNull(SemanticsActions.OnLongClick)!=null && it.config.getOrNull(SemanticsProperties.Text)?.any{t->t.text=="A"}==true}
            main {tile.config[SemanticsActions.OnLongClick].action!!.invoke()}
            assertTrue(actions.any{it.label==R.string.remote_collection_copy})
            assertFalse(actions.any{it.label==R.string.shortcut_edit||it.label==R.string.shortcut_delete})
            main {actions.single{it.label==R.string.remote_collection_copy}.run()}
            settle();click(R.string.shortcut_save)
            main {assertEquals(2,store.shortcuts.value.size);assertEquals(1,store.shortcuts.value.count{it.remoteSubscriptionId==null})}
            click(R.string.shortcut_settings)
            click(R.string.remote_collection_refresh);waitForSync()
            assertTrue(snapshot().any{it.config.getOrNull(SemanticsProperties.Text)?.any{t->t.text==activity.getString(R.string.remote_collection_preview)}==true})
            main {assertEquals("A",store.shortcuts.value.first{it.remoteSubscriptionId!=null}.title)}
            click(android.R.string.cancel);waitForSync()
            click(R.string.remote_collection_refresh);waitForSync();click(R.string.remote_collection_apply);waitForSync()
            main {assertEquals("B",store.shortcuts.value.first{it.remoteSubscriptionId!=null}.title)}
            val toggle=snapshot().single{it.config.getOrNull(SemanticsProperties.Role)==Role.Switch}
            main {toggle.config[SemanticsActions.OnClick].action!!.invoke()};waitForSync()
            main {assertEquals(1,store.shortcuts.value.size)}
            val toggleAgain=snapshot().single{it.config.getOrNull(SemanticsProperties.Role)==Role.Switch}
            main {toggleAgain.config[SemanticsActions.OnClick].action!!.invoke()};waitForSync()
            main {assertEquals(2,store.shortcuts.value.size)}
            click(R.string.remote_collection_remove);settle()
            main {
                val label=activity.getString(R.string.remote_collection_keep)
                val button=android.view.inspector.WindowInspector.getGlobalWindowViews().flatMap{views(it)}.filterIsInstance<TextView>().single{it.text.toString().equals(label,true)}
                button.performClick()
            }
            waitForSync()
            main {assertTrue(store.remoteSources.value.isEmpty());assertEquals(2,store.shortcuts.value.size);assertTrue(store.shortcuts.value.all{it.remoteSubscriptionId==null})}
        } finally {
            scope.cancel()
            main {(host.parent as? ViewGroup)?.removeView(host);prefs.edit().apply{
                if(previous==null)remove("entries")else putString("entries",previous)
                if(oldSources==null)remove("remote_sources")else putString("remote_sources",oldSources)
            }.commit()}
        }
    }
}
