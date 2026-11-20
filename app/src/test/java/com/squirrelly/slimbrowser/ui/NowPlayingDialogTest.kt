package com.squirrelly.slimbrowser.ui

import android.os.Handler
import android.os.Looper
import android.view.View
import androidx.activity.ComponentActivity
import androidx.core.view.descendants
import com.squirrelly.slimbrowser.ui.bottomscreen.NowPlayingDialog
import com.squirrelly.slimbrowser.ui.bottomscreen.NowPlayingPage
import com.squirrelly.slimbrowser.ui.bottomscreen.NowPlayingSuggestion
import com.squirrelly.slimbrowser.ui.bottomscreen.TrackerInlineEditText
import com.squirrelly.slimbrowser.ui.bottomscreen.moduleComposeView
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
class NowPlayingDialogTest {
    @Test fun detectedMetadataOpensAnEditableTitleAndRequiresSearchConfirmation() {
        exerciseDialog(asynchronous = false)
    }

    @Test fun asynchronousPageResponseOpensTheDialogAndPreservesTheEpisodeHint() {
        exerciseDialog(asynchronous = true)
    }

    private fun exerciseDialog(asynchronous: Boolean) {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup().visible()
        try {
            var submitted: NowPlayingSuggestion? = null
            val activity = controller.get()
            val view = moduleComposeView(activity, "now-playing", activity, activity) {
                NowPlayingDialog(
                    inspect = { callback ->
                        val reply = {
                            callback(NowPlayingPage("https://anikototv.to/watch", "Watch Example Episode 7",
                                headings = listOf("Example"), playing = true))
                        }
                        if (asynchronous) Handler(Looper.getMainLooper()).post { reply() } else reply()
                    },
                    onDismiss = {},
                    search = { submitted = it })
            }
            activity.setContentView(view)
            view.measure(View.MeasureSpec.makeMeasureSpec(1024, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(768, View.MeasureSpec.EXACTLY))
            view.layout(0, 0, 1024, 768)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
            val dialog = ShadowDialog.getLatestDialog() as androidx.appcompat.app.AlertDialog
            assertTrue(dialog.isShowing)
            assertNull(submitted)
            val editor = (dialog.window!!.decorView as android.view.ViewGroup).descendants.filterIsInstance<TrackerInlineEditText>().single()
            assertEquals("Example", editor.text.toString())
            editor.setText("Corrected title")
            dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).performClick()
            assertEquals(NowPlayingSuggestion("Corrected title", 7), submitted)
        } finally {
            controller.pause().stop().destroy()
        }
    }
}
