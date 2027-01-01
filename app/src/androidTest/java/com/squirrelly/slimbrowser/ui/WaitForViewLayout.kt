package com.squirrelly.slimbrowser.ui

import android.os.SystemClock
import android.view.View
import androidx.test.espresso.UiController
import androidx.test.espresso.ViewAction
import androidx.test.espresso.matcher.ViewMatchers.isDisplayingAtLeast
import org.hamcrest.Matcher
import org.hamcrest.Matchers.any

/** Wait for the actual painted layout before injecting a normal, constraint-checked click. */
internal fun waitForViewLayout(fullyVisible: Boolean = false): ViewAction = object : ViewAction {
    override fun getConstraints(): Matcher<View> = any(View::class.java)
    override fun getDescription() = "wait for laid-out${if (fullyVisible) " and fully visible" else ""} control"
    override fun perform(uiController: UiController, view: View) {
        val deadline = SystemClock.uptimeMillis() + 5000
        var stableSince = 0L
        var previous: android.graphics.Rect? = null
        while (SystemClock.uptimeMillis() < deadline) {
            val current = android.graphics.Rect()
            view.getGlobalVisibleRect(current)
            val ready = view.width > 0 && view.height > 0 && !view.isLayoutRequested &&
                (!fullyVisible || isDisplayingAtLeast(90).matches(view))
            if (ready && current == previous) {
                if (SystemClock.uptimeMillis() - stableSince >= 100) return
            } else {
                stableSince = SystemClock.uptimeMillis()
                previous = current
            }
            uiController.loopMainThreadForAtLeast(16)
        }
        val rect = android.graphics.Rect()
        view.getGlobalVisibleRect(rect)
        throw AssertionError("Control never reached visible layout: size=${view.width}x${view.height}, rect=$rect, y=${view.translationY}")
    }
}
