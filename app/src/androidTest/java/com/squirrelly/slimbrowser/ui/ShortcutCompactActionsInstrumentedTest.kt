package com.squirrelly.slimbrowser.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.ui.semantics.*
import androidx.lifecycle.MutableLiveData
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.ActivityTestRule
import com.squirrelly.slimbrowser.R
import com.squirrelly.slimbrowser.ui.bottomscreen.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ShortcutCompactActionsInstrumentedTest {
    @get:Rule val rule=object:ActivityTestRule<MainActivity>(MainActivity::class.java) {
        override fun getActivityIntent()=android.content.Intent(android.content.Intent.ACTION_VIEW,android.net.Uri.parse("about:blank"))
    }
    private val instrument=InstrumentationRegistry.getInstrumentation()
    private fun main(action:()->Unit)=instrument.runOnMainSync(action)
    private fun settle(){instrument.waitForIdleSync();android.os.SystemClock.sleep(200);instrument.waitForIdleSync()}
    private fun nodes(node:SemanticsNode):List<SemanticsNode> = listOf(node)+node.children.flatMap(::nodes)
    private fun views(view:View):List<View> = listOf(view)+if(view is ViewGroup)(0 until view.childCount).flatMap{views(view.getChildAt(it))}else emptyList()
    private inner class Fixture {
        val activity=rule.activity
        val prefs=activity.getSharedPreferences("page_shortcuts",0)
        val previous=prefs.getString("entries",null)
        val sources=prefs.getString("remote_sources",null)
        val clipboard=activity.getSystemService(ClipboardManager::class.java)
        val previousClip=clipboard.primaryClip
        lateinit var host:androidx.compose.ui.platform.ComposeView
        lateinit var store:ShortcutStore
        var top="Main fixture" to "https://main.example.test/current"
        var lower:Pair<String,String>?="Bottom fixture" to "https://bottom.example.test/current"
        var dual=true
        val opened=mutableListOf<String>()
        val linkActions=mutableListOf<String>()
        init {main {
            prefs.edit().remove("entries").remove("remote_sources").commit()
            store=ShortcutStore(activity)
            store.save(null,"Search fixture","https://search.example.test/?q={query}",ShortcutKind.SEARCH)
            val module=ShortcutsModule({store},false,{top},{lower},activity)
            host=module.createView(activity,FrameLayout(activity),activity,object:BottomScreenServices {
                override val page=MutableLiveData(BrowserPageState())
                override val supportsBottomBrowsing get()=dual
                override fun openUrl(url:String){opened.add(url)}
                override fun openOnBottom(url:String){opened.add(url)}
                override fun showLinkActions(url:String,text:String?,anchor:View,extra:List<ModuleLinkAction>,feedback:(Int)->Unit){linkActions.add(url)}
            }) as androidx.compose.ui.platform.ComposeView
            activity.findViewById<FrameLayout>(R.id.container).addView(host,FrameLayout.LayoutParams(-1,-1))
        }}
        fun snapshot():List<SemanticsNode> {
            settle();var all=emptyList<SemanticsNode>()
            main {
                val owners=listOf(host.getChildAt(0))+android.view.inspector.WindowInspector.getGlobalWindowViews()
                    .filter{it!==host.rootView}.flatMap{views(it)}.filter{it.javaClass.name.contains("AndroidComposeView")}
                all=owners.flatMap{owner->
                    val method=owner.javaClass.methods.firstOrNull{it.name.startsWith("getSemanticsOwner")}
                    if(method==null)emptyList()else nodes((method.invoke(owner) as SemanticsOwner).rootSemanticsNode)
                }.distinctBy{it.id}
            }
            return all
        }
        fun action(id:Int,role:Role?=null):SemanticsNode=actionText(activity.getString(id),role)
        fun actionText(label:String,role:Role?=null):SemanticsNode=snapshot().single{node->
            node.config.getOrNull(SemanticsActions.OnClick)!=null && (role==null||node.config.getOrNull(SemanticsProperties.Role)==role) &&
                (node.config.getOrNull(SemanticsProperties.ContentDescription)?.contains(label)==true||node.config.getOrNull(SemanticsProperties.Text)?.any{it.text==label}==true)}
        fun containsAction(id:Int)=snapshot().any{it.config.getOrNull(SemanticsProperties.ContentDescription)?.contains(activity.getString(id))==true}
        fun click(id:Int,role:Role?=null){val node=action(id,role);main{node.config[SemanticsActions.OnClick].action!!.invoke()}}
        fun field(id:Int):ModuleInlineEditText {settle();lateinit var result:ModuleInlineEditText;main{result=views(host).filterIsInstance<ModuleInlineEditText>().single{it.contentDescription==activity.getString(id)}};return result}
        fun contains(id:Int)=snapshot().any{it.config.getOrNull(SemanticsProperties.Text)?.any{t->t.text==activity.getString(id)}==true}
        fun clipboard(text:String){main{clipboard.setPrimaryClip(ClipData.newPlainText("fixture",text))}}
        fun openSearch(){val tile=actionText("Search fixture");main{tile.config[SemanticsActions.OnClick].action!!.invoke()};settle()}
        fun close(){main{(host.parent as? ViewGroup)?.removeView(host);prefs.edit().apply{
            if(previous==null)remove("entries")else putString("entries",previous)
            if(sources==null)remove("remote_sources")else putString("remote_sources",sources)
        }.commit();if(previousClip!=null)clipboard.setPrimaryClip(previousClip)else if(android.os.Build.VERSION.SDK_INT>=28)clipboard.clearPrimaryClip()}}
    }
    @Test fun pagesAddMenuUsesExplicitSourcesAndAllowsBlankShortcutsOnSingleScreen() {
        val f=Fixture()
        try {
            f.click(R.string.shortcut_pages_add_description)
            assertTrue(f.contains(R.string.shortcut_save_main_page));assertTrue(f.contains(R.string.shortcut_save_bottom_page));assertTrue(f.contains(R.string.shortcut_new_page))
            f.click(R.string.shortcut_save_main_page)
            val name=f.field(R.string.shortcut_name);val url=f.field(R.string.shortcut_url)
            main{assertEquals(f.top.first,name.text.toString());assertEquals(f.top.second,url.text.toString())}
            f.click(android.R.string.cancel,Role.Button)
            f.click(R.string.shortcut_pages_add_description);f.click(R.string.shortcut_save_bottom_page)
            val bottomName=f.field(R.string.shortcut_name);val bottomUrl=f.field(R.string.shortcut_url)
            main{assertEquals(f.lower!!.first,bottomName.text.toString());assertEquals(f.lower!!.second,bottomUrl.text.toString())}
            f.click(android.R.string.cancel,Role.Button)
            main{f.dual=false;f.top="" to "about:blank"}
            f.click(R.string.shortcut_pages_add_description)
            assertFalse(f.contains(R.string.shortcut_save_bottom_page))
            assertTrue(f.action(R.string.shortcut_save_main_page).config.contains(SemanticsProperties.Disabled))
            f.click(R.string.shortcut_new_page)
            val emptyName=f.field(R.string.shortcut_name);val emptyUrl=f.field(R.string.shortcut_url)
            main{assertEquals("",emptyName.text.toString());assertEquals("",emptyUrl.text.toString());emptyName.setText("Manual");emptyUrl.setText("https://manual.example.test/")}
            f.click(R.string.shortcut_save)
            main{assertTrue(f.store.shortcuts.value.any{it.title=="Manual"&&it.url=="https://manual.example.test/"})}
        } finally {f.close()}
    }
    @Test fun compactSearchActionsPreservePasteSearchKeyboardCancelAndLinkModes() {
        val f=Fixture()
        try {
            f.click(R.string.shortcut_search_tab,Role.Tab);f.openSearch()
            assertFalse(f.containsAction(R.string.module_clear_text))
            val paste=f.action(R.string.shortcut_paste,Role.Button)
            assertNotNull(paste.config.getOrNull(SemanticsActions.OnLongClick))
            val input=f.field(R.string.shortcut_query)
            main {
                val fieldPosition=IntArray(2);input.getLocationOnScreen(fieldPosition)
                val rootPosition=IntArray(2);f.host.getChildAt(0).getLocationOnScreen(rootPosition)
                val bounds=paste.boundsInRoot
                assertTrue(bounds.left+rootPosition[0]>=fieldPosition[0]+input.width)
                assertTrue(bounds.center.y+rootPosition[1]>=fieldPosition[1])
                assertTrue(bounds.center.y+rootPosition[1]<=fieldPosition[1]+input.height)
            }
            assertTrue(f.action(android.R.string.cancel,Role.Button).config[SemanticsProperties.Text].any{it.text==f.activity.getString(android.R.string.cancel)})
            f.clipboard("");f.click(R.string.shortcut_paste,Role.Button)
            assertTrue(f.contains(R.string.shortcut_clipboard_empty))
            assertTrue(f.action(R.string.shortcut_search_tab,Role.Button).config.contains(SemanticsProperties.Disabled))
            f.clipboard("  Naruto & 日本語  ");f.click(R.string.shortcut_paste,Role.Button)
            val query=f.field(R.string.shortcut_query)
            main{assertEquals("Naruto & 日本語",query.text.toString());assertTrue(f.opened.isEmpty())}
            f.click(R.string.module_clear_text,Role.Button)
            main{assertEquals("",query.text.toString());assertTrue(f.opened.isEmpty())}
            assertFalse(f.containsAction(R.string.module_clear_text))
            assertTrue(f.action(R.string.shortcut_search_tab,Role.Button).config.contains(SemanticsProperties.Disabled))
            f.click(R.string.shortcut_paste,Role.Button)
            assertTrue(f.containsAction(R.string.module_clear_text))
            f.click(R.string.shortcut_search_tab,Role.Button)
            main{assertEquals("Naruto & 日本語",f.opened.last().toHttpUrl().queryParameter("q"))}
            f.openSearch();f.clipboard("Bleach");f.click(R.string.shortcut_paste_and_search,Role.Button)
            main{assertEquals("Bleach",f.opened.last().toHttpUrl().queryParameter("q"))}
            f.openSearch();val keyboard=f.field(R.string.shortcut_query)
            main{keyboard.setText("Keyboard");keyboard.onEditorAction(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH)}
            settle();main{assertEquals("Keyboard",f.opened.last().toHttpUrl().queryParameter("q"))}
            f.openSearch();val before=f.opened.size;f.click(android.R.string.cancel,Role.Button)
            main{assertEquals(before,f.opened.size)}
            val tile=f.actionText("Search fixture")
            main{tile.config[SemanticsActions.OnLongClick].action!!.invoke()}
            f.click(R.string.link_actions_title)
            assertFalse(f.contains(R.string.shortcut_paste_and_search))
            val links=f.field(R.string.shortcut_query);main{links.setText("Link mode")}
            f.click(R.string.link_actions_title,Role.Button)
            main{assertEquals("Link mode",f.linkActions.single().toHttpUrl().queryParameter("q"))}
        } finally {f.close()}
    }
}
