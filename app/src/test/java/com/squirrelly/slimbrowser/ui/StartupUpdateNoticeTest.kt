package com.squirrelly.slimbrowser.ui

import android.os.Looper
import android.view.View
import android.widget.Button
import androidx.test.core.app.ApplicationProvider
import com.google.android.material.snackbar.Snackbar
import com.squirrelly.slimbrowser.App
import com.squirrelly.slimbrowser.R
import com.squirrelly.slimbrowser.network.ReleaseCheck
import com.squirrelly.slimbrowser.network.StartupUpdateChecks
import com.squirrelly.slimbrowser.unavailableReleaseClient
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

class StartupNoticeTestApplication : App() {
    val testScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val entered = CompletableDeferred<Unit>()
    internal val finish = CompletableDeferred<ReleaseCheck>()
    var requests = 0
    internal override val releaseUpdateClient by lazy { unavailableReleaseClient() }
    override val startupUpdates by lazy {
        StartupUpdateChecks(StartupUpdateChecks.preferences(this), testScope) {
            requests++; entered.complete(Unit); finish.await()
        }
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = StartupNoticeTestApplication::class)
class StartupUpdateNoticeTest {
    private val app get() = ApplicationProvider.getApplicationContext<StartupNoticeTestApplication>()
    private val release = ReleaseCheck.Available("0.1.4", 6, "https://github.com/release", "https://github.com/apk", "a".repeat(64))
    private fun ready(activity: MainActivity) {
        MainActivity::class.java.getDeclaredMethod("logFirstNavigation").apply { isAccessible = true }.invoke(activity)
        shadowOf(Looper.getMainLooper()).idle()
    }
    private fun notice(activity: MainActivity) = MainActivity::class.java.getDeclaredField("startupUpdateNotice")
        .apply { isAccessible = true }.get(activity) as? Snackbar

    @Test fun browserRemainsUsableDuringCheckAndLaterDismissesWithoutChangingNavigation() = runBlocking {
        StartupUpdateChecks.preferences(app).edit().clear().commit()
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup().visible()
        try {
            val activity = controller.get()
            withTimeout(3000) { app.entered.await() }
            val job = app.startupUpdates.onStartup(false)!!
            assertFalse(job.isCompleted)
            assertNotNull(activity.findViewById<View>(R.id.webView))
            ready(activity)
            assertNull(notice(activity))
            app.finish.complete(release); job.join()
            ready(activity)
            val shown = notice(activity)!!
            assertEquals(1, app.requests)
            shown.view.findViewById<Button>(com.google.android.material.R.id.snackbar_action).performClick()
            shadowOf(Looper.getMainLooper()).idle()
            assertNull(app.startupUpdates.available.value)
            assertNull(notice(activity))
            assertEquals(1, app.requests)
        } finally { controller.pause().stop().destroy(); app.testScope.cancel() }
    }

    @Test fun reviewOpensTheExistingSettingsUpdaterAndTheNoticeSurvivesHostRecreation() = runBlocking {
        StartupUpdateChecks.preferences(app).edit().clear().commit()
        var controller = Robolectric.buildActivity(MainActivity::class.java).setup().visible()
        try {
            withTimeout(3000) { app.entered.await() }
            val job = app.startupUpdates.onStartup(false)!!
            app.finish.complete(release); job.join(); ready(controller.get())
            assertNotNull(notice(controller.get()))
            controller.pause().stop().destroy()
            controller = Robolectric.buildActivity(MainActivity::class.java).setup().visible()
            ready(controller.get())
            assertEquals(1, app.requests)
            notice(controller.get())!!.view.performClick()
            shadowOf(Looper.getMainLooper()).idle()
            val sheet = MainActivity::class.java.getDeclaredField("moduleSheet").apply { isAccessible = true }
                .get(controller.get()) as com.google.android.material.bottomsheet.BottomSheetDialog
            assertTrue(sheet.isShowing)
            assertTrue(sheet.findViewById<View>(R.id.update_startup_toggle)!!.isShown)
            assertNull(app.startupUpdates.available.value)
        } finally { controller.pause().stop().destroy(); app.testScope.cancel() }
    }

    @Test fun privateActivityDoesNotStartACheckOrShowAnUpdateNotice() {
        StartupUpdateChecks.preferences(app).edit().clear().commit()
        val controller = Robolectric.buildActivity(IncognitoActivity::class.java).setup().visible()
        try {
            ready(controller.get())
            assertFalse(app.entered.isCompleted)
            assertEquals(0, app.requests)
            assertFalse(StartupUpdateChecks.preferences(app).contains(StartupUpdateChecks.LAST_ATTEMPT))
            assertNull(notice(controller.get()))
        } finally { controller.pause().stop().destroy(); app.testScope.cancel() }
    }
}
