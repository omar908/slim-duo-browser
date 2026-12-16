package com.squirrelly.slimbrowser.ui

import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.foundation.layout.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.ActivityTestRule
import com.squirrelly.slimbrowser.R
import com.squirrelly.slimbrowser.ui.bottomscreen.*
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TrackerGridInstrumentedTest {
    @get:Rule val rule=object:ActivityTestRule<MainActivity>(MainActivity::class.java) {
        override fun getActivityIntent()=android.content.Intent(android.content.Intent.ACTION_VIEW,android.net.Uri.parse("about:blank"))
    }
    private val instrument=InstrumentationRegistry.getInstrumentation()
    private fun main(action:()->Unit)=instrument.runOnMainSync(action)
    private fun settle(){instrument.waitForIdleSync();android.os.SystemClock.sleep(200);instrument.waitForIdleSync()}
    private fun nodes(n:SemanticsNode):List<SemanticsNode> = listOf(n)+n.children.flatMap(::nodes)
    private fun views(v:View):List<View> = listOf(v)+if(v is ViewGroup)(0 until v.childCount).flatMap{views(v.getChildAt(it))}else emptyList()
    private fun snapshot(host:androidx.compose.ui.platform.ComposeView,unmerged:Boolean=false):List<SemanticsNode> {
        settle();var result=emptyList<SemanticsNode>()
        main {
            val owners=listOf(host.getChildAt(0))+android.view.inspector.WindowInspector.getGlobalWindowViews()
                .filter{it!==host.rootView}.flatMap(::views).filter{it.javaClass.name.contains("AndroidComposeView")}
            result=owners.flatMap {owner->val method=owner.javaClass.methods.first{it.name.startsWith("getSemanticsOwner")}
                (method.invoke(owner) as SemanticsOwner).let{nodes(if(unmerged)it.unmergedRootSemanticsNode else it.rootSemanticsNode)}}.distinctBy{it.id}
        };return result
    }
    @Test fun settingsDisableDensityForRowsAndMenuMarksCurrentLayout() {
        lateinit var host:androidx.compose.ui.platform.ComposeView
        lateinit var display:TrackerGridPreferences
        val prefs=rule.activity.getSharedPreferences("myanimelist_tracker",0)
        val previous=prefs.all["poster_grid"]
        main {
            prefs.edit().putBoolean("poster_grid",false).commit()
            display=TrackerGridPreferences(rule.activity)
            val activity=rule.activity
            host=moduleComposeView(activity,"grid-settings-fixture",activity,activity) {Column {TrackerGridSettings(display)}}
            activity.findViewById<FrameLayout>(R.id.container).addView(host,FrameLayout.LayoutParams(-1,800))
        }
        fun action(label:String)=snapshot(host).filter {it.config.getOrNull(SemanticsActions.OnClick)!=null&&
            (it.config.getOrNull(SemanticsProperties.Text)?.any{t->t.text==label}==true ||
                it.config.getOrNull(SemanticsProperties.ContentDescription)?.contains(label)==true)}
            .let { matches -> matches.singleOrNull{it.config.contains(SemanticsProperties.Selected)} ?: matches.single() }
        try {
            val density=if(display.columns==0)rule.activity.getString(R.string.tracker_grid_auto)
                else rule.activity.getString(R.string.tracker_grid_columns,display.columns)
            assertTrue(action(density).config.contains(SemanticsProperties.Disabled))
            fun openMenu(grid:Boolean) {
                val label=rule.activity.getString(if(grid)R.string.tracker_layout_grid else R.string.tracker_layout_rows)
                val button=action(label);main{button.config[SemanticsActions.OnClick].action!!.invoke()}
            }
            openMenu(false)
            val rows=action(rule.activity.getString(R.string.tracker_layout_rows))
            val grid=action(rule.activity.getString(R.string.tracker_layout_grid))
            assertEquals(true,rows.config.getOrNull(SemanticsProperties.Selected))
            assertEquals(false,grid.config.getOrNull(SemanticsProperties.Selected))
            main{grid.config[SemanticsActions.OnClick].action!!.invoke()}
            assertFalse(action(density).config.contains(SemanticsProperties.Disabled))
            openMenu(true)
            assertEquals(true,action(rule.activity.getString(R.string.tracker_layout_grid)).config.getOrNull(SemanticsProperties.Selected))
        } finally {main {
            host.disposeComposition();(host.parent as? ViewGroup)?.removeView(host)
            prefs.edit().apply{if(previous==null)remove("poster_grid")else putBoolean("poster_grid",previous as Boolean)}.commit()
        }}
    }
    @Test fun gridSelectionPersistsAndRetainsScrollAcrossDestinationsAndRowMode() {
        val tracker=MyAnimeListTracker
        val stateField=tracker.javaClass.getDeclaredField("updates").apply{isAccessible=true}
        val restoreField=tracker.javaClass.getDeclaredField("restored").apply{isAccessible=true}
        val sessionField=tracker.javaClass.getDeclaredField("session").apply{isAccessible=true}
        @Suppress("UNCHECKED_CAST") val updates=stateField.get(tracker) as MutableStateFlow<MyAnimeListTracker.State>
        val previous=updates.value;val restored=restoreField.getBoolean(tracker);val session=sessionField.get(tracker)
        val prefs=rule.activity.getSharedPreferences("myanimelist_tracker",0)
        val grid=prefs.all["poster_grid"];val columns=prefs.all["grid_columns"]
        val navigation=TrackerNavigationState()
        lateinit var host:androidx.compose.ui.platform.ComposeView
        fun click(label:String) {
            val action=snapshot(host).single {it.config.getOrNull(SemanticsActions.OnClick)!=null&&
                (it.config.getOrNull(SemanticsProperties.ContentDescription)?.contains(label)==true||it.config.getOrNull(SemanticsProperties.Text)?.any{t->t.text==label}==true)}
            main{action.config[SemanticsActions.OnClick].action!!.invoke()}
        }
        fun layoutLabel(value:Int)=rule.activity.getString(R.string.tracker_layout_current,rule.activity.getString(value))
        main {
            prefs.edit().putBoolean("poster_grid",false).putInt("grid_columns",2).commit()
            restoreField.setBoolean(tracker,true);sessionField.set(tracker,null)
            updates.value=MyAnimeListTracker.State(account="Grid fixture",loadedList=true,listEntries=(1..40).map{TrackedAnime(it,"Show $it",12,3,"watching",2025,personalScore=8)})
            val activity=rule.activity
            host=moduleComposeView(activity,"tracker-grid-fixture",activity,activity){Column{MyAnimeListTrackerPanel(navigation){}}}
            activity.findViewById<FrameLayout>(R.id.container).addView(host,FrameLayout.LayoutParams(-1,800))
        }
        try {
            click(layoutLabel(R.string.tracker_layout_rows));click(rule.activity.getString(R.string.tracker_layout_grid))
            settle();main{assertTrue(prefs.getBoolean("poster_grid",false));navigation.gridPosition(2).dispatchRawDelta(3000f)}
            settle();var index=0;main{index=navigation.gridPosition(2).firstVisibleItemIndex;assertTrue(index>0)}
            click(rule.activity.getString(R.string.shortcut_search_tab));click(rule.activity.getString(R.string.tracker_home))
            main{assertEquals(index,navigation.gridPosition(2).firstVisibleItemIndex)}
            click(layoutLabel(R.string.tracker_layout_grid));click(rule.activity.getString(R.string.tracker_layout_rows))
            settle();main{assertFalse(prefs.getBoolean("poster_grid",true));assertEquals(0,navigation.position(TrackerTab.WATCHING).firstVisibleItemIndex)}
            click(layoutLabel(R.string.tracker_layout_rows));click(rule.activity.getString(R.string.tracker_layout_grid))
            settle();main{assertEquals(index,navigation.gridPosition(2).firstVisibleItemIndex)}
        } finally {
            main {
                host.disposeComposition();(host.parent as? ViewGroup)?.removeView(host)
                updates.value=previous;restoreField.setBoolean(tracker,restored);sessionField.set(tracker,session)
                prefs.edit().apply {if(grid==null)remove("poster_grid")else putBoolean("poster_grid",grid as Boolean)
                    if(columns==null)remove("grid_columns")else putInt("grid_columns",columns as Int)}.commit()
            }
        }
    }
    @Test fun tileBadgesDoNotOverlapAndScoreAndPosterOpenDetailsWhileTitleHasItsOwnAction() {
        var details=0;var titles=0
        lateinit var host:androidx.compose.ui.platform.ComposeView
        val anime=TrackedAnime(1,"A long poster title that uses two lines",1200,1000,"watching",2025,personalScore=8)
        main {
            val activity=rule.activity
            host=moduleComposeView(activity,"tracker-tile-fixture",activity,activity) {
                Box {TrackerGridTile(anime,false,false,null,Modifier.width(100.dp),openMal={},openDetails={details++},openTitles={titles++})}
            }
            activity.findViewById<FrameLayout>(R.id.container).addView(host,FrameLayout.LayoutParams(-1,800))
        }
        try {
            val all=snapshot(host,true)
            fun text(value:String)=all.filter{it.config.getOrNull(SemanticsProperties.Text)?.any{t->t.text==value}==true}
                .minBy{it.boundsInRoot.width*it.boundsInRoot.height}
            val score=text("★ 8");val progress=text("1000/1200")
            assertTrue(progress.boundsInRoot.right<=score.boundsInRoot.left)
            assertEquals(progress.boundsInRoot.top,score.boundsInRoot.top)
            val center=score.boundsInRoot.center
            main {
                val now=android.os.SystemClock.uptimeMillis()
                val down=android.view.MotionEvent.obtain(now,now,android.view.MotionEvent.ACTION_DOWN,center.x,center.y,0)
                val up=android.view.MotionEvent.obtain(now,now+32,android.view.MotionEvent.ACTION_UP,center.x,center.y,0)
                host.dispatchTouchEvent(down);host.dispatchTouchEvent(up);down.recycle();up.recycle()
            }
            settle();main{assertEquals(1,details);assertEquals(0,titles)}
            val title=snapshot(host).single{it.config.getOrNull(SemanticsActions.OnClick)!=null&&it.config.getOrNull(SemanticsProperties.Text)?.any{t->t.text==anime.title}==true}
            main{title.config[SemanticsActions.OnClick].action!!.invoke()}
            settle();main{assertEquals(1,titles);assertEquals(1,details)}
        } finally {main{host.disposeComposition();(host.parent as? ViewGroup)?.removeView(host)}}
    }
}
