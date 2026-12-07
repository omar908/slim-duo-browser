package com.squirrelly.slimbrowser.ui

import android.os.Looper
import android.view.View
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.appcompat.app.AlertDialog
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.TextFieldValue
import androidx.core.view.descendants
import com.squirrelly.slimbrowser.R
import com.squirrelly.slimbrowser.ui.bottomscreen.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class TrackerEntryActionsTest {
    private val show = TrackedAnime(42, "Example", 12, 3, "watching", 2026)

    @Test fun fullListRedditUsesSavedProgressWithoutSavingTheEpisodeDraft() = checkEntry(full = true)
    @Test fun minimalCatalogRedditUsesCachedProgress() = checkEntry(full = false, catalog = true)
    @Test fun nowPlayingListRedditUsesTheDetectedEpisode() = checkEntry(full = false, detected = 6)
    @Test fun fullDetailsRedditUsesTheSameActionRailAndDetectedEpisode() = checkEntry(full = true, detected = 6, details = true)
    @Test fun minimalDetailsRedditUsesTheSameActionRailAndSavedProgress() = checkEntry(full = false, details = true)

    private fun checkEntry(full: Boolean, catalog: Boolean = false, detected: Int? = null, details: Boolean = false) {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup().visible()
        try {
            val activity = controller.get()
            var opened: String? = null
            var detailsOpened = false
            val view = moduleComposeView(activity, "entry-actions-test", activity, activity) {
                Column {
                    TrackerEntry(if (catalog) show.copy(watched = 0, status = null) else show,
                        full, false, EpisodeDraft(3, TextFieldValue("9")), { fail("Reddit must not edit progress") },
                        openMal = { opened = it }, viewPoster = {}, catalogOnly = catalog,
                        catalogProgress = if (catalog) MyAnimeListProgress("watching", 5) else null,
                        detectedEpisode = detected, openDetails = if (details) null else ({ detailsOpened = true }))
                }
            }
            activity.setContentView(view)
            layout(view)
            val owner = view.getChildAt(0)
            val semantics = owner.javaClass.methods.first { it.name.startsWith("getSemanticsOwner") }
                .invoke(owner) as SemanticsOwner
            val nodes = nodes(semantics.rootSemanticsNode)
            val reddit = nodes.single { it.config.getOrNull(SemanticsProperties.ContentDescription)?.contains("Reddit discussion") == true }
            val longPress = reddit.config.getOrNull(SemanticsActions.OnLongClick)?.action
            assertNotNull("Reddit must expose a long-press tooltip action", longPress)
            assertTrue(longPress!!.invoke())
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
            assertNull("Long press must not open the episode confirmation", ShadowDialog.getLatestDialog())
            assertNull(opened)
            assertFalse(detailsOpened)
            assertTrue(reddit.config[SemanticsActions.OnClick].action!!.invoke())
            val dialog = ShadowDialog.getLatestDialog() as AlertDialog
            val editor = (dialog.window!!.decorView as android.view.ViewGroup).descendants
                .filterIsInstance<TrackerInlineEditText>().single()
            val episode = detected ?: if (catalog) 5 else 3
            assertEquals(episode.toString(), editor.text.toString())
            assertNull(opened)
            assertFalse(detailsOpened)
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
            assertEquals("Example episode $episode discussion", opened!!.toHttpUrl().queryParameter("q"))
            assertFalse(detailsOpened)
            opened = null
            val title = nodes.single { node ->
                node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == show.title } == true &&
                    node.config.getOrNull(SemanticsActions.OnClick) != null
            }
            assertTrue(title.config[SemanticsActions.OnClick].action!!.invoke())
            val names = ShadowDialog.getLatestDialog() as AlertDialog
            assertEquals(activity.getString(R.string.tracker_search_using), names.getButton(AlertDialog.BUTTON_NEUTRAL).text)
            names.getButton(AlertDialog.BUTTON_NEUTRAL).performClick()
            shadowOf(Looper.getMainLooper()).idle()
            assertNull(opened)
            assertFalse(detailsOpened)
        } finally { controller.pause().stop().destroy() }
    }

    @Test fun removalRequiresNamedConfirmationAndCancelPreservesTheEntry() {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup().visible()
        try {
            val activity = controller.get()
            val anchor = FrameLayout(activity)
            activity.setContentView(anchor)
            var removals = 0
            showTrackerRemove(anchor, show) { removals++ }
            val cancelled = ShadowDialog.getLatestDialog() as AlertDialog
            assertTrue((cancelled.window!!.decorView as android.view.ViewGroup).descendants
                .filterIsInstance<android.widget.TextView>().any { it.text.contains(show.title) })
            assertEquals(activity.getString(R.string.tracker_remove_confirm_message),
                cancelled.findViewById<android.widget.TextView>(android.R.id.message)!!.text.toString())
            assertEquals(0, removals)
            cancelled.getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(0, removals)
            showTrackerRemove(anchor, show) { removals++ }
            (ShadowDialog.getLatestDialog() as AlertDialog).getButton(AlertDialog.BUTTON_POSITIVE).performClick()
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(1, removals)
        } finally { controller.pause().stop().destroy() }
    }

    @Test fun detailsOverflowDoesNotExposeRemoveUntilOpenedAndIsDisabledWhileBusy() {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup().visible()
        try {
            val activity = controller.get()
            val view = moduleComposeView(activity, "overflow-test", activity, activity) {
                Column {
                    TrackerDetailsOverflow(show, busy = true) { fail("Busy menu must not remove") }
                    TrackerDetailsOverflow(show.copy(id = 43, status = null), busy = false) { fail("Unlisted show must not remove") }
                }
            }
            activity.setContentView(view)
            layout(view)
            val owner = view.getChildAt(0)
            val semantics = owner.javaClass.methods.first { it.name.startsWith("getSemanticsOwner") }
                .invoke(owner) as SemanticsOwner
            val nodes = nodes(semantics.rootSemanticsNode)
            assertFalse(nodes.any { it.config.getOrNull(SemanticsProperties.Text)?.any { text -> text.text == "Remove from My List" } == true })
            val overflow = nodes.single { it.config.getOrNull(SemanticsProperties.ContentDescription)?.contains("Show actions") == true }
            assertTrue(overflow.config.contains(SemanticsProperties.Disabled))
        } finally { controller.pause().stop().destroy() }
    }

    private fun nodes(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::nodes)
    private fun layout(view: View) {
        view.measure(View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(600, View.MeasureSpec.EXACTLY))
        view.layout(0, 0, 360, 600)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
    }
}
