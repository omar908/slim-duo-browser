package com.squirrelly.slimbrowser.ui

import android.os.Looper
import android.view.View
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.appcompat.app.AlertDialog
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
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

    @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    @Test fun listTitlesReserveTwoLinesAndEllipsizeWhileDetailsKeepTheFullTitle() {
        val longTitle = "A very long anime title with many words ".repeat(3)
        for (full in listOf(false, true)) {
            fun render(title: String, details: Boolean): androidx.compose.ui.text.TextLayoutResult {
                val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup().visible()
                try {
                    val activity = controller.get()
                    val view = moduleComposeView(activity, "title-cap", activity, activity) {
                        Column(Modifier.width(340.dp)) {
                            TrackerEntry(show.copy(title = title), full, false, null, {}, {}, {},
                                openDetails = if (details) null else ({}))
                        }
                    }
                    activity.setContentView(view)
                    layout(view)
                    val owner = view.getChildAt(0)
                    val semantics = owner.javaClass.methods.first { it.name.startsWith("getSemanticsOwner") }.invoke(owner) as SemanticsOwner
                    val titleNode = nodes(semantics.rootSemanticsNode).single {
                        it.config.getOrNull(SemanticsProperties.Text)?.any { t -> t.text == title } == true
                    }
                    val results = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
                    titleNode.config[SemanticsActions.GetTextLayoutResult].action!!.invoke(results)
                    val result = results.single { it.layoutInput.text.text == title }
                    titleNode.config[SemanticsActions.OnClick].action!!.invoke()
                    val dialog = ShadowDialog.getLatestDialog() as AlertDialog
                    assertEquals(title.trim(), dialog.listView.adapter.getItem(0).toString())
                    dialog.dismiss()
                    return result
                } finally { controller.pause().stop().destroy() }
            }
            val short = render("Short title", false)
            val long = render(longTitle, false)
            assertEquals("full=$full size=${long.size} constraints=${long.layoutInput.constraints} maxLines=${long.layoutInput.maxLines}", 2, long.lineCount)
            assertTrue(long.isLineEllipsized(1))
            assertTrue("Two-line height should match within native font rounding", kotlin.math.abs(short.size.height - long.size.height) <= 1)
            val detail = render(longTitle, true)
            assertTrue(detail.lineCount > 2)
            assertFalse(detail.isLineEllipsized(detail.lineCount - 1))
        }
    }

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
                Column(Modifier.width(340.dp)) {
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
            if (!catalog && !details) {
                assertFalse(nodes.any { it.config.getOrNull(SemanticsProperties.ContentDescription)?.contains(activity.getString(R.string.tracker_count)) == true })
                assertTrue("Update missing: " + nodes.map { it.config.toString() }, nodes.any { it.config.getOrNull(SemanticsProperties.ContentDescription)?.contains(activity.getString(R.string.tracker_update_episode_description)) == true })
                val update = nodes.single { it.config.getOrNull(SemanticsProperties.ContentDescription)?.contains(activity.getString(R.string.tracker_update_episode_description)) == true }
                assertTrue(update.config[SemanticsProperties.Text].any { it.text.contains("9, +6") })
            }
            val reddit = nodes.single { it.config.getOrNull(SemanticsProperties.ContentDescription)?.contains("Reddit discussion") == true }
            val search = nodes.single { it.config.getOrNull(SemanticsProperties.ContentDescription)?.contains("Search using…") == true }
            val mal = nodes.single { it.config.getOrNull(SemanticsProperties.ContentDescription)?.contains(activity.getString(R.string.tracker_open_mal)) == true }
            if(!catalog && details){

                val editor = nodes.single { it.config.getOrNull(SemanticsProperties.ContentDescription)?.contains(activity.getString(R.string.tracker_count)) == true }
                assertTrue("Narrow entries must leave room for the episode value",editor.boundsInRoot.width>=48*activity.resources.displayMetrics.density)
            }
            run {
                val info = nodes.single { it.config.getOrNull(SemanticsProperties.ContentDescription)?.contains(activity.getString(R.string.tracker_open_details)) == true }
                assertEquals(mal.boundsInRoot.top,info.boundsInRoot.top)
                assertEquals(reddit.boundsInRoot.top,search.boundsInRoot.top)
                assertTrue(mal.boundsInRoot.left<info.boundsInRoot.left)
                assertTrue(reddit.boundsInRoot.left<search.boundsInRoot.left)
                assertTrue(info.boundsInRoot.bottom<=search.boundsInRoot.top)
                assertEquals(details, info.config.contains(SemanticsProperties.Disabled))
            }
            val longPress = reddit.config.getOrNull(SemanticsActions.OnLongClick)?.action
            assertNotNull("Reddit must expose a long-press tooltip action", longPress)
            assertTrue(longPress!!.invoke())
            androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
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
            (ShadowDialog.getLatestDialog() as AlertDialog).dismiss()
            assertTrue(search.config[SemanticsActions.OnClick].action!!.invoke())
            assertEquals(activity.getString(R.string.tracker_search_create_shortcut),
                (ShadowDialog.getLatestDialog() as AlertDialog).getButton(AlertDialog.BUTTON_POSITIVE).text)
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
        androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
    }
}
