package com.squirrelly.slimbrowser.ui

import android.webkit.WebView
import com.squirrelly.slimbrowser.R
import com.squirrelly.slimbrowser.privacy.BrowserPageContext
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class NavigationPolicyRaceTest {
    @Test fun lateOldCompletionCannotReplacePreparedDestinationAndCommitReleasesTheGuard() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup().visible()
        try {
            val activity = controller.get()
            val web = activity.findViewById<WebView>(R.id.webView)
            val prepare = MainActivity::class.java.getDeclaredMethod("preparePageContext", String::class.java, Boolean::class.javaPrimitiveType).apply { isAccessible = true }
            val commit = MainActivity::class.java.getDeclaredMethod("synchronizeCommittedPageContext", WebView::class.java, String::class.java).apply { isAccessible = true }
            val context = MainActivity::class.java.getDeclaredField("requestPage").apply { isAccessible = true }
            val previous = "https://blocked.example.test/page"
            val destination = "https://allowed.example.test/page"
            web.loadUrl(previous)
            prepare.invoke(activity, destination, true)
            commit.invoke(activity, web, previous)
            assertEquals(destination, (context.get(activity) as BrowserPageContext).url)
            web.loadUrl(destination)
            commit.invoke(activity, web, destination)
            assertEquals(destination, (context.get(activity) as BrowserPageContext).url)
            // A later same-origin History API URL must still synchronize normally.
            val pushed = "https://allowed.example.test/next"
            web.loadUrl(pushed)
            commit.invoke(activity, web, pushed)
            assertEquals(pushed, (context.get(activity) as BrowserPageContext).url)
        } finally { controller.pause().stop().destroy() }
    }
}
