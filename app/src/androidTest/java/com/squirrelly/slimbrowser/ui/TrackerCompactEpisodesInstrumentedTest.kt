package com.squirrelly.slimbrowser.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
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
class TrackerCompactEpisodesInstrumentedTest {
    @get:Rule val rule = object : ActivityTestRule<MainActivity>(MainActivity::class.java) {
        override fun getActivityIntent() = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("about:blank"))
    }
    private val instrument = InstrumentationRegistry.getInstrumentation()
    private fun main(action: () -> Unit) = instrument.runOnMainSync(action)
    @Test fun updateExpandsCancelRestoresAndSavedProgressCollapses() {
        val show = TrackedAnime(42,"Example",12,3,"watching",2026)
        val current = mutableStateOf(show)
        val draft = mutableStateOf<EpisodeDraft?>(null)
        lateinit var view: androidx.compose.ui.platform.ComposeView
        main {
            view = moduleComposeView(rule.activity,"compact-episodes",rule.activity,rule.activity) {
                Column(Modifier.width(340.dp)) {
                    TrackerEntry(current.value,true,false,draft.value,{draft.value=it},openMal={},viewPoster={},openDetails={})
                }
            }
            rule.activity.findViewById<android.widget.FrameLayout>(R.id.container).addView(view, android.widget.FrameLayout.LayoutParams(-1, -1))
        }
        fun nodes(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::nodes)
        fun snapshot(): List<SemanticsNode> {
            android.os.SystemClock.sleep(250)
            instrument.waitForIdleSync()
            instrument.uiAutomation.waitForIdle(100,3000)
            var result = emptyList<SemanticsNode>()
            main {
                val owner=view.getChildAt(0)
                val semantics=owner.javaClass.methods.first{it.name.startsWith("getSemanticsOwner")}.invoke(owner) as SemanticsOwner
                result=nodes(semantics.rootSemanticsNode)
            }
            return result
        }
        val update = rule.activity.getString(R.string.tracker_update_episode_description)
        val count = rule.activity.getString(R.string.tracker_count)
        fun click(description: String) {
            val all = snapshot()
            assertTrue("Missing $description in " + all.map{it.config.toString()}, all.any{it.config.getOrNull(SemanticsProperties.ContentDescription)?.contains(description)==true})
            val node = all.single { it.config.getOrNull(SemanticsProperties.ContentDescription)?.contains(description)==true }
            main { assertTrue(node.config[SemanticsActions.OnClick].action!!.invoke()) }
        }
        fun tapProgressRow(description: String, rightSide: Boolean) {
            val node = snapshot().single { it.config.getOrNull(SemanticsProperties.ContentDescription)?.contains(description) == true }
            val origin = IntArray(2)
            main { view.getLocationOnScreen(origin) }
            val bounds = node.boundsInRoot
            val x = origin[0] + if (rightSide) bounds.right - 8 else bounds.left + 8
            val y = origin[1] + bounds.center.y
            val down = android.os.SystemClock.uptimeMillis()
            for (action in listOf(android.view.MotionEvent.ACTION_DOWN, android.view.MotionEvent.ACTION_UP)) {
                val event = android.view.MotionEvent.obtain(down, android.os.SystemClock.uptimeMillis(), action, x, y, 0)
                event.source = android.view.InputDevice.SOURCE_TOUCHSCREEN
                instrument.uiAutomation.injectInputEvent(event, true)
                event.recycle()
            }
        }
        assertFalse(snapshot().any{it.config.getOrNull(SemanticsProperties.ContentDescription)?.contains(count)==true})
        tapProgressRow(update, false)
        click(rule.activity.getString(R.string.tracker_increase_episode))
        main { assertEquals("4",draft.value!!.input.text) }
        val cancel=rule.activity.getString(android.R.string.cancel)
        assertEquals(1, snapshot().count { it.config.getOrNull(SemanticsProperties.Text)?.any { text -> text.text == cancel } == true })
        tapProgressRow(cancel, true)
        assertTrue(snapshot().any{it.config.getOrNull(SemanticsProperties.ContentDescription)?.contains(update)==true})
        main { assertEquals("3",draft.value!!.input.text) }
        click(update)
        click(rule.activity.getString(R.string.tracker_increase_episode))
        main { current.value=show.copy(watched=4) }
        assertTrue(snapshot().any{it.config.getOrNull(SemanticsProperties.ContentDescription)?.contains(update)==true})
        assertFalse(snapshot().any{it.config.getOrNull(SemanticsProperties.ContentDescription)?.contains(count)==true})
    }
}
