package com.squirrelly.slimbrowser

import android.app.Application
import android.content.ComponentCallbacks2
import android.content.Context

open class App : Application() {
    internal open val releaseUpdateClient by lazy { com.squirrelly.slimbrowser.network.ReleaseUpdateClient() }
    open val startupUpdates by lazy { com.squirrelly.slimbrowser.network.StartupUpdateChecks(this) { releaseUpdateClient } }

    override fun onCreate() {
        super.onCreate()
        
        // Handle WebView data directory for multiple processes
        val processName = getCurrentProcessName()
        if (packageName + ":incognito" == processName) {
            val preparing = android.os.SystemClock.elapsedRealtime()
            // "Zero-State Startup" -> Physically wipe the directory before WebView starts
            try {
                val webviewDir = java.io.File(dataDir, "app_webview/incognito")
                if (webviewDir.exists()) {
                    webviewDir.deleteRecursively()
                }
            } catch (e: Exception) { e.printStackTrace() }
            
            android.webkit.WebView.setDataDirectorySuffix("incognito")
            android.util.Log.i("BrowserStartup", "private storage preparationMs=${android.os.SystemClock.elapsedRealtime() - preparing}")
        }
    }

    private fun getCurrentProcessName(): String? {
        return if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
            Application.getProcessName()
        } else {
            // Fallback for older versions if needed, but we target API 31
            null
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        // "Aggressive Memory Control"
        // If memory is running low, clear caches immediately.
        if (level >= ComponentCallbacks2.TRIM_MEMORY_MODERATE) {
            // Clear Glide/Image caches if we had them.
            // For now, request System GC hint (though weak guarantee)
            System.gc()
        }
    }
}
