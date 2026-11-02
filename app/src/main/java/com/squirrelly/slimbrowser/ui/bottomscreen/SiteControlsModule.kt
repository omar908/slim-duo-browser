package com.squirrelly.slimbrowser.ui.bottomscreen

import android.content.Context
import android.view.View
import android.view.ViewGroup
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LiveData
import com.squirrelly.slimbrowser.R
import com.squirrelly.slimbrowser.privacy.BrowserPageContext
import com.squirrelly.slimbrowser.privacy.PrivacyProfile

class SiteControlsModule(
    private val profile: PrivacyProfile,
    private val page: LiveData<BrowserPageContext>,
    private val reload: () -> Unit
) : BottomScreenModule {
    override val id = "site-controls"
    override val titleRes = R.string.privacy_site_controls
    override fun createView(context: Context, parent: ViewGroup, lifecycleOwner: LifecycleOwner,
                            services: BottomScreenServices): View {
        val view = SiteControlsView(context, lifecycleOwner, profile, reload)
        page.observe(lifecycleOwner) { view.bind(it) }
        return view
    }
}
