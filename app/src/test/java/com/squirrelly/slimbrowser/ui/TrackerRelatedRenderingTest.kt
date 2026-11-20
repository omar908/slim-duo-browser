package com.squirrelly.slimbrowser.ui

import android.os.Looper
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.*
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
@Config(sdk = [33])
class TrackerRelatedRenderingTest {
    @Test fun fullModeKeepsAPosterPlaceholderAndTheWholeRowOpensTheRelatedShow() = checkRow(full = true)
    @Test fun minimalModeKeepsTheSameActionWithoutAPoster() = checkRow(full = false)

    private fun checkRow(full: Boolean) {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup().visible()
        try {
            val activity = controller.get()
            val related = RelatedAnime(TrackedAnime(43, "Second season", 12, 0, null, 2026), "Sequel")
            var opened = 0
            val view = moduleComposeView(activity, "related-test", activity, activity) {
                TrackerRelatedRow(related, full, true) { opened++ }
            }
            activity.setContentView(view)
            view.measure(View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(480, View.MeasureSpec.EXACTLY))
            view.layout(0, 0, 360, 480)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
            val owner = view.getChildAt(0)
            val semantics = owner.javaClass.methods.first { it.name.startsWith("getSemanticsOwner") }
                .invoke(owner) as SemanticsOwner
            fun nodes(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::nodes)
            val all = nodes(semantics.rootSemanticsNode)
            assertEquals(full, all.any {
                it.config.getOrNull(SemanticsProperties.ContentDescription)?.contains("Poster for Second season") == true
            })
            assertTrue(all.any { it.config.getOrNull(SemanticsProperties.Text)?.any { text -> text.text == "Second season" } == true })
            assertTrue(all.any { it.config.getOrNull(SemanticsProperties.Text)?.any { text -> text.text == "Sequel" } == true })
            val action = all.firstNotNullOf { it.config.getOrNull(SemanticsActions.OnClick)?.action }
            assertEquals(0, opened)
            assertTrue(action())
            assertEquals(1, opened)
        } finally { controller.pause().stop().destroy() }
    }
}
