package com.squirrelly.slimbrowser.ui

import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.widget.NestedScrollView
import com.google.android.material.button.MaterialButton
import com.squirrelly.slimbrowser.R

/** Navigation only: existing editors and preference stores retain ownership of behavior. */
internal class SettingsNavigation(private val root: View) {
    private val context = root.context
    private val column = (root as NestedScrollView).getChildAt(0) as LinearLayout
    private val pages = linkedMapOf<String, LinearLayout>()
    private val titles = linkedMapOf<String, String>()
    private val advancedPages = linkedMapOf<String, LinearLayout>()
    private val history = ArrayDeque<String>()
    private var current = "root"
    private val back = MaterialButton(context).apply {
        id = R.id.settings_category_back; text = "Back to Settings"; setOnClickListener { back() }
    }
    init {
        // Detach the old section bodies; retain IDs so existing bindings keep working.
        val sections = listOf(
            "browsing" to R.id.settings_browsing_body, "ads" to R.id.settings_adblock_body,
            "scripts" to R.id.settings_scripts_body, "sites" to R.id.settings_sites_body,
            "appearance" to R.id.settings_appearance_body, "dns" to R.id.settings_dns_body,
            "data" to R.id.settings_storage_body, "diagnostics" to R.id.settings_diagnostics_body)
        val bodies = sections.associate { (key, id) -> key to root.findViewById<LinearLayout>(id).apply {
            (parent as ViewGroup).removeView(this); visibility = View.VISIBLE
        } }
        val headers = listOf(R.id.settings_browsing_header, R.id.settings_adblock_header,
            R.id.settings_scripts_header, R.id.settings_sites_header, R.id.settings_appearance_header,
            R.id.settings_dns_header, R.id.settings_storage_header, R.id.settings_diagnostics_header)
            .map { root.findViewById<Button>(it).apply { (parent as ViewGroup).removeView(this) } }
        while (column.childCount > 2) column.removeViewAt(2)
        column.addView(back)
        fun page(key: String, title: String): LinearLayout = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL; visibility = View.GONE
            addView(TextView(context).apply {
                text = title; textSize = 22f; setPadding(0, 12, 0, 12)
                androidx.core.view.ViewCompat.setAccessibilityHeading(this, true)
            })
            titles[key] = title
            pages[key] = this; column.addView(this)
        }
        val landing = page("root", "Settings")
        val groups = listOf("blocking" to "Blocking & privacy", "network" to "Browsing & network",
            "screens" to "Appearance & screens", "modules" to "Modules", "troubleshooting" to "Troubleshooting & about")
        groups.forEachIndexed { index, (key, title) ->
            page(key, title)
            landing.addView(button(title) { open(key) }.apply { id = groupIds[index] })
        }
        val owners = listOf("network", "blocking", "blocking", "blocking", "screens", "network", "blocking", "troubleshooting")
        val titles = listOf("Browsing", "Ads", "Scripts", "Site settings & exceptions", "Appearance & display", "DNS provider", "Clear browsing data", "Diagnostics")
        sections.forEachIndexed { index, (key, _) ->
            val target = page(key, titles[index]); target.addView(bodies.getValue(key))
            pages.getValue(owners[index]).addView(headers[index].apply {
                text = titles[index] + "  ›"; setOnClickListener { open(key) }
            })
        }
        // Put image loading and redirect protection alongside blocking, not playback permissions.
        val browsing = bodies.getValue("browsing")
        val blocking = pages.getValue("blocking")
        move(root.findViewById(R.id.switchQueueNavigation), blocking, 1)
        // Navigation help immediately follows its switch in the old layout.
        val navigationHelp = (0 until browsing.childCount).map { browsing.getChildAt(it) }
            .filterIsInstance<TextView>().firstOrNull { it.text.toString() == context.getString(R.string.privacy_navigation_help) }
        navigationHelp?.let { move(it, blocking, 2) }
        move(root.findViewById(R.id.switchBlockImages), blocking, if (navigationHelp == null) 2 else 3)
        advanced("ads", bodies.getValue("ads"), listOf(R.id.btnClearBlocklist))
        advanced("scripts", bodies.getValue("scripts"), listOf(R.id.btnNoScriptDefaults))
        advanced("dns", bodies.getValue("dns"), listOf(R.id.btnTestDns))
        move(root.findViewById(R.id.btnFilteringLicenses), pages.getValue("troubleshooting"))
        bodies.values.forEach { SettingsEntries.organize(it) }
        advancedPages.values.forEach { SettingsEntries.organize(it) }
        pages.values.forEach { SettingsEntries.organize(it, skipHeading = true) }
        show("root")
    }
    private fun move(view: View, target: LinearLayout, index: Int = target.childCount) {
        (view.parent as ViewGroup).removeView(view); target.addView(view, index.coerceAtMost(target.childCount))
    }
    private fun advanced(key: String, parent: LinearLayout, ids: List<Int>) {
        val body = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
        advancedPages[key] = body
        ids.forEach { move(root.findViewById(it), body) }
        lateinit var toggle: Button
        toggle = button("Advanced  ▸") {
            body.visibility = if (body.visibility == View.VISIBLE) View.GONE else View.VISIBLE
            val expanded = body.visibility == View.VISIBLE
            toggle.text = if (expanded) "Advanced  ▾" else "Advanced  ▸"
            androidx.core.view.ViewCompat.setStateDescription(toggle, if (expanded) "Expanded" else "Collapsed")
        }
        parent.addView(toggle)
        parent.addView(body)
    }
    fun button(title: String, action: () -> Unit): Button = MaterialButton(context).apply {
        text = title; isAllCaps = false; minHeight = (48 * resources.displayMetrics.density).toInt()
        setOnClickListener { action() }
    }
    fun add(key: String, title: String, enabled: Boolean = true, action: () -> Unit) { SettingsEntries.add(pages.getValue(key), button(title, action).apply { isEnabled = enabled }) }
    fun toggle(key: String, id: Int, title: String, checked: Boolean, enabled: Boolean = true, changed: (Boolean) -> Unit) {
        SettingsEntries.add(pages.getValue(key), com.google.android.material.switchmaterial.SwitchMaterial(context).apply {
            this.id = id; text = title; isChecked = checked; isEnabled = enabled
            setOnCheckedChangeListener { _, value -> changed(value) }
        })
    }
    fun addAdvanced(key: String, title: String, action: () -> Unit) { SettingsEntries.add(advancedPages.getValue(key), button(title, action)) }
    fun note(key: String, text: String) { pages.getValue(key).addView(TextView(context).apply { this.text = text; setPadding(0, 12, 0, 12) }) }
    fun section(key: String, title: String) {
        pages.getValue(key).addView(TextView(context).apply {
            text = title; textSize = 18f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            val gap = (12 * resources.displayMetrics.density).toInt()
            setPadding(0, gap, 0, gap)
            androidx.core.view.ViewCompat.setAccessibilityHeading(this, true)
        })
    }
    fun open(key: String) { if (key != current) { history.addLast(current); show(key) } }
    fun back(): Boolean {
        if (history.isEmpty()) return false
        show(history.removeLast()); return true
    }
    private fun show(key: String) {
        current = key
        pages.forEach { (id, view) -> view.visibility = if (id == key) View.VISIBLE else View.GONE }
        back.visibility = if (key == "root") View.GONE else View.VISIBLE
        back.text = "‹ " + (history.lastOrNull()?.let(titles::get) ?: "Settings")
        root.scrollY = 0
    }
    companion object {
        val groupIds = listOf(R.id.settings_group_blocking, R.id.settings_group_network,
            R.id.settings_group_screens, R.id.settings_group_modules, R.id.settings_group_troubleshooting)
    }
}
