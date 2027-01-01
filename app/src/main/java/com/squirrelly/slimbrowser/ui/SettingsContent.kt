package com.squirrelly.slimbrowser.ui

import android.content.Context
import android.content.ContextWrapper
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.DefaultLifecycleObserver
import android.text.format.DateUtils
import android.view.View
import android.widget.Button
import android.widget.TextView
import com.squirrelly.slimbrowser.R
import com.squirrelly.slimbrowser.network.NetworkManager
import com.squirrelly.slimbrowser.network.ReleaseCheck
import com.squirrelly.slimbrowser.network.ReleaseUpdateClient
import com.squirrelly.slimbrowser.network.ApkUpdateDownload
import com.squirrelly.slimbrowser.network.ApkUpdateVerifier
import java.text.NumberFormat
import kotlinx.coroutines.*
import android.net.Uri
import android.widget.Toast
import com.squirrelly.slimbrowser.privacy.*
import com.squirrelly.slimbrowser.ui.bottomscreen.SiteControlsView
import com.squirrelly.slimbrowser.ui.bottomscreen.ModuleDisplayPreferences
import com.squirrelly.slimbrowser.ui.bottomscreen.BatteryEstimateMethod
import com.squirrelly.slimbrowser.ui.bottomscreen.batteryRefreshLabel
import com.squirrelly.slimbrowser.ui.bottomscreen.labelRes

