package com.squirrelly.slimbrowser.ui.bottomscreen

import android.app.Presentation
import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Display
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import com.squirrelly.slimbrowser.R

/** Owns the secondary window; modules only own content within it. */
class BottomScreenPresentation private constructor(
    outerContext: Context,
    display: Display,
    private val lifecycleOwner: LifecycleOwner,
    private val modules: List<BottomScreenModule>,
    private val services: BottomScreenServices,
    private var selectedId: String,
    private val secure: Boolean,
    private val onSelected: (String) -> Unit
) : Presentation(outerContext, display, R.style.Theme_SlimBrowser) {
    private var host: BottomScreenModuleHost? = null
    private var idleDisplay: ModuleIdleDisplay? = null
    private var cancelled = false
    private val handler = Handler(Looper.getMainLooper())
    private val showWhenReady = Runnable {
        if (!cancelled && lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            try {
                if (!isShowing) show()
            } catch (e: Exception) {
                Log.e(TAG, "Failed to show bottom-screen host on display ${display.displayId}", e)
                dismiss()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (secure) window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        window?.decorView?.setViewTreeLifecycleOwner(lifecycleOwner)
        // Use Presentation.context so resources and Material theme belong to this display.
        host = BottomScreenModuleHost(context, lifecycleOwner, modules, services, selectedId, oledChrome = true,
            onSelected = onSelected)
        idleDisplay = ModuleIdleDisplay(context, host!!).also { setContentView(it) }
    }

    override fun onStop() {
        host?.close(preserveModuleState = true)
        host = null
        idleDisplay = null
        super.onStop()
    }

    override fun dismiss() {
        cancelled = true
        handler.removeCallbacks(showWhenReady)
        host?.close(preserveModuleState = true)
        host = null
        idleDisplay = null
        super.dismiss()
    }

    fun selectModule(id: String): Boolean {
        host?.let {
            idleDisplay?.wake()
            return it.selectModule(id)
        }
        if (cancelled || modules.none { it.id == id }) return false
        selectedId = id
        return true
    }

    companion object {
        private const val TAG = "BottomScreenHost"

        /** Preserve Thor's explicit theme and next-main-loop show; cancelled on dismissal. */
        fun createAndShow(
            outerContext: Context,
            display: Display,
            lifecycleOwner: LifecycleOwner,
            modules: List<BottomScreenModule>,
            services: BottomScreenServices,
            selectedId: String,
            secure: Boolean = false,
            onSelected: (String) -> Unit
        ): BottomScreenPresentation {
            val presentation = BottomScreenPresentation(
                outerContext, display, lifecycleOwner, modules, services, selectedId, secure, onSelected
            )
            presentation.handler.post(presentation.showWhenReady)
            return presentation
        }
    }
}
