package com.squirrelly.slimbrowser.privacy

import android.content.*
import android.os.*
import androidx.test.core.app.ApplicationProvider
import com.squirrelly.slimbrowser.network.*
import kotlinx.coroutines.Job
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], shadows = [com.squirrelly.slimbrowser.testutil.PosixAtomicFileShadow::class])
class FilterUpdateServiceTest {
    private val context get() = ApplicationProvider.getApplicationContext<Context>()
    private val jobField = NetworkManager::class.java.getDeclaredField("updateJob").apply { isAccessible = true }
    private val listenerField = NetworkManager::class.java.getDeclaredField("updateListeners").apply { isAccessible = true }
    private lateinit var controller: org.robolectric.android.controller.ServiceController<FilterUpdateService>
    private lateinit var remote: Messenger
    private val job = Job()

    @Before fun setup() {
        NetworkManager.cancelUpdate()
        (listenerField.get(NetworkManager) as MutableSet<*>).clear()
        NetworkManager::class.java.getDeclaredField("repository").apply { isAccessible = true }.set(NetworkManager, null)
        jobField.set(NetworkManager, job) // A running writer: joining must never launch another download.
        NetworkManager::class.java.getDeclaredMethod("monitorUpdateCompletion", Job::class.java)
            .apply { isAccessible = true }.invoke(NetworkManager, job)
        controller = Robolectric.buildService(FilterUpdateService::class.java).create()
        remote = Messenger(controller.get().onBind(Intent()))
    }
    @After fun cleanup() {
        controller.destroy(); job.cancel(); jobField.set(NetworkManager, null)
        (listenerField.get(NetworkManager) as MutableSet<*>).clear()
    }
    private fun client(messages: MutableList<Message>) = Messenger(Handler(Looper.getMainLooper()) {
        messages.add(Message.obtain(it)); true
    })
    private fun send(client: Messenger, what: Int) {
        remote.send(Message.obtain(null, what).apply { replyTo = client })
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }
    private fun finish() {
        NetworkManager::class.java.getDeclaredMethod("finishUpdate", Boolean::class.javaPrimitiveType, Int::class.javaPrimitiveType)
            .apply { isAccessible = true }.invoke(NetworkManager, true, 0)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }
    @Test fun regularAndPrivateCallersJoinOneWriterAndBothReceiveCompletion() {
        val first = mutableListOf<Message>(); val second = mutableListOf<Message>()
        send(client(first), FilterUpdateService.UPDATE)
        send(client(second), FilterUpdateService.UPDATE)
        assertSame(job, jobField.get(NetworkManager))
        assertEquals(2, (listenerField.get(NetworkManager) as Set<*>).size)
        finish()
        assertEquals(FilterUpdateService.FINISHED, first.last().what)
        assertEquals(FilterUpdateService.FINISHED, second.last().what)
        assertFalse(second.last().data.getBoolean("updating"))
        assertTrue(second.last().data.getStringArrayList("sources")!!.isNotEmpty())
    }
    @Test fun statusSubscriberSeesExistingJobFinishAndDetachRemovesCallbacks() {
        val first = mutableListOf<Message>(); val second = mutableListOf<Message>()
        val a = client(first); val b = client(second)
        send(a, FilterUpdateService.STATE); send(b, FilterUpdateService.STATE)
        assertTrue(first.last().data.getBoolean("updating"))
        send(a, FilterUpdateService.DETACH)
        finish()
        assertEquals(FilterUpdateService.STATE, first.last().what)
        assertEquals(FilterUpdateService.FINISHED, second.last().what)
    }
    @Test fun cancelReachesWriterAndManifestDoesNotExportService() {
        send(client(mutableListOf()), FilterUpdateService.CANCEL)
        assertTrue(job.isCancelled)
        assertFalse("Cancellation without entering a download body must release the writer", NetworkManager.isUpdating())
        val info = context.packageManager.getServiceInfo(ComponentName(context, FilterUpdateService::class.java), 0)
        assertFalse(info.exported)
        assertEquals(context.packageName, info.processName)
    }
    @Test fun readerReloadsWriterSelectionWithoutChangingSharedPreferencesOrPolicy() {
        jobField.set(NetworkManager, null) // Model the completed writer response, not an in-flight job.
        val id = "https://fixture.example/list"
        DiskFilterSourceCache(java.io.File(context.filesDir, "filter_sources_v2")).apply {
            writeState(FilterCacheState())
            write(CachedFilterSource(id, FilterListFormat.HOSTS, "cdn.example", 100))
        }
        val prefs = context.getSharedPreferences("filter_source_settings", Context.MODE_PRIVATE)
        val original = prefs.all.toMap()
        NetworkManager.reloadCoordinatedSources(context, listOf(id))
        assertTrue(NetworkManager.evaluate(FilterRequest("https://cdn.example/a.js", "https://page.example", FilterResourceType.SCRIPT)).blocked)
        assertEquals(original, prefs.all)
    }
}