/** Shared settings behavior, independent of Activity, sheet or secondary-display placement. */
class SettingsContent(
    context: Context,
    private val owner: LifecycleOwner,
    private val privacyProfile: PrivacyProfile,
    private val page: androidx.lifecycle.LiveData<BrowserPageContext>,
    private val onClose: () -> Unit,
    private val onCurrentSite: (() -> Unit)? = null,
    private val onSettingsChanged: () -> Unit = {},
    private val moduleSettings: ((String, View) -> Unit)? = null
) : ContextWrapper(SettingsUi.context(context)), AutoCloseable {
    val view: View = android.view.LayoutInflater.from(this).inflate(R.layout.activity_settings, null, false)
    private val popupContext get() = com.squirrelly.slimbrowser.ui.bottomscreen.moduleDialogContext(this)
    private val dialogs = mutableSetOf<android.app.Dialog>()
    private var closed = false
    private val observer = object : DefaultLifecycleObserver {
        override fun onDestroy(owner: LifecycleOwner) = close()
    }
    private fun <T : View> findViewById(id: Int): T = view.findViewById(id)

    private val settingsScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val releaseUpdates by lazy { (applicationContext as? com.squirrelly.slimbrowser.App)?.releaseUpdateClient ?: ReleaseUpdateClient() }
    private var updateCheck: Job? = null
    private var changingSources = false
    private lateinit var tvStatus: TextView
    private lateinit var tvProgress: TextView
    private lateinit var tvCurrentDns: TextView
    private lateinit var btnUpdate: Button
    private lateinit var btnChangeDns: Button
    private lateinit var btnTestDns: Button
    private lateinit var filterUpdater: com.squirrelly.slimbrowser.network.FilterUpdateClient
    private var cspProbe: ScriptPolicyProbe? = null
    private var cspProbeDialog: androidx.appcompat.app.AlertDialog? = null

    private lateinit var navigation: SettingsNavigation
    private var batteryDiagnostics: com.squirrelly.slimbrowser.ui.bottomscreen.ModuleBatteryStatus? = null

    init {
        val isIncognito = privacyProfile.incognito
        configureSections()
        findViewById<View>(R.id.btnModuleDisplay).setOnClickListener { showModuleDisplaySettings() }
        configurePlaybackPolicy()
        owner.lifecycle.addObserver(observer)
        tvStatus = findViewById(R.id.tvStatus)
        tvProgress = findViewById(R.id.tvProgress)
        tvCurrentDns = findViewById(R.id.tvCurrentDns)
        btnUpdate = findViewById(R.id.btnUpdateBlocklist)
        btnChangeDns = findViewById(R.id.btnChangeDns)
        btnTestDns = findViewById(R.id.btnTestDns)
        btnTestDns.text = "Test current connection"

        findViewById<View>(R.id.btnCloseSettings).setOnClickListener {
            onClose()
        }

        // Private scope is described in text; keep the same readable DayNight surface.
        if (isIncognito) findViewById<TextView>(R.id.settings_scope_notice).setText(R.string.privacy_private_session_help)

        btnUpdate.setOnClickListener {
            if (filterUpdater.updating) {
                filterUpdater.cancel()
                refreshUI()
            } else {
                startUpdate()
            }
        }

        // Data Saver Switch
        val prefs = getSharedPreferences("app_prefs", MODE_PRIVATE)
        val switchBlockImages = findViewById<com.google.android.material.switchmaterial.SwitchMaterial>(R.id.switchBlockImages)

        if (switchBlockImages != null) {
            switchBlockImages.isChecked = prefs.getBoolean("block_images", false)
            switchBlockImages.setOnCheckedChangeListener { _, isChecked ->
                prefs.edit().putBoolean("block_images", isChecked).apply()
            }
        }
        // SPLIT PREFS: NetworkManager uses "slimbrowser_prefs"
        val adPrefs = getSharedPreferences("slimbrowser_prefs", MODE_PRIVATE)

        // Master AdBlock Switch
        val switchEnableAdBlock = findViewById<com.google.android.material.switchmaterial.SwitchMaterial>(R.id.switchEnableAdBlock)
        val switchAutoUpdate = findViewById<com.google.android.material.switchmaterial.SwitchMaterial>(R.id.switchAutoUpdate)

        if (switchEnableAdBlock != null) {
            val isEnabled = privacyProfile.store.snapshot.global.adBlockEnabledByDefault
            switchEnableAdBlock.isChecked = isEnabled
            switchEnableAdBlock.isEnabled = privacyProfile.canEdit

            // Initial Visibility
            val visibility = View.VISIBLE // Site overrides can enable AdBlock even when the default is off.
            switchAutoUpdate?.visibility = visibility
            btnUpdate.visibility = visibility
            tvStatus.visibility = visibility

            switchEnableAdBlock.setOnCheckedChangeListener { _, isChecked ->
                if (privacyProfile.store.snapshot.global.adBlockEnabledByDefault != isChecked) {
                    try { privacyProfile.setAdBlockDefault(isChecked) }
                    catch (_: RuntimeException) {
                        switchEnableAdBlock.isChecked = privacyProfile.store.snapshot.global.adBlockEnabledByDefault
                        Toast.makeText(this, R.string.privacy_edit_error, Toast.LENGTH_LONG).show()
                    }
                }
            }
        }

        findViewById<com.google.android.material.switchmaterial.SwitchMaterial>(R.id.switchEnableNoScript).apply {
            isChecked = privacyProfile.store.snapshot.global.noScriptEnabledByDefault
            isEnabled = privacyProfile.canEdit
            setOnCheckedChangeListener { _, checked ->
                if (privacyProfile.store.snapshot.global.noScriptEnabledByDefault != checked) {
                    try { privacyProfile.setNoScriptDefault(checked) }
                    catch (_: RuntimeException) {
                        isChecked = privacyProfile.store.snapshot.global.noScriptEnabledByDefault
                        Toast.makeText(this@SettingsContent, R.string.privacy_edit_error, Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
        val contentDefaults = findViewById<View>(R.id.btnNoScriptDefaults)
        findViewById<View>(R.id.btnCspScriptCheck).setOnClickListener { showCspScriptCheck() }
        findViewById<View>(R.id.btnDocumentStartCspCheck).setOnClickListener { showCspScriptCheck(documentStart = true) }
        privacyProfile.state.observe(owner) {
            contentDefaults.isEnabled = privacyProfile.canEdit && it.global.noScriptEnabledByDefault
        }
        contentDefaults.setOnClickListener {
            val types = ControlledContent.values()
            val labels = listOf(R.string.privacy_content_script, R.string.privacy_content_frame, R.string.privacy_content_font, R.string.privacy_content_media)
            com.squirrelly.slimbrowser.ui.bottomscreen.moduleAlertBuilder(this).setTitle(R.string.privacy_content_defaults)
                .setItems(types.mapIndexed { index, type -> "${getString(labels[index])}: ${privacyProfile.store.snapshot.global.permission(type)}" }.toTypedArray()) { _, index ->
                    val type = types[index]
                    com.squirrelly.slimbrowser.ui.bottomscreen.moduleAlertBuilder(this).setTitle(getString(labels[index]))
                        .setItems(arrayOf(getString(R.string.privacy_permission_allow), getString(R.string.privacy_permission_block))) { _, choice ->
                            try { privacyProfile.setContentDefault(type, if (choice == 0) ContentPermission.ALLOW else ContentPermission.BLOCK) }
                            catch (_: RuntimeException) { Toast.makeText(this, R.string.privacy_edit_error, Toast.LENGTH_LONG).show() }
                        }.showOwned()
                }.showOwned()
        }
        findViewById<com.google.android.material.switchmaterial.SwitchMaterial>(R.id.switchQueueNavigation).apply {
            isChecked = privacyProfile.queueAutomaticNavigations
            setOnCheckedChangeListener { _, checked -> privacyProfile.setQueueAutomaticNavigations(checked) }
        }
        val site = page.value?.url?.let { SiteKey.fromUrl(it) }
        findViewById<View>(R.id.btnCurrentSitePolicy).apply {
            isEnabled = site != null
            setOnClickListener { if (onCurrentSite != null) onCurrentSite.invoke() else page.value?.let { current -> current.url?.let { SiteKey.fromUrl(it) }?.let { showSiteControls(it, current.tabId) } } }
            page.observe(owner) { isEnabled = it.url?.let { url -> SiteKey.fromUrl(url) } != null }
        }
        findViewById<View>(R.id.btnSavedSitePolicies).setOnClickListener {
            val sites = privacyProfile.store.snapshot.sites.filterValues { it != SiteContentPolicy() }.keys.sortedBy { it.origin }
            if (sites.isEmpty()) Toast.makeText(this, R.string.privacy_no_saved_sites, Toast.LENGTH_SHORT).show()
            else com.squirrelly.slimbrowser.ui.bottomscreen.moduleAlertBuilder(this).setTitle(R.string.privacy_saved_sites)
                .setItems(sites.map { it.origin }.toTypedArray()) { _, index ->
                    val target = sites[index]
                    val current = page.value
                    showSiteControls(target, if (target == current?.url?.let { SiteKey.fromUrl(it) }) current.tabId else null)
                }.showOwned()
        }
        if (!privacyProfile.canEdit) findViewById<TextView>(R.id.tvPrivacyNotice).setText(R.string.privacy_storage_error)

        // Auto Update Blocklist Switch
        if (switchAutoUpdate != null) {
            switchAutoUpdate.isChecked = adPrefs.getBoolean("auto_update_blocklist", true)
            switchAutoUpdate.setOnCheckedChangeListener { _, isChecked ->
                adPrefs.edit().putBoolean("auto_update_blocklist", isChecked).apply()
            }
        }

        findViewById<Button>(R.id.btnTheme).apply {
            fun updateLabel() { text = "Accent color · "+OledTheme.palette(this@SettingsContent).label+" ▾" }
            updateLabel()
            setOnClickListener { anchor ->
                androidx.appcompat.widget.PopupMenu(this@SettingsContent, anchor).apply {
                    OledTheme.Accent.entries.forEachIndexed { index, accent ->
                        menu.add(0, index, index, accent.label).apply { isCheckable = true; isChecked = !OledTheme.isCustom(this@SettingsContent) && accent == OledTheme.selected(this@SettingsContent) }
                    }
                    menu.add(0, OledTheme.Accent.entries.size, OledTheme.Accent.entries.size, "Custom color…").apply {
                        isCheckable = true; isChecked = OledTheme.isCustom(this@SettingsContent)
                    }
                    menu.setGroupCheckable(0, true, true)
                    setOnMenuItemClickListener { item ->
                        if (item.itemId == OledTheme.Accent.entries.size) {
                            showCustomAccent { updateLabel() }
                            return@setOnMenuItemClickListener true
                        }
                        OledTheme.select(this@SettingsContent, OledTheme.Accent.entries[item.itemId])
                        updateLabel()
                        OledTheme.refresh(view)
                        true
                    }
                    show()
                }
            }
        }

        OledTheme.refresh(view)

        findViewById<View>(R.id.btnChangeDns).visibility = View.GONE
        (findViewById<View>(R.id.btnChangeDns).parent as? View)?.visibility = View.GONE
        renderDnsChoices()

        // Privacy Controls
        findViewById<Button>(R.id.btnClearCache).setOnClickListener {
            clearBrowserCache()
            android.widget.Toast.makeText(this, "Cache Cleared", android.widget.Toast.LENGTH_SHORT).show()
        }

        findViewById<Button>(R.id.btnClearCookies).setOnClickListener {
            android.webkit.CookieManager.getInstance().removeAllCookies(null)
            android.webkit.CookieManager.getInstance().flush()
            android.widget.Toast.makeText(this, "Cookies Cleared", android.widget.Toast.LENGTH_SHORT).show()
        }

        findViewById<Button>(R.id.btnClearHistory).setOnClickListener {
             // 1. Clear Correct SQLite Database
             val isIncog = privacyProfile.incognito
             val historyDbName = if (isIncog) "history_incognito.db" else "history.db"
             com.squirrelly.slimbrowser.data.HistoryManager(this, historyDbName).clearHistory()

             // 2. Clear WebView backstack flag
             prefs.edit().putBoolean("clear_history_flag", true).apply()
             val msg = if (isIncog) "Incognito History Cleared" else "History Cleared"
             android.widget.Toast.makeText(this, msg, android.widget.Toast.LENGTH_SHORT).show()
        }

        // Clear Blocklist
        findViewById<Button>(R.id.btnClearBlocklist).setOnClickListener {
            com.squirrelly.slimbrowser.ui.bottomscreen.moduleAlertBuilder(this)
                .setTitle("Clear AdBlock Rules?")
                .setMessage("This will remove all downloaded blocklists and clear the browser cache to ensure changes take effect.")
                .setPositiveButton("Clear") { _, _ ->
                    NetworkManager.clearBlocklist(this)
                    clearBrowserCache() // FIX GHOST BLOCKING
                    refreshUI()
                    android.widget.Toast.makeText(this, "Rules & Cache Cleared", android.widget.Toast.LENGTH_SHORT).show()
                }
                .setNegativeButton("Cancel", null)
                .showOwned()
        }

        // Manage Custom Sources
        findViewById<Button>(R.id.btnManageSources).setOnClickListener {
            showManageSourcesDialog()
        }

        btnChangeDns.setOnClickListener {
            showDnsSelectionDialog()
        }

        btnTestDns.setOnClickListener {
            testDnsConnection()
        }

        findViewById<Button>(R.id.btnRequestTrace).setOnClickListener { showRequestTrace() }
        findViewById<Button>(R.id.btnFilteringLicenses).setOnClickListener {
            val licenses = listOf(
                R.string.settings_license_project to listOf("GPL-3.0.txt"),
                R.string.settings_license_android to listOf("android-runtime-notices.txt", "Apache-2.0.txt"),
                R.string.settings_license_native to listOf("filtering-notices.txt")
            )
            com.squirrelly.slimbrowser.ui.bottomscreen.moduleAlertBuilder(this)
                .setTitle(R.string.settings_open_source_licenses)
                .setItems(licenses.map { getString(it.first) }.toTypedArray()) { _, index ->
                    val (title, files) = licenses[index]
                    val notice = TextView(popupContext).apply {
                        setTextIsSelectable(true)
                        setPadding(24, 12, 24, 12)
                        text = files.joinToString("\n\n") { file ->
                            assets.open(file).bufferedReader().use { it.readText() }
                        }
                    }
                    com.squirrelly.slimbrowser.ui.bottomscreen.moduleAlertBuilder(this)
                        .setTitle(title)
                        .setView(android.widget.ScrollView(popupContext).apply { addView(notice) })
                        .setPositiveButton(android.R.string.ok, null).showOwned()
                }
                .setPositiveButton(android.R.string.ok, null).showOwned()
        }
        filterUpdater = com.squirrelly.slimbrowser.network.FilterUpdateClient(this,
            changed = { refreshUI() },
            progress = { tvProgress.visibility = View.VISIBLE; tvProgress.text = it },
            finished = { success ->
                Toast.makeText(this, if (success) "Filter sources updated. Reload the page to apply."
                    else "Update incomplete. See source details.", Toast.LENGTH_LONG).show()
            }, privateReader = privacyProfile.incognito)
        settingsScope.launch {
            withContext(Dispatchers.IO) { NetworkManager.initializeFilters(applicationContext) }
            filterUpdater.connect()
            refreshUI()
        }
        refreshUI()
    }

    private fun showManageSourcesDialog(advanced: Boolean = false) {
        val dialog = com.squirrelly.slimbrowser.ui.bottomscreen.moduleSheetDialog(this)
        val view = android.view.LayoutInflater.from(dialog.context).inflate(R.layout.dialog_adblock_sources, null)
        dialog.setContentView(view)

        val btnAdd = view.findViewById<Button>(R.id.btnAddAdBlockSource)
        btnAdd.visibility = if (advanced) View.VISIBLE else View.GONE
        btnAdd.isEnabled = !privacyProfile.incognito
        btnAdd.setOnClickListener {
            dialog.dismiss()
            showAddSourceDialog()
        }

        val rv = view.findViewById<androidx.recyclerview.widget.RecyclerView>(R.id.rvAdBlockSources)
        val sources = NetworkManager.getAllSources(this)

        rv.layoutManager = androidx.recyclerview.widget.LinearLayoutManager(this)
        rv.adapter = object : androidx.recyclerview.widget.RecyclerView.Adapter<AdBlockViewHolder>() {
            override fun onCreateViewHolder(parent: android.view.ViewGroup, viewType: Int): AdBlockViewHolder {
                val itemView = android.view.LayoutInflater.from(dialog.context).inflate(R.layout.item_adblock_source, parent, false)
                return AdBlockViewHolder(itemView)
            }

            override fun onBindViewHolder(holder: AdBlockViewHolder, position: Int) {
                val source = sources[position]
                holder.tvName.text = source.name
                val report = NetworkManager.getSourceReports(this@SettingsContent)[source.url]
                holder.tvUrl.text = source.url + (report?.let {
                    "\n${it.status}: ${it.accepted} supported, ${it.skipped} skipped" +
                        (it.message?.let { message -> "\n$message" } ?: "")
                } ?: "\nDisabled or cleared")
                holder.switchEnabled.isEnabled = !privacyProfile.incognito && !changingSources && !filterUpdater.updating

                holder.switchEnabled.setOnCheckedChangeListener(null) // PREVENT RECYCLING TRIGGER
                holder.switchEnabled.isChecked = NetworkManager.isSourceEnabled(this@SettingsContent, source.url)
                holder.switchEnabled.setOnCheckedChangeListener { _, isChecked ->
                    if (changingSources) return@setOnCheckedChangeListener
                    changingSources = true
                    btnAdd.isEnabled = false
                    holder.switchEnabled.isEnabled = false
                    notifyDataSetChanged()
                    refreshUI()
                    settingsScope.launch {
                        try {
                            withContext(Dispatchers.IO) { NetworkManager.setSourceEnabled(applicationContext, source.url, isChecked) }
                        } catch (cancel: CancellationException) { throw cancel }
                        catch (_: RuntimeException) {
                            Toast.makeText(this@SettingsContent, "Could not apply source selection. Reopen Settings and retry.", Toast.LENGTH_LONG).show()
                        } finally {
                            changingSources = false
                            if (!closed) {
                                btnAdd.isEnabled = !privacyProfile.incognito
                                notifyDataSetChanged()
                                refreshUI()
                            }
                        }
                    }
                }

                if (advanced && !source.isDefault && !privacyProfile.incognito) {
                    holder.btnDelete.visibility = View.VISIBLE
                    holder.btnDelete.isEnabled = !changingSources
                    holder.btnDelete.setOnClickListener {
                        com.squirrelly.slimbrowser.ui.bottomscreen.moduleAlertBuilder(this@SettingsContent)
                            .setTitle("Remove Source?")
                            .setMessage(source.url)
                            .setPositiveButton("Remove") { _, _ ->
                                NetworkManager.removeCustomSource(this@SettingsContent, source.url)
                                dialog.dismiss()
                                showManageSourcesDialog(advanced) // Refresh
                            }
                            .setNegativeButton("Cancel", null)
                            .showOwned()
                    }
                } else {
                    holder.btnDelete.visibility = View.GONE
                }
            }

            override fun getItemCount() = sources.size
        }

        dialog.showOwned()
    }

    private class AdBlockViewHolder(view: View) : androidx.recyclerview.widget.RecyclerView.ViewHolder(view) {
        val tvName: TextView = view.findViewById(R.id.tvSourceName)
        val tvUrl: TextView = view.findViewById(R.id.tvSourceUrl)
        val switchEnabled: com.google.android.material.switchmaterial.SwitchMaterial = view.findViewById(R.id.switchSourceEnabled)
        val btnDelete: android.widget.ImageButton = view.findViewById(R.id.btnDeleteSource)
    }

    private fun showAddSourceDialog() {
        val input = com.squirrelly.slimbrowser.ui.bottomscreen.IdleAwareEditText(popupContext)
        input.hint = "https://example.com/hosts.txt"
        input.inputType = android.text.InputType.TYPE_TEXT_VARIATION_URI

        com.squirrelly.slimbrowser.ui.bottomscreen.moduleAlertBuilder(this)
            .setTitle("Add Host Source URL")
            .setView(input)
            .setPositiveButton("Add") { _, _ ->
                val url = input.text.toString().trim()
                if (url.startsWith("https://") && Uri.parse(url).host != null && NetworkManager.getAllSources(this).size < FilterSourceRepository.MAX_SOURCES) {
                    NetworkManager.addCustomSource(this, url)
                    android.widget.Toast.makeText(this, "Added. Force Update to apply.", android.widget.Toast.LENGTH_SHORT).show()
                    showManageSourcesDialog(advanced = true) // Re-open
                } else {
                    android.widget.Toast.makeText(this, "Use a valid HTTPS URL (maximum 40 sources)", android.widget.Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Cancel") { _, _ -> showManageSourcesDialog(advanced = true) }
            .showOwned()
    }

    private fun clearBrowserCache() {
        try {
            android.webkit.WebStorage.getInstance().deleteAllData()
            // Clear disk cache
            cacheDir.deleteRecursively()
            // Also try to reach into WebView cache specifically if possible,
            // but cacheDir usually covers the app's cache.
            // The system WebView cache is in app_webview/Cache, which is inside data dir, not necessarily cacheDir.
            // Let's try to delete that too.
            val webViewCache = java.io.File(dataDir, "app_webview/Cache")
            if (webViewCache.exists()) webViewCache.deleteRecursively()

            val webViewCodeCache = java.io.File(dataDir, "app_webview/Code Cache")
            if (webViewCodeCache.exists()) webViewCodeCache.deleteRecursively()
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }
    private fun startUpdate() {
        tvProgress.visibility = View.VISIBLE
        tvProgress.text = "Starting download..."
        filterUpdater.update()
    }
    private var dnsChoices: android.widget.LinearLayout? = null
    private fun showDnsSelectionDialog() {
        // This is now an in-page chooser; retained entry point for existing bindings.
        renderDnsChoices()
    }
    private fun renderDnsChoices() {
        val body = findViewById<android.widget.LinearLayout>(R.id.settings_dns_body)
        val list = dnsChoices ?: android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            dnsChoices = this; body.addView(this, 1)
        }
        list.removeAllViews()
        val current = NetworkManager.getSelectedDns(this)
        val providers = NetworkManager.DNS_PROVIDERS + listOfNotNull(NetworkManager.getSavedCustomDns(this))
        providers.forEach { provider ->
            list.addView(SettingsChoiceRow(this, provider.name, provider.description, provider.name == current.name) {
                if (NetworkManager.getSelectedDns(this).name != provider.name) {
                    NetworkManager.setSelectedDns(this, provider.name)
                    showRestartNotice()
                }
            }, android.widget.LinearLayout.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = (8 * resources.displayMetrics.density).toInt() })
        }
    }

    private fun showDnsDetails() {
        val provider = NetworkManager.getSelectedDns(this)
        com.squirrelly.slimbrowser.ui.bottomscreen.moduleAlertBuilder(this).setTitle(provider.name)
            .setMessage("Endpoint: "+provider.url.ifBlank { "System resolver" }+"\nBootstrap IPs: "+provider.hosts.joinToString().ifBlank { "System lookup" })
            .setPositiveButton(android.R.string.ok, null).showOwned()
    }

    private fun testDnsConnection() {
        android.widget.Toast.makeText(this, "Testing the current connection. Restart first to test a newly saved DNS provider.", android.widget.Toast.LENGTH_SHORT).show()

        // Use NetworkManager's current builder (un-cached for test)
        // We use a separate scope to avoid blocking UI
        settingsScope.launch(Dispatchers.IO) {
            try {
                val client = NetworkManager.provideOkHttpClient(this@SettingsContent)
                val request = okhttp3.Request.Builder()
                    .url("https://www.google.com/generate_204")
                    .build()

                client.newCall(request).execute().use { response ->
                    val success = response.isSuccessful
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                        val msg = if (success) "Current connection verified"
                                else "Connection test returned (${response.code})"
                        android.widget.Toast.makeText(this@SettingsContent, msg, android.widget.Toast.LENGTH_LONG).show()
                    }
                }
            } catch (cancel: CancellationException) { throw cancel
            } catch (e: Exception) {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                    android.widget.Toast.makeText(this@SettingsContent, "DNS Error: ${e.message}", android.widget.Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun showCustomDnsDialog() {
        val input = com.squirrelly.slimbrowser.ui.bottomscreen.IdleAwareEditText(popupContext)
        input.hint = "https://example.com/dns-query"
        input.inputType = android.text.InputType.TYPE_TEXT_VARIATION_URI

        NetworkManager.getSavedCustomDns(this)?.let { input.setText(it.url) }

        com.squirrelly.slimbrowser.ui.bottomscreen.moduleAlertBuilder(this)
            .setTitle("Custom DoH URL")
            .setView(input)
            .setPositiveButton("Save") { _, _ ->
                val url = input.text.toString().trim()
                if (url.isNotEmpty() && (url.startsWith("http://") || url.startsWith("https://"))) {
                    NetworkManager.setSelectedDns(this, "Custom", url)
                    showRestartNotice()
                } else {
                    android.widget.Toast.makeText(this, "Invalid DoH URL", android.widget.Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Cancel", null)
            .showOwned()
    }

    private fun showRestartNotice() {
        refreshUI()
        renderDnsChoices()
        com.squirrelly.slimbrowser.ui.bottomscreen.moduleAlertBuilder(this)
            .setTitle("DNS settings saved")
            .setMessage("Your DNS selection is saved. Restart the browser to use this selection consistently for all network traffic.")
            .setPositiveButton("Restart Now") { _, _ ->
                restartBrowser()
            }
            .setNegativeButton("Later", null)
            .showOwned()
    }

    private fun restartBrowser() {
        val intent = packageManager.getLaunchIntentForPackage(packageName)
        val componentName = intent?.component
        val mainIntent = android.content.Intent.makeRestartActivityTask(componentName)
        startActivity(mainIntent)
        Runtime.getRuntime().exit(0)
    }

    private fun refreshUI() {
        findViewById<View>(R.id.btnRequestTrace).isEnabled = NetworkManager.isFilteringReady()
        val lastUpdated = if (NetworkManager.isFilteringReady()) NetworkManager.getLastUpdated(this) else 0
        val count = NetworkManager.getBlocklistCount()
        val isUpdating = ::filterUpdater.isInitialized && filterUpdater.updating
        val selectedDns = NetworkManager.getSelectedDns(this)

        val timeString = if (lastUpdated == 0L) "Never" else DateUtils.getRelativeTimeSpanString(lastUpdated)
        val countString = NumberFormat.getInstance().format(count.toLong())

        tvStatus.text = "Rules Loaded: $countString\nLast Updated: $timeString"
        tvStatus.append("\nEngine: ${NetworkManager.filteringEngineName()}")
        NetworkManager.activeRules().healthError?.let { tvStatus.append("\n$it") }
        val decisions = privacyProfile.adBlockDiagnostics.snapshot()
        val blocked = decisions.getValue(AdBlockRequestReason.FILTER_RULE)
        val matched = blocked + decisions.getValue(AdBlockRequestReason.NO_MATCH)
        findViewById<TextView>(R.id.tvRequestDiagnostics).text = ("Request diagnostics (this process session)" +
            "\nObserved: ${decisions.values.sum()} · Blocked: $blocked" +
            "\nRules evaluated: $matched · No match: ${decisions.getValue(AdBlockRequestReason.NO_MATCH)}" +
            "\nAdBlock Off: ${decisions.getValue(AdBlockRequestReason.DISABLED)}" +
            "\nSite exceptions: ${decisions.getValue(AdBlockRequestReason.SITE_EXCEPTION)}" +
            "\nFirst-party bypass: ${decisions.getValue(AdBlockRequestReason.FIRST_PARTY)}" +
            "\nUnsupported URLs: ${decisions.getValue(AdBlockRequestReason.UNSUPPORTED_URL)}")
        tvCurrentDns.text = "Saved provider: ${selectedDns.name}"

        val visibility = View.VISIBLE
        findViewById<View>(R.id.btnManageSources).visibility = visibility
        findViewById<View>(R.id.btnManageSources).isEnabled = NetworkManager.isFilteringReady() && !changingSources
        findViewById<View>(R.id.switchAutoUpdate).visibility = visibility
        btnUpdate.visibility = visibility
        tvStatus.visibility = visibility
        findViewById<View>(R.id.btnClearBlocklist).isEnabled = NetworkManager.isFilteringReady() && !privacyProfile.incognito && !changingSources
        findViewById<View>(R.id.switchAutoUpdate).isEnabled = !privacyProfile.incognito
        if (privacyProfile.incognito) {
            tvStatus.append("\nSource selection and clearing are available in regular Settings.")
        }

        if (isUpdating) {
            btnUpdate.text = "Cancel / Stop Update"
            btnUpdate.isEnabled = filterUpdater.connected
        } else {
            btnUpdate.text = "Force Update Blocklist"
            btnUpdate.isEnabled = ::filterUpdater.isInitialized && filterUpdater.connected && !changingSources
        }
        onSettingsChanged()
    }

    private fun showRequestTrace() {
        val trace = privacyProfile.requestTrace
        val snapshot = trace.snapshot()
        val report = buildString {
            appendLine("Request trace: ${if (snapshot.recording) "recording" else "stopped"}")
            appendLine("${snapshot.entries.size}/200 entries; ${snapshot.dropped} older entries dropped.")
            appendLine("Memory only; expires 10 minutes after starting. Hosts only, no paths/queries/headers.")
            appendLine("Rule matches on FIRST_PARTY/navigation entries are shadow checks, not blocked requests.")
            appendLine("Profile: ${if (privacyProfile.incognito) "private" else "regular"}; Queue: ${privacyProfile.queueAutomaticNavigations}")
            appendLine("Rules: ${NetworkManager.getBlocklistCount()}")
            appendLine("Engine: ${NetworkManager.filteringEngineName()}")
            NetworkManager.getSourceReports(this@SettingsContent).values.forEach {
                appendLine("Source ${RequestTrace.sourceLabel(it.id)}: ${it.status}; ${it.accepted} supported; ${it.skipped} skipped")
            }
            snapshot.entries.forEach {
                appendLine("${it.sequence} ${it.action} page=${it.pageHost ?: "-"} host=${it.resourceHost ?: "-"} ${it.type} " +
                    "adBlock=${it.reason ?: "-"} ruleBlocked=${it.ruleBlocked ?: "-"} source=${it.source ?: "-"} line=${it.line ?: "-"} " +
                    "noScript=${it.noScript?.permission ?: "-"} policySource=${it.noScript?.source ?: "-"} contentReason=${it.noScript?.reason ?: "-"}")
            }
        }
        val text = TextView(popupContext).apply {
            this.text = report; setTextIsSelectable(true); setPadding(24, 12, 24, 12)
        }
        com.squirrelly.slimbrowser.ui.bottomscreen.moduleAlertBuilder(this).setTitle("Request trace")
            .setView(android.widget.ScrollView(popupContext).apply { addView(text) })
            .setPositiveButton(if (snapshot.recording) "Stop capture" else "Start new capture") { _, _ ->
                if (snapshot.recording) trace.stop() else trace.start()
            }
            .setNegativeButton("Clear") { _, _ -> trace.clear() }
            .setNeutralButton("Copy") { _, _ ->
                val clipboard = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
                clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Request trace", report))
                Toast.makeText(this, "Trace copied. Hostnames may reveal sites you visited.", Toast.LENGTH_LONG).show()
            }.showOwned()
    }

    override fun close() {
        if (closed) return
        closed = true
        owner.lifecycle.removeObserver(observer)
        dialogs.toList().forEach { it.dismiss() }
        dialogs.clear()
        cspProbeDialog?.dismiss()
        cspProbe?.close()
        cspProbe = null
        settingsScope.cancel()
        batteryDiagnostics?.stop()
        batteryDiagnostics = null
        if (::filterUpdater.isInitialized) filterUpdater.close()
    }

    private fun showCspScriptCheck(documentStart: Boolean = false) {
        cspProbeDialog?.dismiss()
        val column = android.widget.LinearLayout(this).apply { orientation = android.widget.LinearLayout.VERTICAL; setPadding(24, 12, 24, 12) }
        val result = TextView(popupContext).apply {
            id = R.id.privacy_csp_result
            text = getString(R.string.privacy_csp_check_running)
            setTextIsSelectable(true)
        }
        column.addView(result)
        val complete: (CspProbeResult) -> Unit = { outcome ->
            result.text = outcome.message + "\n\n" + getString(if (documentStart) R.string.privacy_document_start_limits else R.string.privacy_csp_check_limits)
        }
        val probe: ScriptPolicyProbe = if (documentStart) DocumentStartCspProbe(this, complete) else CspScriptProbe(this, complete)
        cspProbe = probe
        column.addView(probe.view, android.widget.LinearLayout.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT, (140 * resources.displayMetrics.density).toInt()))
        cspProbeDialog = com.squirrelly.slimbrowser.ui.bottomscreen.moduleAlertBuilder(this).setTitle(if (documentStart) R.string.privacy_document_start_check else R.string.privacy_csp_check)
            .setView(android.widget.ScrollView(popupContext).apply { addView(column) }).setPositiveButton(android.R.string.ok, null).create().also { dialog ->
                dialog.setOnDismissListener { probe.close(); if (cspProbe === probe) { cspProbe = null; cspProbeDialog = null } }
                dialog.showOwned()
            }
        probe.start()
    }

    private fun showSiteControls(site: SiteKey, tabId: String?) {
        val dialog = com.squirrelly.slimbrowser.ui.bottomscreen.moduleContentSheetDialog(this)
        val targetPage = BrowserPageContext(tabId, site.origin)
        val controls = SiteControlsView(dialog.context, owner, privacyProfile) {
            if (tabId != null) {
                privacyProfile.requestReload(targetPage)
                dialog.dismiss()
                onClose()
            } else dialog.dismiss()
        }
        controls.bind(targetPage)
        dialog.setContentView(controls)
        dialog.setOnDismissListener { controls.close() }
        dialog.showOwned()
    }

    private fun androidx.appcompat.app.AlertDialog.Builder.showOwned(): androidx.appcompat.app.AlertDialog =
        create().also { it.showOwned() }

    private fun android.app.Dialog.showOwned() {
        if (closed || !view.isAttachedToWindow) return
        window?.apply {
            setType(android.view.WindowManager.LayoutParams.TYPE_APPLICATION_ATTACHED_DIALOG)
            attributes = attributes.apply { token = view.applicationWindowToken }
            if (privacyProfile.incognito) addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        }
        dialogs.removeAll { !it.isShowing }
        dialogs.add(this)
        show()
    }

    private fun configurePlaybackPolicy() {
        findViewById<com.google.android.material.switchmaterial.SwitchMaterial>(R.id.switchPlaybackWithoutGesture).apply {
            isChecked = privacyProfile.store.snapshot.global.allowPlaybackWithoutGesture
            isEnabled = privacyProfile.canEdit
            setOnCheckedChangeListener { _, checked ->
                val saved = privacyProfile.store.snapshot.global.allowPlaybackWithoutGesture
                if (checked != saved) {
                    try {
                        privacyProfile.setPlaybackWithoutGestureDefault(checked)
                    } catch (_: RuntimeException) {
                        isChecked = saved
                        Toast.makeText(this@SettingsContent, R.string.privacy_edit_error, Toast.LENGTH_LONG).show()
                    }
                }
            }
            privacyProfile.state.observe(owner) { isChecked = it.global.allowPlaybackWithoutGesture }
        }
    }

    private fun showModuleDisplaySettings(section: String? = null) {
        val preferences = ModuleDisplayPreferences(this)
        val column = android.widget.LinearLayout(popupContext).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            val padding = (16 * resources.displayMetrics.density).toInt()
            setPadding(padding, 0, padding, padding)
        }
        fun heading(label: Int) {
            column.addView(TextView(popupContext).apply {
                setText(label)
                textSize = 18f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                androidx.core.view.ViewCompat.setAccessibilityHeading(this, true)
            })
        }
        fun toggle(label: Int, checked: Boolean, onChange: (Boolean) -> Unit) =
            com.google.android.material.switchmaterial.SwitchMaterial(popupContext).apply {
                setText(label)
                minHeight = (48 * resources.displayMetrics.density).toInt()
                isChecked = checked
                setOnCheckedChangeListener { _, enabled -> onChange(enabled) }
                column.addView(this)
            }
        fun <T> choices(label: Int, options: List<T>, current: () -> T, set: (T) -> Unit, format: (T) -> String) {
            column.addView(TextView(popupContext).apply { setText(label) })
            column.addView(android.widget.Spinner(popupContext).apply {
                contentDescription = getString(label)
                minimumHeight = (48 * resources.displayMetrics.density).toInt()
                adapter = android.widget.ArrayAdapter(popupContext,
                    android.R.layout.simple_spinner_dropdown_item, options.map(format))
                setSelection(options.indexOf(current()))
                onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
                    override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                        val choice = options[position]
                        if (choice != current()) set(choice)
                    }
                    override fun onNothingSelected(parent: android.widget.AdapterView<*>?) = Unit
                }
            })
        }
        if (section == null || section == "clock") {
        heading(R.string.settings_module_clock)
        toggle(R.string.bottom_screen_clock_seconds, preferences.clockSeconds) { preferences.clockSeconds = it }
        }
        if (section == null || section == "battery") {
        heading(R.string.settings_module_battery)
        choices(R.string.settings_module_battery_refresh, ModuleDisplayPreferences.refreshOptions,
            { preferences.refreshSeconds }, { preferences.refreshSeconds = it }, { batteryRefreshLabel(it) })
        val advancedStart = column.childCount
        choices(R.string.bottom_screen_battery_method, BatteryEstimateMethod.entries,
            { preferences.method }, { preferences.method = it }, { getString(it.labelRes()) })
        toggle(R.string.bottom_screen_battery_accept_positive, preferences.positiveCurrent) { preferences.positiveCurrent = it }
        val advanced = android.widget.LinearLayout(popupContext).apply { orientation = android.widget.LinearLayout.VERTICAL; visibility = View.GONE }
        while (column.childCount > advancedStart) {
            val child = column.getChildAt(advancedStart); column.removeView(child); advanced.addView(child)
        }
        column.addView(com.google.android.material.button.MaterialButton(popupContext).apply {
            text = "Advanced  ▸"
            setOnClickListener { advanced.visibility = if (advanced.visibility == View.VISIBLE) View.GONE else View.VISIBLE }
        })
        SettingsEntries.organize(advanced)
        column.addView(advanced)
        }
        if (section == null || section == "idle") {
        heading(R.string.settings_module_idle)
        column.addView(TextView(popupContext).apply { setText(R.string.settings_module_idle_help) })
        fun idleTimeoutLabel(seconds: Int): String =
            when {
                seconds == ModuleDisplayPreferences.FOLLOW_BOTTOM -> getString(R.string.settings_module_idle_follow_bottom)
                seconds == 0 -> getString(R.string.privacy_off)
                seconds < 60 -> resources.getQuantityString(R.plurals.settings_module_seconds, seconds, seconds)
                else -> resources.getQuantityString(R.plurals.settings_module_minutes, seconds / 60, seconds / 60)
            }
        choices(R.string.settings_module_idle_after, ModuleDisplayPreferences.idleOptions,
            { preferences.idleSeconds }, { preferences.idleSeconds = it }, ::idleTimeoutLabel)
        choices(R.string.settings_module_idle_primary_after, listOf(ModuleDisplayPreferences.FOLLOW_BOTTOM) +
            ModuleDisplayPreferences.idleOptions, { preferences.primaryIdleOverride },
            { preferences.primaryIdleOverride = it }, ::idleTimeoutLabel)
        toggle(R.string.settings_module_idle_during_playback, preferences.idleDuringPlayback) {
            preferences.idleDuringPlayback = it
        }
        val idleSeconds = toggle(R.string.settings_module_idle_seconds, preferences.idleClockSeconds) {
            preferences.idleClockSeconds = it
        }
        idleSeconds.isEnabled = preferences.idleClock
        // Insert the clock toggle before its seconds option.
        val idleClock = toggle(R.string.settings_module_idle_clock, preferences.idleClock) {
            preferences.idleClock = it
            idleSeconds.isEnabled = it
        }
        column.removeView(idleClock)
        column.addView(idleClock, column.indexOfChild(idleSeconds))
        toggle(R.string.settings_module_idle_battery, preferences.idleBattery) { preferences.idleBattery = it }
        }
        SettingsEntries.organize(column)
        com.squirrelly.slimbrowser.ui.bottomscreen.moduleAlertBuilder(this)
            .setTitle(when (section) { "clock" -> R.string.settings_module_clock; "battery" -> R.string.settings_module_battery; "idle" -> R.string.settings_module_idle; else -> R.string.settings_module_display })
            .setView(androidx.core.widget.NestedScrollView(popupContext).apply { addView(column) })
            .setPositiveButton(android.R.string.ok, null)
            .showOwned()
    }

    private fun showCustomAccent(saved: () -> Unit) {
        val editor = CustomAccentEditor(popupContext, OledTheme.customColor(this))
        val dialog = com.squirrelly.slimbrowser.ui.bottomscreen.moduleAlertBuilder(this)
            .setTitle("Custom accent color")
            .setView(androidx.core.widget.NestedScrollView(popupContext).apply { addView(editor) })
            .setPositiveButton("Apply", null).setNegativeButton(android.R.string.cancel, null).showOwned()
        dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).setOnClickListener {
            val color = editor.value()
            if (color == null) editor.hex.error = "Use #RRGGBB (or #RGB)"
            else {
                OledTheme.selectCustom(this, color)
                saved(); OledTheme.refresh(view); dialog.dismiss()
            }
        }
    }

    internal fun navigateBack(): Boolean = navigation.back()

    internal fun openAppUpdateCheck() {
        if (closed || !view.isAttachedToWindow) return
        navigation.open("troubleshooting")
        checkForAppUpdates()
    }

    private fun checkForAppUpdates() {
        if (updateCheck?.isActive == true) return
        val installed = packageManager.getPackageInfo(packageName, 0)
        val versionCode = androidx.core.content.pm.PackageInfoCompat.getLongVersionCode(installed)
        val installedVersion = getString(R.string.update_installed_version, installed.versionName.orEmpty())
        val progress = com.squirrelly.slimbrowser.ui.bottomscreen.moduleAlertBuilder(this)
            .setTitle(R.string.update_check)
            .setMessage("$installedVersion\n\n${getString(R.string.update_checking)}")
            .setNegativeButton(android.R.string.cancel) { _, _ -> updateCheck?.cancel() }
            .setOnCancelListener { updateCheck?.cancel() }
            .showOwned()
        if (!progress.isShowing) return
        updateCheck = settingsScope.launch {
            val result = withContext(Dispatchers.IO) { releaseUpdates.check(versionCode, packageName) }
            if (closed || !progress.isShowing) return@launch
            progress.dismiss()
            val message = when (result) {
                is ReleaseCheck.Available -> getString(R.string.update_available, result.version)
                ReleaseCheck.Current -> getString(R.string.update_current)
                ReleaseCheck.FeedUnavailable -> getString(R.string.update_private_feed)
                ReleaseCheck.Failed -> getString(R.string.update_check_failed)
            }
            val page = (result as? ReleaseCheck.Available)?.page ?: ReleaseUpdateClient.RELEASES_URL
            val resultDialog = com.squirrelly.slimbrowser.ui.bottomscreen.moduleAlertBuilder(this@SettingsContent)
                .setTitle(R.string.update_check)
                .setMessage("$installedVersion\n\n$message")
                .setNegativeButton(android.R.string.cancel, null)
            val openGitHub = android.content.DialogInterface.OnClickListener { _, _ ->
                    try {
                        startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, Uri.parse(page))
                            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                    } catch (_: android.content.ActivityNotFoundException) {
                        Toast.makeText(this@SettingsContent, R.string.update_no_browser, Toast.LENGTH_SHORT).show()
                    }
            }
            if (result is ReleaseCheck.Available) {
                resultDialog.setPositiveButton(R.string.update_download) { _, _ -> downloadAppUpdate(result) }
                    .setNeutralButton(R.string.update_open_release, openGitHub)
            } else resultDialog.setPositiveButton(R.string.update_open_release, openGitHub)
            resultDialog.showOwned()
        }
    }

    private fun downloadAppUpdate(release: ReleaseCheck.Available) {
        if (updateCheck?.isActive == true) return
        val progress = com.squirrelly.slimbrowser.ui.bottomscreen.moduleAlertBuilder(this)
            .setTitle(R.string.update_download)
            .setMessage(R.string.update_downloading)
            .setNegativeButton(android.R.string.cancel) { _, _ -> updateCheck?.cancel() }
            .setOnCancelListener { updateCheck?.cancel() }
            .showOwned()
        if (!progress.isShowing) return
        val verifier = ApkUpdateVerifier(applicationContext)
        updateCheck = settingsScope.launch {
            try {
                var lastProgress = 0L
                val cached = withContext(Dispatchers.IO) {
                    com.squirrelly.slimbrowser.network.PendingUpdateInstall(this@SettingsContent).cached(release, privacyProfile.incognito)
                }
                val apk = if (cached != null) {
                    progress.setMessage(getString(R.string.update_verifying))
                    withContext(Dispatchers.IO) { verifier.verify(cached, release) }
                    cached
                } else ApkUpdateDownload().download(release, java.io.File(cacheDir, "updates"), { file ->
                    view.post { if (!closed && progress.isShowing) progress.setMessage(getString(R.string.update_verifying)) }
                    verifier.verify(file, release)
                }) { bytes, total ->
                    val now = android.os.SystemClock.elapsedRealtime()
                    if (now - lastProgress >= 250 || bytes == total) {
                        lastProgress = now
                        val message = if (total > 0) getString(R.string.update_download_percent, (bytes * 100 / total).toInt())
                            else getString(R.string.update_download_size, bytes / (1024 * 1024))
                        view.post { if (!closed && progress.isShowing) progress.setMessage(message) }
                    }
                }
                if (closed || !progress.isShowing) return@launch
                progress.dismiss()
                showInstallUpdate(apk, release)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (!closed && progress.isShowing) {
                    progress.dismiss()
                    com.squirrelly.slimbrowser.ui.bottomscreen.moduleAlertBuilder(this@SettingsContent)
                        .setTitle(R.string.update_check)
                        .setMessage(R.string.update_download_failed)
                        .setPositiveButton(android.R.string.ok, null).showOwned()
                }
            }
        }
    }

    private fun showInstallUpdate(apk: java.io.File, release: ReleaseCheck.Available) {
        val pendingInstall = com.squirrelly.slimbrowser.network.PendingUpdateInstall(this)
        val dialog = com.squirrelly.slimbrowser.ui.bottomscreen.moduleAlertBuilder(this)
            .setTitle(R.string.update_install)
            .setMessage(getString(R.string.update_verified, release.version))
            .setNegativeButton(android.R.string.cancel) { _, _ -> pendingInstall.cancel(apk, privacyProfile.incognito) }
            .setOnCancelListener { pendingInstall.cancel(apk, privacyProfile.incognito) }
            .setPositiveButton(R.string.update_install, null).showOwned()
        if (!dialog.isShowing) return
        dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            if (updateCheck?.isActive == true) return@setOnClickListener
            if (android.os.Build.VERSION.SDK_INT >= 26 && !packageManager.canRequestPackageInstalls()) {
                dialog.setMessage(getString(R.string.update_install_permission))
                try {
                    pendingInstall.stage(apk, release, privacyProfile.incognito)
                    startActivity(android.content.Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:$packageName")).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                } catch (_: android.content.ActivityNotFoundException) {
                    pendingInstall.cancel(apk, privacyProfile.incognito)
                    dialog.setMessage(getString(R.string.update_no_installer))
                } catch (_: SecurityException) {
                    pendingInstall.cancel(apk, privacyProfile.incognito)
                    dialog.setMessage(getString(R.string.update_no_installer))
                } catch (_: Exception) {
                    pendingInstall.cancel(apk, privacyProfile.incognito)
                    dialog.setMessage(getString(R.string.update_install_failed))
                }
                return@setOnClickListener
            }
            val button = dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE)
            button.isEnabled = false
            updateCheck = settingsScope.launch {
                try {
                    // Recheck on every attempt, including after returning from unknown-source settings.
                    withContext(Dispatchers.IO) { ApkUpdateVerifier(applicationContext).verify(apk, release) }
                    if (closed || !dialog.isShowing) return@launch
                    startActivity(com.squirrelly.slimbrowser.network.PendingUpdateInstall.intent(this@SettingsContent, apk))
                    pendingInstall.cancel(apk, privacyProfile.incognito)
                    dialog.dismiss()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    if (!closed && dialog.isShowing) dialog.setMessage(getString(R.string.update_install_failed))
                } finally { button.isEnabled = true }
            }
        }
    }

    private fun configureSections() {
        findViewById<View>(R.id.btnModuleDisplay).visibility = View.GONE
        navigation = SettingsNavigation(view)
        findViewById<Button>(R.id.btnManageSources).text = "Filter lists"
        navigation.addAdvanced("ads", "Filter list details & custom sources") { showManageSourcesDialog(advanced = true) }
        navigation.addAdvanced("dns", "Provider details") { showDnsDetails() }
        navigation.addAdvanced("dns", "Custom DoH URL") { showCustomDnsDialog() }
        navigation.add("screens", "Idle") { showModuleDisplaySettings("idle") }
        findViewById<View>(R.id.btnModuleDisplay).visibility = View.GONE
        navigation.add("modules", "Default module", enabled = moduleSettings != null) { moduleSettings?.invoke("default", view) }
        navigation.add("modules", "Organize & pin modules", enabled = moduleSettings != null) { moduleSettings?.invoke("organize", view) }
        navigation.section("modules", "Shared header")
        navigation.add("modules", "Clock") { showModuleDisplaySettings("clock") }
        navigation.add("modules", "Battery") { showModuleDisplaySettings("battery") }
        navigation.section("modules", "Module preferences")
        navigation.add("modules", "History settings", enabled = moduleSettings != null) { moduleSettings?.invoke("history", view) }
        navigation.add("modules", "MyAnimeList Tracker settings", enabled = moduleSettings != null) { moduleSettings?.invoke("myanimelist_tracker", view) }
        if (moduleSettings == null) navigation.note("modules", "Open Settings from the browser to configure modules")
        navigation.note("troubleshooting", getString(R.string.app_name) + " · " + packageManager.getPackageInfo(packageName, 0).versionName)
        val startupUpdates = (applicationContext as? com.squirrelly.slimbrowser.App)?.startupUpdates
        navigation.toggle("troubleshooting", R.id.update_startup_toggle, getString(R.string.update_startup_toggle),
            startupUpdates?.enabled ?: true, enabled = !privacyProfile.incognito && startupUpdates != null) {
            if (!privacyProfile.incognito) startupUpdates?.setEnabled(it)
        }
        navigation.note("troubleshooting", getString(if (privacyProfile.incognito) R.string.update_startup_private_help else R.string.update_startup_help))
        navigation.add("troubleshooting", getString(R.string.update_check)) { checkForAppUpdates() }
        navigation.add("troubleshooting", "Battery diagnostics") {
            if (moduleSettings != null) {
                moduleSettings.invoke("battery", view)
                return@add
            }
            val tools = batteryDiagnostics ?: com.squirrelly.slimbrowser.ui.bottomscreen.ModuleBatteryStatus(this).also {
                batteryDiagnostics = it; it.start()
            }
            tools.showDiagnostics(view)
        }
    }
}
