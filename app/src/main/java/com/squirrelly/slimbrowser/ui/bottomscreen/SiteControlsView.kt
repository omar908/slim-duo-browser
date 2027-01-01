package com.squirrelly.slimbrowser.ui.bottomscreen

import android.content.Context
import android.view.View
import android.widget.*
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.*
import androidx.core.view.doOnLayout
import com.squirrelly.slimbrowser.R
import com.squirrelly.slimbrowser.privacy.*

/** One UI/controller for the dedicated display and Settings' single-screen bottom sheet. */
class SiteControlsView(
    baseContext: Context,
    private val parentOwner: LifecycleOwner,
    private val profile: PrivacyProfile,
    private val onReload: () -> Unit
) : androidx.core.widget.NestedScrollView(com.squirrelly.slimbrowser.ui.SettingsUi.context(baseContext)), AutoCloseable {
    private class ViewOwner : LifecycleOwner {
        val registry = LifecycleRegistry(this)
        override val lifecycle: Lifecycle get() = registry
    }
    private val owner = ViewOwner()
    private var page = BrowserPageContext(null, null)
    private var site: SiteKey? = null
    private var closed = false
    private var confirmation: AlertDialog? = null
    private var inspectPage: (() -> Unit)? = null
    private var inlineScanner: InlineScriptScanner? = null
    private val redditFixSummary = TextView(context).apply {
        id = R.id.reddit_fix_summary
        setText(R.string.reddit_fix_summary)
        visibility = View.GONE
    }
    private val redditFix = com.google.android.material.button.MaterialButton(context).apply {
        id = R.id.reddit_fix_apply
        visibility = View.GONE
        androidx.appcompat.widget.TooltipCompat.setTooltipText(this, context.getString(R.string.reddit_fix_help))
        setOnClickListener {
            val target = site ?: return@setOnClickListener
            if (!closed && profile.canEdit && RedditPageFix.supports(target) &&
                !RedditPageFix.isApplied(target, profile.savedHides.site(target))) {
                confirmPolicyChange(R.string.reddit_fix_confirm) { origin, _ -> profile.applyRedditFix(origin) }
            }
        }
    }
    private data class InlineScriptDraft(val selected: MutableSet<String>, val hashes: List<String>, var scrollY: Int = 0)
    private val inlineButton = com.google.android.material.button.MaterialButton(context).apply {
        id = R.id.inline_scripts_open; setText(R.string.inline_scripts_title); visibility = View.GONE
        setOnClickListener { scanInlineScripts() }
    }
    fun setInlineScriptScanner(scanner: InlineScriptScanner?) {
        inlineScanner = scanner
        inlineButton.visibility = if (scanner == null) View.GONE else View.VISIBLE
    }
    private val inspectorButton = com.google.android.material.button.MaterialButton(context).apply {
        id = R.id.inspector_open_button
        setText(R.string.inspector_open); visibility = View.GONE
        setOnClickListener { if (!closed) inspectPage?.invoke() }
    }
    fun setInspectorAction(action: (() -> Unit)?) {
        inspectPage = action
        inspectorButton.visibility = if (action == null) View.GONE else View.VISIBLE
    }
    private val title = TextView(context)
    private val status = TextView(context)
    private val modes = Spinner(context)
    private val temporary = CheckBox(context)
    private val apply = com.google.android.material.button.MaterialButton(context)
    private val reset = com.google.android.material.button.MaterialButton(context)
    private val noScriptStatus = TextView(context)
    private val noScriptModes = Spinner(context)
    private val noScriptTemporary = CheckBox(context)
    private val noScriptApply = com.google.android.material.button.MaterialButton(context)
    private val noScriptReset = com.google.android.material.button.MaterialButton(context)
    private val cspLevels = Spinner(context).apply { id = R.id.main_csp_level }
    private val cspStatus = TextView(context)
    private val playbackStatus = TextView(context)
    private val playbackModes = Spinner(context).apply { id = R.id.privacy_playback_mode }
    private val playbackApply = com.google.android.material.button.MaterialButton(context).apply {
        id = R.id.privacy_playback_apply
    }
    private val contentStatus = TextView(context)
    private val contentEdit = com.google.android.material.button.MaterialButton(context)
    private val savedHosts = com.google.android.material.button.MaterialButton(context)
    private val resourcesStatus = TextView(context)
    private val resourceRows = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private var resourcePage: ObservationPage? = null
    private var showAllResources = false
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
        noScriptStatus.id = R.id.privacy_noscript_status
        noScriptModes.id = R.id.privacy_noscript_mode
        noScriptTemporary.id = R.id.privacy_noscript_temporary
        noScriptApply.id = R.id.privacy_noscript_apply
        noScriptReset.id = R.id.privacy_noscript_reset
        contentEdit.id = R.id.privacy_content_edit
        savedHosts.id = R.id.privacy_host_permissions
        resourcesStatus.id = R.id.privacy_observed_status
        resourceRows.id = R.id.privacy_observed_rows
        owner.registry.currentState = Lifecycle.State.CREATED
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val padding = (16 * resources.displayMetrics.density).toInt()
            setPadding(padding, padding, padding, padding)
        }
        addView(column)
        setBackgroundColor(androidx.core.content.ContextCompat.getColor(context, R.color.settings_surface))
        title.textSize = 18f
        column.addView(title)
        column.addView(TextView(context).apply {
            setText(R.string.settings_site_scope_help)
            setPadding(0, 8, 0, 16)
        })
        if (profile.incognito) column.addView(TextView(context).apply { setText(R.string.privacy_private_session_help) })
        val adBlockSection = section(column, R.string.privacy_adblock_label)
        adBlockSection.addView(status)
        modes.contentDescription = context.getString(R.string.privacy_site_controls)
        modes.adapter = ArrayAdapter(context, android.R.layout.simple_spinner_dropdown_item,
            listOf(R.string.privacy_inherit, R.string.privacy_enable_site, R.string.privacy_disable_site).map { context.getString(it) })
        adBlockSection.addView(modes)
        temporary.setText(R.string.privacy_temporary)
        temporary.setOnCheckedChangeListener { _, _ -> renderDraft() }
        adBlockSection.addView(temporary)
        apply.setText(R.string.privacy_apply)
        apply.setOnClickListener { confirmApply(false) }
        adBlockSection.addView(apply)
        reset.setText(R.string.privacy_reset_site)
        reset.setOnClickListener { confirmApply(true) }
        adBlockSection.addView(reset)
        adBlockSection.addView(TextView(context).apply { setText(R.string.privacy_site_help) })
        val scriptSection = section(column, R.string.privacy_noscript_label)
        scriptSection.addView(noScriptStatus)
        noScriptModes.contentDescription = context.getString(R.string.privacy_noscript_label)
        noScriptModes.adapter = ArrayAdapter(context, android.R.layout.simple_spinner_dropdown_item,
            listOf(R.string.privacy_inherit, R.string.privacy_enable_site, R.string.privacy_disable_site).map { context.getString(it) })
        scriptSection.addView(noScriptModes)
        noScriptTemporary.setText(R.string.privacy_temporary)
        noScriptTemporary.setOnCheckedChangeListener { _, _ -> renderNoScriptDraft() }
        scriptSection.addView(noScriptTemporary)
        noScriptApply.setText(R.string.privacy_apply)
        noScriptApply.setOnClickListener { confirmApply(false, BlockingEngine.NOSCRIPT) }
        scriptSection.addView(noScriptApply)
        noScriptReset.setText(R.string.privacy_reset_noscript)
        noScriptReset.setOnClickListener { confirmApply(true, BlockingEngine.NOSCRIPT) }
        scriptSection.addView(noScriptReset)
        scriptSection.addView(TextView(context).apply { setText(R.string.privacy_noscript_help) })
        scriptSection.addView(contentStatus)
        contentEdit.setText(R.string.privacy_content_edit)
        contentEdit.setOnClickListener {
            if (closed) return@setOnClickListener
            val target = site
            val tab = page.tabId
            confirmation?.dismiss()
            confirmation = moduleAlertBuilder(context).setTitle(R.string.privacy_content_edit)
                .setItems(ControlledContent.values().map { contentLabel(it) }.toTypedArray()) { _, index ->
                    if (!closed && target == site && tab == page.tabId) editPermission(ControlledContent.values()[index])
                }.showInHost()
        }
        scriptSection.addView(contentEdit)
        savedHosts.setText(R.string.privacy_host_permissions)
        savedHosts.setOnClickListener { showHostPermissions() }
        scriptSection.addView(savedHosts)
        val cspSection = section(column, R.string.main_csp_title)
        cspSection.addView(TextView(context).apply { setText(R.string.main_csp_help) })
        cspSection.addView(cspStatus)
        cspSection.addView(inlineButton)
        cspLevels.contentDescription = context.getString(R.string.main_csp_title)
        cspLevels.adapter = ArrayAdapter(context, android.R.layout.simple_spinner_dropdown_item, MainCspLevel.entries.map { it.label })
        cspSection.addView(cspLevels)
        cspSection.addView(com.google.android.material.button.MaterialButton(context).apply {
            id = R.id.main_csp_hosts
            setText(R.string.main_csp_hosts)
            setOnClickListener { editCspHosts() }
        })
        cspSection.addView(com.google.android.material.button.MaterialButton(context).apply {
            id = R.id.main_csp_apply
            setText(R.string.privacy_apply)
            setOnClickListener {
                val chosen = MainCspLevel.entries.getOrNull(cspLevels.selectedItemPosition) ?: return@setOnClickListener
                confirmPolicyChange { target, _ -> profile.setMainCsp(target, chosen); renderCsp() }
            }
        })
        cspSection.addView(com.google.android.material.button.MaterialButton(context).apply {
            id = R.id.main_csp_reset
            setText(R.string.main_csp_reset)
            setOnClickListener { confirmPolicyChange { target, _ -> profile.setMainCsp(target, MainCspLevel.OFF); renderCsp() } }
        })
        val playbackSection = section(column, R.string.settings_playback_site_title)
        column.addView(inspectorButton, column.indexOfChild(playbackSection))
        column.addView(redditFix, column.indexOfChild(playbackSection))
        column.addView(redditFixSummary, column.indexOfChild(playbackSection))
        column.addView(com.google.android.material.button.MaterialButton(context).apply {
            id = R.id.inspector_saved_manage; setText(R.string.inspector_saved_manage)
            setOnClickListener { showSavedHides() }
        }, column.indexOfChild(playbackSection))
        playbackSection.addView(playbackStatus)
        playbackModes.contentDescription = context.getString(R.string.settings_playback_site_title)
        playbackModes.adapter = ArrayAdapter(context, android.R.layout.simple_spinner_dropdown_item,
            listOf(R.string.privacy_inherit, R.string.settings_playback_site_allow,
                R.string.settings_playback_site_require).map { context.getString(it) })
        playbackSection.addView(playbackModes)
        playbackApply.setText(R.string.privacy_apply)
        playbackApply.setOnClickListener {
            val mode = SiteMode.entries.getOrNull(playbackModes.selectedItemPosition) ?: return@setOnClickListener
            confirmPolicyChange { target, _ -> profile.setPlaybackWithoutGestureMode(target, mode) }
        }
        playbackSection.addView(playbackApply)
        val observedSection = section(column, R.string.settings_observed_title)
        observedSection.addView(TextView(context).apply { setText(R.string.privacy_observed_help) })
        observedSection.addView(resourcesStatus)
        observedSection.addView(resourceRows)
        profile.state.observe(owner) { renderStatus(); renderResources() }
        profile.observations.observe(owner) { renderResources() }
        parentOwner.lifecycle.addObserver(observer)
        bind(page)
    }

    private fun section(parent: LinearLayout, label: Int): LinearLayout {
        val density = resources.displayMetrics.density
        val section = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val padding = (12 * density).toInt()
            setPadding(padding, padding, padding, padding)
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(androidx.core.content.ContextCompat.getColor(context, R.color.settings_surface))
                setStroke((density + 0.5f).toInt(), androidx.core.content.ContextCompat.getColor(context, R.color.settings_outline))
                cornerRadius = 12 * density
            }
        }
        parent.addView(section, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = (16 * density).toInt()
        })
        section.addView(TextView(context).apply {
            setText(label); textSize = 18f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setPadding(0, 0, 0, (8 * density).toInt())
            androidx.core.view.ViewCompat.setAccessibilityHeading(this, true)
        })
        return section
    }

    fun bind(context: BrowserPageContext) {
        if (closed) return
        page = context
        site = context.url?.let { SiteKey.fromUrl(it) }
        title.text = site?.origin ?: getContext().getString(R.string.privacy_no_site)
        temporary.isChecked = false
        noScriptTemporary.isChecked = false
        renderDraft()
        renderNoScriptDraft()
        renderPlaybackDraft()
        renderCsp()
        renderStatus()
        renderResources()
    }

    private fun renderDraft() {
        val snapshot = profile.store.snapshot
        val key = site
        val stored = if (temporary.isChecked && key != null && !page.tabId.isNullOrBlank())
            snapshot.temporary[TemporaryPolicyKey(page.tabId!!, key)] else snapshot.sites[key]
        modes.setSelection((stored?.adBlockMode ?: SiteMode.INHERIT).ordinal)
    }

    private fun renderCsp() {
        val supported = DocumentStartCsp.available()
        cspLevels.isEnabled = site != null && profile.canEdit && supported
        inlineButton.isEnabled = site != null && profile.canEdit && supported
        findViewById<View>(R.id.main_csp_hosts).isEnabled = site != null && profile.canEdit && supported
        cspLevels.setSelection(profile.mainCsp.level(site).ordinal)
        cspStatus.text = if (!supported) context.getString(R.string.main_csp_unavailable)
            else context.getString(R.string.main_csp_status, profile.mainCsp.level(site).label) +
                "\n" + context.getString(R.string.main_csp_host_count, profile.mainCsp.scriptHosts(site).size) +
                "\n" + context.getString(R.string.main_csp_custom_summary,
                    context.getString(if (profile.mainCsp.permissions(site).inline) R.string.main_csp_allow else R.string.main_csp_block),
                    context.getString(if (profile.mainCsp.permissions(site).ownOrigin) R.string.main_csp_allow else R.string.main_csp_block)) +
                "\n" + context.getString(R.string.inline_scripts_saved_count, profile.mainCsp.permissions(site).inlineHashes.size) +
                if (!BrowserNoScriptPolicy.javaScriptEnabled(profile.store.snapshot, page))
                    "\n" + context.getString(R.string.main_csp_whole_page) else ""
    }

    private fun scanInlineScripts() {
        val scan = inlineScanner ?: return
        if (closed || site == null || !profile.canEdit || !DocumentStartCsp.available()) return
        val captured = page
        inlineButton.isEnabled = false
        scan { catalog ->
            if (closed || captured != page) return@scan
            inlineButton.isEnabled = true
            if (!isAttachedToWindow || !parentOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return@scan
            if (catalog == null) {
                Toast.makeText(context, R.string.inline_scripts_unavailable, Toast.LENGTH_LONG).show()
            } else showInlineScripts(catalog, captured)
        }
    }

    private fun showInlineScripts(catalog: InlineScriptCatalog, captured: BrowserPageContext, initialDraft: InlineScriptDraft? = null) {
        if (closed || page != captured || !isAttachedToWindow ||
            !parentOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return
        val target = site ?: return
        val context = moduleDialogContext(this.context)
        val saved = profile.mainCsp.permissions(target).inlineHashes
        val state = initialDraft ?: InlineScriptDraft(saved.toMutableSet(), (catalog.entries.map { it.hash } + saved).distinct())
        val draft = state.selected
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val padding = (16 * resources.displayMetrics.density).toInt()
            setPadding(padding, padding, padding, padding + padding / 2)
        }
        column.addView(TextView(context).apply {
            text = target.origin + "\n" + context.getString(R.string.inline_scripts_help) + "\n" +
                context.getString(R.string.inline_scripts_count, catalog.entries.size, catalog.omitted)
        })
        val scroll = ScrollView(context).apply { id = R.id.inline_scripts_list; addView(column) }
        val allHashes = state.hashes
        if (allHashes.isEmpty()) column.addView(TextView(context).apply { setText(R.string.inline_scripts_empty) })
        for (hash in allHashes) {
            val entry = catalog.entries.find { it.hash == hash }
            val label = if (entry == null) context.getString(R.string.inline_scripts_saved_only)
                else context.getString(R.string.inline_scripts_entry, entry.characters, entry.copies)
            column.addView(CheckBox(context).apply {
                text = "$label\n$hash"; textSize = 13f; isChecked = hash in draft
                setTextColor(android.graphics.Color.WHITE)
                contentDescription = "Allow $hash"
                setOnCheckedChangeListener { box, checked ->
                    if (checked && draft.size >= 64 && hash !in draft) {
                        box.isChecked = false; Toast.makeText(context, R.string.inline_scripts_limit, Toast.LENGTH_LONG).show()
                    } else if (checked) draft.add(hash) else draft.remove(hash)
                }
            })
            if (entry != null) {
                column.addView(TextView(context).apply {
                    text = inlineHintSummary(entry); textSize = 12f
                })
                column.addView(TextView(context).apply {
                    text = entry.preview.replace(Regex("\\s+"), " ").take(160)
                    textSize = 12f; maxLines = 3
                })
                column.addView(com.google.android.material.button.MaterialButton(context).apply {
                    tag = hash
                    setText(R.string.inline_scripts_preview)
                    setOnClickListener {
                        if (closed || page != captured) return@setOnClickListener
                        state.scrollY = scroll.scrollY
                        confirmation?.dismiss()
                        val preview = TextView(context).apply {
                            text = "$hash\n${inlineHintSummary(entry)}\n${context.getString(R.string.inline_scripts_hint_help)}\n\n${entry.preview}"
                            setTextIsSelectable(true); setPadding(24, 16, 24, 16)
                        }
                        confirmation = moduleAlertBuilder(context).setTitle(R.string.inline_scripts_preview)
                            .setView(ScrollView(context).apply { addView(preview) })
                            .setPositiveButton(R.string.inspector_back) { _, _ ->
                                if (!closed && page == captured) showInlineScripts(catalog, captured, state)
                            }.showInHost(inlineDisplayBounds = true).also { popup ->
                                popup.setOnCancelListener {
                                    if (!closed && page == captured && this@SiteControlsView.isAttachedToWindow) showInlineScripts(catalog, captured, state)
                                }
                            }
                    }
                })
            }
        }
        confirmation?.dismiss()
        confirmation = moduleAlertBuilder(context).setTitle(R.string.inline_scripts_title)
            .setView(scroll)
            .setNegativeButton(android.R.string.cancel, null)
            .setNeutralButton(R.string.inline_scripts_clear_short, null)
            .setPositiveButton(R.string.inline_scripts_apply_short) { _, _ ->
                if (closed || captured != page) return@setPositiveButton
                val selected = draft.toSet()
                confirmPolicyChange { origin, current ->
                    check(current == captured && page == captured) { "Page changed since scan" }
                    profile.setMainCsp(origin, MainCspLevel.CUSTOM, permissions = profile.mainCsp.permissions(origin)
                        .copy(inline = false, inlineHashes = selected))
                    renderCsp()
                }
            }.showInHost(inlineDisplayBounds = true)
        confirmation?.getButton(AlertDialog.BUTTON_NEUTRAL)?.setOnClickListener {
            state.scrollY = scroll.scrollY
            draft.clear(); showInlineScripts(catalog, captured, state)
        }
        confirmation?.getButton(AlertDialog.BUTTON_NEUTRAL)?.contentDescription = context.getString(R.string.inline_scripts_clear)
        confirmation?.getButton(AlertDialog.BUTTON_POSITIVE)?.contentDescription = context.getString(R.string.privacy_apply)
        scroll.doOnLayout {
            scroll.post { if (!closed && page == captured && scroll.isAttachedToWindow) scroll.scrollTo(0, state.scrollY) }
        }
    }

    private fun inlineHintSummary(entry: InlineScriptEntry): String = context.getString(R.string.inline_scripts_hint_summary,
        if (entry.hints.isEmpty()) context.getString(R.string.inline_scripts_hint_unknown)
        else entry.hints.joinToString(" · ") { hint -> context.getString(when (hint) {
            InlineScriptHint.REQUESTS -> R.string.inline_scripts_hint_requests
            InlineScriptHint.STORAGE -> R.string.inline_scripts_hint_storage
            InlineScriptHint.DOM_ACCESS -> R.string.inline_scripts_hint_dom
            InlineScriptHint.EVENT_HOOKS -> R.string.inline_scripts_hint_events
            InlineScriptHint.DYNAMIC_CODE -> R.string.inline_scripts_hint_dynamic
            InlineScriptHint.ANALYTICS_MARKERS -> R.string.inline_scripts_hint_analytics
            InlineScriptHint.FRAMEWORK_MARKERS -> R.string.inline_scripts_hint_framework
        }) })

    private fun editCspHosts() {
        val context = moduleDialogContext(this.context)
        val target = site ?: return
        if (closed || !profile.canEdit || !DocumentStartCsp.available()) return
        val capturedTab = page.tabId
        val selected = profile.mainCsp.scriptHosts(target).toMutableSet()
        val observation = profile.observedResources.snapshot()
        val observed = observation.takeIf { it.page == ObservationPage.from(page) }
            ?.rows.orEmpty().filter { it.key.type == FilterResourceType.SCRIPT }.map { it.key.host }
            .filter { MainCspSettings.scriptHost(it.value) != null && it.value != android.net.Uri.parse(target.origin).host }
        val candidates = (selected + observed).toMutableSet()
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val padding = (16 * resources.displayMetrics.density).toInt()
            setPadding(padding, padding, padding, padding)
        }
        column.addView(TextView(context).apply { text = target.origin + "\n" + context.getString(R.string.main_csp_hosts_help) })
        val permissions = profile.mainCsp.permissions(target)
        val inline = CheckBox(context).apply {
            id = R.id.main_csp_inline; setText(R.string.main_csp_inline); isChecked = permissions.inline
        }
        val own = CheckBox(context).apply {
            id = R.id.main_csp_own_origin; setText(R.string.main_csp_own_origin); isChecked = permissions.ownOrigin
        }
        column.addView(inline); column.addView(own)
        column.addView(TextView(context).apply { setText(R.string.main_csp_evidence_help) })
        val rows = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        fun render() {
            rows.removeAllViews()
            if (candidates.isEmpty()) rows.addView(TextView(context).apply { setText(R.string.main_csp_hosts_empty) })
            candidates.sortedBy { it.value }.forEach { host ->
                rows.addView(CheckBox(context).apply {
                    contentDescription = host.value; isChecked = host in selected
                    val evidence = CspScriptHostFeedback.from(page, observation, host)
                    val requestText = when {
                        evidence == null -> context.getString(R.string.main_csp_evidence_unavailable)
                        evidence.requests == 0L -> context.getString(R.string.main_csp_not_observed) +
                            if (observation.omitted > 0) context.getString(R.string.main_csp_observation_capped) else ""
                        else -> context.getString(R.string.main_csp_request_evidence, evidence.requests, evidence.adBlockDenials, evidence.noScriptDenials)
                    }
                    fun updateLabel() {
                        text = host.value + "\n" + context.getString(R.string.main_csp_draft_permission,
                            context.getString(if (isChecked) R.string.main_csp_allow else R.string.main_csp_block)) + " · " + requestText
                    }
                    updateLabel()
                    setOnCheckedChangeListener { button, checked ->
                        if (checked && selected.size >= 64) {
                            button.isChecked = false
                            Toast.makeText(context, R.string.main_csp_hosts_limit, Toast.LENGTH_SHORT).show()
                        } else if (checked) selected.add(host) else selected.remove(host)
                        updateLabel()
                    }
                })
            }
        }
        render()
        column.addView(ScrollView(context).apply { addView(rows) }, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, (160 * resources.displayMetrics.density).toInt()))
        val input = com.squirrelly.slimbrowser.ui.bottomscreen.IdleAwareEditText(context).apply {
            id = R.id.main_csp_host_input
            setHint(R.string.main_csp_host_hint); setSingleLine(true)
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        }
        column.addView(input)
        column.addView(com.google.android.material.button.MaterialButton(context).apply {
            id = R.id.main_csp_host_add
            setText(R.string.main_csp_host_add)
            setOnClickListener {
                val host = MainCspSettings.scriptHost(input.text.toString())
                when {
                    host == null -> input.error = context.getString(R.string.main_csp_host_invalid)
                    MainCspSettings.isOwnHost(target, host) -> input.error = context.getString(R.string.main_csp_host_use_own)
                    host !in selected && selected.size >= 64 -> input.error = context.getString(R.string.main_csp_hosts_limit)
                    else -> { selected.add(host); candidates.add(host); input.text?.clear(); render() }
                }
            }
        })
        confirmation?.dismiss()
        confirmation = moduleAlertBuilder(context).setTitle(R.string.main_csp_hosts)
            .setView(ScrollView(context).apply { addView(column) }).setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.privacy_apply) { _, _ ->
                if (closed || site != target || page.tabId != capturedTab) return@setPositiveButton
                val chosen = selected.toSet()
                val permissionsDraft = profile.mainCsp.permissions(target).copy(inline = inline.isChecked, ownOrigin = own.isChecked)
                confirmPolicyChange { origin, _ -> profile.setMainCsp(origin, MainCspLevel.CUSTOM, chosen, permissionsDraft); renderCsp() }
            }.showInHost()
    }

    private fun showSavedHides() {
        val context = moduleDialogContext(this.context)
        val target = site ?: return
        val state = profile.savedHides.site(target)
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val p = (12 * resources.displayMetrics.density).toInt(); setPadding(p, p, p, p)
        }
        column.addView(TextView(context).apply {
            text = target.origin + "\n" + context.getString(R.string.inspector_saved_state, state.rules.size,
                context.getString(if (state.enabled) R.string.inspector_saved_enabled else R.string.inspector_saved_disabled)) +
                "\n" + context.getString(R.string.inspector_saved_help) + "\n" + context.getString(R.string.inspector_saved_interaction_state,
                    context.getString(if (state.restoreInteraction) R.string.inspector_saved_enabled else R.string.inspector_saved_disabled))
        })
        fun action(label: String, enabled: Boolean = true, actionId: Int = View.NO_ID, command: () -> Unit) {
            column.addView(com.google.android.material.button.MaterialButton(context).apply {
                id = actionId; text = label; isEnabled = enabled; setOnClickListener { if (!closed && site == target) command() }
            })
        }
        action(context.getString(if (state.enabled) R.string.inspector_saved_disable else R.string.inspector_saved_enable), state.rules.isNotEmpty() || state.restoreInteraction, R.id.inspector_saved_toggle) {
            confirmPolicyChange { origin, _ -> profile.enableElementHides(origin, !state.enabled) }
        }
        action(context.getString(if (state.restoreInteraction) R.string.inspector_saved_interaction_disable else R.string.inspector_saved_interaction_enable), actionId = R.id.inspector_saved_interaction) {
            confirmPolicyChange { origin, _ -> profile.restorePageInteraction(origin, !state.restoreInteraction) }
        }
        for (rule in state.rules) action(context.getString(R.string.inspector_saved_remove, rule.label)) {
            confirmPolicyChange { origin, _ -> profile.removeElementHide(origin, rule) }
        }
        action(context.getString(R.string.inspector_saved_reset), actionId = R.id.inspector_saved_reset) {
            confirmPolicyChange { origin, _ -> profile.resetElementHides(origin) }
        }
        confirmation?.dismiss()
        confirmation = moduleAlertBuilder(context).setTitle(R.string.inspector_saved_manage)
            .setView(ScrollView(context).apply { addView(column) }).setPositiveButton(android.R.string.ok, null).showInHost()
    }

    private fun renderStatus() {
        val editable = site != null && profile.canEdit
        val redditApplied = RedditPageFix.isApplied(site, profile.savedHides.site(site))
        redditFix.visibility = if (RedditPageFix.supports(site)) View.VISIBLE else View.GONE
        redditFixSummary.visibility = redditFix.visibility
        redditFix.setText(if (redditApplied) R.string.reddit_fix_applied else R.string.reddit_fix_apply)
        redditFix.isEnabled = editable && !redditApplied
        modes.isEnabled = editable
        temporary.isEnabled = editable && !page.tabId.isNullOrBlank()
        apply.isEnabled = editable
        reset.isEnabled = editable
        noScriptModes.isEnabled = editable
        noScriptTemporary.isEnabled = editable && !page.tabId.isNullOrBlank()
        noScriptApply.isEnabled = editable
        noScriptReset.isEnabled = editable
        playbackModes.isEnabled = editable
        playbackApply.isEnabled = editable
        val noScriptEnabled = ContentPolicyResolver.mode(profile.store.snapshot, site, page.tabId, BlockingEngine.NOSCRIPT).enabled
        contentEdit.isEnabled = editable && noScriptEnabled
        savedHosts.isEnabled = editable && noScriptEnabled
        if (!profile.canEdit) {
            status.setText(R.string.privacy_storage_error)
            noScriptStatus.setText(R.string.privacy_storage_error)
            playbackStatus.setText(R.string.privacy_storage_error)
            return
        }
        val effective = ContentPolicyResolver.mode(profile.store.snapshot, site, page.tabId, BlockingEngine.ADBLOCK)
        val snapshot = profile.store.snapshot
        val playbackOverride = snapshot.sites[site]?.playbackWithoutGestureMode ?: SiteMode.INHERIT
        val playbackSource = when {
            playbackOverride == SiteMode.INHERIT -> R.string.privacy_source_global
            profile.incognito -> R.string.privacy_source_private_site
            else -> R.string.privacy_source_site
        }
        val playbackLabel = if (ContentPolicyResolver.allowsPlaybackWithoutGesture(snapshot, site))
            R.string.settings_playback_site_allow else R.string.settings_playback_site_require
        playbackStatus.text = context.getString(R.string.settings_playback_site_status,
            context.getString(playbackLabel), context.getString(playbackSource))
        val source = when (effective.source) {
            PolicySource.GLOBAL -> R.string.privacy_source_global
            PolicySource.SITE -> if (profile.incognito) R.string.privacy_source_private_site else R.string.privacy_source_site
            PolicySource.TEMPORARY -> R.string.privacy_source_temporary
        }
        status.text = context.getString(R.string.privacy_effective_adblock,
            context.getString(if (effective.enabled) R.string.privacy_on else R.string.privacy_off), context.getString(source))
        val noScript = ContentPolicyResolver.mode(profile.store.snapshot, site, page.tabId, BlockingEngine.NOSCRIPT)
        val noScriptSource = when (noScript.source) {
            PolicySource.GLOBAL -> R.string.privacy_source_global
            PolicySource.SITE -> if (profile.incognito) R.string.privacy_source_private_site else R.string.privacy_source_site
            PolicySource.TEMPORARY -> R.string.privacy_source_temporary
        }
        noScriptStatus.text = context.getString(R.string.privacy_effective_noscript,
            context.getString(if (noScript.enabled) R.string.privacy_on else R.string.privacy_off), context.getString(noScriptSource),
            context.getString(if (BrowserNoScriptPolicy.javaScriptEnabled(profile.store.snapshot, page)) R.string.privacy_scripts_allowed else R.string.privacy_scripts_blocked))
        contentStatus.text = ControlledContent.values().joinToString("\n") { type ->
            val decision = ContentPolicyResolver.content(profile.store.snapshot, site, page.tabId, null, type)
            "${contentLabel(type)}: ${decision.permission} · ${decision.source}"
        }
    }

    private fun contentLabel(type: ControlledContent): String = context.getString(when (type) {
        ControlledContent.SCRIPT -> R.string.privacy_content_script
        ControlledContent.FRAME -> R.string.privacy_content_frame
        ControlledContent.FONT -> R.string.privacy_content_font
        ControlledContent.MEDIA -> R.string.privacy_content_media
    })

    private fun editPermission(type: ControlledContent, host: ResourceHost? = null, observedPage: ObservationPage? = null) {
        val context = moduleDialogContext(this.context)
        if (closed) return
        val target = site ?: return
        val captured = page
        if (!profile.canEdit || !ContentPolicyResolver.mode(profile.store.snapshot, target, page.tabId, BlockingEngine.NOSCRIPT).enabled) return
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val padding = (16 * resources.displayMetrics.density).toInt()
            setPadding(padding, padding, padding, padding)
        }
        val choices = Spinner(context).apply {
            id = R.id.privacy_permission_choice
            adapter = ArrayAdapter(context, android.R.layout.simple_spinner_dropdown_item,
                listOf(R.string.privacy_permission_inherit, R.string.privacy_permission_allow, R.string.privacy_permission_block).map { context.getString(it) })
        }
        val tabOnly = CheckBox(context).apply {
            id = R.id.privacy_permission_temporary
            setText(R.string.privacy_temporary); isEnabled = !captured.tabId.isNullOrBlank()
        }
        fun draft() {
            val snapshot = profile.store.snapshot
            val policy = if (tabOnly.isChecked) captured.tabId?.let { snapshot.temporary[TemporaryPolicyKey(it, target)] } else snapshot.sites[target]
            val value = if (host == null) policy?.contentOverrides?.get(type) else policy?.resourceOverrides?.get(ResourcePermissionKey(host, type))
            choices.setSelection(when (value) { null -> 0; ContentPermission.ALLOW -> 1; ContentPermission.BLOCK -> 2 })
        }
        draft(); tabOnly.setOnCheckedChangeListener { _, _ -> draft() }
        column.addView(TextView(context).apply {
            val effective = ContentPolicyResolver.content(profile.store.snapshot, target, captured.tabId, host, type)
            text = "${target.origin}\n${host?.value ?: contentLabel(type)}: ${effective.permission} · ${effective.source}\n" +
                context.getString(if (host != null && type == ControlledContent.SCRIPT) R.string.privacy_external_scripts_help else R.string.privacy_request_permissions_help)
        })
        column.addView(choices); column.addView(tabOnly)
        column.addView(TextView(context).apply { setText(R.string.privacy_reload_warning) })
        confirmation?.dismiss()
        confirmation = moduleAlertBuilder(context).setTitle(if (host == null) contentLabel(type) else "${host.value} · ${contentLabel(type)}")
            .setView(column).setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.privacy_apply) { _, _ ->
                if (closed || captured.tabId != page.tabId || site != target ||
                    (observedPage != null && profile.observedResources.snapshot().page != observedPage)) return@setPositiveButton
                val permission = when (choices.selectedItemPosition) { 1 -> ContentPermission.ALLOW; 2 -> ContentPermission.BLOCK; else -> null }
                try { profile.setContentPermission(target, captured.tabId, type, permission, tabOnly.isChecked, host) }
                catch (_: RuntimeException) { Toast.makeText(context, R.string.privacy_edit_error, Toast.LENGTH_LONG).show(); return@setPositiveButton }
                onReload()
            }.showInHost()
    }

    private fun showHostPermissions() {
        if (closed) return
        val target = site ?: return
        val tab = page.tabId
        val snapshot = profile.store.snapshot
        val saved = snapshot.sites[target]?.resourceOverrides.orEmpty()
        val temporary = page.tabId?.let { snapshot.temporary[TemporaryPolicyKey(it, target)]?.resourceOverrides }.orEmpty()
        val keys = (saved.keys + temporary.keys).sortedWith(compareBy({ it.host.value }, { it.content.name }))
        if (keys.isEmpty()) { Toast.makeText(context, R.string.privacy_no_host_permissions, Toast.LENGTH_SHORT).show(); return }
        confirmation?.dismiss()
        confirmation = moduleAlertBuilder(context).setTitle(R.string.privacy_host_permissions)
            .setItems(keys.map { "${it.host.value} · ${contentLabel(it.content)}\nSaved: ${saved[it] ?: "inherit"} · Tab: ${temporary[it] ?: "inherit"}" }.toTypedArray()) { _, index ->
                if (!closed && target == site && tab == page.tabId) editPermission(keys[index].content, keys[index].host)
            }.showInHost()
    }

    private fun renderResources() {
        resourceRows.removeAllViews()
        val snapshot = profile.observedResources.snapshot()
        if (resourcePage != snapshot.page) { resourcePage = snapshot.page; showAllResources = false }
        if (site == null || page.tabId == null || snapshot.page?.site != site || snapshot.page?.tabId != page.tabId) {
            resourcesStatus.setText(R.string.privacy_no_observations); return
        }
        val visible = snapshot.rows.sortedByDescending { it.adBlockBlocked + it.noScriptBlocked }.take(if (showAllResources) 128 else 64)
        resourcesStatus.text = context.getString(R.string.privacy_observed_count, visible.size, snapshot.rows.size, snapshot.omitted)
        visible.forEach { row ->
            val type = BrowserNoScriptPolicy.controlled(row.key.type)
            resourceRows.addView(com.google.android.material.button.MaterialButton(context).apply {
                isAllCaps = false
                val evidence = when (row.key.evidence) {
                    FilterRequestClassifier.Evidence.MAIN_DOCUMENT -> "main document"
                    FilterRequestClassifier.Evidence.FETCH_DESTINATION -> "request destination hint"
                    FilterRequestClassifier.Evidence.REQUEST_HEADER -> "request header hint"
                    FilterRequestClassifier.Evidence.URL_EXTENSION -> "inferred from URL extension"
                    FilterRequestClassifier.Evidence.UNKNOWN -> "unknown type"
                }
                text = "${row.key.host.value} · ${row.key.type} · $evidence\n" +
                    "Observed ${row.observed} · AdBlock blocked ${row.adBlockBlocked} · NoScript blocked ${row.noScriptBlocked} · Both ${row.bothBlocked}\n" +
                    "Last: AdBlock ${row.lastAdBlockReason} · NoScript ${row.lastNoScript.permission} (${row.lastNoScript.source})" +
                    (row.source?.let { "\n$it:${row.line ?: "?"}" } ?: "")
                isEnabled = type != null && profile.canEdit && ContentPolicyResolver.mode(profile.store.snapshot, site, page.tabId, BlockingEngine.NOSCRIPT).enabled
                setOnClickListener { if (type != null) editPermission(type, row.key.host, snapshot.page) }
            })
        }
        if (visible.size < snapshot.rows.size) resourceRows.addView(com.google.android.material.button.MaterialButton(context).apply {
            setText(R.string.privacy_observed_show_all)
            setOnClickListener { showAllResources = true; renderResources() }
        })
    }

    private fun renderNoScriptDraft() {
        val snapshot = profile.store.snapshot
        val key = site
        val stored = if (noScriptTemporary.isChecked && key != null && !page.tabId.isNullOrBlank())
            snapshot.temporary[TemporaryPolicyKey(page.tabId!!, key)] else snapshot.sites[key]
        noScriptModes.setSelection((stored?.noScriptMode ?: SiteMode.INHERIT).ordinal)
    }

    private fun renderPlaybackDraft() {
        playbackModes.setSelection((profile.store.snapshot.sites[site]?.playbackWithoutGestureMode
            ?: SiteMode.INHERIT).ordinal)
    }

    private fun confirmApply(resetSite: Boolean, engine: BlockingEngine = BlockingEngine.ADBLOCK) {
        val mode = SiteMode.values()[(if (engine == BlockingEngine.ADBLOCK) modes else noScriptModes).selectedItemPosition]
        val tabOnly = (if (engine == BlockingEngine.ADBLOCK) temporary else noScriptTemporary).isChecked
        confirmPolicyChange { target, captured ->
            if (engine == BlockingEngine.ADBLOCK) {
                if (resetSite) profile.resetAdBlock(target)
                else profile.setAdBlockMode(target, captured.tabId, mode, tabOnly)
            } else {
                if (resetSite) profile.resetNoScript(target)
                else profile.setNoScriptMode(target, captured.tabId, mode, tabOnly)
            }
        }
    }

    private fun confirmPolicyChange(message: Int = R.string.privacy_reload_warning, change: (SiteKey, BrowserPageContext) -> Unit) {
        val target = site ?: return
        val captured = page
        confirmation?.dismiss()
        confirmation = moduleAlertBuilder(context).setTitle(R.string.privacy_reload_title)
            .setMessage(message)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.privacy_reload) { _, _ ->
                // Site policy is origin-scoped; same-site path/query changes must not
                // silently discard a confirmed choice. Other tabs/origins remain guarded.
                if (closed || captured.tabId != page.tabId || site != target) return@setPositiveButton
                try {
                    change(target, captured)
                } catch (_: RuntimeException) {
                    Toast.makeText(context, R.string.privacy_edit_error, Toast.LENGTH_LONG).show()
                    return@setPositiveButton
                }
                renderDraft()
                renderNoScriptDraft()
                renderPlaybackDraft()
                onReload()
            }.showInHost()
    }

    /** Attach to this view's window, including a Presentation on a different display. */
    private fun AlertDialog.Builder.showInHost(inlineDisplayBounds: Boolean = false): AlertDialog {
        check(isAttachedToWindow) { "Site controls must be attached before opening an editor" }
        return create().also { dialog ->
            dialog.window?.apply {
                setType(android.view.WindowManager.LayoutParams.TYPE_APPLICATION_ATTACHED_DIALOG)
                // A Settings editor can itself be an attached sheet: attach to its
                // top-level host rather than creating an unsupported subwindow of a subwindow.
                attributes = attributes.apply { token = applicationWindowToken }
                if (profile.incognito) addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
            }
            dialog.show()
            // Give the long inline editor explicit host-display bounds. Floating attached
            // dialogs can disagree about painted and touch coordinates over a module sheet.
            if (inlineDisplayBounds) dialog.window?.setLayout(
                android.view.WindowManager.LayoutParams.MATCH_PARENT,
                android.view.WindowManager.LayoutParams.MATCH_PARENT
            )
        }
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
