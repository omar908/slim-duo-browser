package com.squirrelly.slimbrowser.ui

import android.view.View
import android.widget.FrameLayout
import android.view.inputmethod.EditorInfo
import androidx.activity.ComponentActivity
import androidx.core.view.descendants
import androidx.lifecycle.MutableLiveData
import com.squirrelly.slimbrowser.R
import com.squirrelly.slimbrowser.data.ExtractedLink
import com.squirrelly.slimbrowser.ui.bottomscreen.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[33])
class LinksNativeEditorTest {
    @Test fun prefilledLinksQueryClearsImmediatelyAndKeepsLiveFiltering() {
        val controller=Robolectric.buildActivity(ComponentActivity::class.java).setup().visible()
        try {
            val activity=controller.get()
            val model=LinkNavigatorViewModel().apply{setQuery("alpha")}
            val services=object:BottomScreenServices {
                override val page=MutableLiveData(BrowserPageState(links=listOf(
                    ExtractedLink("Alpha","https://example.test/a",null,false),
                    ExtractedLink("Beta","https://example.test/b",null,false))))
                override fun openUrl(url:String)=Unit
            }
            val module=LinkNavigatorModule(model,activity)
            val view=module.createView(activity,FrameLayout(activity),activity,services)
            activity.setContentView(view)
            view.measure(View.MeasureSpec.makeMeasureSpec(360,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(600,View.MeasureSpec.EXACTLY))
            view.layout(0,0,360,600)
            shadowOf(android.os.Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
            val editor=(view as android.view.ViewGroup).descendants.filterIsInstance<ModuleInlineEditText>().single()
            assertEquals("alpha",editor.text.toString())
            val info=EditorInfo();editor.onCreateInputConnection(info)
            assertEquals(EditorInfo.IME_ACTION_SEARCH,info.imeOptions and EditorInfo.IME_MASK_ACTION)
            assertTrue(info.imeOptions and EditorInfo.IME_FLAG_NO_EXTRACT_UI!=0)
            editor.text!!.clear()
            assertEquals("",model.query)
            assertEquals(2,model.displayItems.value!!.filterIsInstance<NavigatorItem.LinkRow>().size)
            editor.setText("beta")
            assertEquals("beta",model.query)
            assertEquals("Beta",model.displayItems.value!!.filterIsInstance<NavigatorItem.LinkRow>().single().link.text)
            editor.onEditorAction(EditorInfo.IME_ACTION_SEARCH)
            assertEquals("beta",model.query)
        } finally {controller.pause().stop().destroy()}
    }
}
