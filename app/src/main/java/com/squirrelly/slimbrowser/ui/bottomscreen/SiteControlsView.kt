package com.squirrelly.slimbrowser.ui.bottomscreen

import android.content.Context
import android.view.View
import android.widget.*
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.*
import com.squirrelly.slimbrowser.R
import com.squirrelly.slimbrowser.privacy.*

/** One UI/controller for the dedicated display and Settings' single-screen bottom sheet. */
class SiteControlsView(
    context: Context,
    private val parentOwner: LifecycleOwner,
    private val profile: PrivacyProfile,
    private val onReload: () -> Unit
) : ScrollView(context), AutoCloseable {
    private class ViewOwner : LifecycleOwner {
        val registry = LifecycleRegistry(this)
        override val lifecycle: Lifecycle get() = registry
    }
    private val owner = ViewOwner()
    private var page = BrowserPageContext(null, null)
    private var site: SiteKey? = null
    private var closed = false
    private var confirmation: AlertDialog? = null
    private val title = TextView(context)
    private val status = TextView(context)
    private val modes = Spinner(context)
    private val temporary = CheckBox(context)
    private val apply = Button(context)
    private val reset = Button(context)
    private val observer = object : DefaultLifecycleObserver {
        override fun onStart(owner: LifecycleOwner) { this@SiteControlsView.owner.registry.currentState = Lifecycle.State.STARTED }
        override fun onStop(owner: LifecycleOwner) { this@SiteControlsView.owner.registry.currentState = Lifecycle.State.CREATED }
        override fun onDestroy(owner: LifecycleOwner) = close()
    }

    init {
        title.id = R.id.privacy_site_title
        status.id = R.id.privacy_effective_status
        modes.id = R.id.privacy_adblock_mode
        temporary.id = R.id.privacy_temporary
        apply.id = R.id.privacy_apply
        reset.id = R.id.privacy_reset
        owner.registry.currentState = Lifecycle.State.CREATED
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val padding = (16 * resources.displayMetrics.density).toInt()
            setPadding(padding, padding, padding, padding)
        }
        addView(column)
        title.textSize = 18f
        column.addView(title)
        if (profile.incognito) column.addView(TextView(context).apply { setText(R.string.privacy_private_session_help) })
        column.addView(status)
        modes.contentDescription = context.getString(R.string.privacy_site_controls)
        modes.adapter = ArrayAdapter(context, android.R.layout.simple_spinner_dropdown_item,
            listOf(R.string.privacy_inherit, R.string.privacy_enable_site, R.string.privacy_disable_site).map { context.getString(it) })
        column.addView(modes)
        temporary.setText(R.string.privacy_temporary)
        temporary.setOnCheckedChangeListener { _, _ -> renderDraft() }
        column.addView(temporary)
        apply.setText(R.string.privacy_apply)
        apply.setOnClickListener { confirmApply(false) }
        column.addView(apply)
        reset.setText(R.string.privacy_reset_site)
        reset.setOnClickListener { confirmApply(true) }
        column.addView(reset)
        column.addView(TextView(context).apply { setText(R.string.privacy_site_help) })
        column.addView(TextView(context).apply { setText(R.string.privacy_noscript_pending) })
        profile.state.observe(owner) { renderStatus() }
        parentOwner.lifecycle.addObserver(observer)
        bind(page)
    }

    fun bind(context: BrowserPageContext) {
        if (closed) return
        page = context
        site = context.url?.let { SiteKey.fromUrl(it) }
        title.text = site?.origin ?: getContext().getString(R.string.privacy_no_site)
        temporary.isChecked = false
        renderDraft()
        renderStatus()
    }

    private fun renderDraft() {
        val snapshot = profile.store.snapshot
        val key = site
        val stored = if (temporary.isChecked && key != null && !page.tabId.isNullOrBlank())
            snapshot.temporary[TemporaryPolicyKey(page.tabId!!, key)] else snapshot.sites[key]
        modes.setSelection((stored?.adBlockMode ?: SiteMode.INHERIT).ordinal)
    }

    private fun renderStatus() {
        val editable = site != null && profile.canEdit
        modes.isEnabled = editable
        temporary.isEnabled = editable && !page.tabId.isNullOrBlank()
        apply.isEnabled = editable
        reset.isEnabled = editable
        if (!profile.canEdit) { status.setText(R.string.privacy_storage_error); return }
        val effective = ContentPolicyResolver.mode(profile.store.snapshot, site, page.tabId, BlockingEngine.ADBLOCK)
        val source = when (effective.source) {
            PolicySource.GLOBAL -> R.string.privacy_source_global
            PolicySource.SITE -> if (profile.incognito) R.string.privacy_source_private_site else R.string.privacy_source_site
            PolicySource.TEMPORARY -> R.string.privacy_source_temporary
        }
        status.text = context.getString(R.string.privacy_effective_adblock,
            context.getString(if (effective.enabled) R.string.privacy_on else R.string.privacy_off), context.getString(source))
    }

    private fun confirmApply(resetSite: Boolean) {
        val target = site ?: return
        val captured = page
        val mode = SiteMode.values()[modes.selectedItemPosition]
        val tabOnly = temporary.isChecked
        confirmation?.dismiss()
        confirmation = AlertDialog.Builder(context).setTitle(R.string.privacy_reload_title)
            .setMessage(R.string.privacy_reload_warning)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.privacy_reload) { _, _ ->
                // Site policy is origin-scoped; same-site path/query changes must not
                // silently discard a confirmed choice. Other tabs/origins remain guarded.
                if (closed || captured.tabId != page.tabId || site != target) return@setPositiveButton
                try {
                    if (resetSite) profile.resetAdBlock(target)
                    else profile.setAdBlockMode(target, captured.tabId, mode, tabOnly)
                } catch (_: RuntimeException) {
                    Toast.makeText(context, R.string.privacy_edit_error, Toast.LENGTH_LONG).show()
                    return@setPositiveButton
                }
                renderDraft()
                onReload()
            }.show()
    }

    override fun close() {
        if (closed) return
        closed = true
        confirmation?.dismiss()
        confirmation = null
        parentOwner.lifecycle.removeObserver(observer)
        owner.registry.currentState = Lifecycle.State.DESTROYED
    }
}
