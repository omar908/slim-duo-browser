package com.squirrelly.slimbrowser.ui

import android.os.Looper
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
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
@Config(sdk=[33],qualifiers="w900dp-h600dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TrackerHomeControlsTest {
    private fun nodes(n:SemanticsNode):List<SemanticsNode> = listOf(n)+n.children.flatMap(::nodes)
    private fun fixture(width:Int,pending:Boolean,busy:Boolean=false,test:(List<SemanticsNode>,Float,MutableList<String>)->Unit) {
        val controller=Robolectric.buildActivity(ComponentActivity::class.java).setup().visible()
        try {
            val activity=controller.get();val calls=mutableListOf<String>()
            val host=moduleComposeView(activity,"home-controls-fixture",activity,activity) {
                Box {Box(Modifier.width(width.dp)) {TrackerHomeControls("plan_to_watch",busy,true,{},
                    {calls.add("refresh")},{calls.add("top")},pending,{calls.add("updates")})}}
            }
            activity.setContentView(host)
            val density=activity.resources.displayMetrics.density
            host.measure(View.MeasureSpec.makeMeasureSpec((800*density).toInt(),View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec((300*density).toInt(),View.MeasureSpec.EXACTLY))
            host.layout(0,0,(800*density).toInt(),(300*density).toInt())
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
            val owner=host.getChildAt(0);val method=owner.javaClass.methods.first{it.name.startsWith("getSemanticsOwner")}
            test(nodes((method.invoke(owner) as SemanticsOwner).rootSemanticsNode).filter{it.config.getOrNull(SemanticsActions.OnClick)!=null},density,calls)
        } finally {controller.pause().stop().destroy()}
    }
    @Test fun noticeFollowsStatusAndControlsStayTogetherWhenWideAndWrapWithoutShrinking() {
        for(width in listOf(220,600))fixture(width,true) { actions,density,calls ->
            assertEquals(4,actions.size)
            val status=actions.first();val update=actions[1];val refresh=actions[2];val top=actions[3]
            if(width==600) {
                assertEquals(actions.map{it.boundsInRoot.toString()}.toString(),1,actions.map{it.boundsInRoot.top}.distinct().size)
                assertTrue(update.boundsInRoot.left>=status.boundsInRoot.right)
            } else assertTrue(actions.map{it.boundsInRoot.top}.distinct().size>1)
            assertEquals(status.boundsInRoot.top,top.boundsInRoot.top)
            assertEquals(refresh.boundsInRoot.top,top.boundsInRoot.top)
            assertEquals(4*density,top.boundsInRoot.left-refresh.boundsInRoot.right,1f)
            assertEquals(width*density,top.boundsInRoot.right,1f)
            actions.forEach {
                assertTrue(it.boundsInRoot.width>=48*density-1);assertTrue(it.boundsInRoot.height>=48*density-1)
                assertTrue(it.boundsInRoot.right<=width*density+1)
            }
            listOf(update,refresh,top).forEach{it.config[SemanticsActions.OnClick].action!!.invoke()}
            assertEquals(listOf("updates","refresh","top"),calls)
        }
    }
    @Test fun noNoticeMeansNoExtraControlAndBusyNoticeCannotBeApplied() {
        fixture(600,false){actions,_,_->assertEquals(3,actions.size);assertEquals(actions.map{it.boundsInRoot.toString()}.toString(),1,actions.map{it.boundsInRoot.top}.distinct().size)}
        fixture(600,true,true){actions,_,_->
            assertTrue(actions[1].config.contains(SemanticsProperties.Disabled))
            assertTrue(actions[2].config.contains(SemanticsProperties.Disabled))
            assertFalse(actions[3].config.contains(SemanticsProperties.Disabled))
        }
    }
}
