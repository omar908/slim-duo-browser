package com.squirrelly.slimbrowser.ui

import android.content.Context
import android.os.Bundle
import android.webkit.WebView
import androidx.test.core.app.ApplicationProvider
import com.squirrelly.slimbrowser.R
import com.squirrelly.slimbrowser.data.TabManager
import com.squirrelly.slimbrowser.testutil.awaitMainCondition
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class MainActivitySessionRestoreTest {
    private val context get() = ApplicationProvider.getApplicationContext<Context>()
    @Before fun reset() {
        context.getSharedPreferences("slimbrowser_prefs", 0).edit().putBoolean("auto_update_blocklist", false).commit()
        context.getSharedPreferences("slimbrowser_tabs", 0).edit().clear().commit()
        TabManager.setStorageSuffix("")
        emptyMemory()
    }
    private fun emptyMemory() {
        (TabManager::class.java.getDeclaredField("tabs").apply { isAccessible = true }.get(TabManager) as MutableList<*>).clear()
    }
    @Test fun coldLauncherStartRestoresExistingJsonAndSelectedPage() {
        // Existing released versions wrote this list-shaped JSON. Keep it readable.
        context.getSharedPreferences("slimbrowser_tabs", 0).edit()
            .putString("open_tabs", """[{"id":"first","title":"First","url":"https://first.example/watch"},{"id":"second","title":"Second","url":"https://second.example/watch"}]""")
            .putInt("current_tab_index", 1).commit()
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val web = controller.get().findViewById<WebView>(R.id.webView)
            awaitMainCondition { web.url == "https://second.example/watch" }
            assertEquals(2, TabManager.getTabs().size)
            assertEquals("second", TabManager.getCurrentTab()!!.id)
            assertEquals("Second", TabManager.getCurrentTab()!!.title)
        } finally { controller.pause().stop().destroy() }
    }
    @Test fun processDeathWithSavedBundleRestoresSelectedRegularTab() {
        TabManager.addTab("https://first.example/watch", "First")
        TabManager.addTab("https://second.example/watch", "Second")
        TabManager.switchTo(0)
        TabManager.saveState(context)
        emptyMemory() // A new process has no singleton tabs even when Android supplies a Bundle.
        val controller = Robolectric.buildActivity(MainActivity::class.java).create(Bundle()).start().resume().visible()
        try {
            val web = controller.get().findViewById<WebView>(R.id.webView)
            awaitMainCondition { web.url == "https://first.example/watch" }
            assertEquals(2, TabManager.getTabs().size)
            assertEquals(0, TabManager.currentTabIndex)
        } finally { controller.pause().stop().destroy() }
    }
    @Test fun teardownCallbacksCannotReplaceTheSavedPageWithBlank() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        val web = activity.findViewById<WebView>(R.id.webView)
        val client = web.webViewClient
        MainActivity::class.java.getDeclaredMethod("loadBrowserUrl", String::class.java).apply { isAccessible = true }
            .invoke(activity, "https://publisher.example/watch")
        awaitMainCondition { web.url == "https://publisher.example/watch" }
        controller.pause().stop().destroy()
        client.doUpdateVisitedHistory(web, "about:blank", false)
        emptyMemory()
        TabManager.restoreState(context)
        assertEquals("https://publisher.example/watch", TabManager.getCurrentTab()!!.url)
    }

    @Test fun linkActionsKeepBackgroundTabUnloadedAndOpenForegroundTab() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup().visible()
        val activity = controller.get()
        val web = activity.findViewById<WebView>(R.id.webView)
        fun selectAction(index: Int) {
            val dialog = org.robolectric.shadows.ShadowDialog.getLatestDialog() as androidx.appcompat.app.AlertDialog
            dialog.listView.performItemClick(null, index, index.toLong())
        }
        try {
            awaitMainCondition { web.url == "https://www.google.com" }
            val original = TabManager.getCurrentTab()!!.id
            activity.showLinkActions("https://example.com/background")
            selectAction(1)
            assertEquals(original, TabManager.getCurrentTab()!!.id)
            assertEquals("https://www.google.com", web.url)
            assertEquals("https://example.com/background", TabManager.getTabs().last().url)
            assertEquals(2, activity.getSharedPreferences("slimbrowser_tabs", 0)
                .getString("open_tabs", null)?.let { com.google.gson.JsonParser.parseString(it).asJsonArray.size() })

            val foreground = "https://example.com/foreground?q=a%2Fb#section"
            activity.showLinkActions(foreground)
            selectAction(2)
            val clipboard = activity.getSystemService(android.content.ClipboardManager::class.java)
            assertEquals(foreground, clipboard?.primaryClip?.getItemAt(0)?.text)
            assertEquals(2, TabManager.getTabs().size)
            assertEquals(original, TabManager.getCurrentTab()!!.id)
            val literalText = "Watch episode 2 & extras"
            activity.showLinkActions(foreground, " \n  $literalText\t ")
            selectAction(3)
            assertEquals(literalText, clipboard?.primaryClip?.getItemAt(0)?.text)
            assertEquals(original, TabManager.getCurrentTab()!!.id)
            activity.showLinkActions(foreground)
            selectAction(3)
            val privateIntent = org.robolectric.Shadows.shadowOf(activity).nextStartedActivity
            assertEquals(IncognitoActivity::class.java.name, privateIntent.component?.className)
            assertEquals(IncognitoActivity.ACTION_OPEN_PRIVATE_TAB, privateIntent.action)
            assertEquals(foreground, privateIntent.dataString)
            assertNull(privateIntent.extras)
            assertEquals(original, TabManager.getCurrentTab()!!.id)
            activity.showLinkActions(foreground)
            selectAction(0)
            awaitMainCondition { web.url == foreground }
            assertEquals(foreground, TabManager.getCurrentTab()!!.url)
        } finally { controller.pause().stop().destroy() }
    }

    @Test fun privateLinkSelectsANewTabOnColdAndWarmLaunch() {
        fun handoff(url: String) = android.content.Intent(context, IncognitoActivity::class.java).apply {
            action = IncognitoActivity.ACTION_OPEN_PRIVATE_TAB
            data = android.net.Uri.parse(url)
        }
        val first = "https://example.com/private-first"
        val second = "https://example.com/private-second"
        val controller = Robolectric.buildActivity(IncognitoActivity::class.java, handoff(first)).setup()
        try {
            val web = controller.get().findViewById<WebView>(R.id.webView)
            awaitMainCondition { web.url == first }
            val firstTab = TabManager.getCurrentTab()!!.id
            val count = TabManager.getTabs().size
            controller.newIntent(handoff(second))
            awaitMainCondition { web.url == second }
            assertEquals(count + 1, TabManager.getTabs().size)
            assertEquals(second, TabManager.getCurrentTab()!!.url)
            assertEquals(first, TabManager.getTabs().single { it.id == firstTab }.url)
            assertFalse(context.getSharedPreferences("slimbrowser_tabsincognito", 0).contains("open_tabs"))
        } finally {
            controller.pause().stop().destroy()
            TabManager.setStorageSuffix("")
        }
    }
}
