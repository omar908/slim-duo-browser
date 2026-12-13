package com.squirrelly.slimbrowser.ui

import android.content.ClipboardManager
import android.content.ClipDescription
import android.content.Context
import android.view.View
import android.webkit.WebView
import android.widget.EditText
import androidx.test.core.app.ApplicationProvider
import com.squirrelly.slimbrowser.R
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class BrowserClipboardTest {
    @Test fun urlButtonCopiesTheLoadedPageRatherThanUnsubmittedInputWithoutMovingFocus() {
        val context=ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences("slimbrowser_prefs",0).edit().putBoolean("auto_update_blocklist",false).commit()
        val controller=Robolectric.buildActivity(MainActivity::class.java).setup().visible()
        try {
            val activity=controller.get()
            val web=activity.findViewById<WebView>(R.id.webView)
            val input=activity.findViewById<EditText>(R.id.etUrlBar)
            web.loadUrl("https://example.test/current?episode=3#video")
            input.setText("unsubmitted search")
            val focus=activity.currentFocus
            activity.findViewById<View>(R.id.btnCopyUrl).performClick()
            val clip=activity.getSystemService(ClipboardManager::class.java).primaryClip!!
            assertEquals(web.url,clip.getItemAt(0).text.toString())
            assertEquals("unsubmitted search",input.text.toString())
            assertSame(focus,activity.currentFocus)
            assertFalse(clip.description.extras?.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE)==true)
            web.loadUrl("about:blank")
            activity.findViewById<View>(R.id.btnCopyUrl).performClick()
            assertEquals("https://example.test/current?episode=3#video",activity.getSystemService(ClipboardManager::class.java).primaryClip!!.getItemAt(0).text.toString())
        } finally {controller.pause().stop().destroy()}
    }
    @Test fun privateClipboardUsesTheSameSensitiveMetadataAsLinkActions() {
        val context=ApplicationProvider.getApplicationContext<Context>()
        copyBrowserText(context,"Link","https://example.test/private",true)
        val clipboard=context.getSystemService(ClipboardManager::class.java)
        assertTrue(clipboard.primaryClip!!.description.extras!!.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE))
        copyBrowserText(context,"Link","https://example.test/public",false)
        assertFalse(clipboard.primaryClip!!.description.extras?.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE)==true)
    }
}
