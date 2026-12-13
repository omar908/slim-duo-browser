package com.squirrelly.slimbrowser.ui

import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.activity.ComponentActivity
import androidx.lifecycle.MutableLiveData
import com.squirrelly.slimbrowser.R
import com.squirrelly.slimbrowser.privacy.PrivacyProfile
import com.squirrelly.slimbrowser.ui.bottomscreen.*
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[33])
class BrowseNavigationTest {
    private fun fixture(incognito:Boolean=false, test:(ComponentActivity,BrowseModule,View)->Unit) {
        val controller=Robolectric.buildActivity(ComponentActivity::class.java).setup().visible()
        val activity=controller.get()
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.Unconfined)
        val browse=BrowseModule(PrivacyProfile(activity.getSharedPreferences("browse-nav-fixture",0),incognito),"fixture",scope,{}){_,_->null}
        try {
            val root=browse.createView(activity,FrameLayout(activity),activity,object:BottomScreenServices {
                override val page=MutableLiveData(BrowserPageState())
                override fun openUrl(url:String)=Unit
            })
            activity.setContentView(root)
            test(activity,browse,root)
        } finally {browse.close();scope.cancel();controller.pause().stop().destroy()}
    }
    @Test fun chipIsCappedAndGoneLeavesBackAtTheEdgeAndAUsableAddress() = fixture { activity,browse,root ->
        val density=activity.resources.displayMetrics.density
        fun px(dp:Int)=(dp*density+0.5f).toInt()
        fun layout(width:Int){root.measure(View.MeasureSpec.makeMeasureSpec(px(width),View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(px(600),View.MeasureSpec.EXACTLY));root.layout(0,0,px(width),px(600))}
        val chip=root.findViewById<android.widget.Button>(R.id.browseReturnChip)
        val back=root.findViewById<ImageView>(R.id.browseBack)
        val forward=root.findViewById<ImageView>(R.id.browseForward)
        val address=root.findViewById<View>(R.id.browseAddress)
        val nav=root.findViewById<ViewGroup>(R.id.browseNavigation)
        assertEquals(R.drawable.ic_arrow_back,shadowOf(back.drawable).createdFromResId)
        assertEquals(R.drawable.ic_arrow_forward,shadowOf(forward.drawable).createdFromResId)
        assertEquals(activity.getString(R.string.bottom_screen_browse_back),back.contentDescription)
        assertEquals(activity.getString(R.string.bottom_screen_browse_forward),forward.contentDescription)
        for(width in listOf(320,360,480,800)) {
            browse.openFrom("https://example.test/page",BrowseReturnSource("tracker",R.string.tracker_module_title,R.string.browse_return_tracker))
            layout(width)
            assertEquals(View.VISIBLE,chip.visibility)
            assertEquals("Tracker",chip.text.toString())
            assertTrue(chip.width in px(48)..px(112))
            assertEquals(0,chip.left)
            assertEquals(chip.right,back.left)
            assertTrue(address.width>=px(96))
            for (control in listOf(chip,back,forward,address,root.findViewById<View>(R.id.browseGo),root.findViewById<View>(R.id.browsePageActions),root.findViewById<View>(R.id.browseClose))) {
                assertTrue("Control must remain inside the navigation strip",control.left>=0 && control.right<=nav.width && control.bottom<=nav.height)
            }
            chip.performClick();layout(width)
            assertEquals(View.GONE,chip.visibility)
            assertEquals("No return-chip gap may remain",0,back.left)
            assertEquals(back.right,forward.left)
            assertTrue(address.width>=px(96))
            assertEquals(px(48),back.width);assertEquals(px(48),back.height)
            if(width>=360)assertEquals(px(48),nav.height)
        }
    }
    @Test fun longCaptionEllipsizesAndFullDestinationRemainsAccessible() = fixture { activity,browse,root ->
        browse.openFrom("https://example.test/",BrowseReturnSource("tracker",R.string.tracker_module_title))
        val width=(480*activity.resources.displayMetrics.density).toInt()
        root.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(600,View.MeasureSpec.EXACTLY));root.layout(0,0,width,600)
        val chip=root.findViewById<android.widget.Button>(R.id.browseReturnChip)
        assertEquals(android.text.TextUtils.TruncateAt.END,chip.ellipsize)
        assertEquals(1,chip.maxLines)
        assertEquals(activity.getString(R.string.bottom_screen_browse_return_source,activity.getString(R.string.tracker_module_title)),chip.contentDescription)
    }
    @Test fun addressUsesSharedInlineEditorAndGoStillNavigates() = fixture { _,_,root ->
        val address=root.findViewById<ModuleInlineEditText>(R.id.browseAddress)
        val info=android.view.inputmethod.EditorInfo()
        assertNotNull(address.onCreateInputConnection(info))
        assertEquals(android.view.inputmethod.EditorInfo.IME_ACTION_GO,info.imeOptions and android.view.inputmethod.EditorInfo.IME_MASK_ACTION)
        assertTrue(info.imeOptions and android.view.inputmethod.EditorInfo.IME_FLAG_NO_FULLSCREEN!=0)
        assertTrue(info.imeOptions and android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI!=0)
        assertEquals(android.text.InputType.TYPE_TEXT_VARIATION_URI,address.inputType and android.text.InputType.TYPE_MASK_VARIATION)
        fun views(v:View):List<View> = listOf(v)+if(v is ViewGroup)(0 until v.childCount).flatMap{views(v.getChildAt(it))}else emptyList()
        val web=views(root).filterIsInstance<android.webkit.WebView>().single()
        address.setText("example.test/path");address.onEditorAction(android.view.inputmethod.EditorInfo.IME_ACTION_GO)
        assertEquals("https://example.test/path",shadowOf(web).lastLoadedUrl)
        address.setText("anime title");address.onEditorAction(android.view.inputmethod.EditorInfo.IME_ACTION_GO)
        assertEquals("https://www.google.com/search?q=anime+title",shadowOf(web).lastLoadedUrl)
    }
    @Test fun privateAddressKeepsNoLearningAlongsideInlineKeyboardFlags() = fixture(true) { _,_,root ->
        val address=root.findViewById<ModuleInlineEditText>(R.id.browseAddress)
        val info=android.view.inputmethod.EditorInfo();address.onCreateInputConnection(info)
        assertTrue(info.imeOptions and android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING!=0)
        assertTrue(info.imeOptions and android.view.inputmethod.EditorInfo.IME_FLAG_NO_FULLSCREEN!=0)
        assertTrue(info.imeOptions and android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI!=0)
    }}
