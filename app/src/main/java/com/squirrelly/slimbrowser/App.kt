package com.squirrelly.slimbrowser

import android.app.Application
import android.content.ComponentCallbacks2
import android.content.Context

class App : Application() {

    override fun onCreate() {
        super.onCreate()
        // Initialize singletons if needed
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
