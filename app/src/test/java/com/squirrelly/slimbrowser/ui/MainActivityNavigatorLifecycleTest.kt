package com.squirrelly.slimbrowser.ui

import android.os.Looper
import android.view.View
import androidx.lifecycle.ViewModelProvider
import androidx.compose.ui.platform.ComposeView
import com.squirrelly.slimbrowser.R
import com.squirrelly.slimbrowser.ui.bottomscreen.BottomScreenPresentation
import com.squirrelly.slimbrowser.ui.bottomscreen.BottomScreenViewModel
import com.squirrelly.slimbrowser.ui.bottomscreen.LinkNavigatorModule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDisplayManager

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class MainActivityNavigatorLifecycleTest {
    @Test
    fun returningFromBackground_recreatesSecondaryPanelWithoutRecreatingActivity() {
        val displayId = ShadowDisplayManager.addDisplay("w800dp-h600dp")
        val controller = Robolectric.buildActivity(MainActivity::class.java)
        try {
            controller.setup()
            shadowOf(Looper.getMainLooper()).idle()
            val activity = controller.get()
            val field = MainActivity::class.java.getDeclaredField("bottomScreenPresentation")
                .apply { isAccessible = true }
            val original = field.get(activity) as? BottomScreenPresentation
            assertNotNull("Secondary panel should be created at launch", original)
            assertTrue(original!!.isShowing)

            assertNotNull(original.window?.decorView?.findViewWithTag<ComposeView>(LinkNavigatorModule.ID))
            val links = ViewModelProvider(activity)[LinkNavigatorViewModel::class.java]
            links.setQuery("retained query")
            val page = ViewModelProvider(activity)[BottomScreenViewModel::class.java].page
            var previous = original
            repeat(3) {
                controller.pause().stop()
                assertNull("Stopped Activity should release the panel", field.get(activity))
                assertFalse("Old panel must release page observers", page.hasObservers())

                controller.start().resume().visible()
                shadowOf(Looper.getMainLooper()).idle()
                val restored = field.get(activity) as? BottomScreenPresentation
                assertNotNull("Returning to the same Activity should recreate the panel", restored)
                assertNotSame(previous, restored)
                assertTrue(restored!!.isShowing)
                assertTrue(page.hasActiveObservers())
                assertNotNull(restored.window?.decorView?.findViewWithTag<ComposeView>(LinkNavigatorModule.ID))
                assertEquals("retained query", links.query)
                assertEquals(View.GONE, activity.findViewById<View>(R.id.navigatorCoordinator).visibility)
                previous = restored
            }
        } finally {
            controller.pause().stop().destroy()
            ShadowDisplayManager.removeDisplay(displayId)
        }
    }

    @Test
    fun secondaryDisplayChangesWhileBackgrounded_areDetectedOnReturn() {
        var displayId: Int? = ShadowDisplayManager.addDisplay("w800dp-h600dp")
        val controller = Robolectric.buildActivity(MainActivity::class.java)
        try {
            controller.setup()
            shadowOf(Looper.getMainLooper()).idle()
            val field = MainActivity::class.java.getDeclaredField("bottomScreenPresentation")
                .apply { isAccessible = true }
            val original = field.get(controller.get()) as BottomScreenPresentation
            controller.pause().stop()
            ShadowDisplayManager.removeDisplay(displayId!!)
            displayId = null
            controller.start().resume().visible()
            shadowOf(Looper.getMainLooper()).idle()
            assertNull("Disconnected screen must not get a Presentation", field.get(controller.get()))
            assertFalse(original.isShowing)

            controller.pause().stop()
            displayId = ShadowDisplayManager.addDisplay("w800dp-h600dp")
            controller.start().resume().visible()
            shadowOf(Looper.getMainLooper()).idle()
            val restored = field.get(controller.get()) as BottomScreenPresentation
            assertTrue("Reconnected screen must get a fresh panel", restored.isShowing)
            assertNotSame(original, restored)
        } finally {
            controller.pause().stop().destroy()
            displayId?.let { ShadowDisplayManager.removeDisplay(it) }
        }
    }
}
