package com.squirrelly.slimbrowser.testutil

import android.os.Looper
import org.junit.Assert.assertTrue
import org.robolectric.Shadows.shadowOf

/** Wait for real background work while continuing to dispatch main-thread callbacks. */
fun awaitMainCondition(condition: () -> Boolean) {
    val deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(10)
    while (!condition() && System.nanoTime() < deadline) {
        shadowOf(Looper.getMainLooper()).idle()
        Thread.sleep(5)
    }
    shadowOf(Looper.getMainLooper()).idle()
    assertTrue("Background operation did not complete", condition())
}
