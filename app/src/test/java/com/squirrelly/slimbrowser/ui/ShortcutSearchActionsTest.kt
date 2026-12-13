package com.squirrelly.slimbrowser.ui

import android.os.Looper
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import com.squirrelly.slimbrowser.R
import com.squirrelly.slimbrowser.ui.bottomscreen.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[33])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ShortcutSearchActionsTest {
    private fun nodes(node:SemanticsNode):List<SemanticsNode> = listOf(node)+node.children.flatMap(::nodes)
    @Test fun actionsStayTogetherWhenWideAndWrapWithoutShrinkingWhenNarrow() {
        for(width in listOf(190,700)) {
            val controller=Robolectric.buildActivity(ComponentActivity::class.java).setup().visible()
            try {
                val activity=controller.get()
                val called=mutableListOf<String>()
                val view=moduleComposeView(activity,"search-action-test",activity,activity) {
                    Box { Box(Modifier.width(width.dp)) {
                        ShortcutSearchActions(true,false,{called.add("cancel")},{called.add("paste")},{called.add("pasteSearch")},{called.add("search")})
                    } }
                }
                activity.setContentView(view)
                val density=activity.resources.displayMetrics.density
                val pixels=(800*density).toInt()
                view.measure(View.MeasureSpec.makeMeasureSpec(pixels,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(600,View.MeasureSpec.EXACTLY));view.layout(0,0,pixels,600)
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
                val owner=view.getChildAt(0)
                val semantics=owner.javaClass.methods.first{it.name.startsWith("getSemanticsOwner")}.invoke(owner) as SemanticsOwner
                val actions=nodes(semantics.rootSemanticsNode).filter{it.config.getOrNull(SemanticsActions.OnClick)!=null}
                assertEquals(4,actions.size)
                val tops=actions.map{it.boundsInRoot.top}.distinct()
                if(width==700)assertEquals(1,tops.size) else assertTrue(tops.size>1)
                actions.forEach { action ->
                    assertTrue(action.boundsInRoot.width>=48*density-1)
                    assertTrue(action.boundsInRoot.height>=48*density-1)
                    assertTrue(action.boundsInRoot.right<=width*density+1)
                    action.config[SemanticsActions.OnClick].action!!.invoke()
                }
                assertEquals(listOf("cancel","paste","pasteSearch","search"),called)
                val paste=actions.single{it.config.getOrNull(SemanticsProperties.ContentDescription)?.contains(activity.getString(R.string.shortcut_paste))==true}
                assertNotNull(paste.config.getOrNull(SemanticsActions.OnLongClick))
            } finally {controller.pause().stop().destroy()}
        }
    }
    @Test fun linkActionModeKeepsOnlyApplicableActionsAndDisablesEmptySubmission() {
        val controller=Robolectric.buildActivity(ComponentActivity::class.java).setup().visible()
        try {
            val activity=controller.get()
            val view=moduleComposeView(activity,"link-action-test",activity,activity) {
                ShortcutSearchActions(false,true,{},{},{fail("Link mode must not expose Paste & Search")},{fail("Empty submission must stay disabled")})
            }
            activity.setContentView(view)
            view.measure(View.MeasureSpec.makeMeasureSpec(600,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(300,View.MeasureSpec.EXACTLY));view.layout(0,0,600,300)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
            val owner=view.getChildAt(0)
            val semantics=owner.javaClass.methods.first{it.name.startsWith("getSemanticsOwner")}.invoke(owner) as SemanticsOwner
            val all=nodes(semantics.rootSemanticsNode)
            assertFalse(all.any{it.config.getOrNull(SemanticsProperties.Text)?.any{t->t.text==activity.getString(R.string.shortcut_paste_and_search)}==true})
            val action=all.single{it.config.getOrNull(SemanticsProperties.Text)?.any{t->t.text==activity.getString(R.string.link_actions_title)}==true}
            assertTrue(action.config.contains(SemanticsProperties.Disabled))
        } finally {controller.pause().stop().destroy()}
    }
}
