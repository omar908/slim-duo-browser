package com.squirrelly.slimbrowser.ui

import android.os.Looper
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.semantics.*
import androidx.core.view.descendants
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
class TrackerShortcutCreationTest {
    @Test fun hostOpensSearchEditorWithoutResettingTrackerStateAndConsumesRequestOnce() {
        val controller=Robolectric.buildActivity(MainActivity::class.java).setup().visible()
        try {
            val activity=controller.get()
            fun member(name:String)=MainActivity::class.java.getDeclaredMethod(name).apply{isAccessible=true}.invoke(activity)
            @Suppress("UNCHECKED_CAST")
            val modules=member("getBottomScreenModules") as List<BottomScreenModule>
            val tracker=modules.filterIsInstance<MyAnimeListTrackerModule>().single()
            val nav=MyAnimeListTrackerModule::class.java.getDeclaredMethod("getNavigation").apply{isAccessible=true}.invoke(tracker) as TrackerNavigationState
            val anime=TrackedAnime(42,"Fixture",12,3,"watching",2026)
            nav.tab=TrackerTab.DISCOVER;nav.openDetails(anime)
            nav.drafts[42]=EpisodeDraft(3,TextFieldValue("5"))
            val services=member("getBottomScreenServices") as BottomScreenServices
            services.createSearchShortcut()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(200))
            val sheet=MainActivity::class.java.getDeclaredField("moduleSheet").apply{isAccessible=true}.get(activity) as com.google.android.material.bottomsheet.BottomSheetDialog
            val root=sheet.window!!.decorView as android.view.ViewGroup
            root.measure(android.view.View.MeasureSpec.makeMeasureSpec(480,android.view.View.MeasureSpec.EXACTLY),android.view.View.MeasureSpec.makeMeasureSpec(1000,android.view.View.MeasureSpec.EXACTLY))
            root.layout(0,0,480,1000)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(200))
            assertTrue(sheet.isShowing)
            val compose=root.descendants.filterIsInstance<androidx.compose.ui.platform.ComposeView>().first()
            val owner=compose.getChildAt(0)
            val semantics=owner.javaClass.methods.first{it.name.startsWith("getSemanticsOwner")}.invoke(owner) as SemanticsOwner
            fun nodes(node:SemanticsNode):List<SemanticsNode> = listOf(node)+node.children.flatMap(::nodes)
            assertTrue("Deep link must open the Search template editor",nodes(semantics.rootSemanticsNode).any{node ->
                node.config.getOrNull(SemanticsProperties.Text)?.any{it.text==activity.getString(com.squirrelly.slimbrowser.R.string.shortcut_template)}==true
            })
            assertEquals(TrackerTab.DISCOVER,nav.tab)
            assertSame(anime,nav.selected)
            assertEquals("5",nav.drafts[42]!!.input.text)
            val shortcuts=modules.filterIsInstance<ShortcutsModule>().single()
            val request=ShortcutsModule::class.java.getDeclaredField("navigation").apply{isAccessible=true}.get(shortcuts) as ShortcutNavigationState
            assertFalse("Editor request must be consumed on mount",request.createSearchRequested)
            val host=MainActivity::class.java.getDeclaredField("moduleSheetHost").apply{isAccessible=true}.get(activity) as BottomScreenModuleHost
            assertTrue(host.selectModule(MyAnimeListTrackerModule.ID))
            assertEquals("5",nav.drafts[42]!!.input.text)
            val mountedServices=BottomScreenModuleHost::class.java.getDeclaredField("moduleServices").apply{isAccessible=true}.get(host) as BottomScreenServices
            mountedServices.createSearchShortcut()
            assertEquals(ShortcutsModule.ID,BottomScreenModuleHost::class.java.getDeclaredField("activeId").apply{isAccessible=true}.get(host))
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
            assertFalse(request.createSearchRequested)
        } finally {controller.pause().stop().destroy()}
    }
}
