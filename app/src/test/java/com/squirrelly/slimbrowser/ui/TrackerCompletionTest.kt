package com.squirrelly.slimbrowser.ui

import android.os.Looper
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.appcompat.app.AlertDialog
import androidx.core.view.descendants
import com.squirrelly.slimbrowser.R
import com.squirrelly.slimbrowser.ui.bottomscreen.*
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class TrackerCompletionTest {
    private val before = TrackedAnime(42, "Example Show", 12, 11, "watching", 2026)

    @Test fun onlyANewConfirmedIncreaseToAKnownTotalOffersCompletion() {
        val saved = before.copy(watched = 12)
        assertTrue(trackerCompletionCandidate(before, saved, 12))
        assertTrue(trackerCompletionCandidate(before.copy(watched = 2), saved, 12))
        assertFalse(trackerCompletionCandidate(before, saved.copy(watched = 11), 12))
        assertFalse(trackerCompletionCandidate(before, saved, 11))
        assertFalse(trackerCompletionCandidate(before, saved.copy(id = 99), 12))
        assertFalse(trackerCompletionCandidate(before, saved.copy(total = 13), 12))
        assertFalse(trackerCompletionCandidate(before.copy(total = 0), saved.copy(total = 0), 12))
        assertFalse(trackerCompletionCandidate(before.copy(watched = 12), saved, 12))
        assertFalse(trackerCompletionCandidate(before.copy(watched = 13), saved, 12))
        assertFalse(trackerCompletionCandidate(before.copy(status = "completed"), saved, 12))
        assertFalse(trackerCompletionCandidate(before, saved.copy(status = "completed"), 12))
        assertFalse(trackerCompletionCandidate(before.copy(status = null), saved, 12))
        assertFalse(trackerCompletionCandidate(before, saved.copy(status = null), 12))
        for (status in listOf("watching", "on_hold", "dropped", "plan_to_watch")) {
            assertTrue(trackerCompletionCandidate(before.copy(status = status), saved.copy(status = status), 12))
        }
    }

    @Test fun promptWaitsForSuccessfulSaveAndDoesNotAppearForUnconfirmedProgress() {
        var reply: ((TrackedAnime) -> Unit)? = null
        var offered: TrackedAnime? = null
        saveEpisodesOfferingCompletion(before, 12, save = { entry, count, success ->
            assertEquals(before, entry); assertEquals(12, count); reply = success
        }, offer = { offered = it })
        assertNull("No prompt before the server confirms the write", offered)
        reply!!(before.copy(watched = 10))
        assertNull("A server count below the total must not prompt", offered)
        reply!!(before.copy(watched = 12))
        assertEquals(before.copy(watched = 12), offered)
    }

    @Test fun failedProgressWriteCannotOfferCompletion() {
        val api = MyAnimeListApi(OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(503).message("Unavailable").body("{}".toResponseBody()).build()
        }.build())
        var offered = false
        try {
            saveEpisodesOfferingCompletion(before, 12,
                save = { entry, count, success -> success(api.update("fixture", entry, count)) },
                offer = { offered = true })
            fail("Failed write must propagate to the existing request error handler")
        } catch (_: MyAnimeListApi.Failure) { }
        assertFalse(offered)
    }

    @Test fun decliningPreservesSavedProgressAndStatusWhileAcceptingSendsOnlyCompletedStatus() {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup().visible()
        val activity = controller.get()
        val anchor = FrameLayout(activity)
        activity.setContentView(anchor)
        val writes = mutableListOf<Map<String, String>>()
        val api = MyAnimeListApi(OkHttpClient.Builder().addInterceptor { chain ->
            val body = chain.request().body as FormBody
            val fields = (0 until body.size).associate { body.name(it) to body.value(it) }
            writes += fields
            val status = fields["status"] ?: "watching"
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").body("""{"status":"$status","num_episodes_watched":12}""".toResponseBody()).build()
        }.build())
        var confirmed = before
        fun saveAndOffer() = saveEpisodesOfferingCompletion(before, 12,
            save = { entry, count, success -> confirmed = api.update("fixture", entry, count); success(confirmed) },
            offer = { saved -> showTrackerCompletion(anchor, saved, { true }) {
                confirmed = api.update("fixture", saved, null, "completed")
            } })
        try {
            saveAndOffer()
            val dialog = ShadowDialog.getLatestDialog() as AlertDialog
            assertTrue((dialog.window!!.decorView as android.view.ViewGroup).descendants
                .filterIsInstance<android.widget.TextView>().any { it.text.contains(before.title) })
            assertTrue(dialog.findViewById<android.widget.TextView>(android.R.id.message)!!.text.contains("12/12"))
            assertEquals(listOf(mapOf("num_watched_episodes" to "12")), writes)
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(12, confirmed.watched); assertEquals("watching", confirmed.status)
            assertEquals(1, writes.size)
            saveAndOffer()
            (ShadowDialog.getLatestDialog() as AlertDialog).getButton(AlertDialog.BUTTON_POSITIVE).performClick()
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(mapOf("status" to "completed"), writes.last())
            assertEquals(12, confirmed.watched); assertEquals("completed", confirmed.status)
        } finally { controller.pause().stop().destroy() }
    }

    @Test fun cancellingOrStaleAccountOrProgressCannotMarkCompleted() {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup().visible()
        val anchor = FrameLayout(controller.get())
        controller.get().setContentView(anchor)
        var current = true
        var completions = 0
        try {
            showTrackerCompletion(anchor, before.copy(watched = 12), { current }) { completions++ }
            (ShadowDialog.getLatestDialog() as AlertDialog).cancel()
            assertEquals(0, completions)
            showTrackerCompletion(anchor, before.copy(watched = 12), { current }) { completions++ }
            val dialog = ShadowDialog.getLatestDialog() as AlertDialog
            current = false // Account disconnected/changed, entry removed, or progress changed.
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(0, completions)
            showTrackerCompletion(anchor, before.copy(watched = 12), { false }) { completions++ }
            assertSame(dialog, ShadowDialog.getLatestDialog())
        } finally { controller.pause().stop().destroy() }
    }
}
