package com.squirrelly.slimbrowser.ui.bottomscreen

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.FrameLayout
import androidx.lifecycle.*
import androidx.activity.OnBackPressedCallback
import androidx.activity.findViewTreeOnBackPressedDispatcherOwner
import com.squirrelly.slimbrowser.R
import com.squirrelly.slimbrowser.privacy.*
import com.squirrelly.slimbrowser.ui.SettingsContent

/** Shared browser-wide and current-page settings; the host owns placement. */
class SettingsModule(
    private val profile: PrivacyProfile,
    private val page: LiveData<BrowserPageContext>,
    private val closeTools: () -> Unit,
    private val returnedToBrowser: () -> Unit,
    private val reloadNeeded: LiveData<Boolean>,
    private val reloadPage: () -> Unit,
    private val settingsChanged: () -> Unit
) : BottomScreenModule {
    private var backAction: (() -> Boolean)? = null
    private var pendingUpdateCheck = false
    private var updateAction: (() -> Unit)? = null
    internal fun requestUpdateCheck() {
        pendingUpdateCheck = true
        updateAction?.invoke()
    }
    override fun onBack(): Boolean = backAction?.invoke() ?: false

    var inspectPage: (() -> Unit)? = null
    var inlineScripts: InlineScriptScanner? = null
    override val id = ID
    override val titleRes = R.string.bottom_screen_settings
    override val iconRes = R.drawable.ic_settings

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
        val notice = LinearLayout(themed).apply {
            id = R.id.settings_reload_notice
            orientation = LinearLayout.VERTICAL
            val padding = (12 * resources.displayMetrics.density).toInt()
            setPadding(padding, padding, padding, padding)
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(androidx.core.content.ContextCompat.getColor(themed, R.color.settings_reload_surface))
                setStroke(resources.displayMetrics.density.toInt().coerceAtLeast(1),
                    androidx.core.content.ContextCompat.getColor(themed, R.color.settings_accent))
                cornerRadius = padding.toFloat()
            }
            visibility = View.GONE
        }
        notice.addView(android.widget.TextView(themed).apply {
            setText(R.string.settings_reload_notice)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        })
        notice.addView(com.google.android.material.button.MaterialButton(themed).apply {
            id = R.id.settings_reload_now
            setText(R.string.privacy_reload)
            setOnClickListener { reloadPage() }
        })
        column.addView(notice, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            val gap = (8 * themed.resources.displayMetrics.density).toInt()
            setMargins(gap, gap, gap, gap)
        })
        reloadNeeded.observe(lifecycleOwner) { notice.visibility = if (it) View.VISIBLE else View.GONE }
        column.addView(body, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        val appearance = com.squirrelly.slimbrowser.ui.OledTheme.preferences(themed)
        fun refreshAppearance() {
            com.squirrelly.slimbrowser.ui.OledTheme.refresh(column)
            val accent = com.squirrelly.slimbrowser.ui.OledTheme.palette(themed)
            (notice.background as? android.graphics.drawable.GradientDrawable)?.apply {
                setColor(accent.container)
                setStroke(themed.resources.displayMetrics.density.toInt().coerceAtLeast(1), accent.ink)
            }
        }
        val appearanceListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> refreshAppearance() }
        appearance.registerOnSharedPreferenceChangeListener(appearanceListener)
        val siteControls = SiteControlsView(themed, lifecycleOwner, profile) {
            reloadPage()
        }.apply { id = R.id.settings_site_content; setInspectorAction(this@SettingsModule.inspectPage)
            setInlineScriptScanner(this@SettingsModule.inlineScripts) }
        val settings = SettingsContent(themed, lifecycleOwner, profile, page, closeTools,
            { siteButton.performClick() }, settingsChanged, { id, anchor -> services.showModuleSettings(id, anchor) })
        settings.view.id = R.id.settings_global_content
        settings.view.findViewById<View>(R.id.btnCloseSettings).visibility = View.GONE
        body.addView(settings.view)
        body.addView(siteControls)
        refreshAppearance()
        fun selectSite(selected: Boolean) {
            settings.view.visibility = if (selected) View.GONE else View.VISIBLE
            siteControls.visibility = if (selected) View.VISIBLE else View.GONE
            tabs.check(if (selected) siteButton.id else globalButton.id)
        }
        tabs.addOnButtonCheckedListener { _, id, checked -> if (checked) selectSite(id == siteButton.id) }
        selectSite(false)
        val showRequestedUpdate: () -> Unit = {
            if (pendingUpdateCheck && settings.view.isAttachedToWindow) {
                pendingUpdateCheck = false
                selectSite(false)
                settings.openAppUpdateCheck()
            }
        }
        updateAction = showRequestedUpdate
        column.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) { v.post { showRequestedUpdate() } }
            override fun onViewDetachedFromWindow(v: View) = Unit
        })
        val back: () -> Boolean = {
            if (siteControls.visibility == View.VISIBLE) { selectSite(false); true }
            else settings.navigateBack()
        }
        backAction = back
        page.observe(lifecycleOwner) { siteControls.bind(it) }
        lifecycleOwner.lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onDestroy(owner: LifecycleOwner) {
                appearance.unregisterOnSharedPreferenceChangeListener(appearanceListener)
                if (backAction === back) backAction = null
                if (updateAction === showRequestedUpdate) updateAction = null
                settings.close()
                siteControls.close()
                returnedToBrowser()
            }
        })
        return column
    }

    companion object { const val ID = "settings" }
}
