package com.squirrelly.slimbrowser.ui

import android.os.Looper
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.semantics.*
import com.squirrelly.slimbrowser.ui.bottomscreen.*
import kotlinx.coroutines.flow.MutableStateFlow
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
class TrackerCastPlacementTest {
    @Test fun expandedCastAppearsBeforeRelatedShows() = checkPlacement(busy = false)
    @Test fun castLoadingIndicatorAppearsBeforeRelatedShows() = checkPlacement(busy = true)
    @Test fun collapsedCastLeavesRelatedShowsVisible() = checkPlacement(busy = false, expanded = false)

    private fun checkPlacement(busy: Boolean, expanded: Boolean = true) {
        val tracker = MyAnimeListTracker
        val field = tracker.javaClass.getDeclaredField("updates").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        val updates = field.get(tracker) as MutableStateFlow<MyAnimeListTracker.State>
        val restored = tracker.javaClass.getDeclaredField("restored").apply { isAccessible = true }
        val previous = updates.value
        val wasRestored = restored.getBoolean(tracker)
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup().visible()
        try {
            val related = RelatedAnime(TrackedAnime(43, "Sequel example", 12, 0, null, 2026), "Sequel")
            val show = TrackedAnime(42, "Example", 12, 3, "watching", 2026, related = listOf(related))
            restored.setBoolean(tracker, true)
            updates.value = MyAnimeListTracker.State(account = "fixture", loadedList = true, busy = busy,
                details = show, castFor = show.id, cast = if (busy) emptyList() else listOf(
                    AnimeCast(CastMember(1, "Cast character"), listOf(CastMember(2, "Cast actor", "Japanese")))))
            val navigation = TrackerNavigationState().apply { openDetails(show); expandedCast = expanded }
            val activity = controller.get()
            val view = moduleComposeView(activity, "cast-placement", activity, activity) {
                Column { MyAnimeListTrackerPanel(navigation) {} }
            }
            activity.setContentView(view)
            view.measure(View.MeasureSpec.makeMeasureSpec(700, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.EXACTLY))
            view.layout(0, 0, 700, 2400)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
            val owner = view.getChildAt(0)
            val semantics = owner.javaClass.methods.first { it.name.startsWith("getSemanticsOwner") }
                .invoke(owner) as SemanticsOwner
            fun nodes(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::nodes)
            val all = nodes(semantics.rootSemanticsNode)
            fun find(text: String) = all.firstOrNull { node ->
                node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == text } == true
            }
            val relatedHeading = find("Related seasons & shows")
            assertNotNull(relatedHeading)
            val cast = find(if (busy) "Loading characters & voice actors…" else "Cast character")
            if (expanded) {
                assertNotNull("Expanded cast must show local loading or results", cast)
                // Reading order remains meaningful for lazy items beyond the visible window,
                // where clipped bounds can be empty in Robolectric.
                assertTrue("Cast must precede related shows in the details list", all.indexOf(cast) < all.indexOf(relatedHeading))
                assertTrue("Cast must follow its toggle", all.indexOf(find("Hide cast")) < all.indexOf(cast))
            } else assertNull(cast)
        } finally {
            controller.pause().stop().destroy()
            updates.value = previous
            restored.setBoolean(tracker, wasRestored)
        }
    }
}
