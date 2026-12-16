package com.squirrelly.slimbrowser.ui

import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.semantics.*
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
class TrackerInternetGateInstrumentedTest {
    @get:Rule val rule=object:ActivityTestRule<MainActivity>(MainActivity::class.java) {
        override fun getActivityIntent()=android.content.Intent(android.content.Intent.ACTION_VIEW,android.net.Uri.parse("about:blank"))
    }
    private class Connection:TrackerConnection {
        var connected=false
        var listener:((Boolean)->Unit)?=null
        override fun online()=connected
        override fun observe(update:(Boolean)->Unit):()->Unit {listener=update;return {listener=null}}
        fun publish(value:Boolean){connected=value;listener?.invoke(value)}
    }
    @Test fun blockedEntryThenLossKeepsTheSameContentAndLeavingRequiresInternetAgain() {
        val instrument=InstrumentationRegistry.getInstrumentation()
        fun main(action:()->Unit)=instrument.runOnMainSync(action)
        fun settle(){instrument.waitForIdleSync();android.os.SystemClock.sleep(200);instrument.waitForIdleSync()}
        val connection=Connection();val session=TrackerEntrySession()
        var mounts=0;var disposed=0
        lateinit var host:androidx.compose.ui.platform.ComposeView
        main {
            val activity=rule.activity
            host=moduleComposeView(activity,"tracker-internet-fixture",activity,activity) {
                Column {
                    TrackerInternetGate(session,connection) {
                        DisposableEffect(Unit){mounts++;onDispose{disposed++}}
                        Text("Visible saved rows and episode draft")
                    }
                }
            }
            activity.findViewById<FrameLayout>(R.id.container).addView(host,FrameLayout.LayoutParams(-1,600))
        }
        fun nodes(n:SemanticsNode):List<SemanticsNode> = listOf(n)+n.children.flatMap(::nodes)
        fun snapshot():List<SemanticsNode> {
            settle();var all=emptyList<SemanticsNode>()
            main {
                val owner=host.getChildAt(0)
                val method=owner.javaClass.methods.first{it.name.startsWith("getSemanticsOwner")}
                all=nodes((method.invoke(owner) as SemanticsOwner).rootSemanticsNode)
            };return all
        }
        fun has(label:String)=snapshot().any{it.config.getOrNull(SemanticsProperties.Text)?.any{t->t.text==label}==true}
        try {
            assertTrue(has(rule.activity.getString(R.string.tracker_internet_required)))
            main{assertEquals(0,mounts)}
            main{connection.connected=true}
            val check=snapshot().single{it.config.getOrNull(SemanticsActions.OnClick)!=null&&
                it.config.getOrNull(SemanticsProperties.Text)?.any{t->t.text==rule.activity.getString(R.string.tracker_check_connection)}==true}
            main{check.config[SemanticsActions.OnClick].action!!.invoke()}
            assertTrue(has("Visible saved rows and episode draft"))
            main{assertEquals(1,mounts);connection.publish(false)}
            assertTrue(has(rule.activity.getString(R.string.tracker_connection_lost)))
            assertTrue(has("Visible saved rows and episode draft"))
            main{assertEquals(1,mounts);assertEquals(0,disposed);session.leave()}
            assertTrue(has(rule.activity.getString(R.string.tracker_internet_required)))
            main{assertEquals(1,disposed);connection.publish(true)}
            assertTrue(has("Visible saved rows and episode draft"))
            main{assertEquals(2,mounts)}
        } finally {
            main{host.disposeComposition();(host.parent as? ViewGroup)?.removeView(host)}
            settle();main{assertNull(connection.listener)}
        }
    }
}
