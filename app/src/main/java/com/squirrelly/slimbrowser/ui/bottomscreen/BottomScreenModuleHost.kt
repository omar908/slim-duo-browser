package com.squirrelly.slimbrowser.ui.bottomscreen

import android.content.Context
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Spinner
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry

/** Generic module container. Display/window ownership stays outside individual modules. */
class BottomScreenModuleHost(
    context: Context,
    private val owner: LifecycleOwner,
    private val modules: List<BottomScreenModule>,
    private val services: BottomScreenServices,
    selectedId: String,
    private val onSelected: (String) -> Unit
) : LinearLayout(context), AutoCloseable {
    private class MountOwner : LifecycleOwner {
        val registry = LifecycleRegistry(this)
        override val lifecycle: Lifecycle get() = registry
    }

    private val content = FrameLayout(context)
    private val toolbar = LinearLayout(context)
    private val displayPreferences = ModuleDisplayPreferences(context)
    private val clock = android.widget.TextClock(context)
    private val clockPreferenceListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        clock.showSeconds(displayPreferences.clockSeconds)
    }
    private val batteryStatus = ModuleBatteryStatus(context)
    private var closeButton: android.widget.ImageButton? = null
    private val selector: Spinner
    private val preferences = ModulePreferences(context)
    private val defaultButton = androidx.appcompat.widget.AppCompatButton(context)
    private var mount: MountOwner? = null
    private var activeId: String? = null
    private var closed = false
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
        setBackgroundColor(androidx.core.content.ContextCompat.getColor(context, com.squirrelly.slimbrowser.R.color.module_surface))
        val initial = modules.indexOfFirst { it.id == selectedId }.takeIf { it >= 0 } ?: 0
        selector = Spinner(context).apply {
            contentDescription = context.getString(com.squirrelly.slimbrowser.R.string.bottom_screen_module_selector)
            adapter = ArrayAdapter(context, android.R.layout.simple_spinner_dropdown_item,
                modules.map { context.getString(it.titleRes) })
            visibility = if (modules.size > 1) View.VISIBLE else View.GONE
            setSelection(initial)
            onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                    selectModule(modules[position].id)
                }
                override fun onNothingSelected(parent: AdapterView<*>?) = Unit
            }
        }
        toolbar.addView(selector, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        toolbar.gravity = android.view.Gravity.CENTER_VERTICAL
        toolbar.addView(clock.apply {
            setTextColor(androidx.core.content.ContextCompat.getColor(context,
                com.squirrelly.slimbrowser.R.color.settings_text))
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
        toolbar.addView(batteryStatus.apply {
            setTextColor(androidx.core.content.ContextCompat.getColor(context,
                com.squirrelly.slimbrowser.R.color.settings_text))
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
            setTextColor(androidx.core.content.ContextCompat.getColor(context,
                com.squirrelly.slimbrowser.R.color.settings_text))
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
        toolbar.addView(defaultButton, LayoutParams(LayoutParams.WRAP_CONTENT, buttonSize))
        toolbar.visibility = selector.visibility
        addView(toolbar, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(content, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        selectModule(modules[initial].id)
        owner.lifecycle.addObserver(observer)
    }

    private fun addToolbarSeparator() {
        toolbar.addView(android.widget.TextView(context).apply {
            text = "|"
            textSize = 16f
            val padding = (8 * resources.displayMetrics.density).toInt()
            setPaddingRelative(padding, 0, padding, 0)
            setTextColor(androidx.core.content.ContextCompat.getColor(context,
                com.squirrelly.slimbrowser.R.color.settings_text))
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
        if (activeId == id) return true
        unmount()
        val newOwner = MountOwner()
        newOwner.registry.currentState = Lifecycle.State.CREATED
        mount = newOwner
        try {
            val view = module.createView(context, content, newOwner, services)
            content.addView(view, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        } catch (e: Exception) {
            unmount()
            throw e
        }
        activeId = id
        updateDefaultButton()
        selector.setSelection(modules.indexOf(module))
        if (owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            newOwner.registry.currentState = Lifecycle.State.STARTED
        }
        onSelected(id)
        return true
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
        mount?.registry?.currentState = Lifecycle.State.DESTROYED
        mount = null
        content.removeAllViews()
        activeId = null
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        // Leave room for the module selector, clock, Default control and optional Close button.
        batteryStatus.widthBudget = if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED)
            Int.MAX_VALUE else (MeasureSpec.getSize(widthMeasureSpec) * 0.44f).toInt()
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    override fun close() {
        batteryStatus.stop()
        if (closed) return
        closed = true
        owner.lifecycle.removeObserver(observer)
        unmount()
    }
}
