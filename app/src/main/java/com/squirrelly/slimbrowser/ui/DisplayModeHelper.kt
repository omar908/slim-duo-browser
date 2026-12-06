package com.squirrelly.slimbrowser.ui

import android.app.Activity
import android.content.Context
import android.hardware.display.DisplayManager
import android.view.Display
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import androidx.window.layout.WindowLayoutInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

open class DisplayModeHelper(
    private val activity: Activity,
    private val displayManager: DisplayManager = activity.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager,
    private val windowInfoTracker: WindowInfoTracker = WindowInfoTracker.getOrCreate(activity),
    private val scope: CoroutineScope = CoroutineScope(Dispatchers.Main)
) {

    enum class Mode {
        SINGLE_SCREEN,
        FOLDABLE_DUAL_SCREEN,
        SECONDARY_DISPLAY
    }

    private var job: Job? = null
    private var lastMode: Mode? = null
    private var displayListener: DisplayManager.DisplayListener? = null

    fun startListening(onModeChanged: (Mode) -> Unit) {
        stopListening()

        // 1. Listen for physical secondary screen connection/changes (e.g. AYN Thor bottom screen)
        displayListener = object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) {
                if (displayListener === this) evaluateAndNotify(onModeChanged)
            }

            override fun onDisplayRemoved(displayId: Int) {
                if (displayListener === this) evaluateAndNotify(onModeChanged)
            }

            override fun onDisplayChanged(displayId: Int) {
                if (displayListener === this) evaluateAndNotify(onModeChanged)
            }
        }
        displayManager.registerDisplayListener(displayListener, null)

        // 2. Listen for foldables (WindowInfoTracker)
        job = scope.launch {
            windowInfoTracker.windowLayoutInfo(activity).collectLatest { layoutInfo ->
                evaluateAndNotify(onModeChanged, layoutInfo)
            }
        }

        evaluateAndNotify(onModeChanged)
    }

    fun stopListening() {
        val previousListener = displayListener
        // Already queued display events must not revive a stopped Activity's host.
        displayListener = null
        previousListener?.let { displayManager.unregisterDisplayListener(it) }
        job?.cancel()
        job = null
        lastMode = null
    }

    open fun getSecondaryDisplay(): Display? {
        val displays = displayManager.displays
        return displays.firstOrNull { it.displayId != Display.DEFAULT_DISPLAY }
    }

    internal fun evaluateAndNotify(
        onModeChanged: (Mode) -> Unit,
        layoutInfo: WindowLayoutInfo? = null
    ) {
        val mode = determineMode(layoutInfo)
        if (mode != lastMode) {
            lastMode = mode
            onModeChanged(mode)
        }
    }

    open fun determineMode(layoutInfo: WindowLayoutInfo?): Mode {
        // Priority 1: Check for true secondary physical display (AYN Thor bottom screen)
        val secondary = getSecondaryDisplay()
        if (secondary != null) {
            return Mode.SECONDARY_DISPLAY
        }

        // Priority 2: Check for foldable hinge in horizontal book mode
        if (layoutInfo != null) {
            val foldingFeature = layoutInfo.displayFeatures
                .filterIsInstance<FoldingFeature>()
                .firstOrNull()

            if (foldingFeature != null) {
                val isHorizontal = foldingFeature.orientation == FoldingFeature.Orientation.HORIZONTAL
                val isUsableState = foldingFeature.state == FoldingFeature.State.FLAT ||
                        foldingFeature.state == FoldingFeature.State.HALF_OPENED

                if (isHorizontal && isUsableState) {
                    return Mode.FOLDABLE_DUAL_SCREEN
                }
            }
        }

        return Mode.SINGLE_SCREEN
    }
}
