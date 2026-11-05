package com.squirrelly.slimbrowser.ui.bottomscreen

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.FrameLayout
import androidx.lifecycle.*
import com.squirrelly.slimbrowser.R
import com.squirrelly.slimbrowser.privacy.*
import com.squirrelly.slimbrowser.ui.SettingsContent

/** Shared browser-wide and current-page settings; the host owns placement. */
class SettingsModule(
    private val profile: PrivacyProfile,
    private val page: LiveData<BrowserPageContext>,
    private val closeTools: () -> Unit,
    private val returnedToBrowser: () -> Unit
) : BottomScreenModule {
    override val id = ID
    override val titleRes = R.string.bottom_screen_settings

    override fun createView(context: Context, parent: ViewGroup, lifecycleOwner: LifecycleOwner,
                            services: BottomScreenServices): View {
        val column = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val tabs = LinearLayout(context)
        val body = FrameLayout(context)
        val globalButton = Button(context).apply { id = R.id.settings_global_tab; setText(R.string.bottom_screen_settings) }
        val siteButton = Button(context).apply { id = R.id.settings_site_tab; setText(R.string.bottom_screen_current_site) }
        tabs.addView(globalButton, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        tabs.addView(siteButton, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        column.addView(tabs)
        column.addView(body, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        val siteControls = SiteControlsView(context, lifecycleOwner, profile) {
            page.value?.let { profile.requestReload(it) }
            closeTools()
        }.apply { id = R.id.settings_site_content }
        val settings = SettingsContent(context, lifecycleOwner, profile, page, closeTools,
            { siteButton.performClick() })
        settings.view.id = R.id.settings_global_content
        body.addView(settings.view)
        body.addView(siteControls)
        fun selectSite(selected: Boolean) {
            settings.view.visibility = if (selected) View.GONE else View.VISIBLE
            siteControls.visibility = if (selected) View.VISIBLE else View.GONE
            globalButton.isSelected = !selected
            siteButton.isSelected = selected
        }
        globalButton.setOnClickListener { selectSite(false) }
        siteButton.setOnClickListener { selectSite(true) }
        selectSite(false)
        page.observe(lifecycleOwner) { siteControls.bind(it) }
        lifecycleOwner.lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onDestroy(owner: LifecycleOwner) {
                settings.close()
                siteControls.close()
                returnedToBrowser()
            }
        })
        return column
    }

    companion object { const val ID = "settings" }
}
