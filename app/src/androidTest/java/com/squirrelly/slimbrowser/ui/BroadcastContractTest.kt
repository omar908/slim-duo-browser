package com.squirrelly.slimbrowser.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Instrumented integration tests for the Broadcast Contract in [MainActivity].
 *
 * Requires a connected device or emulator.
 * Run with: ./gradlew connectedDebugAndroidTest
 *
 * Each test registers a [BroadcastReceiver] before triggering a page load,
 * then asserts the correct broadcast is received with the expected extras
 * within a 10-second timeout.
 */
@RunWith(AndroidJUnit4::class)
class BroadcastContractTest {

    @get:Rule
    val activityRule = ActivityScenarioRule(MainActivity::class.java)

    private val context: Context
        get() = InstrumentationRegistry.getInstrumentation().targetContext

    private var receiver: BroadcastReceiver? = null

    @Before
    fun setUp() {
        // Nothing special needed before each test
    }

    @After
    fun tearDown() {
        receiver?.let {
            try { context.unregisterReceiver(it) } catch (_: Exception) {}
        }
        receiver = null
    }

    // -------------------------------------------------------------------------
    // PAGE_LOADING broadcast
    // -------------------------------------------------------------------------

    @Test
    fun page_loading_broadcast_is_received_with_url_extra() {
        val latch = CountDownLatch(1)
        var receivedUrl: String? = null

        receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) {
                receivedUrl = intent.getStringExtra(MainActivity.EXTRA_URL)
                latch.countDown()
            }
        }
        context.registerReceiver(
            receiver,
            IntentFilter(MainActivity.ACTION_PAGE_LOADING)
        )

        // Trigger a navigation inside the activity
        activityRule.scenario.onActivity { activity ->
            activity.runOnUiThread {
                // Load a local/reachable URL so we get a real page start
                activity.findViewById<android.webkit.WebView>(com.squirrelly.slimbrowser.R.id.webView)
                    .loadUrl("https://example.com")
            }
        }

        val received = latch.await(10, TimeUnit.SECONDS)
        assertTrue("PAGE_LOADING broadcast should be received within 10s", received)
        assertNotNull("url extra should not be null", receivedUrl)
        assertTrue("url extra should contain 'example.com'", receivedUrl!!.contains("example.com"))
    }

    // -------------------------------------------------------------------------
    // PAGE_FINISHED broadcast
    // -------------------------------------------------------------------------

    @Test
    fun page_finished_broadcast_carries_url_title_and_timestamp() {
        val latch = CountDownLatch(1)
        var receivedUrl: String? = null
        var receivedTitle: String? = null
        var receivedTimestamp = 0L

        receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) {
                receivedUrl = intent.getStringExtra(MainActivity.EXTRA_URL)
                receivedTitle = intent.getStringExtra(MainActivity.EXTRA_TITLE)
                receivedTimestamp = intent.getLongExtra(MainActivity.EXTRA_TIMESTAMP, -1L)
                latch.countDown()
            }
        }
        context.registerReceiver(
            receiver,
            IntentFilter(MainActivity.ACTION_PAGE_FINISHED)
        )

        activityRule.scenario.onActivity { activity ->
            activity.runOnUiThread {
                activity.findViewById<android.webkit.WebView>(com.squirrelly.slimbrowser.R.id.webView)
                    .loadUrl("https://example.com")
            }
        }

        val received = latch.await(15, TimeUnit.SECONDS)
        assertTrue("PAGE_FINISHED broadcast should be received within 15s", received)
        assertNotNull("url extra should not be null", receivedUrl)
        assertTrue("url should be non-empty", receivedUrl!!.isNotEmpty())
        // Title may be empty for some pages but the extra should exist
        assertNotNull("title extra should not be null", receivedTitle)
        assertTrue("timestamp should be a positive epoch ms value", receivedTimestamp > 0)
    }

    // -------------------------------------------------------------------------
    // PAGE_FAILED broadcast (network error)
    // -------------------------------------------------------------------------

    @Test
    fun page_failed_broadcast_is_received_for_unreachable_url() {
        val latch = CountDownLatch(1)
        var receivedUrl: String? = null

        receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) {
                receivedUrl = intent.getStringExtra(MainActivity.EXTRA_URL)
                latch.countDown()
            }
        }
        context.registerReceiver(
            receiver,
            IntentFilter(MainActivity.ACTION_PAGE_FAILED)
        )

        activityRule.scenario.onActivity { activity ->
            activity.runOnUiThread {
                // This IP is non-routable, guaranteed to fail
                activity.findViewById<android.webkit.WebView>(com.squirrelly.slimbrowser.R.id.webView)
                    .loadUrl("https://192.0.2.1/unreachable-test-url")
            }
        }

        val received = latch.await(15, TimeUnit.SECONDS)
        assertTrue("PAGE_FAILED broadcast should be received within 15s", received)
        assertNotNull("url extra should not be null on failure", receivedUrl)
    }
}
