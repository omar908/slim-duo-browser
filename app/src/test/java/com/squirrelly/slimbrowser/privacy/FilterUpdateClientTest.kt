package com.squirrelly.slimbrowser.privacy

import android.app.Application
import android.content.*
import android.os.*
import android.widget.Button
import androidx.test.core.app.ApplicationProvider
import com.squirrelly.slimbrowser.R
import com.squirrelly.slimbrowser.network.*
import com.squirrelly.slimbrowser.ui.IncognitoSettingsActivity
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], shadows = [com.squirrelly.slimbrowser.testutil.PosixAtomicFileShadow::class])
class FilterUpdateClientTest {
    private val app get() = ApplicationProvider.getApplicationContext<Application>()
    private val commands = mutableListOf<Int>()
    private val id = "https://writer.example/hosts"
    private lateinit var backend: Messenger
    @Before fun setup() {
        NetworkManager.cancelUpdate()
        NetworkManager::class.java.getDeclaredField("updateJob").apply { isAccessible = true }.set(NetworkManager, null)
        (NetworkManager::class.java.getDeclaredField("updateListeners").apply { isAccessible = true }.get(NetworkManager) as MutableSet<*>).clear()
        NetworkManager::class.java.getDeclaredField("repository").apply { isAccessible = true }.set(NetworkManager, null)
        DiskFilterSourceCache(java.io.File(app.filesDir, "filter_sources_v2")).apply {
            writeState(FilterCacheState())
            write(CachedFilterSource(id, FilterListFormat.HOSTS, "cdn.example", 123))
        }
        backend = Messenger(Handler(Looper.getMainLooper()) { request ->
            commands.add(request.what)
            if (request.what in listOf(FilterUpdateService.STATE, FilterUpdateService.UPDATE)) {
                request.replyTo.send(Message.obtain(null, if (request.what == FilterUpdateService.STATE)
                    FilterUpdateService.STATE else FilterUpdateService.FINISHED).apply {
                    data = Bundle().apply {
                        putBoolean("updating", false); putBoolean("success", true)
                        putStringArrayList("sources", arrayListOf(id))
                    }
                })
            }
            true
        })
        Shadows.shadowOf(app).setComponentNameAndServiceForBindService(
            ComponentName(app, FilterUpdateService::class.java), backend.binder)
    }
    private fun idle() = Shadows.shadowOf(Looper.getMainLooper()).idle()

    @Test fun clientBindsReloadsWriterSelectionAndDetachesOnClose() {
        val completions = mutableListOf<Boolean>()
        val client = FilterUpdateClient(app, {}, {}, { completions.add(it) }, privateReader = true)
        client.connect(); idle()
        assertTrue(client.connected)
        assertTrue(commands.contains(FilterUpdateService.STATE))
        client.update(); idle()
        com.squirrelly.slimbrowser.testutil.awaitMainCondition { completions.isNotEmpty() }
        assertEquals(listOf(true), completions)
        assertFalse(client.updating)
        assertTrue(NetworkManager.evaluate(FilterRequest("https://cdn.example/a", "https://page.example", FilterResourceType.SCRIPT)).blocked)
        client.close(); idle()
        assertFalse(client.connected)
        assertEquals(FilterUpdateService.DETACH, commands.last())
        client.close() // idempotent lifecycle cleanup
    }
    @Test fun incognitoForceUpdateIsEnabledAndUsesIpcWhileSourceMutationsRemainDisabled() {
        val controller = Robolectric.buildActivity(IncognitoSettingsActivity::class.java).setup()
        try {
            idle()
            val activity = controller.get()
            com.squirrelly.slimbrowser.testutil.awaitMainCondition {
                activity.findViewById<Button>(R.id.btnUpdateBlocklist).isEnabled
            }
            assertTrue(activity.findViewById<Button>(R.id.btnUpdateBlocklist).isEnabled)
            assertFalse(activity.findViewById<Button>(R.id.btnClearBlocklist).isEnabled)
            activity.findViewById<Button>(R.id.btnUpdateBlocklist).performClick(); idle()
            assertTrue(commands.contains(FilterUpdateService.UPDATE))
            assertTrue(NetworkManager.getSourceReports(activity).containsKey(id))
        } finally { controller.pause().stop().destroy(); idle() }
    }
    @Test fun closedClientIgnoresDelayedWriterReplies() {
        var closed = false
        val client = FilterUpdateClient(app, { if (closed) fail("Late connection callback") },
            { if (closed) fail("Late progress callback") }, { fail("Closed caller must not receive completion") })
        client.connect(); idle()
        client.update(); client.close(); closed = true; idle()
        (FilterUpdateClient::class.java.getDeclaredField("connection").apply { isAccessible = true }.get(client) as ServiceConnection)
            .onServiceDisconnected(ComponentName(app, FilterUpdateService::class.java))
        assertFalse(client.connected)
    }
}
