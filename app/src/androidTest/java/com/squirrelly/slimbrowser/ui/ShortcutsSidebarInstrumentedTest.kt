package com.squirrelly.slimbrowser.ui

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
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ShortcutsSidebarInstrumentedTest {
    @get:Rule val rule=object:ActivityTestRule<MainActivity>(MainActivity::class.java) {
        override fun getActivityIntent()=android.content.Intent(android.content.Intent.ACTION_VIEW,android.net.Uri.parse("about:blank"))
    }
    private val instrument=InstrumentationRegistry.getInstrumentation()
    private fun main(action:()->Unit)=instrument.runOnMainSync(action)
    private fun settle(){instrument.waitForIdleSync();android.os.SystemClock.sleep(200);instrument.waitForIdleSync()}
    private fun nodes(node:SemanticsNode):List<SemanticsNode> = listOf(node)+node.children.flatMap(::nodes)
    private fun descendants(view:View):List<View> = listOf(view)+if(view is ViewGroup)(0 until view.childCount).flatMap{descendants(view.getChildAt(it))}else emptyList()

    @Test fun settingsContainsFilesAndInlineInsertionRetainsDraftAcrossSidebarDestinations() {
        val activity=rule.activity
        val prefs=activity.getSharedPreferences("page_shortcuts",0)
        val previous=prefs.getString("entries",null)
        lateinit var host:View
        lateinit var store:ShortcutStore
        main {
            store=MainActivity::class.java.getDeclaredMethod("getShortcutStore").apply{isAccessible=true}.invoke(activity) as ShortcutStore
            store.shortcuts.value.toList().forEach{store.delete(it.id)}
            val modules=MainActivity::class.java.getDeclaredMethod("getBottomScreenModules").apply{isAccessible=true}.invoke(activity) as List<*>
            val module=modules.filterIsInstance<ShortcutsModule>().single()
            host=module.createView(activity,FrameLayout(activity),activity,object:BottomScreenServices {
                override val page=MutableLiveData(BrowserPageState())
                override fun openUrl(url:String)=Unit
            })
            activity.findViewById<FrameLayout>(R.id.container).addView(host,FrameLayout.LayoutParams(-1,-1))
        }
        fun snapshot():List<SemanticsNode> {
            settle()
            var result=emptyList<SemanticsNode>()
            main {
                val owner=(host as androidx.compose.ui.platform.ComposeView).getChildAt(0)
                val semantics=owner.javaClass.methods.first{it.name.startsWith("getSemanticsOwner")}.invoke(owner) as SemanticsOwner
                result=nodes(semantics.rootSemanticsNode)
            }
            return result
        }
        fun clickLabel(id:Int) {
            val label=activity.getString(id)
            val node=snapshot().single { n -> n.config.getOrNull(SemanticsActions.OnClick)!=null &&
                (n.config.getOrNull(SemanticsProperties.ContentDescription)?.contains(label)==true ||
                 n.config.getOrNull(SemanticsProperties.Text)?.any{it.text==label}==true) }
            main { assertTrue(node.config[SemanticsActions.OnClick].action!!.invoke()) }
        }
        fun hasText(id:Int)=snapshot().any{it.config.getOrNull(SemanticsProperties.Text)?.any{t->t.text==activity.getString(id)}==true}
        fun field(id:Int):ModuleInlineEditText {
            settle()
            lateinit var result:ModuleInlineEditText
            main {result=descendants(host).filterIsInstance<ModuleInlineEditText>().single{it.contentDescription==activity.getString(id)}}
            return result
        }
        try {
            assertFalse(hasText(R.string.shortcut_import_json))
            clickLabel(R.string.shortcut_settings)
            assertTrue(hasText(R.string.shortcut_import_json));assertTrue(hasText(R.string.shortcut_export_json))
            clickLabel(R.string.shortcut_search_tab)
            assertFalse(hasText(R.string.shortcut_import_json))
            clickLabel(R.string.shortcut_add)
            val title=field(R.string.shortcut_name)
            val template=field(R.string.shortcut_template)
            val prefix="https://example.test/?q="
            main {title.setText("Sidebar fixture");template.setText(prefix);template.setSelection(prefix.length)}
            val insert=snapshot().single{it.config.getOrNull(SemanticsProperties.ContentDescription)?.contains(activity.getString(R.string.shortcut_insert_query))==true}
            main {
                val origin=IntArray(2);host.getLocationOnScreen(origin)
                val position=IntArray(2);template.getLocationOnScreen(position)
                assertTrue("Insert must be beside the template field",origin[0]+insert.boundsInRoot.left>=position[0]+template.width-1)
                assertTrue("Keep a useful field width",template.width>=80*activity.resources.displayMetrics.density)
                assertEquals(template.height.toFloat(),insert.boundsInRoot.height,2f)
            }
            clickLabel(R.string.shortcut_insert_query)
            main {assertEquals(prefix+"{query}",template.text.toString())}
            clickLabel(R.string.shortcut_settings)
            clickLabel(R.string.shortcut_pages_tab)
            assertFalse(hasText(R.string.shortcut_import_json))
            clickLabel(R.string.shortcut_search_tab)
            val restoredTitle=field(R.string.shortcut_name)
            main {assertEquals("Sidebar fixture",restoredTitle.text.toString())}
            val restored=field(R.string.shortcut_template)
            main {assertEquals(prefix+"{query}",restored.text.toString())}
            clickLabel(R.string.shortcut_save)
            main {assertEquals(prefix+"{query}",store.shortcuts.value.single().url)}
        } finally {
            main {
                (host.parent as? ViewGroup)?.removeView(host)
                prefs.edit().apply{if(previous==null)remove("entries")else putString("entries",previous)}.commit()
            }
        }
    }
}
