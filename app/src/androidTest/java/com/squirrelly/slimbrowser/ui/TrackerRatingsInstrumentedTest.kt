package com.squirrelly.slimbrowser.ui

import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.Spinner
import androidx.appcompat.app.AlertDialog
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.semantics.*
import androidx.core.view.descendants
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
class TrackerRatingsInstrumentedTest {
    @get:Rule val rule=object:ActivityTestRule<MainActivity>(MainActivity::class.java) {
        override fun getActivityIntent()=android.content.Intent(android.content.Intent.ACTION_VIEW,android.net.Uri.parse("about:blank"))
    }
    @Test fun ratedViewRetainsScrollAndSharedRatingPickersWorkInDetailsAndCompletion() {
        val instrument=InstrumentationRegistry.getInstrumentation()
        fun main(action:()->Unit)=instrument.runOnMainSync(action)
        fun settle(){instrument.waitForIdleSync();android.os.SystemClock.sleep(250);instrument.waitForIdleSync()}
        val tracker=MyAnimeListTracker
        val stateField=tracker.javaClass.getDeclaredField("updates").apply{isAccessible=true}
        val restoreField=tracker.javaClass.getDeclaredField("restored").apply{isAccessible=true}
        val sessionField=tracker.javaClass.getDeclaredField("session").apply{isAccessible=true}
        @Suppress("UNCHECKED_CAST") val updates=stateField.get(tracker) as MutableStateFlow<MyAnimeListTracker.State>
        val old=updates.value;val restored=restoreField.getBoolean(tracker);val oldSession=sessionField.get(tracker)
        val rows=(1..30).map{TrackedAnime(it,"Rated show $it",12,3,"watching",2025,personalScore=10-(it-1)/8)}
        val navigation=TrackerNavigationState()
        lateinit var host:androidx.compose.ui.platform.ComposeView
        var dialog:AlertDialog?=null
        main {
            restoreField.setBoolean(tracker,true);sessionField.set(tracker,null)
            updates.value=MyAnimeListTracker.State(account="Ratings fixture",loadedList=true,listEntries=rows.take(5),
                ratedEntries=rows,loadedRated=true,ratedPageIds=rows.takeLast(25).map{it.id})
            val activity=rule.activity
            host=moduleComposeView(activity,"rating-fixture",activity,activity){Column{MyAnimeListTrackerPanel(navigation){}}}
            activity.findViewById<FrameLayout>(R.id.container).addView(host,FrameLayout.LayoutParams(-1,600))
        }
        fun nodes(n:SemanticsNode):List<SemanticsNode> = listOf(n)+n.children.flatMap(::nodes)
        fun snapshot():List<SemanticsNode> {
            settle();var result=emptyList<SemanticsNode>()
            main{val owner=host.getChildAt(0);val method=owner.javaClass.methods.first{it.name.startsWith("getSemanticsOwner")}
                result=nodes((method.invoke(owner) as SemanticsOwner).rootSemanticsNode)}
            return result
        }
        fun click(label:String){val node=snapshot().single{it.config.getOrNull(SemanticsActions.OnClick)!=null&&it.config.getOrNull(SemanticsProperties.ContentDescription)?.contains(label)==true};main{node.config[SemanticsActions.OnClick].action!!.invoke()}}
        try {
            click(rule.activity.getString(R.string.tracker_rated))
            assertTrue(snapshot().any{it.config.getOrNull(SemanticsProperties.Text)?.any{t->t.text.contains("★ 10")}==true})
            main{assertEquals(TrackerTab.RATED,navigation.tab);navigation.position(TrackerTab.RATED).dispatchRawDelta(1200f)}
            settle();var position=0;main{position=navigation.position(TrackerTab.RATED).firstVisibleItemIndex;assertTrue(position>0)}
            click(rule.activity.getString(R.string.shortcut_search_tab));click(rule.activity.getString(R.string.tracker_rated))
            main{assertEquals(position,navigation.position(TrackerTab.RATED).firstVisibleItemIndex)}
            var rating:Int?=null
            main {
                showTrackerRating(host,rows.first(),{true}){rating=it}
            }
            // The native AlertDialog belongs to the same Activity; locate its spinner via the window inventory.
            settle()
            main {
                val window=android.view.inspector.WindowInspector.getGlobalWindowViews().last{it!==host.rootView}
                val spinner=(window as ViewGroup).descendants.filterIsInstance<Spinner>().single()
                spinner.setSelection(1)
                val button=window.findViewById<android.widget.Button>(android.R.id.button1);button.performClick()
            }
            settle();main {
                assertEquals(0,rating)
                dialog=showTrackerCompletion(host,rows.first().copy(watched=12),{true},ratedComplete={rating=it}){fail("Shared rating completion callback expected")}
                val pick=(dialog!!.window!!.decorView as ViewGroup).descendants.filterIsInstance<Spinner>().single()
                assertEquals(0,pick.selectedItemPosition);pick.setSelection(9)
                dialog!!.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
            }
            settle();main{assertEquals(8,rating)}
        } finally {main{dialog?.dismiss();host.disposeComposition();(host.parent as? ViewGroup)?.removeView(host);updates.value=old;restoreField.setBoolean(tracker,restored);sessionField.set(tracker,oldSession)}}
    }
}
