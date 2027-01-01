package com.squirrelly.slimbrowser.ui

import android.content.Context
import android.view.View
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.ActivityTestRule
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.matcher.ViewMatchers.withText
import com.squirrelly.slimbrowser.App
import com.squirrelly.slimbrowser.R
import com.squirrelly.slimbrowser.network.ReleaseCheck
import com.squirrelly.slimbrowser.network.ReleaseUpdateClient
import com.squirrelly.slimbrowser.network.StartupUpdateChecks
import kotlinx.coroutines.*
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.atomic.AtomicInteger

@RunWith(AndroidJUnit4::class)
class StartupUpdateInstrumentedTest {
    @get:Rule val rule = ActivityTestRule(MainActivity::class.java, false, false)
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val release = ReleaseCheck.Available("99.0.0", 2_000_000_000, "https://github.com/release", "https://github.com/apk", "a".repeat(64))

    private fun withFixture(test: (MainActivity, StartupUpdateChecks, CompletableDeferred<ReleaseCheck>, AtomicInteger) -> Unit) {
        val context = instrumentation.targetContext
        val app = context.applicationContext as App
        val prefs = context.getSharedPreferences("startup-notice-fixture", Context.MODE_PRIVATE).also { it.edit().clear().commit() }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val finish = CompletableDeferred<ReleaseCheck>()
        val requests = AtomicInteger()
        val checks = StartupUpdateChecks(prefs, scope) { requests.incrementAndGet(); finish.await() }
        val client = ReleaseUpdateClient(OkHttpClient.Builder().addInterceptor { chain ->
            val body = if (chain.request().url.host == "api.github.com")
                """{"tag_name":"v99.0.0","assets":[{"name":"Slim-Duo-Browser-v99.0.0.apk"},{"name":"Slim-Duo-Browser-v99.0.0.json"}]}"""
            else """{"tag":"v99.0.0","version":"99.0.0","versionCode":2000000000,"applicationId":"${context.packageName}","apk":"Slim-Duo-Browser-v99.0.0.apk","sha256":"${"a".repeat(64)}"}"""
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("Controlled fixture")
                .body(body.toResponseBody()).build()
        }.build())
        // Replace only this test's application service delegates; never change production preferences.
        val coordinatorField = App::class.java.getDeclaredField("startupUpdates\$delegate").apply { isAccessible = true }
        val clientField = App::class.java.getDeclaredField("releaseUpdateClient\$delegate").apply { isAccessible = true }
        val originalCoordinator = coordinatorField.get(app)
        val originalClient = clientField.get(app)
        instrumentation.runOnMainSync {
            coordinatorField.set(app, lazyOf(checks)); clientField.set(app, lazyOf(client))
        }
        try {
            test(rule.launchActivity(null), checks, finish, requests)
        } finally {
            rule.finishActivity()
            instrumentation.runOnMainSync {
                coordinatorField.set(app, originalCoordinator); clientField.set(app, originalClient)
            }
            scope.cancel(); prefs.edit().clear().commit()
        }
    }

    private fun ready(activity: MainActivity) = instrumentation.runOnMainSync {
        MainActivity::class.java.getDeclaredMethod("logFirstNavigation").apply { isAccessible = true }.invoke(activity)
    }

    @Test fun pendingRequestDoesNotBlockUiAndNativeLaterTapDismisses() = withFixture { activity, checks, finish, requests ->
        val pending = checks.onStartup(false)!!
        ready(activity)
        instrumentation.runOnMainSync { assertTrue(activity.findViewById<View>(R.id.btnPanelSettings).isEnabled) }
        assertFalse(pending.isCompleted)
        runBlocking { finish.complete(release); pending.join() }
        ready(activity)
        onView(withText(R.string.update_startup_later)).perform(waitForViewLayout(fullyVisible = true), click())
        instrumentation.waitForIdleSync()
        assertNull(checks.available.value)
        assertEquals(1, requests.get())
    }

    @Test fun nativeNoticeTextTapOpensSharedSettingsUpdaterWithoutDownloading() = withFixture { activity, checks, finish, _ ->
        val directory = java.io.File(activity.cacheDir, "updates")
        val before = directory.list()?.toSet().orEmpty()
        val pending = checks.onStartup(false)!!
        runBlocking { finish.complete(release); pending.join() }
        ready(activity)
        onView(withText(activity.getString(R.string.update_startup_notice, release.version))).perform(waitForViewLayout(fullyVisible = true), click())
        instrumentation.waitForIdleSync()
        instrumentation.runOnMainSync {
            val sheet = MainActivity::class.java.getDeclaredField("moduleSheet").apply { isAccessible = true }
                .get(activity) as com.google.android.material.bottomsheet.BottomSheetDialog
            assertTrue(sheet.isShowing)
            assertTrue(sheet.findViewById<View>(R.id.update_startup_toggle)!!.isShown)
        }
        assertNull(checks.available.value)
        assertEquals(before, directory.list()?.toSet().orEmpty())
    }
}
