package com.squirrelly.slimbrowser.ui

import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.appcompat.app.AlertDialog
import androidx.core.view.descendants
import com.squirrelly.slimbrowser.ui.bottomscreen.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class TrackerRedditDialogTest {
    @Test fun discussionRequiresConfirmationAllowsCorrectionAndDismissesWithItsHost() {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup().visible()
        try {
            val activity = controller.get()
            val anchor = FrameLayout(activity)
            activity.setContentView(anchor)
            val show = TrackedAnime(42, "Example", 12, 3, "watching", 2026)
            var opened: String? = null
            showTrackerReddit(anchor, show, 4) { opened = it }
            val dialog = ShadowDialog.getLatestDialog() as AlertDialog
            val editor = (dialog.window!!.decorView as android.view.ViewGroup).descendants
                .filterIsInstance<TrackerInlineEditText>().single()
            assertEquals("4", editor.text.toString())
            assertNull(opened)
            editor.setText("13")
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
            assertTrue(dialog.isShowing)
            assertNotNull(editor.error)
            assertNull(opened)
            editor.setText("5")
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
            assertFalse(dialog.isShowing)
            assertEquals("Example episode 5 discussion", opened!!.toHttpUrl().queryParameter("q"))
            showTrackerReddit(anchor, show, null) { fail("Detaching must not open Reddit") }
            val detached = ShadowDialog.getLatestDialog()
            activity.setContentView(FrameLayout(activity))
            assertFalse(detached.isShowing)
        } finally { controller.pause().stop().destroy() }
    }
}
