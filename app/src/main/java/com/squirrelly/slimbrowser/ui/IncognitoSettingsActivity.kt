package com.squirrelly.slimbrowser.ui

import android.os.Bundle

class IncognitoSettingsActivity : SettingsActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        // Force the incognito flag on for logic in the base class
        intent.putExtra("is_incognito", true)
        super.onCreate(savedInstanceState)
    }
}
