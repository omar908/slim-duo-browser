package com.squirrelly.slimbrowser.ui.bottomscreen

import android.content.Context
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.text.TextUtils
import androidx.appcompat.widget.AppCompatButton
import androidx.compose.material3.Surface
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.squirrelly.slimbrowser.R

/** Generic module container. Display/window ownership stays outside individual modules. */
class BottomScreenModuleHost(
    context: Context,
    private val owner: LifecycleOwner,
    private val modules: List<BottomScreenModule>,
    private val services: BottomScreenServices,
    selectedId: String,
    private val oledChrome: Boolean = false,
    private val onSelected: (String) -> Unit
) : LinearLayout(context), AutoCloseable {
    private class MountOwner : LifecycleOwner {
        val registry = LifecycleRegistry(this)
        override val lifecycle: Lifecycle get() = registry
    }

    private val content = FrameLayout(context)
    private val toolbar = LinearLayout(context)
    private val chromeTextColor = if (oledChrome) android.graphics.Color.WHITE
        else androidx.core.content.ContextCompat.getColor(context, R.color.settings_text)
    private val statusBar = LinearLayout(context).apply { gravity = android.view.Gravity.CENTER_VERTICAL }
    private val displayPreferences = ModuleDisplayPreferences(context)
    private val clock = android.widget.TextClock(context)
    private val clockPreferenceListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        clock.showSeconds(displayPreferences.clockSeconds)
    }
    private val batteryStatus = ModuleBatteryStatus(context)
    private var closeButton: android.widget.ImageButton? = null
    private val selector = AppCompatButton(context)
    private val preferences = ModulePreferences(context)
    private val defaultButton = androidx.appcompat.widget.AppCompatButton(context)
    private var mount: MountOwner? = null
    private var activeId: String? = null
    private var closed = false
    private var launcher: ComposeView? = null
    private var feedbackView: View? = null
    private val clearFeedback = Runnable {
        feedbackView?.let(content::removeView)
        feedbackView = null
    }
    private val moduleServices = object : BottomScreenServices by services {
        override fun createSearchShortcut() {
            if (!closed) services.createSearchShortcut()
        }
        override fun showModuleSettings(id: String, anchor: View) {
            if (closed) return
            when (id) {
                "default" -> showTrackerDialog(anchor, moduleAlertBuilder(context).setTitle("Default module")
                    .setSingleChoiceItems(modules.map { context.getString(it.titleRes) }.toTypedArray(),
                        modules.indexOfFirst { it.id == preferences.defaultModule }) { dialog, index ->
                        preferences.defaultModule = modules[index].id
                        updateDefaultButton()
                        dialog.dismiss()
                    }.setNegativeButton(android.R.string.cancel, null))
                "organize" -> openLauncher()
                "battery" -> batteryStatus.showDiagnostics(anchor)
                HistoryModule.ID -> (modules.firstOrNull { it.id == id } as? HistoryModule)?.showSettings(anchor)
                MyAnimeListTrackerModule.ID -> {
                    (modules.firstOrNull { it.id == id } as? MyAnimeListTrackerModule)?.openSettings()
                    selectModule(id)
                }
            }
        }
        override fun inspectNowPlaying(result: (NowPlayingPage?) -> Unit) =
            services.inspectNowPlaying(result)

        override fun showLinkActions(url: String, text: String?, anchor: View,
                                     extra: List<ModuleLinkAction>, feedback: (Int) -> Unit) {
            services.showLinkActions(url, text, anchor, extra) { message ->
                feedback(message)
                showFeedback(message)
            }
        }
    }
    private val observer = object : DefaultLifecycleObserver {
        override fun onStart(owner: LifecycleOwner) {
            batteryStatus.start()
            clock.showSeconds(displayPreferences.clockSeconds)
            displayPreferences.clock.registerOnSharedPreferenceChangeListener(clockPreferenceListener)
            mount?.registry?.currentState = Lifecycle.State.STARTED
        }
        override fun onStop(owner: LifecycleOwner) {
            batteryStatus.stop()
            displayPreferences.clock.unregisterOnSharedPreferenceChangeListener(clockPreferenceListener)
            mount?.registry?.currentState = Lifecycle.State.CREATED
        }
        override fun onDestroy(owner: LifecycleOwner) = close()
    }

    init {
        require(modules.isNotEmpty()) { "At least one bottom-screen module is required" }
        require(modules.map { it.id }.distinct().size == modules.size) { "Module IDs must be unique" }
        require(modules.none { it.id.isBlank() }) { "Module IDs must not be blank" }
        orientation = VERTICAL
        setBackgroundColor(android.graphics.Color.BLACK)
        if (oledChrome) toolbar.setBackgroundColor(android.graphics.Color.BLACK)
        val initial = modules.indexOfFirst { it.id == selectedId }.takeIf { it >= 0 } ?: 0
        selector.apply {
            isAllCaps = false
            setSingleLine()
            ellipsize = TextUtils.TruncateAt.END
            gravity = android.view.Gravity.START or android.view.Gravity.CENTER_VERTICAL
            minWidth = 0
            minimumWidth = 0
            setTextColor(chromeTextColor)
            val background = android.util.TypedValue()
            context.theme.resolveAttribute(androidx.appcompat.R.attr.selectableItemBackground, background, true)
            setBackgroundResource(background.resourceId)
            setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, R.drawable.ic_module_dropdown, 0)
            androidx.core.widget.TextViewCompat.setCompoundDrawableTintList(this,
                android.content.res.ColorStateList.valueOf(chromeTextColor))
            val padding = dp(8)
            compoundDrawablePadding = padding
            setPaddingRelative(padding, 0, padding, 0)
            visibility = if (modules.size > 1) View.VISIBLE else View.GONE
            setOnClickListener { if (launcher == null) openLauncher() else closeLauncher() }
        }
        toolbar.addView(selector, LayoutParams(dp(132), dp(48)))
        toolbar.addView(View(context), LayoutParams(0, 0, 1f))
        toolbar.gravity = android.view.Gravity.CENTER_VERTICAL
        statusBar.addView(clock.apply {
            setTextColor(chromeTextColor)
            textSize = 16f
            val padding = (8 * resources.displayMetrics.density).toInt()
            setPaddingRelative(padding, 0, 0, 0)
            showSeconds(displayPreferences.clockSeconds)
            setOnLongClickListener { anchor ->
                androidx.appcompat.widget.PopupMenu(context, anchor).apply {
                    menu.add(com.squirrelly.slimbrowser.R.string.bottom_screen_clock_seconds).apply {
                        isCheckable = true
                        isChecked = displayPreferences.clockSeconds
                    }
                    setOnMenuItemClickListener { item ->
                        val enabled = !item.isChecked
                        displayPreferences.clockSeconds = enabled
                        true
                    }
                    show()
                }
                true
            }
        }, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        addToolbarSeparator()
        statusBar.addView(batteryStatus.apply {
            setTextColor(chromeTextColor)
            textSize = 16f
            gravity = android.view.Gravity.CENTER
        }, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        addToolbarSeparator()
        defaultButton.apply {
            setText(com.squirrelly.slimbrowser.R.string.bottom_screen_default_label)
            isAllCaps = false
            textSize = 16f
            setSingleLine()
            minWidth = 0
            minimumWidth = 0
            val padding = (8 * resources.displayMetrics.density).toInt()
            setPaddingRelative(0, 0, padding, 0)
            compoundDrawablePadding = padding
            setTextColor(chromeTextColor)
            val background = android.util.TypedValue()
            context.theme.resolveAttribute(androidx.appcompat.R.attr.selectableItemBackgroundBorderless, background, true)
            setBackgroundResource(background.resourceId)
            setOnClickListener {
                activeId?.let {
                    preferences.defaultModule = it
                    updateDefaultButton()
                }
            }
        }
        val buttonSize = (48 * resources.displayMetrics.density).toInt()
        statusBar.addView(defaultButton, LayoutParams(LayoutParams.WRAP_CONTENT, buttonSize))
        toolbar.addView(statusBar, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        toolbar.visibility = selector.visibility
        addView(toolbar, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(content, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        selectModule(modules[initial].id)
        owner.lifecycle.addObserver(observer)
    }

    private fun addToolbarSeparator() {
        statusBar.addView(android.widget.TextView(context).apply {
            text = "|"
            textSize = 16f
            val padding = (8 * resources.displayMetrics.density).toInt()
            setPaddingRelative(padding, 0, padding, 0)
            setTextColor(chromeTextColor)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        })
    }

    /** Optional sheet close affordance; dedicated-display hosts retain just the selector. */
    fun setCloseAction(action: () -> Unit) {
        toolbar.visibility = View.VISIBLE
        val button = closeButton ?: android.widget.ImageButton(context).apply {
            setImageResource(com.squirrelly.slimbrowser.R.drawable.ic_close)
            contentDescription = context.getString(com.squirrelly.slimbrowser.R.string.bottom_screen_close_tools)
            val background = android.util.TypedValue()
            context.theme.resolveAttribute(androidx.appcompat.R.attr.selectableItemBackgroundBorderless, background, true)
            setBackgroundResource(background.resourceId)
            androidx.core.widget.ImageViewCompat.setImageTintList(this,
                androidx.core.content.ContextCompat.getColorStateList(context, com.squirrelly.slimbrowser.R.color.settings_text))
            val size = (48 * resources.displayMetrics.density).toInt()
            toolbar.addView(this, LayoutParams(size, size))
            closeButton = this
        }
        button.setOnClickListener { action() }
    }

    /** Unknown IDs are rejected without disturbing the current module. */
    fun selectModule(id: String): Boolean {
        if (closed) return false
        val module = modules.firstOrNull { it.id == id } ?: return false
        closeLauncher()
        if (activeId == id) return true
        notifyUserLeave()
        unmount()
        val newOwner = MountOwner()
        newOwner.registry.currentState = Lifecycle.State.CREATED
        mount = newOwner
        try {
            val view = module.createView(context, content, newOwner, moduleServices)
            com.squirrelly.slimbrowser.ui.OledTheme.bind(view)
            content.addView(view, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        } catch (e: Exception) {
            unmount()
            throw e
        }
        activeId = id
        updateDefaultButton()
        selector.setText(module.titleRes)
        updateSelectorDescription()
        if (owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            newOwner.registry.currentState = Lifecycle.State.STARTED
        }
        onSelected(id)
        return true
    }

    private fun openLauncher() {
        if (closed || launcher != null || modules.size < 2) return
        val active = activeId
        content.getChildAt(0)?.let { view ->
            view.findFocus()?.let { focused ->
                context.getSystemService(android.view.inputmethod.InputMethodManager::class.java)
                    ?.hideSoftInputFromWindow(focused.windowToken, 0)
                focused.clearFocus()
            }
            view.visibility = View.GONE
        }
        launcher = ComposeView(context).apply {
            setViewTreeLifecycleOwner(owner)
            (owner as? SavedStateRegistryOwner)?.let { setViewTreeSavedStateRegistryOwner(it) }
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            setContent {
                ModuleMaterialTheme {
                    val colors = androidx.compose.material3.MaterialTheme.colorScheme
                    Surface(
                        color = if (oledChrome) androidx.compose.ui.graphics.Color.Black else colors.surface,
                        contentColor = if (oledChrome) androidx.compose.ui.graphics.Color.White else colors.onSurface
                    ) { ModuleLauncherGrid(modules, active, preferences) { selectModule(it) } }
                }
            }
            content.addView(this, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        }
        updateSelectorDescription()
    }

    private fun closeLauncher() {
        val view = launcher ?: return
        launcher = null
        content.removeView(view)
        view.disposeComposition()
        content.getChildAt(0)?.visibility = View.VISIBLE
        updateSelectorDescription()
    }

    private fun showFeedback(message: Int) {
        if (closed || !isAttachedToWindow) return
        removeCallbacks(clearFeedback)
        clearFeedback.run()
        val banner = android.widget.TextView(context).apply {
            setText(message)
            setTextColor(android.graphics.Color.BLACK)
            setPadding(dp(16), dp(10), dp(16), dp(10))
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(com.squirrelly.slimbrowser.ui.OledTheme.palette(context).ink)
                cornerRadius = dp(12).toFloat()
            }
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        feedbackView = banner
        content.addView(banner, FrameLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT,
            android.view.Gravity.BOTTOM or android.view.Gravity.CENTER_HORIZONTAL).apply {
            setMargins(dp(12), 0, dp(12), dp(12))
        })
        postDelayed(clearFeedback, 2_600L)
    }

    private fun updateSelectorDescription() {
        selector.contentDescription = if (launcher != null) context.getString(R.string.bottom_screen_module_launcher_close)
            else context.getString(R.string.bottom_screen_module_selector, selector.text)
    }

    private fun updateDefaultButton() {
        val selected = activeId == preferences.defaultModule
        defaultButton.setCompoundDrawablesRelativeWithIntrinsicBounds(com.squirrelly.slimbrowser.R.drawable.ic_module_default, 0, 0, 0)
        androidx.core.widget.TextViewCompat.setCompoundDrawableTintList(defaultButton,
            android.content.res.ColorStateList.valueOf(android.graphics.Color.parseColor(
                if (selected) "#388E3C" else "#808080")))
        defaultButton.isSelected = selected
        val title = modules.firstOrNull { it.id == activeId }?.let { context.getString(it.titleRes) }.orEmpty()
        defaultButton.contentDescription = context.getString(
            if (selected) com.squirrelly.slimbrowser.R.string.bottom_screen_is_default
            else com.squirrelly.slimbrowser.R.string.bottom_screen_make_default, title)
    }

    private fun unmount() {
        removeCallbacks(clearFeedback)
        clearFeedback.run()
        mount?.registry?.currentState = Lifecycle.State.DESTROYED
        mount = null
        content.removeAllViews()
        activeId = null
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val bounded = MeasureSpec.getMode(widthMeasureSpec) != MeasureSpec.UNSPECIFIED
        val narrow = bounded && width < dp(380)
        val defaultLabel = if (narrow) "" else context.getString(R.string.bottom_screen_default_label)
        if (!TextUtils.equals(defaultButton.text, defaultLabel)) defaultButton.text = defaultLabel
        val spacing = dp(if (narrow) 4 else 8)
        if (clock.paddingStart != spacing) clock.setPaddingRelative(spacing, 0, 0, 0)
        for (index in listOf(1, 3)) {
            val separator = statusBar.getChildAt(index)
            if (separator.paddingStart != spacing) separator.setPaddingRelative(spacing, 0, spacing, 0)
        }
        val unbounded = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        val statusWidth = (0 until statusBar.childCount).sumOf {
            val child = statusBar.getChildAt(it)
            if (child === batteryStatus) 0 else {
                child.measure(unbounded, unbounded)
                child.measuredWidth
            }
        }
        val available = width - statusWidth - if (closeButton != null) dp(48) else 0
        val selectorWidth = when {
            selector.visibility == View.GONE -> 0
            !bounded -> dp(132)
            else -> (available - batteryStatus.percentageWidth()).coerceIn(0, dp(132))
        }
        selector.layoutParams.width = selectorWidth
        batteryStatus.widthBudget = if (bounded) (available - selectorWidth).coerceAtLeast(0) else Int.MAX_VALUE
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    fun handleBack(): Boolean {
        if (closed) return false
        if (launcher != null) { closeLauncher(); return true }
        return modules.firstOrNull { it.id == activeId }?.onBack() ?: false
    }

    private fun notifyUserLeave() {
        modules.firstOrNull { it.id == activeId }?.onUserLeave()
    }

    override fun close() = close(preserveModuleState = !owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))

    /** Lifecycle/display restoration is distinct from an intentional close. */
    fun close(preserveModuleState: Boolean) {
        batteryStatus.stop()
        if (closed) return
        closed = true
        if (!preserveModuleState) notifyUserLeave()
        owner.lifecycle.removeObserver(observer)
        closeLauncher()
        unmount()
    }
}
