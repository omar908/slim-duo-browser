package com.squirrelly.slimbrowser.ui

import android.app.Presentation
import android.content.Context
import android.graphics.SurfaceTexture
import android.hardware.display.DisplayManager
import android.view.Surface
import android.widget.FrameLayout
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
class TrackerSearchShortcutsInstrumentedTest {
    @get:Rule val rule = object : ActivityTestRule<MainActivity>(MainActivity::class.java) {
        override fun getActivityIntent() = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("about:blank"))
    }
    private val instrument = InstrumentationRegistry.getInstrumentation()
    private fun main(action: () -> Unit) = instrument.runOnMainSync(action)

    @Test fun titleSearchRoutesTheSelectedNameOnActivityAndPresentation() {
        val prefs=instrument.targetContext.getSharedPreferences("page_shortcuts",Context.MODE_PRIVATE)
        val before=prefs.getString("entries",null)
        try {
            main {
                prefs.edit().remove("entries").commit()
                assertTrue(ShortcutStore(rule.activity).save(null,"Fixture Search","https://search.example.test/?q={query}",ShortcutKind.SEARCH))
            }
            for (secondary in listOf(false,true)) {
                lateinit var anchor:FrameLayout
                lateinit var cleanup:()->Unit
                var opened:String?=null
                main {
                    if(secondary){
                        val texture=SurfaceTexture(0).apply{setDefaultBufferSize(800,600)}
                        val surface=Surface(texture)
                        val manager=rule.activity.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
                        val display=manager.createVirtualDisplay("Tracker search regression",800,600,160,surface,
                            DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION or DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY)
                        val presentation=Presentation(rule.activity,display.display,R.style.Theme_SlimBrowser)
                        anchor=FrameLayout(presentation.context)
                        presentation.setContentView(anchor);presentation.show()
                        cleanup={presentation.dismiss();display.release();surface.release();texture.release()}
                    }else{
                        val parent=rule.activity.findViewById<FrameLayout>(R.id.container)
                        anchor=FrameLayout(rule.activity);parent.addView(anchor,FrameLayout.LayoutParams(32,32))
                        cleanup={parent.removeView(anchor)}
                    }
                }
                instrument.waitForIdleSync()
                main { showTrackerTitles(anchor,TrackedAnime(42,"Primary",12,3,"watching",2026,alternatives=listOf("Alternative & 日本語")),open={opened=it}) }
                try {
                    fun clickText(text: String) {
                        instrument.waitForIdleSync()
                        instrument.uiAutomation.waitForIdle(200,3_000)
                        lateinit var target: android.widget.TextView
                        main {
                            fun descendants(view:android.view.View):List<android.view.View> = listOf(view) +
                                if(view is android.view.ViewGroup)(0 until view.childCount).flatMap{descendants(view.getChildAt(it))} else emptyList()
                            val roots=android.view.inspector.WindowInspector.getGlobalWindowViews()
                            val root=requireNotNull(roots.lastOrNull { root ->
                                root.display?.displayId==anchor.display.displayId && descendants(root).any { it is android.widget.TextView && it.text.toString()==text }
                            }) { "Missing dialog '$text' (secondary=$secondary, attached=${anchor.isAttachedToWindow}); windows="+
                                roots.map{r->"display=${r.display?.displayId}:"+descendants(r).filterIsInstance<android.widget.TextView>().map{it.text.toString()}.take(12)} }
                            val params=root.layoutParams as android.view.WindowManager.LayoutParams
                            if(params.type==android.view.WindowManager.LayoutParams.TYPE_APPLICATION_ATTACHED_DIALOG)
                                assertEquals(anchor.applicationWindowToken,params.token)
                            else assertEquals(android.view.WindowManager.LayoutParams.TYPE_APPLICATION_SUB_PANEL,params.type)
                            assertNotNull(params.token)
                            target=descendants(root).filterIsInstance<android.widget.TextView>().first{it.text.toString()==text}
                            assertTrue(target.isShown)
                            assertTrue(target.width>0 && target.height>0)
                            if(secondary){
                                var parent=target.parent
                                while(parent is android.view.View && parent !is android.widget.ListView && parent !is android.widget.Spinner)parent=(parent as android.view.View).parent
                                if(parent is android.widget.ListView){
                                    val position=parent.getPositionForView(target)
                                    parent.performItemClick(parent.getChildAt(position-parent.firstVisiblePosition),position,parent.adapter.getItemId(position))
                                }else if(parent is android.widget.Spinner)parent.performClick() else target.performClick()
                            }
                        }
                        if(!secondary){
                            val xy=IntArray(2);var x=0f;var y=0f
                            main{target.getLocationOnScreen(xy);x=xy[0]+target.width/2f;y=xy[1]+target.height/2f}
                            val now=android.os.SystemClock.uptimeMillis()
                            for(action in listOf(android.view.MotionEvent.ACTION_DOWN,android.view.MotionEvent.ACTION_UP)){
                                val event=android.view.MotionEvent.obtain(now,android.os.SystemClock.uptimeMillis(),action,x,y,0).apply{source=android.view.InputDevice.SOURCE_TOUCHSCREEN}
                                instrument.uiAutomation.injectInputEvent(event,true);event.recycle()
                            }
                        }
                    }
                    fun assertSelectedDropdownTitle(expected: String) {
                        instrument.waitForIdleSync()
                        instrument.uiAutomation.waitForIdle(200,3_000)
                        main {
                            val rows=android.view.inspector.WindowInspector.getGlobalWindowViews()
                                .filter{it.display?.displayId==anchor.display.displayId}
                                .flatMap{root ->
                                    val matches=ArrayList<android.view.View>()
                                    for(name in listOf("Primary","Alternative & 日本語")) root.findViewsWithText(matches,name,android.view.View.FIND_VIEWS_WITH_TEXT)
                                    matches.filterIsInstance<android.widget.CheckedTextView>()
                                }
                            val checked=rows.filter{it.isChecked}.single()
                            assertEquals(expected,checked.text.toString())
                            val accent=OledTheme.palette(anchor.context)
                            assertEquals(accent.ink,checked.checkMarkTintList!!.getColorForState(intArrayOf(android.R.attr.state_checked),0))
                            assertEquals(accent.container,(checked.background.current as android.graphics.drawable.ColorDrawable).color)
                        }
                    }
                    clickText(rule.activity.getString(R.string.tracker_search_using))
                    fun assertInlineTitle(expected:String){
                        instrument.waitForIdleSync()
                        main {
                            val selector=android.view.inspector.WindowInspector.getGlobalWindowViews()
                                .filter{it.display?.displayId==anchor.display.displayId}
                                .mapNotNull{it.findViewById<android.widget.Spinner>(R.id.tracker_search_title_selector)}.single()
                            assertEquals(expected,selector.selectedItem.toString())
                        }
                    }
                    assertInlineTitle("Primary")
                    clickText("Primary")
                    assertSelectedDropdownTitle("Primary")
                    clickText("Alternative & 日本語")
                    assertInlineTitle("Alternative & 日本語")
                    clickText("Fixture Search")
                    for(attempt in 0 until 60){
                        var done=false;main{done=opened!=null};if(done)break;Thread.sleep(50)
                    }
                    main {
                        assertNotNull("Selected shortcut must open (secondary=$secondary)",opened)
                        assertEquals("Alternative & 日本語",opened!!.toHttpUrl().queryParameter("q"))
                    }
                } finally { main { cleanup() } }
            }
        } finally { main { prefs.edit().apply { if(before==null)remove("entries") else putString("entries",before) }.commit() } }
    }
}
