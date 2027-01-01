package com.squirrelly.slimbrowser.ui

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.lifecycleScope
import com.squirrelly.slimbrowser.privacy.*

/** Compatibility entry point; normal browser Settings now uses the shared module. */
open class SettingsActivity : AppCompatActivity() {
    private var content: SettingsContent? = null
    override fun onCreate(savedInstanceState: Bundle?) {
        com.google.android.material.color.DynamicColors.applyToActivityIfAvailable(this)
        super.onCreate(savedInstanceState)
        val profile = BrowserPrivacy.profile(this, intent.getBooleanExtra("is_incognito", false))
        if (profile.incognito) window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        val page = MutableLiveData(BrowserPageContext(
            intent.getStringExtra(PrivacyProfile.TAB_EXTRA), intent.getStringExtra(PrivacyProfile.SITE_EXTRA)))
        content = SettingsContent(this, this, profile, page, { finish() })
        setContentView(content!!.view)
        onBackPressedDispatcher.addCallback(this, object : androidx.activity.OnBackPressedCallback(true) {
            override fun handleOnBackPressed() { if (content?.navigateBack() != true) finish() }
        })
    }
    override fun onResume() {
        super.onResume()
        com.squirrelly.slimbrowser.network.PendingUpdateInstall(this).resume(lifecycleScope,
            intent.getBooleanExtra("is_incognito", false),
            foreground = { !isFinishing && lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED) })
    }
    override fun onDestroy() {
        content?.close()
        content = null
        super.onDestroy()
    }
}
