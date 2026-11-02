package com.squirrelly.slimbrowser.ui

import android.app.Activity
import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.MutableLiveData
import com.squirrelly.slimbrowser.R
import com.squirrelly.slimbrowser.ui.bottomscreen.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import org.robolectric.shadows.ShadowDisplayManager

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
@LooperMode(LooperMode.Mode.PAUSED)
class BottomScreenPresentationTest {
    private class Owner : LifecycleOwner {
        val registry = LifecycleRegistry(this)
        override val lifecycle: Lifecycle get() = registry
    }

    @Test
    fun deferredShow_isCancelledOnDismiss_andMountedObserversAreReleased() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val displayId = ShadowDisplayManager.addDisplay("w800dp-h600dp")
        val activity = controller.get()
        val display = activity.getSystemService(DisplayManager::class.java).getDisplay(displayId)
        val owner = Owner().apply { registry.currentState = Lifecycle.State.STARTED }
        val pageData = MutableLiveData(BrowserPageState())
        val services = object : BottomScreenServices {
            override val page = pageData
            override fun openUrl(url: String) = Unit
        }
        var mounts = 0
        val module = object : BottomScreenModule {
            override val id = "test"
            override val titleRes = R.string.bottom_screen_links
            override fun createView(context: Context, parent: ViewGroup, lifecycleOwner: LifecycleOwner,
                                    services: BottomScreenServices): View {
                mounts++
                val text = TextView(context)
                services.page.observe(lifecycleOwner) { text.text = it.metadata.title }
                return text
            }
        }
        fun create() = BottomScreenPresentation.createAndShow(activity, display, owner,
            listOf(module), services, module.id) {}
        val cancelled = create()
        try {
            cancelled.dismiss()
            shadowOf(Looper.getMainLooper()).idle()
            assertFalse(cancelled.isShowing)
            assertEquals(0, mounts)
            val shown = create()
            try {
                shadowOf(Looper.getMainLooper()).idle()
                assertTrue(shown.isShowing)
                assertEquals(1, mounts)
                assertTrue(pageData.hasActiveObservers())
            } finally {
                shown.dismiss()
            }
            assertFalse("Dismissed modules must release page observers", pageData.hasObservers())

            val stopped = create()
            owner.registry.currentState = Lifecycle.State.CREATED
            shadowOf(Looper.getMainLooper()).idle()
            assertFalse("Queued show must respect host visibility", stopped.isShowing)
            assertEquals(1, mounts)
            stopped.dismiss()
        } finally {
            cancelled.dismiss()
            controller.pause().stop().destroy()
            ShadowDisplayManager.removeDisplay(displayId)
        }
    }
}
