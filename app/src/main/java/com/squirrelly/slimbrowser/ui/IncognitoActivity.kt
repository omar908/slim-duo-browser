package com.squirrelly.slimbrowser.ui

import android.os.Bundle

class IncognitoActivity : MainActivity() {
    companion object {
        internal const val ACTION_OPEN_PRIVATE_TAB = "com.squirrelly.slimbrowser.OPEN_PRIVATE_TAB"
    }

    // Force isIncognito to always be true for this activity
    override var isIncognito: Boolean
        get() = true
        set(_) {} 

    override fun onCreate(savedInstanceState: Bundle?) {
        // Prevent screenshots and Recent Apps snapshots as early as possible
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        
        // Ensure the intent has the flag as well for any logic that checks the intent directly
        intent.putExtra(MainActivity.EXTRA_IS_INCOGNITO, true)
        super.onCreate(savedInstanceState)
    }
}
