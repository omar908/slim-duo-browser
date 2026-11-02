package com.squirrelly.slimbrowser.ui

import android.os.Looper
import com.squirrelly.slimbrowser.ui.bottomscreen.BottomScreenPresentation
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

            controller.pause().stop()
            assertNull("Stopped Activity should release the panel", field.get(activity))

            controller.start().resume().visible()
            shadowOf(Looper.getMainLooper()).idle()
            val restored = field.get(activity) as? BottomScreenPresentation
            assertNotNull("Returning to the same Activity should recreate the panel", restored)
            assertNotSame(original, restored)
            assertTrue(restored!!.isShowing)
        } finally {
            controller.pause().stop().destroy()
            ShadowDisplayManager.removeDisplay(displayId)
        }
    }
}
