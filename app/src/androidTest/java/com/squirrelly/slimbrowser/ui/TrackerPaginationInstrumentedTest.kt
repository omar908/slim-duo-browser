package com.squirrelly.slimbrowser.ui

import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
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
class TrackerPaginationInstrumentedTest {
    @get:Rule val rule=object:ActivityTestRule<MainActivity>(MainActivity::class.java) {
        override fun getActivityIntent()=android.content.Intent(android.content.Intent.ACTION_VIEW,android.net.Uri.parse("about:blank"))
    }
    @Test fun scrollingAppendsWithoutDuplicateLoadsAndStopsAtEnd() {
        val instrument=InstrumentationRegistry.getInstrumentation()
        fun main(action:()->Unit)=instrument.runOnMainSync(action)
        fun settle(){instrument.waitForIdleSync();android.os.SystemClock.sleep(200);instrument.waitForIdleSync()}
        val scroll=LazyListState()
        val entries=mutableStateOf((1..30).toList())
        val request=mutableStateOf<TrackerPageRequest?>(TrackerPageRequest("watching","25",trackerPrefetchIds((1..30).toList())))
        val busy=mutableStateOf(false)
        var calls=0
        lateinit var host:androidx.compose.ui.platform.ComposeView
        main {
            val activity=rule.activity
            host=moduleComposeView(activity,"tracker-pagination-fixture",activity,activity) {
                TrackerAutoPagination(scroll,request.value,busy.value,false, load = { calls++;busy.value=true })
                ModuleScrollableList(state=scroll) { items(entries.value,key={it}) { Text("Show $it",Modifier.height(64.dp)) } }
            }
            activity.findViewById<FrameLayout>(R.id.container).addView(host,FrameLayout.LayoutParams(-1,400))
        }
        try {
            settle();main{assertEquals(0,calls);scroll.dispatchRawDelta(15*64*rule.activity.resources.displayMetrics.density)}
            settle();main{assertEquals(1,calls);assertTrue(scroll.firstVisibleItemIndex < 25);busy.value=false}
            settle();main{assertEquals(1,calls);entries.value=(1..60).toList();request.value=TrackerPageRequest("watching","50",trackerPrefetchIds((31..60).toList()))}
            settle();main{assertEquals(1,calls);scroll.dispatchRawDelta(30*64*rule.activity.resources.displayMetrics.density)}
            settle();main{assertEquals(2,calls);request.value=null;busy.value=false}
            settle();main{scroll.dispatchRawDelta(-100000f);scroll.dispatchRawDelta(15*64*rule.activity.resources.displayMetrics.density)}
            settle();main{assertEquals(2,calls)}
        } finally {main{(host.parent as? ViewGroup)?.removeView(host)}}
    }
}
