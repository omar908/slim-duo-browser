package com.squirrelly.slimbrowser.ui

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.webkit.WebResourceResponse
import android.widget.FrameLayout
import androidx.lifecycle.MutableLiveData
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.ActivityTestRule
import com.squirrelly.slimbrowser.R
import com.squirrelly.slimbrowser.privacy.PrivacyProfile
import com.squirrelly.slimbrowser.ui.bottomscreen.*
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BrowseNavigationInstrumentedTest {
    @get:Rule val rule=object:ActivityTestRule<MainActivity>(MainActivity::class.java) {
        override fun getActivityIntent()=android.content.Intent(android.content.Intent.ACTION_VIEW,android.net.Uri.parse("about:blank"))
    }
    private val instrument=InstrumentationRegistry.getInstrumentation()
    private fun main(action:()->Unit)=instrument.runOnMainSync(action)
    private fun descendants(view:View):List<View> = listOf(view)+if(view is ViewGroup)(0 until view.childCount).flatMap{descendants(view.getChildAt(it))}else emptyList()
    private fun waitFor(condition:()->Boolean) { repeat(80){var ready=false;main{ready=condition()};if(ready){instrument.waitForIdleSync();return};android.os.SystemClock.sleep(100)};fail("Navigation condition did not become ready") }
    private fun tap(view:View) {
        instrument.waitForIdleSync();android.os.SystemClock.sleep(100)
        val xy=IntArray(2);var x=0f;var y=0f
        main {view.getLocationOnScreen(xy);x=xy[0]+view.width/2f;y=xy[1]+view.height/2f;assertTrue(view.isShown)}
        val down=android.os.SystemClock.uptimeMillis()
        for(action in listOf(android.view.MotionEvent.ACTION_DOWN,android.view.MotionEvent.ACTION_UP)) {
            val event=android.view.MotionEvent.obtain(down,android.os.SystemClock.uptimeMillis(),action,x,y,0)
            event.source=android.view.InputDevice.SOURCE_TOUCHSCREEN
            instrument.uiAutomation.injectInputEvent(event,true);event.recycle()
        }
    }
    @Test fun arrowsNavigateHistoryAndReturnChipIsConsumedWithoutLosingTheLowerPage() {
        val activity=rule.activity
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
        lateinit var browse:BrowseModule
        lateinit var host:BottomScreenModuleHost
        lateinit var lower:WebView
        var returns=0
        val origin="https://browse-navigation.example.invalid"
        main {
            val prefs=activity.getSharedPreferences("browse-navigation-controlled",0).apply{edit().clear().commit()}
            browse=BrowseModule(PrivacyProfile(prefs,false),"Navigation fixture",scope,{},returnToModule={returns++;host.selectModule(it)}) { request,_ ->
                val html="<html><head><title>${request.url.path}</title></head><body style='height:2400px'>Navigation fixture</body></html>"
                WebResourceResponse("text/html","UTF-8",200,"OK",mapOf("Cache-Control" to "no-store"),html.byteInputStream())
            }
            val source=object:BottomScreenModule {
                override val id="source"
                override val titleRes=R.string.tracker_module_title
                override fun createView(context:Context,parent:ViewGroup,lifecycleOwner:androidx.lifecycle.LifecycleOwner,services:BottomScreenServices)=View(context)
            }
            val services=object:BottomScreenServices{override val page=MutableLiveData(BrowserPageState());override fun openUrl(url:String)=error("Top page must not navigate")}
            host=BottomScreenModuleHost(activity,activity,listOf(browse,source),services,browse.id){}
            activity.findViewById<FrameLayout>(R.id.container).addView(host,FrameLayout.LayoutParams(-1,-1))
            lower=descendants(host).filterIsInstance<WebView>().single()
            browse.openFrom("$origin/one",BrowseReturnSource(source.id,source.titleRes,R.string.browse_return_tracker))
        }
        try {
            waitFor{lower.url=="$origin/one"&&lower.progress==100}
            val back=host.findViewById<View>(R.id.browseBack)
            val forward=host.findViewById<View>(R.id.browseForward)
            val chip=host.findViewById<View>(R.id.browseReturnChip)
            main {assertFalse(back.isEnabled);assertFalse(forward.isEnabled);browse.open("$origin/two")}
            waitFor{lower.url=="$origin/two"&&lower.progress==100&&back.isEnabled}
            tap(back)
            waitFor{lower.url=="$origin/one"&&lower.progress==100&&forward.isEnabled}
            tap(forward)
            waitFor{lower.url=="$origin/two"&&lower.progress==100&&!forward.isEnabled}
            main{lower.scrollTo(0,120)}
            tap(chip)
            waitFor{returns==1}
            main {assertEquals(View.GONE,chip.visibility);host.selectModule(browse.id)}
            waitFor{back.left==0&&chip.visibility==View.GONE}
            main {
                assertSame(lower,descendants(host).filterIsInstance<WebView>().single())
                assertEquals("$origin/two",lower.url)
                assertEquals(120,lower.scrollY)
                chip.performClick();assertEquals(1,returns)
                browse.openFrom("$origin/three",BrowseReturnSource("source",R.string.tracker_module_title,R.string.browse_return_tracker))
            }
            waitFor{lower.url=="$origin/three"&&lower.progress==100&&chip.visibility==View.VISIBLE}
            tap(chip);waitFor{returns==2}
        } finally {main{(host.parent as? ViewGroup)?.removeView(host);host.close();browse.close();scope.cancel();activity.getSharedPreferences("browse-navigation-controlled",0).edit().clear().commit()}}
    }
}
