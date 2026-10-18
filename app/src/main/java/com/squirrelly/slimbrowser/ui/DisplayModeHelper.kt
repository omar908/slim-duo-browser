package com.squirrelly.slimbrowser.ui

import android.app.Activity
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
    private val windowInfoTracker: WindowInfoTracker = WindowInfoTracker.getOrCreate(activity),
    private val scope: CoroutineScope = CoroutineScope(Dispatchers.Main)
) {

    enum class Mode {
        SINGLE_SCREEN,
        DUAL_SCREEN
    }

    private var job: Job? = null
    private var lastMode: Mode? = null

    fun startListening(onModeChanged: (Mode) -> Unit) {
        job?.cancel()
        job = scope.launch {
            windowInfoTracker.windowLayoutInfo(activity).collectLatest { layoutInfo ->
                val mode = determineMode(layoutInfo)
                if (mode != lastMode) {
                    lastMode = mode
                    onModeChanged(mode)
                }
            }
        }
    }

    fun stopListening() {
        job?.cancel()
        job = null
        lastMode = null
    }

    open fun determineMode(layoutInfo: WindowLayoutInfo): Mode {
        val foldingFeature = layoutInfo.displayFeatures
            .filterIsInstance<FoldingFeature>()
            .firstOrNull() ?: return Mode.SINGLE_SCREEN

        val isHorizontal = foldingFeature.orientation == FoldingFeature.Orientation.HORIZONTAL
        val isUsableState = foldingFeature.state == FoldingFeature.State.FLAT ||
                foldingFeature.state == FoldingFeature.State.HALF_OPENED

        return if (isHorizontal && isUsableState) {
            Mode.DUAL_SCREEN
        } else {
            Mode.SINGLE_SCREEN
        }
    }
}
