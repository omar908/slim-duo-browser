package com.squirrelly.slimbrowser.ui

import android.os.Looper
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.text.input.TextFieldValue
import androidx.core.view.descendants
import com.squirrelly.slimbrowser.ui.bottomscreen.CatalogKind
import com.squirrelly.slimbrowser.ui.bottomscreen.CatalogState
import com.squirrelly.slimbrowser.ui.bottomscreen.CatalogQuery
import com.squirrelly.slimbrowser.ui.bottomscreen.MyAnimeListProgress
import com.squirrelly.slimbrowser.ui.bottomscreen.MyAnimeListTracker
import com.squirrelly.slimbrowser.ui.bottomscreen.MyAnimeListTrackerPanel
import com.squirrelly.slimbrowser.ui.bottomscreen.TrackedAnime
import com.squirrelly.slimbrowser.ui.bottomscreen.TrackerInlineEditText
import com.squirrelly.slimbrowser.ui.bottomscreen.TrackerNavigationState
import com.squirrelly.slimbrowser.ui.bottomscreen.TrackerTab
import com.squirrelly.slimbrowser.ui.bottomscreen.moduleComposeView
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class TrackerCatalogRenderingTest {
    @Test fun catalogResultsRenderAndKeepTheSameEditorAttachedWhileScrolling() {
        val tracker = MyAnimeListTracker
        val updatesField = tracker.javaClass.getDeclaredField("updates").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        val updates = updatesField.get(tracker) as MutableStateFlow<MyAnimeListTracker.State>
        val restored = tracker.javaClass.getDeclaredField("restored").apply { isAccessible = true }
        val wasRestored = restored.getBoolean(tracker)
        val previous = updates.value
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        try {
            restored.setBoolean(tracker, true)
            updates.value = MyAnimeListTracker.State(
                account = "test", loadedList = true,
                lookups = mapOf(CatalogKind.STUDIO to CatalogState(
                    query = CatalogQuery(CatalogKind.STUDIO, "Test", 14),
                    entries = (1..30).map { TrackedAnime(it, "Show $it", 12, 0, null, 2025) })),
                progress = mapOf(1 to MyAnimeListProgress("watching", 4), 2 to MyAnimeListProgress(null, 0))
            )
            val navigation = TrackerNavigationState().apply {
                tab = TrackerTab.SEARCH
                searchKind = CatalogKind.STUDIO
                query = TextFieldValue("Test")
            }
            val activity = controller.get()
            val view = moduleComposeView(activity, "tracker-test", activity, activity) {
                Column { MyAnimeListTrackerPanel(navigation) {} }
            }
            activity.setContentView(view)
            view.measure(View.MeasureSpec.makeMeasureSpec(1024, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(1500, View.MeasureSpec.EXACTLY))
            view.layout(0, 0, 1024, 1500)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
            // A narrow Pixel sheet must still leave a scrollable result viewport beside the rail.
            view.measure(View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(480, View.MeasureSpec.EXACTLY))
            view.layout(0, 0, 360, 480)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
            val editor = view.descendants.filterIsInstance<TrackerInlineEditText>().single()
            val scroll = navigation.position(TrackerTab.SEARCH)
            assertTrue(scroll.dispatchRawDelta(1800f) > 0f)
            assertTrue(scroll.firstVisibleItemIndex > 0)
            assertSame(editor, view.descendants.filterIsInstance<TrackerInlineEditText>().single())

            assertTrue(scroll.dispatchRawDelta(-1800f) < 0f)
            assertEquals(0, scroll.firstVisibleItemIndex)
            assertSame(editor, view.descendants.filterIsInstance<TrackerInlineEditText>().single())
            assertEquals("Test", editor.text.toString())
        } finally {
            controller.pause().stop().destroy()
            updates.value = previous
            restored.setBoolean(tracker, wasRestored)
        }
    }
}
