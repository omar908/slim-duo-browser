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
        val themed = com.squirrelly.slimbrowser.ui.SettingsUi.context(context)
        val column = LinearLayout(themed).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(androidx.core.content.ContextCompat.getColor(themed, R.color.settings_surface))
        }
        val tabs = com.google.android.material.button.MaterialButtonToggleGroup(themed).apply {
            isSingleSelection = true
            isSelectionRequired = true
        }
        val body = FrameLayout(themed)
        val globalButton = com.google.android.material.button.MaterialButton(themed).apply { id = R.id.settings_global_tab; setText(R.string.bottom_screen_settings) }
        val siteButton = com.google.android.material.button.MaterialButton(themed).apply { id = R.id.settings_site_tab; setText(R.string.bottom_screen_current_site) }
        tabs.addView(globalButton, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        tabs.addView(siteButton, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        column.addView(tabs)
        column.addView(body, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        val siteControls = SiteControlsView(themed, lifecycleOwner, profile) {
            page.value?.let { profile.requestReload(it) }
            closeTools()
        }.apply { id = R.id.settings_site_content }
        val settings = SettingsContent(themed, lifecycleOwner, profile, page, closeTools,
            { siteButton.performClick() })
        settings.view.id = R.id.settings_global_content
        settings.view.findViewById<View>(R.id.btnCloseSettings).visibility = View.GONE
        body.addView(settings.view)
        body.addView(siteControls)
        fun selectSite(selected: Boolean) {
            settings.view.visibility = if (selected) View.GONE else View.VISIBLE
            siteControls.visibility = if (selected) View.VISIBLE else View.GONE
            tabs.check(if (selected) siteButton.id else globalButton.id)
        }
        tabs.addOnButtonCheckedListener { _, id, checked -> if (checked) selectSite(id == siteButton.id) }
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
