package com.squirrelly.slimbrowser.ui

import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.semantics.*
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
class TrackerListCacheInstrumentedTest {
    @get:Rule val rule=object:ActivityTestRule<MainActivity>(MainActivity::class.java) {
        override fun getActivityIntent()=android.content.Intent(android.content.Intent.ACTION_VIEW,android.net.Uri.parse("about:blank"))
    }
    private val instrument=InstrumentationRegistry.getInstrumentation()
    private fun main(action:()->Unit)=instrument.runOnMainSync(action)
    private fun settle(){instrument.waitForIdleSync();android.os.SystemClock.sleep(250);instrument.waitForIdleSync()}
    private fun nodes(n:SemanticsNode):List<SemanticsNode> = listOf(n)+n.children.flatMap(::nodes)
    private fun views(v:View):List<View> = listOf(v)+if(v is ViewGroup)(0 until v.childCount).flatMap{views(v.getChildAt(it))}else emptyList()
    @Test fun savedListsRoundTripOnAndroidAndHomeControlsStayFixedWhileScrolled() {
        val fixtureContext=object:android.content.ContextWrapper(instrument.targetContext) {
            override fun getNoBackupFilesDir()=java.io.File(super.getNoBackupFilesDir(),"tracker-cache-fixture").apply{mkdirs()}
            override fun getSharedPreferences(name:String,mode:Int)=super.getSharedPreferences("tracker_fixture_$name",mode)
        }
        val cache=TrackerListCache(fixtureContext);cache.clear();cache.setEnabled(true);cache.open(4242,"Fixture")
        val rows=(1..50).map{TrackedAnime(it,"Fixture show $it",12,3,"watching",2025)}
        cache.put("home:watching",TrackerListSnapshot(rows,50,(26..50).toList(),1000))
        val disk=TrackerListCache(fixtureContext);assertEquals(4242L,disk.restore()!!.id)
        assertEquals(rows,disk.get("home:watching")!!.entries)
        val tracker=MyAnimeListTracker
        val updateField=tracker.javaClass.getDeclaredField("updates").apply{isAccessible=true}
        val restoredField=tracker.javaClass.getDeclaredField("restored").apply{isAccessible=true}
        val sessionField=tracker.javaClass.getDeclaredField("session").apply{isAccessible=true}
        val networkField=tracker.javaClass.getDeclaredField("networkAvailable").apply{isAccessible=true}
        val network=networkField.get(tracker)
        @Suppress("UNCHECKED_CAST") val updates=updateField.get(tracker) as MutableStateFlow<MyAnimeListTracker.State>
        val previous=updates.value;val restored=restoredField.getBoolean(tracker);val session=sessionField.get(tracker)
        val navigation=TrackerNavigationState()
        lateinit var host:androidx.compose.ui.platform.ComposeView
        fun actions():List<SemanticsNode> {
            settle();var result=emptyList<SemanticsNode>()
            main {
                val owners=listOf(host.getChildAt(0))+android.view.inspector.WindowInspector.getGlobalWindowViews()
                    .filter{it!==host.rootView}.flatMap(::views).filter{it.javaClass.name.contains("AndroidComposeView")}
                result=owners.flatMap{owner->
                    val method=owner.javaClass.methods.first{it.name.startsWith("getSemanticsOwner")}
                    nodes((method.invoke(owner) as SemanticsOwner).rootSemanticsNode)
                }.distinctBy{it.id}
            };return result
        }
        fun action(label:String)=actions().single { n -> n.config.getOrNull(SemanticsActions.OnClick)!=null &&
            (n.config.getOrNull(SemanticsProperties.ContentDescription)?.contains(label)==true || n.config.getOrNull(SemanticsProperties.Text)?.any{it.text==label}==true) }
        fun click(label:String){val n=action(label);main{n.config[SemanticsActions.OnClick].action!!.invoke()}}
        main {
            restoredField.setBoolean(tracker,true);sessionField.set(tracker,null);networkField.set(tracker,{true})
            updates.value=MyAnimeListTracker.State(account="Fixture",loadedList=true,listEntries=rows,
                nextOffset=50,listPageIds=(26..50).toList(),savedLists=setOf("home:watching"),cacheTimes=mapOf("home:watching" to 1000L))
            val activity=rule.activity
            host=moduleComposeView(activity,"tracker-cache-fixture",activity,activity) {Column{MyAnimeListTrackerPanel(navigation) {}}}
            activity.findViewById<FrameLayout>(R.id.container).addView(host,FrameLayout.LayoutParams(-1,600))
        }
        try {
            val topLabel=rule.activity.getString(R.string.tracker_list_back_top)
            val refreshLabel=rule.activity.getString(R.string.tracker_refresh_list)
            assertTrue(action(topLabel).config.contains(SemanticsProperties.Disabled))
            val initial=action(refreshLabel).boundsInRoot.top
            main{navigation.position(TrackerTab.WATCHING).dispatchRawDelta(2000f)}
            assertFalse(action(topLabel).config.contains(SemanticsProperties.Disabled))
            assertEquals(initial,action(refreshLabel).boundsInRoot.top)
            click(topLabel);settle();settle();main{assertEquals(0,navigation.position(TrackerTab.WATCHING).firstVisibleItemIndex)}
            val fresh=listOf(rows.last())+rows.take(24)
            main{updates.value=updates.value.copy(pendingLists=mapOf("home:watching" to TrackerListSnapshot(fresh,25,fresh.map{it.id},2000)))}
            val update=action(rule.activity.getString(R.string.tracker_updates_available))
            val status=action(rule.activity.getString(R.string.shortcut_tracker_watching)+" ▾")
            assertTrue(update.boundsInRoot.left>=status.boundsInRoot.right)
            assertEquals(status.boundsInRoot.top,update.boundsInRoot.top)
            click(rule.activity.getString(R.string.tracker_updates_available));settle()
            main{assertEquals(fresh,updates.value.listEntries);assertTrue(updates.value.pendingLists.isEmpty())}
            click(rule.activity.getString(R.string.shortcut_tracker_watching)+" ▾")
            click(rule.activity.getString(R.string.tracker_completed));settle()
            main{assertEquals("completed",updates.value.listStatus)}
        } finally {
            main{(host.parent as? ViewGroup)?.removeView(host);updates.value=previous;restoredField.setBoolean(tracker,restored);sessionField.set(tracker,session);networkField.set(tracker,network)}
            cache.clear()
        }
    }
}
