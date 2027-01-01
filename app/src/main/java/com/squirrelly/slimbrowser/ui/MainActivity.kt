package com.squirrelly.slimbrowser.ui

import android.annotation.SuppressLint
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import androidx.annotation.Keep
import com.google.gson.annotations.SerializedName
import androidx.activity.viewModels
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.snackbar.Snackbar
import com.google.android.material.bottomsheet.BottomSheetBehavior
import androidx.core.widget.doAfterTextChanged
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.gson.Gson
import com.squirrelly.slimbrowser.R
import com.squirrelly.slimbrowser.data.BrowserContentCache
import com.squirrelly.slimbrowser.data.ExtractedLink
import com.squirrelly.slimbrowser.data.PageMetadata
import com.squirrelly.slimbrowser.data.TabManager
import com.squirrelly.slimbrowser.ui.bottomscreen.BottomScreenModule
import com.squirrelly.slimbrowser.ui.bottomscreen.BottomScreenPresentation
import com.squirrelly.slimbrowser.ui.bottomscreen.BrowseModule
import com.squirrelly.slimbrowser.ui.bottomscreen.SingleDisplayBrowseModule
import com.squirrelly.slimbrowser.ui.bottomscreen.ShortcutStore
import com.squirrelly.slimbrowser.ui.bottomscreen.ShortcutsModule
import com.squirrelly.slimbrowser.ui.bottomscreen.MyAnimeListTrackerModule
import com.squirrelly.slimbrowser.ui.bottomscreen.ModuleIdleDisplay
import com.squirrelly.slimbrowser.ui.bottomscreen.ModuleDisplayPreferences
import com.squirrelly.slimbrowser.ui.bottomscreen.ModuleLinkAction
import com.squirrelly.slimbrowser.ui.bottomscreen.BottomScreenServices
import com.squirrelly.slimbrowser.ui.bottomscreen.BottomScreenViewModel
import com.squirrelly.slimbrowser.ui.bottomscreen.BrowserPageState
import com.squirrelly.slimbrowser.ui.bottomscreen.LinkNavigatorModule
import com.squirrelly.slimbrowser.ui.bottomscreen.SettingsModule
import com.squirrelly.slimbrowser.ui.bottomscreen.BrowserPlayback
import com.squirrelly.slimbrowser.ui.bottomscreen.PlaybackModule
import androidx.lifecycle.setViewTreeLifecycleOwner
import com.squirrelly.slimbrowser.ui.bottomscreen.TabsModule
import com.squirrelly.slimbrowser.ui.bottomscreen.HistoryModule
import com.squirrelly.slimbrowser.privacy.*
import com.squirrelly.slimbrowser.network.NetworkManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

open class MainActivity : AppCompatActivity() {

    private val activityScope = CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.Main)
    private lateinit var filteringReady: kotlinx.coroutines.Deferred<Unit>
    private var navigationJob: kotlinx.coroutines.Job? = null
    private var tearingDown = false
    private val tabsChanged = MutableLiveData<Unit>()
    private var linkActionsDialog: androidx.appcompat.app.AlertDialog? = null
    private var filterWarningShown = false
    private val activityStartedAt = android.os.SystemClock.elapsedRealtime()
    private var firstNavigationLogged = false
    private var firstPageLogged = false
    private var startupUpdateNotice: Snackbar? = null
    private val startupUpdates get() = if (isIncognito) null else (application as? com.squirrelly.slimbrowser.App)?.startupUpdates
    private lateinit var webView: WebView
    protected lateinit var historyManager: com.squirrelly.slimbrowser.data.HistoryManager
    open var isIncognito = false
    private val edgeNavigation = EdgeNavigationGesture()
    private var ownsEdgeTouch = false
    private var edgeOriginX = 0
    private var edgeOriginY = 0f
    private var refreshWasEnabled = true
    private var lastEdgeFeedback: EdgeNavigationGesture.Action? = null
    private val detectedVideos = java.util.Collections.synchronizedMap(mutableMapOf<String, Map<String, String>>())
    private lateinit var gestureTargets: GestureRegionOverlay
    private lateinit var swipeRefreshLayout: SwipeRefreshLayout
    private lateinit var privacyProfile: PrivacyProfile
    private var mainBrowserCsp: MainBrowserCsp? = null
    private var elementInspector: ElementInspectorController? = null
    private var fullscreenVideoInput: FullscreenVideoInputRepair? = null
    private var inspectorToolbarInset = 0
    private var savedElementHider: SavedElementHider? = null
    private var appliedSavedHides = emptyMap<SiteKey, SavedHideSite>()
    private var savedHidesUnavailableNotified = false
    private var appliedMainCsp = emptyMap<SiteKey, MainCspLevel>()
    private var appliedMainCspHosts = emptyMap<SiteKey, Set<ResourceHost>>()
    private var appliedMainCspCustom = emptyMap<SiteKey, CustomScriptPermissions>()
    private var mainCspUnavailableNotified = false
    private var mainCspHistoryUsed = false
    private var mainCspHistoryReload = false
    @Volatile private var requestPage = BrowserPageContext(null, null)
    private var pendingNavigationUrl: String? = null
    private var navigationSequence = 0L
    private val privacyPage = MutableLiveData(requestPage)
    private var appliedPrivacyRevision = 0L
    private var appliedPrivacySnapshot = ContentPolicySnapshot()
    private val reloadNeeded = MutableLiveData(false)
    // Remember identity without retaining an old, potentially large compiled engine.
    private var documentRules: java.lang.ref.WeakReference<FilterRules>? = null
    private var documentBlocksImages = false
    private var reloadPromptOffered = false
    private val settingsPreferenceListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == "block_images") updateReloadNeeded()
    }

    // Link Navigator components
    private val linkNavigatorViewModel: LinkNavigatorViewModel by viewModels()
    private lateinit var displayModeHelper: DisplayModeHelper
    private var currentDisplayMode = DisplayModeHelper.Mode.SINGLE_SCREEN
    private var navigatorBottomSheet: BottomSheetBehavior<View>? = null
    private lateinit var linkNavigatorAdapter: LinkNavigatorAdapter
    private var bottomScreenPresentation: BottomScreenPresentation? = null
    private lateinit var primaryIdleDisplay: ModuleIdleDisplay
    private val idlePreferences by lazy { ModuleDisplayPreferences(this) }
    private var browseModule: BrowseModule? = null
    private val shortcutStore by lazy { ShortcutStore(applicationContext, activityScope) }
    private val remoteShortcutCollections by lazy { com.squirrelly.slimbrowser.ui.bottomscreen.RemoteShortcutCollections(shortcutStore, activityScope) }
    private val shortcutTransferState: com.squirrelly.slimbrowser.ui.bottomscreen.ShortcutTransferState by viewModels()
    private val shortcutDocuments = com.squirrelly.slimbrowser.ui.bottomscreen.ShortcutDocuments(
        this, { shortcutTransferState }, { shortcutStore }, { isIncognito })
    private var moduleSheet: com.google.android.material.bottomsheet.BottomSheetDialog? = null
    private var moduleSheetHost: com.squirrelly.slimbrowser.ui.bottomscreen.BottomScreenModuleHost? = null
    private val bottomScreenViewModel: BottomScreenViewModel by viewModels()
    private val browserPlayback = BrowserPlayback(onPlaying = {
        if (::primaryIdleDisplay.isInitialized && !idlePreferences.idleDuringPlayback) primaryIdleDisplay.wakeIfIdle()
    }, onToggleRequested = {
        if (::primaryIdleDisplay.isInitialized && !idlePreferences.idleDuringPlayback) primaryIdleDisplay.wakeIfIdle()
    }) { if (tearingDown || !::webView.isInitialized) null else webView }
    // Register new built-in modules here; display/window code is independent of their UI.
    private val bottomScreenModules: List<BottomScreenModule> by lazy {
        listOf(LinkNavigatorModule(linkNavigatorViewModel, this), SettingsModule(privacyProfile, privacyPage,
            { closeSettingsTools() }, {
                webView.post {
                    if (!tearingDown && lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED))
                        applyPendingSettings(leavingSettings = true)
                }
            }, reloadNeeded, { reloadBrowserPage() }, { updateReloadNeeded() }).apply {
                inspectPage = { startElementInspector() }
                inlineScripts = { complete ->
                    val captured = requestPage
                    com.squirrelly.slimbrowser.privacy.InlineScriptCatalog.scan(webView) { catalog ->
                        complete(if (!tearingDown && captured == requestPage) catalog else null)
                    }
                }
            },
            PlaybackModule(browserPlayback, this, { customView != null }, {
                if (customView != null) webView.webChromeClient?.onHideCustomView()
            }, window), TabsModule(this, tabsChanged, ::selectModuleTab, ::closeModuleTab, ::createModuleTab),
            HistoryModule({ historyManager }, this),
            ShortcutsModule({ shortcutStore }, isIncognito, {
                webView.title.orEmpty() to webView.url.orEmpty()
            }, { browseModule?.currentPage() }, this, shortcutDocuments, { remoteShortcutCollections }),
            MyAnimeListTrackerModule(isIncognito, this))
    }
    private val bottomScreenServices: BottomScreenServices by lazy {
        object : BottomScreenServices {
            override val page = bottomScreenViewModel.page
            override fun createSearchShortcut() {
                if (isIncognito) return
                bottomScreenModules.filterIsInstance<ShortcutsModule>().firstOrNull()?.requestCreateSearch()
                openToolsModule(ShortcutsModule.ID)
            }
            override fun inspectNowPlaying(result: (com.squirrelly.slimbrowser.ui.bottomscreen.NowPlayingPage?) -> Unit) {
                val view = webView
                val url = view.url ?: return result(null)
                if (android.net.Uri.parse(url).scheme !in listOf("https", "http")) return result(null)
                val title = view.title.orEmpty()
                browserPlayback.update(BrowserPlayback.Action.STATUS) { playback ->
                    if (tearingDown || webView !== view || view.url != url) {
                        result(null)
                    } else if (!view.settings.javaScriptEnabled) {
                        result(com.squirrelly.slimbrowser.ui.bottomscreen.NowPlayingPage(url, title))
                    } else {
                        view.evaluateJavascript(com.squirrelly.slimbrowser.ui.bottomscreen.NowPlaying.script) { raw ->
                            if (tearingDown || webView !== view || view.url != url) result(null)
                            else result(com.squirrelly.slimbrowser.ui.bottomscreen.NowPlaying.decode(
                                url, title, raw, playback?.paused == false))
                        }
                    }
                }
            }
            override val supportsBottomBrowsing: Boolean
                get() = currentDisplayMode == DisplayModeHelper.Mode.SECONDARY_DISPLAY
            override fun openUrl(url: String) {
                if (url.isNotBlank()) loadBrowserUrl(url)
            }
            override fun openOnBottom(url: String) = openLinkOnBottomScreen(url, activeBrowseSource())
            override fun showLinkActions(url: String, text: String?, anchor: View,
                                         extra: List<ModuleLinkAction>, feedback: (Int) -> Unit) {
                this@MainActivity.showLinkActions(url, text, anchor, extra = extra, feedback = feedback)
            }
        }
    }

    companion object {
        private val nextNavigationId = java.util.concurrent.atomic.AtomicLong()
        const val EXTRA_IS_INCOGNITO = "extra_is_incognito"

    }

    private fun CoroutineScope.asyncFiltering(context: android.content.Context) =
        async(Dispatchers.IO) { NetworkManager.initializeFilters(context) }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (bottomScreenViewModel.selectedModuleId.isEmpty()) {
            bottomScreenViewModel.selectedModuleId =
                com.squirrelly.slimbrowser.ui.bottomscreen.ModulePreferences(this).defaultModule
        }
        
        // Fullscreen First Design
        hideSystemUI()

        isIncognito = intent.getBooleanExtra(EXTRA_IS_INCOGNITO, false)
        privacyProfile = BrowserPrivacy.profile(this, isIncognito)
        privacyProfile.state.observe(this) {
            // Replace future-document scripts immediately, not in the too-late onPageStarted callback.
            if (mainBrowserCsp != null) synchronizeMainCsp()
            synchronizeSavedHides()
            updateReloadNeeded()
        }
        getSharedPreferences("app_prefs", MODE_PRIVATE).registerOnSharedPreferenceChangeListener(settingsPreferenceListener)
        filteringReady = activityScope.asyncFiltering(this.applicationContext)
        
        if (isIncognito) {
            window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
            TabManager.setStorageSuffix("incognito")
            if (savedInstanceState == null || TabManager.getTabs().isEmpty()) {
                TabManager.clearTabs()
            }
        } else {
            TabManager.setStorageSuffix("")
            if (savedInstanceState == null || TabManager.getTabs().isEmpty()) {
                TabManager.restoreState(this)
            }
        }

        // Apply Theme BEFORE setContentView
        val prefs = getSharedPreferences("app_prefs", MODE_PRIVATE)
        val themeMode = prefs.getInt("theme_mode", androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM)
        androidx.appcompat.app.AppCompatDelegate.setDefaultNightMode(themeMode)

        val browserContent = layoutInflater.inflate(R.layout.activity_main, null)
        primaryIdleDisplay = ModuleIdleDisplay(this, browserContent, primary = true, checkIdle = ::checkPrimaryIdle)
        setContentView(primaryIdleDisplay)

        if (isIncognito) {
            applyIncognitoUI() 
        }

        if (isIncognito) {
            webView = object : com.squirrelly.slimbrowser.ui.bottomscreen.IdleAwareWebView(this) {
                override fun onCreateInputConnection(outAttrs: android.view.inputmethod.EditorInfo): android.view.inputmethod.InputConnection? {
                    val ic = super.onCreateInputConnection(outAttrs)
                    if (outAttrs != null) {
                        outAttrs.imeOptions = outAttrs.imeOptions or android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
                    }
                    return ic
                }
            }
            // Replace the XML webView with this custom one
            val container = findViewById<android.view.ViewGroup>(R.id.swipeRefreshLayout)
            val oldWebView = findViewById<View>(R.id.webView)
            val index = container.indexOfChild(oldWebView)
            container.removeView(oldWebView)
            webView.id = R.id.webView
            webView.layoutParams = oldWebView.layoutParams
            container.addView(webView, index)
        } else {
            webView = findViewById(R.id.webView)
        }

        // Isolate History for Incognito
        val historyDbName = if (isIncognito) "history_incognito.db" else "history.db"
        historyManager = com.squirrelly.slimbrowser.data.HistoryManager(this, historyDbName)

        // Reserve the actual app header height, even when immersive system insets are zero.
        val activeStatusBar = findViewById<View>(R.id.activeStatusBar)
        val statusBarHeader = findViewById<View>(R.id.statusBarHeader)
        val swipeRefresh = findViewById<View>(R.id.swipeRefreshLayout)
        val minimumHeaderHeight = statusBarHeader.minimumHeight

        statusBarHeader.addOnLayoutChangeListener { header, _, _, _, _, _, _, _, _ ->
            val params = swipeRefresh.layoutParams as android.widget.FrameLayout.LayoutParams
            // Only reserve the persistent header; expanded controls remain an overlay.
            if (params.topMargin != header.bottom + inspectorToolbarInset) {
                params.topMargin = header.bottom + inspectorToolbarInset
                swipeRefresh.layoutParams = params
            }
        }

        ViewCompat.setOnApplyWindowInsetsListener(activeStatusBar) { view, windowInsets ->
            val insets = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            view.setPadding(0, 0, 0, 0)
            statusBarHeader.minimumHeight = maxOf(minimumHeaderHeight, insets.top)
            WindowInsetsCompat.CONSUMED
        }

        setupActiveStatusBar()
        
        swipeRefreshLayout = findViewById(R.id.swipeRefreshLayout)
        swipeRefreshLayout.setOnRefreshListener {
            reloadBrowserPage()
            // Also update domain just in case
            updateDomainLabel(this.webView.url)
        }

        setupWebView(swipeRefreshLayout)
        android.util.Log.i("BrowserStartup", "views ready private=$isIncognito activityMs=${android.os.SystemClock.elapsedRealtime() - activityStartedAt}")
        setupBackHandling()

        if (isIncognito) {
            applyIncognitoUI()
            // Global keyboard privacy hint
            window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
        }
        
        // Handle Intent (External Link or History) -> Open in New Tab
        val incomingUrl = intent?.dataString
        val privateLink = intent?.action == IncognitoActivity.ACTION_OPEN_PRIVATE_TAB
        if (incomingUrl != null && (!privateLink ||
                (isIncognito && savedInstanceState == null && incomingUrl.toHttpUrlOrNull() != null))) {
            val url = incomingUrl
            TabManager.addTab(url, "New Tab")
            if (!isIncognito) TabManager.saveState(this)
        }
        
        // Load Current Tab (Restored or New)
        val currentTab = TabManager.getCurrentTab()
        if (currentTab != null) {
            loadBrowserUrl(currentTab.url)
        }
        
        gestureTargets = findViewById(R.id.gestureTargets)

        // System Gesture Exclusion (API 29+)
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            findViewById<View>(R.id.container).addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                updateGestureExclusionRects()
            }
        }

        refreshTabsUI()
        
        // Setup Bottom Screen Link Navigator
        setupLinkNavigator()

        renderFilterStartup(NetworkManager.filterLoading.value)
        activityScope.launch {
            NetworkManager.filterLoading.collect { if (!tearingDown) renderFilterStartup(it) }
        }
        // Auto-Update Blocklist (Silent)
        activityScope.launch(Dispatchers.IO) {
            filteringReady.await()
            NetworkManager.checkForUpdates(applicationContext, privacyProfile.adBlockMayBeUsed)
        }
        // Independent from filteringReady: update failures can never delay the navigation gate.
        if (!isIncognito) activityScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                startupUpdates?.available?.collect { showStartupUpdateNotice() }
            }
        }
    }

    private fun showStartupUpdateNotice() {
        val checks = startupUpdates ?: return
        val release = checks.available.value
        if (release == null) {
            startupUpdateNotice?.dismiss(); startupUpdateNotice = null
            return
        }
        if (tearingDown || !firstNavigationLogged || customView != null ||
            !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) || startupUpdateNotice != null) return
        val notice = Snackbar.make(findViewById(R.id.container),
            getString(R.string.update_startup_notice, release.version), 12_000)
            .setBackgroundTint(androidx.core.content.ContextCompat.getColor(this, R.color.settings_surface))
            .setTextColor(androidx.core.content.ContextCompat.getColor(this, R.color.settings_on_surface))
            .setActionTextColor(OledTheme.palette(this).ink)
            .setAction(R.string.update_startup_later) { checks.dismiss(release) }
        notice.view.setOnClickListener {
            checks.dismiss(release)
            openSettingsModule()
            bottomScreenModules.filterIsInstance<SettingsModule>().firstOrNull()?.requestUpdateCheck()
        }
        notice.addCallback(object : Snackbar.Callback() {
            override fun onDismissed(bar: Snackbar?, event: Int) {
                if (startupUpdateNotice === notice) startupUpdateNotice = null
                if (event == DISMISS_EVENT_TIMEOUT || event == DISMISS_EVENT_SWIPE || event == DISMISS_EVENT_ACTION)
                    checks.dismiss(release)
            }
        })
        startupUpdateNotice = notice
        notice.show()
    }

    private fun setupActiveStatusBar() {
        val header = findViewById<View>(R.id.statusBarHeader)
        val expandedControls = findViewById<View>(R.id.expandedControls)
        val menuOverlay = findViewById<View>(R.id.menuOverlay)
        val urlInput = findViewById<android.widget.EditText>(R.id.etUrlBar)
        val goBtn = findViewById<View>(R.id.btnGo)
        val clearBtn = findViewById<View>(R.id.btnClear)
        val backBtn = findViewById<View>(R.id.btnBack)
        val fwdBtn = findViewById<View>(R.id.btnForward)
        val settingsBtn = findViewById<View>(R.id.btnPanelSettings)
        // videoBtn removed (ExoPlayer deleted, btnPanelVideo no longer in layout)

        // Helper to close panel
        fun closePanel() {
            expandedControls.visibility = View.GONE
            menuOverlay.visibility = View.GONE
            
            // Hide keyboard
            val imm = getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager
            imm.hideSoftInputFromWindow(urlInput.windowToken, 0)
        }

        // Helper to update UI state (URL + Nav Buttons)
        fun updatePanelUI() {
            if (expandedControls.visibility == View.VISIBLE) {
                // Only update text if not focused to avoid interrupting typing? 
                // User said "Address bar is stale". Let's update it.
                // But check focus? If user is typing, don't overwrite?
                if (!urlInput.hasFocus()) {
                    urlInput.setText(webView.url)
                }
                
                backBtn.alpha = if (webView.canGoBack()) 1.0f else 0.3f
                backBtn.isEnabled = webView.canGoBack()
                
                fwdBtn.alpha = if (webView.canGoForward()) 1.0f else 0.3f
                fwdBtn.isEnabled = webView.canGoForward()
            }
        }

        // Toggle Expand
        header.setOnClickListener {
            val parent = findViewById<android.view.ViewGroup>(R.id.activeStatusBar)
            androidx.transition.TransitionManager.beginDelayedTransition(parent)
            
            if (expandedControls.visibility == View.VISIBLE) {
                closePanel()
            } else {
                expandedControls.visibility = View.VISIBLE
                menuOverlay.visibility = View.VISIBLE
                // Force update on open
                urlInput.setText(webView.url) 
                updatePanelUI()
            }
        }
        
        // Navigation Actions
        backBtn.setOnClickListener { 
            if (webView.canGoBack()) {
                navigateBrowserHistory(-1)
                // Update UI slightly later to reflect new state? 
                // WebView state updates async. 
                // onPageStarted will handle it.
            }
        }
        
        fwdBtn.setOnClickListener { 
            if (webView.canGoForward()) {
                 navigateBrowserHistory(1)
            }
        }
        
        // Overlay Click -> Close
        menuOverlay.setOnClickListener {
            closePanel()
        }

        // URL Handling / Search
        val loadUrlAction = {
            val raw = urlInput.text.toString().trim()
            if (raw.isNotEmpty()) {
                val url = if (android.util.Patterns.WEB_URL.matcher(raw).matches() || (raw.contains(".") && !raw.contains(" "))) {
                     if (raw.startsWith("http")) raw else "https://$raw"
                } else {
                     // Search Query (Google)
                     "https://www.google.com/search?q=${java.net.URLEncoder.encode(raw, "UTF-8")}"
                }
                
                loadBrowserUrl(url)
                closePanel()
            }
        }
        
        // Auto Highlight (Robust)
        urlInput.setOnFocusChangeListener { view, hasFocus ->
            if (hasFocus) {
                // 'post' ensures this runs after the layout pass/keyboard setup
                // guarding against touch events clearing selection
                view.post { 
                    urlInput.selectAll()
                 }
            }
        }
        
        // Clear Button
        findViewById<View>(R.id.btnCopyUrl).setOnClickListener {
            webView.url?.takeIf { it.isNotBlank() && it != "about:blank" }?.let { url ->
                copyBrowserText(this, getString(R.string.link_clipboard_label), url, isIncognito)
                if (android.os.Build.VERSION.SDK_INT < 33) android.widget.Toast.makeText(this,
                    R.string.link_copied, android.widget.Toast.LENGTH_SHORT).show()
            }
        }
        clearBtn.setOnClickListener {
            urlInput.setText("")
        }

        goBtn.setOnClickListener { loadUrlAction() }
        urlInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_GO) {
                loadUrlAction()
                true
            } else false
        }

        // Settings
        settingsBtn.setOnClickListener {
            openSettingsModule()
            closePanel()
        }
        
        // Tabs
    findViewById<View>(R.id.btnTabs)?.setOnClickListener {
        openToolsModule(TabsModule.ID)
        closePanel()
    }

    // History
    val historyBtn = findViewById<View>(R.id.btnPanelHistory)
        historyBtn.setOnClickListener {
            openToolsModule(HistoryModule.ID)
            closePanel()
        }
        
        val videoBtn = findViewById<View>(R.id.btnPanelVideo)
        videoBtn?.setOnClickListener {
            showVideoSelectionDialog()
            closePanel()
        }

        // Incognito Button
        val incognitoBtn = findViewById<android.widget.ImageButton>(R.id.btnIncognito)
        if (isIncognito) {
            // Keep the eye icon but maybe slightly different color/tint
            incognitoBtn?.setImageResource(R.drawable.ic_visibility_off)
            incognitoBtn?.backgroundTintList = android.content.res.ColorStateList.valueOf(android.graphics.Color.parseColor("#FFBB86FC"))
            incognitoBtn?.contentDescription = "Incognito Active"
        }
        
        incognitoBtn?.setOnClickListener {
            if (isIncognito) {
                showExitConfirmation()
            } else {
                val intent = android.content.Intent(this, IncognitoActivity::class.java)
                intent.putExtra(EXTRA_IS_INCOGNITO, true)
                // Use singleTask or similar? No, let's just add a debounce flag to the app object or similar
                // For now, FLAG_ACTIVITY_CLEAR_TOP or FLAG_ACTIVITY_SINGLE_TOP might help if it was already launched
                intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
                
                // Debounce: Disable button for 1 second
                incognitoBtn?.isEnabled = false
                incognitoBtn?.postDelayed({ incognitoBtn?.isEnabled = true }, 1000)
                
                startActivity(intent)
                closePanel()
            }
        }
    }

    private fun showExitConfirmation() {
        com.squirrelly.slimbrowser.ui.bottomscreen.moduleAlertBuilder(this)
            .setTitle("Exit Incognito?")
            .setMessage("All browsing activity, history, and tabs from this session will be permanently deleted.")
            .setPositiveButton("Exit") { _, _ -> 
                performIncognitoCleanup()
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.LOLLIPOP) {
                    finishAndRemoveTask()
                } else {
                    finish()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun applyIncognitoUI() {
        val activeStatusBar = findViewById<View>(R.id.activeStatusBar)
        activeStatusBar?.setBackgroundColor(android.graphics.Color.parseColor("#FF1A0033")) // Deep Purple
        
        val incognitoLabel = findViewById<android.widget.TextView>(R.id.tvIncognitoLabel)
        incognitoLabel?.visibility = View.VISIBLE

        // FLAG_SECURE is now handled in onStart for better persistence
        incognitoLabel?.text = "incognito"
        
        // Maybe change the theme of the progress bar etc.
        findViewById<android.widget.ProgressBar>(R.id.progressBar)?.progressTintList = 
            android.content.res.ColorStateList.valueOf(android.graphics.Color.parseColor("#FFBB86FC"))
            
        // Keyboard Incognito (Global Privacy)
        val urlInput = findViewById<android.widget.EditText>(R.id.etUrlBar)
        urlInput?.let {
            it.imeOptions = it.imeOptions or android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            it.inputType = it.inputType or android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        }
    }
    

    
    private fun updateDomainLabel(url: String?) {
        val tvDomain = findViewById<android.widget.TextView>(R.id.tvDomainName)
        if (url.isNullOrEmpty()) {
            tvDomain.setText(R.string.app_name)
            return
        }
        try {
            val uri = android.net.Uri.parse(url)
            tvDomain.text = uri.host ?: getString(R.string.app_name)
        } catch (e: Exception) {
            tvDomain.setText(R.string.app_name)
        }
    }

    private val browserUserAgent = "Mozilla/5.0 (Linux; Android 14; Pixel 8 Build/UD1A.230805.019; wv) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/119.0.6045.163 Mobile Safari/537.36"

    private fun interceptBrowserRequest(request: WebResourceRequest, page: BrowserPageContext, primary: Boolean): WebResourceResponse? {
        val url = request.url.toString()

        val classification = FilterRequestClassifier.describe(
            url, request.isForMainFrame, request.requestHeaders)
        val type = classification.type
        val policy = privacyProfile.store.snapshot
        var rule: com.squirrelly.slimbrowser.privacy.AdBlockRuleDecision? = null
        val rules = NetworkManager.activeRules()
        val filterRequest = com.squirrelly.slimbrowser.privacy.FilterRequest(url, page.url, type, request.method)
        // One site-aware gate before either native networking or the DoH proxy.
        val decision = BrowserAdBlockPolicy.evaluateScoped(policy, page,
            url, request.isForMainFrame,
            if (rules.hasScopedRules) { { _ -> rules.evaluateFirstParty(filterRequest).also { rule = it }.blocked } } else null) {
                rules.evaluate(filterRequest).also { rule = it }.blocked
            }
        val content = BrowserNoScriptPolicy.request(policy, page, url, type, request.isForMainFrame)
        if (primary) {
            privacyProfile.recordObservation(page, url, classification, decision, content, rule)
            privacyProfile.adBlockDiagnostics.record(decision.reason)
            val trace = privacyProfile.requestTrace
            if (trace.isRecording()) {
                // Shadow evaluation exposes exemption gaps without changing enforcement.
                val observedRule = rule ?: if (decision.reason == com.squirrelly.slimbrowser.privacy.AdBlockRequestReason.FIRST_PARTY)
                    rules.evaluate(filterRequest) else null
                trace.record(com.squirrelly.slimbrowser.privacy.TraceAction.RESOURCE,
                    page.url, url, type, decision.reason, observedRule, content)
            }
        }
        if (decision.blocked || content.permission == ContentPermission.BLOCK) {
            val reason = if (decision.blocked && content.permission == ContentPermission.BLOCK) "Blocked by AdBlock and NoScript"
                else if (decision.blocked) "Blocked by AdBlock" else "Blocked by NoScript"
            return WebResourceResponse("text/plain", "utf-8", 403, reason,
                mapOf("Cache-Control" to "no-store"), java.io.ByteArrayInputStream(byteArrayOf()))
        }
        if (primary && isVideoUrl(url)) {
            // Preserve the existing media-specific AdBlock eligibility check for
            // the video queue, after both actual request gates have allowed it.
            val media = filterRequest.copy(type = FilterResourceType.MEDIA, method = "GET")
            val videoAd = BrowserAdBlockPolicy.evaluateScoped(policy, page, url, false,
                if (rules.hasScopedRules) { { _ -> rules.evaluateFirstParty(media).blocked } } else null) {
                    rules.evaluate(media).blocked
                }
            if (!videoAd.blocked) addVideoToQueue(url, request.requestHeaders)
        }

        // 3. DNS Enforcement (Proxy via OkHttp with DoH)
        return NetworkManager.proxyRequest(this, request, page.url, browserUserAgent)
    }

    private fun setupWebView(swipeRefresh: SwipeRefreshLayout? = null) {
        browserPlayback.install(webView)
        setupLinkLongPress()

        webView.settings.apply {
            javaScriptEnabled = BrowserNoScriptPolicy.javaScriptEnabled(privacyProfile.store.snapshot, requestPage)
            domStorageEnabled = true
            databaseEnabled = true
            
            // "Performance for spotty network"
            // 1. Data Saver
            val prefs = getSharedPreferences("app_prefs", MODE_PRIVATE)
            blockNetworkImage = prefs.getBoolean("block_images", false)
            
            // 2. Smart Cache
            // If we are offline, FORCE cache usage.
            // If online, use default (which checks cache expiry).
            val cm = getSystemService(android.content.Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
            val activeNetwork = cm.activeNetworkInfo
            val isConnected = activeNetwork != null && activeNetwork.isConnected
            
            cacheMode = if (isConnected) {
                android.webkit.WebSettings.LOAD_DEFAULT
            } else {
                android.webkit.WebSettings.LOAD_CACHE_ELSE_NETWORK
            }
 
            // 3. Compatibility (Cloudflare / DDoS Fix)
            userAgentString = browserUserAgent
            mediaPlaybackRequiresUserGesture = !ContentPolicyResolver.allowsPlaybackWithoutGesture(
                privacyProfile.store.snapshot, requestPage.url?.let(SiteKey::fromUrl))
        }


        mainBrowserCsp = MainBrowserCsp(webView)
        fullscreenVideoInput = FullscreenVideoInputRepair(webView)
        synchronizeMainCsp()
        savedElementHider = SavedElementHider(webView)
        synchronizeSavedHides()
        webView.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? =
                request?.let { interceptBrowserRequest(it, requestPage, primary = true) }

            override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                if (tearingDown) return
                elementInspector?.close()
                super.onPageStarted(view, url, favicon)
                browserPlayback.clearFrameTarget()
                view?.let { browserPlayback.resumeRecovery.onPageStarted(it, url) }
                url?.let {
                    pendingNavigationUrl = null
                    preparePageContext(it)
                    applyDocumentPolicies()
                }
                updateDomainLabel(url)
                findViewById<View>(R.id.tvScriptsDisabledNotice)?.visibility = View.GONE
                detectedVideos.clear()
                refreshVideoQueueUI()
                // Clear stale cache for new navigation
                BrowserContentCache.clear()
                bottomScreenViewModel.publish(BrowserPageState(
                    metadata = PageMetadata(url = url ?: ""),
                    status = BrowserPageState.Status.LOADING
                ))
                linkNavigatorViewModel.setLoading(true)
            }

            override fun onReceivedError(
                view: WebView?,
                request: android.webkit.WebResourceRequest?,
                error: android.webkit.WebResourceError?
            ) {
                super.onReceivedError(view, request, error)
                // Only fire for main frame failures, not sub-resource errors
                if (request?.isForMainFrame == true) {
                    publishBottomScreenFailure(request.url?.toString() ?: "")
                }
            }

            override fun onReceivedHttpError(
                view: WebView?,
                request: android.webkit.WebResourceRequest?,
                errorResponse: android.webkit.WebResourceResponse?
            ) {
                super.onReceivedHttpError(view, request, errorResponse)
                if (request?.isForMainFrame == true) {
                    publishBottomScreenFailure(request.url?.toString() ?: "")
                }
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                fullscreenVideoInput?.synchronize()
                super.onPageFinished(view, url)
                if (mainCspHistoryReload && view === webView && url == webView.url) {
                    mainCspHistoryReload = false
                    reloadBrowserPage()
                    return
                }
                synchronizeCommittedPageContext(view, url)
                swipeRefresh?.isRefreshing = false

                // "Refresh Stale UI"
                val expandedControls = findViewById<View>(R.id.expandedControls)
                if (expandedControls != null && expandedControls.visibility == View.VISIBLE) {
                     val backBtn = findViewById<View>(R.id.btnBack)
                     val fwdBtn = findViewById<View>(R.id.btnForward)
                     val urlInput = findViewById<android.widget.EditText>(R.id.etUrlBar)
                     if (urlInput != null && !urlInput.hasFocus()) urlInput.setText(url)
                     if (backBtn != null) {
                         backBtn.alpha = if (view?.canGoBack() == true) 1.0f else 0.3f
                         backBtn.isEnabled = view?.canGoBack() == true
                     }
                     if (fwdBtn != null) {
                         fwdBtn.alpha = if (view?.canGoForward() == true) 1.0f else 0.3f
                         fwdBtn.isEnabled = view?.canGoForward() == true
                     }
                }

                // JS single-pass extraction
                if (!isIncognito && view != null && url != null) {
                    extractPageContent(view, url)
                }
            }

            override fun onPageCommitVisible(view: WebView?, url: String?) {
                if (!firstPageLogged) {
                    firstPageLogged = true
                    android.util.Log.i("BrowserStartup", "first page visible private=$isIncognito activityMs=${android.os.SystemClock.elapsedRealtime() - activityStartedAt}")
                }
                super.onPageCommitVisible(view, url)
                synchronizeCommittedPageContext(view, url)
            }
            

            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val url = request?.url?.toString() ?: return false
                // Embedded player/frame navigation is handled by request filtering, not a top-level queue.
                if (!request.isForMainFrame) return false
                fun allowNavigation(): Boolean {
                    traceNavigation(url, com.squirrelly.slimbrowser.privacy.TraceAction.NAVIGATION_ALLOWED)
                    if (request.isForMainFrame) {
                        preparePageContext(url, true)
                        applyDocumentPolicies()
                    }
                    return false
                }
                
                // Intercept direct video clicks
                if (isVideoUrl(url)) {
                    traceNavigation(url, com.squirrelly.slimbrowser.privacy.TraceAction.VIDEO_ACTION)
                    showPlayOptionsDialog(url)
                    return true
                }
                
                // Check gesture for others
                val hitType = view?.hitTestResult?.type ?: WebView.HitTestResult.UNKNOWN_TYPE
                val isUserGesture = hitType == WebView.HitTestResult.SRC_ANCHOR_TYPE || 
                                    hitType == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE
                
                // Navigation queuing has its own setting; it is not an AdBlock rule.
                val isUserNavigation = request.hasGesture() || isUserGesture
                if (BrowserNavigationPolicy.shouldQueue(url, view?.url, request.isForMainFrame,
                        isUserNavigation, privacyProfile.queueAutomaticNavigations)) {
                    traceNavigation(url, com.squirrelly.slimbrowser.privacy.TraceAction.NAVIGATION_QUEUED)
                    showRedirectQueuePrompt(url)
                    return true 
                }

                return allowNavigation()
            }
            
            override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                super.doUpdateVisitedHistory(view, url, isReload)
                if (url != null && !tearingDown) {
                   if (!isReload) historyManager.logVisit(url, view?.title)
                   TabManager.updateCurrentTab(url, view?.title)
                   if (!isIncognito) TabManager.saveState(this@MainActivity)
                }
            }
        }

        val progressBar = findViewById<android.widget.ProgressBar>(R.id.progressBar)

        webView.webChromeClient = object : android.webkit.WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                if (newProgress < 100) {
                    if (progressBar.visibility != View.VISIBLE) {
                        progressBar.visibility = View.VISIBLE
                    }
                    progressBar.progress = newProgress
                } else {
                    progressBar.visibility = View.GONE
                }
            }

            override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                super.onShowCustomView(view, callback)
                if (customView != null) {
                    callback?.onCustomViewHidden()
                    return
                }

                customView = view
                startupUpdateNotice?.dismiss(); startupUpdateNotice = null
                fullscreenVideoInput?.synchronize()
                customViewCallback = callback
                
                val customViewContainer = findViewById<android.widget.FrameLayout>(R.id.customViewContainer)
                customViewContainer.addView(view)
                customViewContainer.visibility = View.VISIBLE
                primaryIdleDisplay.wake()
                view?.requestFocus()
                // The opaque custom view covers the browser. Keep WebView attached and visible
                // underneath so the secondary Playback module can still query its renderer.
                findViewById<View>(R.id.swipeRefreshLayout).importantForAccessibility =
                    View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                findViewById<View>(R.id.activeStatusBar).visibility = View.GONE // Hide status bar
                
                hideSystemUI()
                if (currentDisplayMode == DisplayModeHelper.Mode.SECONDARY_DISPLAY) {
                    setupNavigatorForMode(currentDisplayMode, findViewById(R.id.linkNavigatorPanel))
                }
            }

            override fun onHideCustomView() {
                super.onHideCustomView()
                val customViewContainer = findViewById<android.widget.FrameLayout>(R.id.customViewContainer)
                customViewContainer.removeView(customView)
                customViewContainer.visibility = View.GONE
                findViewById<View>(R.id.swipeRefreshLayout).importantForAccessibility =
                    View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
                findViewById<View>(R.id.activeStatusBar).visibility = View.VISIBLE // Show status bar
                
                customView = null
                showStartupUpdateNotice()
                val callback = customViewCallback
                customViewCallback = null
                callback?.onCustomViewHidden()
                webView.post {
                    if (!tearingDown && customView == null) webView.requestFocus()
                }
            }
            
            override fun onReceivedTitle(view: WebView?, title: String?) {
                super.onReceivedTitle(view, title)
                val url = view?.url
                if (!tearingDown && !url.isNullOrEmpty() && !title.isNullOrEmpty()) {
                    historyManager.logVisit(url, title)
                    TabManager.updateCurrentTab(url, title)
                    if (!isIncognito) TabManager.saveState(this@MainActivity)
                }
            }

            override fun onReceivedIcon(view: WebView?, icon: android.graphics.Bitmap?) {
                if (!isIncognito && !tearingDown && icon != null) {
                    view?.url?.let { shortcutStore.cacheIcon(it, icon) }
                }
            }
        }
    }

    private var customView: View? = null
    private var customViewCallback: android.webkit.WebChromeClient.CustomViewCallback? = null

    /**
     * Single-pass JS extraction. Runs after onPageFinished, populates BrowserContentCache,
     * then fires the PAGE_FINISHED broadcast so companion apps know to pull fresh data.
     */
    @Suppress("SetJavaScriptEnabled")
    private fun extractPageContent(view: WebView, url: String) {
        if (tearingDown || view.url != url) return
        // Do not enable page scripts to populate Links. Publish an explicit unavailable state.
        if (!view.settings.javaScriptEnabled) {
            val metadata = PageMetadata(url = url, title = view.title.orEmpty())
            BrowserContentCache.update(metadata, emptyList())
            bottomScreenViewModel.publish(BrowserPageState(metadata, status = BrowserPageState.Status.SCRIPTS_DISABLED))
            findViewById<View>(R.id.tvScriptsDisabledNotice)?.visibility = View.VISIBLE
            linkNavigatorViewModel.loadLinks(emptyList())
            linkNavigatorViewModel.setLoading(false)
            return
        }
        val js = """
            (function() {
                var meta = {
                    url: window.location.href,
                    title: document.title,
                    lang: document.documentElement.lang || 'en',
                    wordCount: (document.body ? document.body.innerText.split(/\\s+/).filter(function(w){return w.length > 0}).length : 0),
                    bodyPreview: (document.body ? document.body.innerText.substring(0, 500) : '')
                };
                var links = [];
                var anchors = document.querySelectorAll('a[href]');
                var origin = window.location.origin;
                for (var i = 0; i < Math.min(anchors.length, 200); i++) {
                    var a = anchors[i];
                    var href = a.href;
                    if (!href || href.startsWith('javascript:') || href.startsWith('mailto:')) continue;
                    var section = null;
                    var parent = a.parentElement;
                    for (var j = 0; j < 5 && parent; j++) {
                        var heading = parent.querySelector('h1,h2,h3,h4');
                        if (heading) { section = heading.innerText.trim().substring(0,80); break; }
                        parent = parent.parentElement;
                    }
                    links.push({
                        text: a.innerText.trim().substring(0,120),
                        href: href,
                        section: section,
                        isExternal: !href.startsWith(origin)
                    });
                }
                return JSON.stringify({meta: meta, links: links});
            })()
        """.trimIndent()

        view.evaluateJavascript(js) { rawJson ->
            if (tearingDown || !view.settings.javaScriptEnabled || view.url != url) return@evaluateJavascript
            if (rawJson == null || rawJson == "null") {
                publishBottomScreenFailure(url)
                return@evaluateJavascript
            }
            try {
                // evaluateJavascript returns a JSON-encoded string (or stringified json).
                // Use JsonParser to robustly unescape the outer string layer without breaking internal escapes.
                val jsonStr = try {
                    val parsedElement = com.google.gson.JsonParser.parseString(rawJson)
                    if (parsedElement.isJsonPrimitive && parsedElement.asJsonPrimitive.isString) {
                        parsedElement.asString
                    } else {
                        rawJson
                    }
                } catch (e: Exception) {
                    rawJson.removePrefix("\"").removeSuffix("\"").replace("\\\"", "\"").replace("\\\\", "\\")
                }

                @Keep
                data class RawLink(
                    @SerializedName("text") val text: String = "",
                    @SerializedName("href") val href: String = "",
                    @SerializedName("section") val section: String? = null,
                    @SerializedName("isExternal") val isExternal: Boolean = false
                )

                @Keep
                data class RawMeta(
                    @SerializedName("url") val url: String = "",
                    @SerializedName("title") val title: String = "",
                    @SerializedName("lang") val lang: String = "en",
                    @SerializedName("wordCount") val wordCount: Int = 0,
                    @SerializedName("bodyPreview") val bodyPreview: String = ""
                )

                @Keep
                data class ExtractionResult(
                    @SerializedName("meta") val meta: RawMeta = RawMeta(),
                    @SerializedName("links") val links: List<RawLink> = emptyList()
                )

                val result = Gson().fromJson(jsonStr, ExtractionResult::class.java)

                val metadata = PageMetadata(
                    url      = result.meta.url.ifEmpty { url },
                    title    = result.meta.title,
                    lang     = result.meta.lang,
                    wordCount = result.meta.wordCount,
                    bodyPreview = result.meta.bodyPreview
                )
                val extractedLinks = result.links.map { l ->
                    ExtractedLink(text = l.text, href = l.href,
                                  section = l.section, isExternal = l.isExternal)
                }
                BrowserContentCache.update(metadata, extractedLinks)
                bottomScreenViewModel.publish(BrowserPageState(
                    metadata, extractedLinks, BrowserPageState.Status.READY
                ))
                linkNavigatorViewModel.setLoading(false)
                if (isNavigatorVisible()) {
                    linkNavigatorViewModel.loadFromCache()
                }

            } catch (e: Exception) {
                linkNavigatorViewModel.setLoading(false)
                android.util.Log.w("BrowserContent", "JS extraction parse error: ${e.message}")
                publishBottomScreenFailure(url)
                // Don't update cache on parse failure — leave previous data or cleared state
            }
        }
    }

    private fun refreshTabsUI() {
        tabsChanged.value = Unit
        val tvCount = findViewById<android.widget.TextView>(R.id.tvTabCount)
        if (tvCount != null) {
            tvCount.text = TabManager.getTabs().size.toString()
        }
    }

    private fun setupLinkLongPress() {
        webView.onLinkLongPress { requestHref ->
            val page = requestPage
            requestHref { url, text ->
                if (page == requestPage && !tearingDown &&
                    lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) {
                    showLinkActions(url, text)
                }
            }
        }
    }

    internal fun showLinkActions(url: String, text: String? = null) = showLinkActions(url, text, null)

    private fun showLinkActions(url: String, text: String?, sourceView: View?, sourceIsCurrent: () -> Boolean = { true },
                                foregroundOpened: () -> Unit = {}, extra: List<ModuleLinkAction> = emptyList(),
                                feedback: ((Int) -> Unit)? = null) {
        if (url.toHttpUrlOrNull() == null) return
        val labelText = text?.trim()?.takeIf { it.isNotEmpty() }
        val labels = mutableListOf(R.string.link_open_new_tab, R.string.link_open_background_tab, R.string.link_copy)
        if (browseModule != null && bottomScreenPresentation?.isShowing == true) {
            labels.add(R.string.link_open_bottom_screen)
        }
        if (labelText != null) labels.add(R.string.link_copy_text)
        if (!isIncognito) labels.add(R.string.link_open_incognito)
        val page = requestPage
        linkActionsDialog?.dismiss()
        linkActionsDialog = com.squirrelly.slimbrowser.ui.bottomscreen.moduleAlertBuilder(sourceView?.context ?: this)
            .setTitle(R.string.link_actions_title)
            .setItems((labels + extra.map { it.label }).map { getString(it) }.toTypedArray()) { _, choice ->
                if (tearingDown || (sourceView == null && page != requestPage) ||
                    (sourceView != null && (!sourceView.isAttachedToWindow || !sourceIsCurrent()))) return@setItems
                if (choice >= labels.size) {
                    extra[choice - labels.size].run()
                    return@setItems
                }
                when (labels[choice]) {
                    R.string.link_open_new_tab, R.string.link_open_background_tab -> {
                        val foreground = labels[choice] == R.string.link_open_new_tab
                        TabManager.addTab(url, select = foreground)
                        if (!isIncognito) TabManager.saveState(this)
                        refreshTabsUI()
                        if (foreground) {
                            loadBrowserUrl(url)
                            feedback?.invoke(R.string.link_new_tab_opened)
                            foregroundOpened()
                        } else if (feedback != null) feedback(R.string.link_background_tab_added)
                        else android.widget.Toast.makeText(this, R.string.link_background_tab_added,
                            android.widget.Toast.LENGTH_SHORT).show()
                    }
                    R.string.link_copy, R.string.link_copy_text -> {
                        val copyText = labels[choice] == R.string.link_copy_text
                        val label = if (copyText) R.string.link_copy_text else R.string.link_clipboard_label
                        copyBrowserText(this, getString(label), if (copyText) labelText.orEmpty() else url, isIncognito)
                        val notice = if (copyText) R.string.link_text_copied else R.string.link_copied
                        if (feedback != null) feedback(notice)
                        else if (android.os.Build.VERSION.SDK_INT < 33) {
                            android.widget.Toast.makeText(this, notice, android.widget.Toast.LENGTH_SHORT).show()
                        }
                    }
                    R.string.link_open_bottom_screen -> {
                        val fromModule = sourceView != null && sourceView.display?.displayId == bottomScreenPresentation?.display?.displayId
                        if (fromModule && bottomScreenViewModel.selectedModuleId == BrowseModule.ID) browseModule?.open(url)
                        else openLinkOnBottomScreen(url, if (fromModule) activeBrowseSource() else null)
                        feedback?.invoke(R.string.link_bottom_opened)
                    }
                    R.string.link_open_incognito -> {
                        startActivity(Intent(this, IncognitoActivity::class.java).apply {
                            action = IncognitoActivity.ACTION_OPEN_PRIVATE_TAB
                            data = android.net.Uri.parse(url)
                        })
                        feedback?.invoke(R.string.link_incognito_opened)
                        foregroundOpened()
                    }
                }
            }.create().also { dialog ->
                val detachListener = object : View.OnAttachStateChangeListener {
                    override fun onViewAttachedToWindow(view: View) = Unit
                    override fun onViewDetachedFromWindow(view: View) { dialog.dismiss() }
                }
                if (sourceView != null) {
                    dialog.window?.apply {
                        setType(android.view.WindowManager.LayoutParams.TYPE_APPLICATION_ATTACHED_DIALOG)
                        attributes = attributes.apply { token = sourceView.applicationWindowToken }
                    }
                    sourceView.addOnAttachStateChangeListener(detachListener)
                }
                if (isIncognito) dialog.window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
                dialog.setOnDismissListener {
                    sourceView?.removeOnAttachStateChangeListener(detachListener)
                    if (linkActionsDialog === dialog) linkActionsDialog = null
                }
                dialog.show()
            }
    }

    private fun activeBrowseSource(): com.squirrelly.slimbrowser.ui.bottomscreen.BrowseReturnSource? =
        bottomScreenModules.firstOrNull { it.id == bottomScreenViewModel.selectedModuleId }?.let {
            com.squirrelly.slimbrowser.ui.bottomscreen.BrowseReturnSource(it.id, it.titleRes,
                if (it.id == com.squirrelly.slimbrowser.ui.bottomscreen.MyAnimeListTrackerModule.ID) R.string.browse_return_tracker else it.titleRes)
        }

    private fun openLinkOnBottomScreen(url: String,
        source: com.squirrelly.slimbrowser.ui.bottomscreen.BrowseReturnSource? = null) {
        val presentation = bottomScreenPresentation?.takeIf { it.isShowing } ?: return
        val browse = browseModule ?: return
        if (presentation.selectModule(BrowseModule.ID)) browse.openFrom(url, source)
    }

    private fun dismissBottomScreen(retainBrowse: Boolean = false) {
        bottomScreenPresentation?.dismiss()
        bottomScreenPresentation = null
        if (!retainBrowse) {
            browseModule?.close()
            browseModule = null
        }
    }

    private fun selectModuleTab(id: String): String? {
        val index = TabManager.getTabs().indexOfFirst { it.id == id }
        val tab = TabManager.switchTo(index) ?: return null
        if (!isIncognito) TabManager.saveState(this)
        refreshTabsUI()
        return tab.url
    }

    private fun closeModuleTab(id: String): (() -> Unit)? {
        val tabs = TabManager.getTabs()
        val index = tabs.indexOfFirst { it.id == id }
        val tab = tabs.getOrNull(index) ?: return null
        TabManager.closeTab(index)
        privacyProfile.closeTab(id)
        if (!isIncognito) TabManager.saveState(this)
        val currentUrl = TabManager.getCurrentTab()?.url ?: "https://www.google.com"
        if (webView.url != currentUrl) loadBrowserUrl(currentUrl)
        refreshTabsUI()
        return {
            TabManager.insertTab(index, tab)
            if (!isIncognito) TabManager.saveState(this)
            refreshTabsUI()
        }
    }

    private fun createModuleTab(): String? {
        TabManager.addTab("https://www.google.com", "New Tab")
        if (!isIncognito) TabManager.saveState(this)
        refreshTabsUI()
        return TabManager.getCurrentTab()?.url
    }


    private fun getVideoHeaders(url: String): Map<String, String> {
        val headers = mutableMapOf<String, String>()
        
        // 1. Get User-Agent
        headers["User-Agent"] = webView.settings.userAgentString ?: "Mozilla/5.0 (Linux; Android 10) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/119.0.0.0 Mobile Safari/537.36"
        
        // 2. Get Cookies
        val cookieManager = android.webkit.CookieManager.getInstance()
        val cookies = cookieManager.getCookie(url)
        if (!cookies.isNullOrEmpty()) {
            headers["Cookie"] = cookies
        }
        
        return headers
    }

    private fun traceNavigation(url: String, action: com.squirrelly.slimbrowser.privacy.TraceAction) {
        val trace = privacyProfile.requestTrace
        if (!trace.isRecording()) return
        val page = requestPage
        val type = com.squirrelly.slimbrowser.privacy.FilterResourceType.DOCUMENT
        trace.record(action, page.url, url, type, null,
            NetworkManager.evaluate(com.squirrelly.slimbrowser.privacy.FilterRequest(url, page.url, type)))
    }

    private fun showRedirectQueuePrompt(url: String) {
        runOnUiThread {
             android.widget.Toast.makeText(this, "Redirect Blocked", android.widget.Toast.LENGTH_SHORT).show()
             
             val snackContainer = findViewById<android.widget.LinearLayout>(R.id.redirectContainer)
             if (snackContainer != null) {
                 // 1. Prevent Stacking: Clear previous
                 snackContainer.removeAllViews()
                 
                 val tv = android.widget.TextView(this)
                 tv.text = "Redirect blocked: ${url.take(30)}... [TAP TO OPEN]"
                 tv.setTextColor(android.graphics.Color.WHITE)
                 tv.setBackgroundColor(android.graphics.Color.DKGRAY)
                 tv.setPadding(16, 16, 16, 16)
                 
                 // 2. Click to Open
                 tv.setOnClickListener {
                     loadBrowserUrl(url)
                     snackContainer.removeView(tv)
                     snackContainer.visibility = View.GONE
                 }
                 
                 snackContainer.addView(tv)
                 snackContainer.visibility = View.VISIBLE
                 
                 // 3. Auto-Dismiss after 3 seconds
                 tv.postDelayed({
                     if (snackContainer.indexOfChild(tv) != -1) {
                         snackContainer.removeView(tv)
                         if (snackContainer.childCount == 0) {
                             snackContainer.visibility = View.GONE
                         }
                     }
                 }, 4000)
             }
        }
    }

    private fun isVideoUrl(url: String): Boolean {
        val lowerUrl = url.lowercase()
        val videoExtensions = listOf(
            ".mp4", ".m4v", ".3gp", ".webm", ".mkv",
            ".m3u8", ".mpd",
            ".mov", ".avi", ".flv", ".ts", ".wmv"
        )
        return videoExtensions.any { ext -> 
            lowerUrl.endsWith(ext) || lowerUrl.contains("$ext?") 
        }
    }

    private fun addVideoToQueue(url: String, requestHeaders: Map<String, String>) {
        if (detectedVideos.put(url, mediaRequestContext(requestHeaders)) == null) {
            refreshVideoQueueUI()
        }
    }

    private fun refreshVideoQueueUI() {
        runOnUiThread {
            val badge = findViewById<View>(R.id.viewStatusBadge)
            val queue = findViewById<View>(R.id.panelVideoQueue)
            val countText = findViewById<android.widget.TextView>(R.id.tvPanelVideoCount)
            
            val count = detectedVideos.size
            if (count > 0) {
                badge?.visibility = View.VISIBLE
                queue?.visibility = View.VISIBLE
                countText?.text = count.toString()
            } else {
                badge?.visibility = View.GONE
                queue?.visibility = View.GONE
            }
        }
    }

    private fun showVideoSelectionDialog() {
        val builder = com.squirrelly.slimbrowser.ui.bottomscreen.moduleAlertBuilder(this)
        builder.setTitle("Detected Videos")
        
        val videoList = synchronized(detectedVideos) { detectedVideos.toList() }
        val displayList = videoList.map { (url, _) ->
             val uri = android.net.Uri.parse(url)
             uri.lastPathSegment ?: url.takeLast(20)
        }.toTypedArray()

        builder.setItems(displayList) { _, which ->
            val (selectedUrl, requestContext) = videoList[which]
            showPlayOptionsDialog(selectedUrl, requestContext)
        }
        
        builder.setNeutralButton("Clear All") { _, _ ->
            detectedVideos.clear()
            refreshVideoQueueUI()
        }
        
        builder.setNegativeButton("Close", null)
        builder.show()
    }

    private fun showPlayOptionsDialog(url: String, requestContext: Map<String, String>? = null) {
        val canOpenInBrowser = canOpenMediaInBrowser(url, detected = requestContext != null)
        val options = if (canOpenInBrowser) arrayOf("External Player", getString(R.string.open_in_app, getString(R.string.app_name)))
            else arrayOf("External Player")
        val builder = com.squirrelly.slimbrowser.ui.bottomscreen.moduleAlertBuilder(this)
        builder.setTitle("Play Video?")
        
        builder.setItems(options) { _, which ->
            when (which) {
                0 -> launchNativePlayer(url, requestContext)
                1 -> if (canOpenInBrowser) loadBrowserUrl(url) else Unit
            }
        }
        
        builder.setNegativeButton("Cancel", null)
        builder.show()
    }

    private fun launchNativePlayer(url: String, requestContext: Map<String, String>?) {
        // "External Player Integration"
        try {
            val intent = android.content.Intent(android.content.Intent.ACTION_VIEW)
            val uri = android.net.Uri.parse(url)
            
            intent.setDataAndType(uri, "video/*")
            putExternalMediaHeaders(intent, getVideoHeaders(url) + requestContext.orEmpty())

            intent.flags = android.content.Intent.FLAG_ACTIVITY_NEW_TASK
            
            val chooser = android.content.Intent.createChooser(intent, "Play Video With...")
            chooser.flags = android.content.Intent.FLAG_ACTIVITY_NEW_TASK
            startActivity(chooser)
        } catch (e: Exception) {
            android.widget.Toast.makeText(this, "No external video player found", android.widget.Toast.LENGTH_SHORT).show()
            if (canOpenMediaInBrowser(url, detected = requestContext != null)) loadBrowserUrl(url)
        }
    }

    private fun closeNativePlayer() {
        // ExoPlayer removed. Internal player is gone; back press now returns from fullscreen custom view only.
        findViewById<View>(R.id.swipeRefreshLayout).visibility = View.VISIBLE
        findViewById<View>(R.id.activeStatusBar).visibility = View.VISIBLE
    }

    private fun setupBackHandling() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (elementInspector?.active == true) {
                    elementInspector?.close()
                } else if (currentDisplayMode == DisplayModeHelper.Mode.SINGLE_SCREEN && isNavigatorVisible()) {
                    collapseNavigator()
                } else if (customView != null) {
                    webView.webChromeClient?.onHideCustomView()
                } else if (webView.canGoBack()) {
                    navigateBrowserHistory(-1)
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })
    }

    private fun hideSystemUI() {
        // "Minimal UI -> Hide address bar (system bars) during playback"
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).let { controller ->
            controller.hide(WindowInsetsCompat.Type.systemBars())
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    private fun synchronizeCommittedPageContext(view: WebView?, callbackUrl: String?) {
        if (view == null || view !== webView) return
        val visibleUrl = view.url ?: return
        val visibleSite = SiteKey.fromUrl(visibleUrl) ?: return
        // During Back/Forward or an app-initiated load, the old document may finish
        // before WebView switches its visible URL. Do not replace the preflight
        // destination policy with that old document's policy.
        pendingNavigationUrl?.let { destination ->
            if (visibleUrl != destination) return
            pendingNavigationUrl = null
        }
        // Ignore an old page's late completion after navigation to another origin.
        if (callbackUrl?.let { SiteKey.fromUrl(it) } != visibleSite) return
        if (requestPage.url != visibleUrl || requestPage.tabId != TabManager.getCurrentTab()?.id)
            preparePageContext(visibleUrl)
    }

    private fun preparePageContext(url: String, newNavigation: Boolean = false) {
        if (newNavigation) pendingNavigationUrl = url
        if (newNavigation || requestPage.url != url) elementInspector?.close()
        val tab = TabManager.getCurrentTab()?.id
        if (newNavigation || requestPage.url != url || requestPage.tabId != tab) navigationSequence = nextNavigationId.incrementAndGet()
        requestPage = BrowserPageContext(tab, url, navigationSequence)
        privacyProfile.beginObservation(requestPage)
        privacyPage.value = requestPage
        if (newNavigation) rememberDocumentSettings() else updateReloadNeeded()
    }

    private fun rememberDocumentSettings() {
        appliedMainCsp = privacyProfile.mainCsp.snapshot()
        appliedMainCspHosts = privacyProfile.mainCsp.hostSnapshot()
        appliedMainCspCustom = privacyProfile.mainCsp.customSnapshot()
        appliedSavedHides = privacyProfile.savedHides.snapshot()
        appliedPrivacyRevision = privacyProfile.revision
        appliedPrivacySnapshot = privacyProfile.store.snapshot
        documentRules = java.lang.ref.WeakReference(NetworkManager.activeRules())
        documentBlocksImages = getSharedPreferences("app_prefs", MODE_PRIVATE).getBoolean("block_images", false)
        updateReloadNeeded()
    }

    private fun applyDocumentPolicies() {
        val snapshot = privacyProfile.store.snapshot
        webView.settings.javaScriptEnabled = BrowserNoScriptPolicy.javaScriptEnabled(snapshot, requestPage)
        synchronizeMainCsp()
        synchronizeSavedHides()
        webView.settings.mediaPlaybackRequiresUserGesture = !ContentPolicyResolver.allowsPlaybackWithoutGesture(
            snapshot, requestPage.url?.let(SiteKey::fromUrl))
        rememberDocumentSettings()
        webView.settings.blockNetworkImage = documentBlocksImages
    }

    private fun synchronizeMainCsp() {
        if (privacyProfile.mainCsp.snapshot().isNotEmpty()) mainCspHistoryUsed = true
        val available = mainBrowserCsp?.synchronize(privacyProfile.mainCsp.snapshot(), privacyProfile.mainCsp.hostSnapshot(),
            privacyProfile.mainCsp.customSnapshot()) != false
        if (!available) {
            // Never silently run an opted-in policy without delivery. Keep Browse unaffected.
            webView.settings.javaScriptEnabled = false
            if (!mainCspUnavailableNotified) android.widget.Toast.makeText(this,
                R.string.main_csp_paused, android.widget.Toast.LENGTH_LONG).show()
        }
        mainCspUnavailableNotified = !available
    }
    private fun synchronizeSavedHides() {
        val settings = privacyProfile.savedHides.snapshot()
        if (settings.values.any { it.enabled && (it.rules.isNotEmpty() || it.restoreInteraction) }) mainCspHistoryUsed = true
        val available = savedElementHider?.synchronize(settings) != false
        if (!available && !savedHidesUnavailableNotified) android.widget.Toast.makeText(this,
            R.string.inspector_saved_unavailable, android.widget.Toast.LENGTH_LONG).show()
        savedHidesUnavailableNotified = !available
    }

    private fun updateReloadNeeded() {
        if (!::privacyProfile.isInitialized || !::webView.isInitialized) return
        val current = privacyProfile.store.snapshot
        val site = requestPage.url?.let(SiteKey::fromUrl)
        val validPage = site != null
        val policyChanged = BrowserAdBlockPolicy.requiresReload(appliedPrivacySnapshot, current, requestPage) ||
            BrowserNoScriptPolicy.requiresReload(appliedPrivacySnapshot, current, requestPage) ||
            ContentPolicyResolver.allowsPlaybackWithoutGesture(appliedPrivacySnapshot, site) !=
            ContentPolicyResolver.allowsPlaybackWithoutGesture(current, site)
        val filteringUsed = ContentPolicyResolver.mode(current, requestPage.url?.let { SiteKey.fromUrl(it) }, requestPage.tabId, BlockingEngine.ADBLOCK).enabled
        val rulesChanged = filteringUsed && documentRules != null && documentRules?.get() !== NetworkManager.activeRules()
        val imagesChanged = documentBlocksImages != getSharedPreferences("app_prefs", MODE_PRIVATE).getBoolean("block_images", false)
        val cspChanged = site != null && (appliedMainCsp[site] != privacyProfile.mainCsp.snapshot()[site] ||
            appliedMainCspHosts[site].orEmpty() != privacyProfile.mainCsp.scriptHosts(site) ||
            (appliedMainCspCustom[site] ?: CustomScriptPermissions()) != privacyProfile.mainCsp.permissions(site))
        val hidesChanged = site != null && appliedSavedHides[site] != privacyProfile.savedHides.snapshot()[site]
        val needed = validPage && (policyChanged || rulesChanged || imagesChanged || cspChanged || hidesChanged)
        if (!needed) reloadPromptOffered = false
        if (reloadNeeded.value != needed) reloadNeeded.value = needed
    }

    private fun loadBrowserUrl(url: String) {
        elementInspector?.close()
        mainCspHistoryReload = false
        preparePageContext(url, true)
        TabManager.updateCurrentTab(url, null)
        if (!isIncognito) TabManager.saveState(this)
        navigationJob?.cancel()
        if (NetworkManager.isFilteringReady()) {
            showFilterLoadWarning()
            logFirstNavigation()
            applyDocumentPolicies()
            webView.loadUrl(url)
        } else navigationJob = activityScope.launch {
            filteringReady.await()
            if (!tearingDown) {
                showFilterLoadWarning()
                logFirstNavigation()
                applyDocumentPolicies()
                webView.loadUrl(url)
            }
        }
    }
    private fun renderFilterStartup(state: FilterLoadProgress) {
        val overlay = findViewById<View>(R.id.filterStartupOverlay) ?: return
        if (firstNavigationLogged || NetworkManager.isFilteringReady()) {
            overlay.visibility = View.GONE
            return
        }
        overlay.visibility = View.VISIBLE
        val message = when (state.stage) {
            FilterLoadStage.READING -> if (state.total > 0) getString(R.string.filter_startup_reading, state.completed, state.total) else getString(R.string.filter_startup_loading)
            FilterLoadStage.VALIDATING -> getString(R.string.filter_startup_validating, state.completed, state.total)
            FilterLoadStage.RESTORING -> getString(R.string.filter_startup_restoring)
            FilterLoadStage.COMPILING -> getString(R.string.filter_startup_compiling)
            FilterLoadStage.SAVING -> getString(R.string.filter_startup_saving)
            FilterLoadStage.READY -> getString(R.string.filter_startup_loading)
        }
        findViewById<android.widget.TextView>(R.id.filterStartupMessage).text = message
    }
    private fun logFirstNavigation() {
        findViewById<View>(R.id.filterStartupOverlay)?.visibility = View.GONE
        if (!firstNavigationLogged) {
            firstNavigationLogged = true
            android.util.Log.i("BrowserStartup", "navigation released private=$isIncognito activityMs=${android.os.SystemClock.elapsedRealtime() - activityStartedAt}")
        }
        showStartupUpdateNotice()
    }
    private fun showFilterLoadWarning() {
        if (!filterWarningShown && NetworkManager.activeRules().healthError != null) {
            filterWarningShown = true
            android.widget.Toast.makeText(this, "AdBlock could not load all rules. Check Settings for recovery options.", android.widget.Toast.LENGTH_LONG).show()
        }
    }

    private fun reloadBrowserPage() {
        elementInspector?.close()
        if (!NetworkManager.isFilteringReady()) {
            loadBrowserUrl(requestPage.url ?: TabManager.getCurrentTab()?.url ?: "https://www.google.com")
            return
        }
        preparePageContext(webView.url ?: requestPage.url ?: "about:blank", true)
        applyDocumentPolicies()
        webView.reload()
    }

    private fun navigateBrowserHistory(offset: Int) {
        elementInspector?.close()
        val history = webView.copyBackForwardList()
        val target = history.currentIndex + offset
        if (target in 0 until history.size) {
            preparePageContext(history.getItemAtIndex(target).url, true)
            // A restored document retains its original CSP. A fresh load is required after
            // history traversal in an experimental session, including after per-site reset.
            mainCspHistoryReload = mainCspHistoryUsed
        }
        applyDocumentPolicies()
        if (offset < 0) webView.goBack() else webView.goForward()
    }

    override fun onResume() {
        super.onResume()
        startupUpdates?.onStartup(isIncognito)
        com.squirrelly.slimbrowser.network.PendingUpdateInstall(this).resume(activityScope, isIncognito,
            foreground = { !tearingDown && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) })
        webView.onResume()
        hideSystemUI()
        // A secondary-screen Settings module can remain open while the Activity resumes.
        if (bottomScreenViewModel.selectedModuleId != SettingsModule.ID || !isNavigatorVisible())
            applyPendingSettings()
    }

    private fun applyPendingSettings(leavingSettings: Boolean = false) {
        updateReloadNeeded()
        if (appliedPrivacyRevision != privacyProfile.revision)
            activityScope.launch(Dispatchers.IO) {
                filteringReady.await()
                NetworkManager.checkForUpdates(applicationContext, privacyProfile.adBlockMayBeUsed)
            }
        val approvedReload = privacyProfile.consumeReloadRequest(requestPage)
        if (approvedReload) reloadBrowserPage()
        else if (reloadNeeded.value == true && (leavingSettings || !reloadPromptOffered)) {
            reloadPromptOffered = true
            appliedPrivacyRevision = privacyProfile.revision
            val captured = requestPage
            com.squirrelly.slimbrowser.ui.bottomscreen.moduleAlertBuilder(this).setTitle(R.string.privacy_reload_title)
                .setMessage(R.string.privacy_reload_warning)
                .setPositiveButton(R.string.privacy_reload) { _, _ -> if (captured == requestPage) reloadBrowserPage() }
                .setNegativeButton(android.R.string.cancel, null).show()
        }
        
        // Acknowledge the edit revision separately from the document's loaded snapshot.
        appliedPrivacyRevision = privacyProfile.revision
        // Re-apply settings (Data Saver)
        val prefs = getSharedPreferences("app_prefs", MODE_PRIVATE)
        webView.settings.blockNetworkImage = prefs.getBoolean("block_images", false)
        
        // Check Privacy Flag
        if (prefs.getBoolean("clear_history_flag", false)) {
            webView.clearHistory()
            historyManager.clearHistory()
            prefs.edit().remove("clear_history_flag").apply()
            android.widget.Toast.makeText(this, "History Cleared", android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    private fun performIncognitoCleanup() {
        if (!isIncognito) return
        BrowserPrivacy.endPrivateSession()
        
        try {
            // Aggressive Cleanup
            webView.clearCache(true)
            webView.clearFormData()
            webView.clearHistory()
            webView.clearSslPreferences()
            
            val cookieManager = android.webkit.CookieManager.getInstance()
            cookieManager.removeAllCookies(null)
            cookieManager.flush()
            
            // Delete Incognito History DB
            historyManager.endPrivateSession()
            deleteDatabase("history_incognito.db")
            
            // Wipe WebStorage (Local Storage, Service Workers, IndexedDB)
            android.webkit.WebStorage.getInstance().deleteAllData()

            // Wipe isolated incognito tabs
            val prefs = getSharedPreferences("slimbrowser_tabsincognito", MODE_PRIVATE)
            prefs.edit().clear().apply()
            
            // Clear in-memory tabs
            TabManager.clearTabs()
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    override fun onStart() {
        super.onStart()
        primaryIdleDisplay.setActive(true)
        // onStop dismisses the companion and stops monitoring. Re-evaluate displays on
        // every foreground entry, including returning to this existing Activity.
        if (::displayModeHelper.isInitialized) {
            val panel = findViewById<View>(R.id.linkNavigatorPanel)
            displayModeHelper.startListening { mode ->
                if (tearingDown || isDestroyed || isFinishing) return@startListening
                currentDisplayMode = mode
                setupNavigatorForMode(mode, panel)
            }
        }
        if (isIncognito) {
            window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        }
    }

    override fun onPostResume() {
        super.onPostResume()
        if (!isIncognito && intent.action == MyAnimeListTrackerModule.ACTION_RETURN) {
            intent.action = null
            openToolsModule(MyAnimeListTrackerModule.ID)
        }
    }

    override fun onStop() {
        startupUpdateNotice?.dismiss(); startupUpdateNotice = null
        elementInspector?.close()
        linkActionsDialog?.dismiss()
        resetEdgeTouch()
        primaryIdleDisplay.setActive(false)
        super.onStop()
        moduleSheet?.dismiss()
        dismissBottomScreen(retainBrowse = true)
        if (::displayModeHelper.isInitialized) {
            displayModeHelper.stopListening()
        }
        webView.onPause()
        if (!isIncognito) {
            TabManager.saveState(this)
        }
    }
    
    override fun onNewIntent(intent: android.content.Intent?) {
        super.onNewIntent(intent)
        if (intent == null) return
        setIntent(intent)
        
        val privateLink = intent.action == IncognitoActivity.ACTION_OPEN_PRIVATE_TAB
        val newIsIncognito = intent.getBooleanExtra(EXTRA_IS_INCOGNITO, false) ||
            (privateLink && this is IncognitoActivity)
        
        // Process Isolation Enforcement:
        // If we are in the wrong activity type for the incognito request, relaunch the correct one.
        if (newIsIncognito && !isIncognito && this !is IncognitoActivity) {
            val incogIntent = android.content.Intent(intent)
            incogIntent.setClass(this, IncognitoActivity::class.java)
            incogIntent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
            startActivity(incogIntent)
            return
        } else if (!newIsIncognito && isIncognito && this is IncognitoActivity) {
            val mainIntent = android.content.Intent(intent)
            mainIntent.setClass(this, MainActivity::class.java)
            mainIntent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP)
            startActivity(mainIntent)
            return
        }

        // If we are in the correct activity, just load the URL if present
        val url = intent.dataString?.takeIf { it.isNotEmpty() } ?: return
        if (privateLink) {
            if (this !is IncognitoActivity || url.toHttpUrlOrNull() == null) return
            TabManager.addTab(url)
            refreshTabsUI()
        }
        loadBrowserUrl(url)
    }

    override fun dispatchTouchEvent(event: android.view.MotionEvent): Boolean {
        if (!::primaryIdleDisplay.isInitialized) return super.dispatchTouchEvent(event)
        val handled = primaryIdleDisplay.trackTouch(event) || dispatchBrowserTouchEvent(event)
        primaryIdleDisplay.finishUnhandledTouch(event, handled)
        return handled
    }

    private fun checkPrimaryIdle(result: (Boolean) -> Unit) {
        if (moduleSheet?.isShowing == true || elementInspector?.active == true) {
            result(false)
            return
        }
        if (idlePreferences.idleDuringPlayback) {
            result(true)
            return
        }
        if (!::webView.isInitialized || !webView.settings.javaScriptEnabled) {
            result(customView == null)
            return
        }
        val source = webView
        val url = source.url
        browserPlayback.update(BrowserPlayback.Action.STATUS) { state ->
            result(source === webView && source.url == url && moduleSheet?.isShowing != true &&
                allowsPrimaryIdleDuringVideo(state?.paused, fullscreen = customView != null))
        }
    }

    private fun dispatchBrowserTouchEvent(event: android.view.MotionEvent): Boolean {
        if (elementInspector?.active == true) return super.dispatchTouchEvent(event)
        if (!::gestureTargets.isInitialized) return super.dispatchTouchEvent(event)
        val density = resources.displayMetrics.density
        when (event.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN -> {
                resetEdgeTouch()
                val root = findViewById<View>(R.id.container)
                val viewport = edgeViewport(root)
                if (viewport != null) {
                    val origin = IntArray(2)
                    root.getLocationInWindow(origin)
                    val localY = event.y - origin[1]
                    val insets = ViewCompat.getRootWindowInsets(root)
                    val bottomInset = insets?.getInsets(WindowInsetsCompat.Type.mandatorySystemGestures())?.bottom ?: 0
                    if (localY >= viewport.first && localY < minOf(viewport.last + 1, root.height - bottomInset)) {
                        edgeOriginX = origin[0]
                        edgeOriginY = origin[1].toFloat()
                        edgeNavigation.begin((event.x - edgeOriginX) / density, localY / density, root.width / density,
                            viewport.first / density, minOf(viewport.last + 1, root.height - bottomInset) / density)
                    }
                }
            }
            android.view.MotionEvent.ACTION_MOVE -> {
                // Include batched motion samples so a fast turn is still visible to the recognizer.
                for (index in 0 until event.historySize) {
                    edgeNavigation.move((event.getHistoricalX(index) - edgeOriginX) / density, (event.getHistoricalY(index) - edgeOriginY) / density)
                }
                val preview = edgeNavigation.move((event.x - edgeOriginX) / density, (event.y - edgeOriginY) / density)
                if (preview != null) {
                    if (!ownsEdgeTouch) {
                        val cancel = android.view.MotionEvent.obtain(event)
                        cancel.action = android.view.MotionEvent.ACTION_CANCEL
                        try { super.dispatchTouchEvent(cancel) } finally { cancel.recycle() }
                        ownsEdgeTouch = true
                        refreshWasEnabled = swipeRefreshLayout.isEnabled
                        swipeRefreshLayout.isEnabled = false
                    }
                    showEdgePreview(preview)
                }
                if (ownsEdgeTouch) return true
            }
            android.view.MotionEvent.ACTION_POINTER_DOWN -> {
                edgeNavigation.cancel()
                hideIndicators()
                if (ownsEdgeTouch) return true
            }
            android.view.MotionEvent.ACTION_UP -> {
                val action = edgeNavigation.finish()
                val consumed = ownsEdgeTouch
                resetEdgeTouch()
                if (consumed) {
                    if (action != null && canNavigateEdge(action)) {
                        navigateBrowserHistory(if (action == EdgeNavigationGesture.Action.BACK) -1 else 1)
                    }
                    return true
                }
            }
            android.view.MotionEvent.ACTION_CANCEL -> {
                val consumed = ownsEdgeTouch
                resetEdgeTouch()
                if (consumed) return true
            }
        }
        return ownsEdgeTouch || super.dispatchTouchEvent(event)
    }

    private fun canNavigateEdge(action: EdgeNavigationGesture.Action): Boolean = when (action) {
        EdgeNavigationGesture.Action.BACK -> webView.canGoBack()
        EdgeNavigationGesture.Action.FORWARD -> webView.canGoForward()
        EdgeNavigationGesture.Action.CANCEL -> false
    }

    private fun showEdgePreview(preview: EdgeNavigationGesture.Preview) {
        gestureTargets.show(preview, webView.canGoBack(), webView.canGoForward())
        if ((preview.ready || preview.action == EdgeNavigationGesture.Action.CANCEL) && lastEdgeFeedback != preview.action) {
            if (canNavigateEdge(preview.action) || preview.action == EdgeNavigationGesture.Action.CANCEL) {
                gestureTargets.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
            }
            lastEdgeFeedback = preview.action
        }
    }

    private fun hideIndicators() {
        if (::gestureTargets.isInitialized) gestureTargets.visibility = View.GONE
    }

    private fun resetEdgeTouch() {
        edgeNavigation.cancel()
        hideIndicators()
        if (ownsEdgeTouch) swipeRefreshLayout.isEnabled = refreshWasEnabled
        ownsEdgeTouch = false
        lastEdgeFeedback = null
    }

    private fun edgeViewport(root: View): IntRange? {
        if (!webView.isShown || customView != null || moduleSheet?.isShowing == true ||
            findViewById<View>(R.id.expandedControls).isShown ||
            (currentDisplayMode != DisplayModeHelper.Mode.SECONDARY_DISPLAY && isNavigatorVisible())) return null
        val bounds = android.graphics.Rect()
        if (!webView.getGlobalVisibleRect(bounds)) return null
        val rootLocation = IntArray(2)
        root.getLocationInWindow(rootLocation)
        val top = (bounds.top - rootLocation[1]).coerceAtLeast(0)
        val bottom = (bounds.bottom - rootLocation[1]).coerceAtMost(root.height)
        return (top until bottom).takeUnless { it.isEmpty() }
    }

    private fun updateGestureExclusionRects() {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.Q) return
        val root = findViewById<View>(R.id.container)
        val zone = edgeViewport(root)
        val width = (EdgeNavigationGesture.EDGE_DP * resources.displayMetrics.density).toInt()
        root.systemGestureExclusionRects = if (zone == null || root.width <= width * 2) emptyList() else listOf(
            android.graphics.Rect(0, zone.first, width, zone.last + 1),
            android.graphics.Rect(root.width - width, zone.first, root.width, zone.last + 1)
        )
    }

    // --- Link Navigator Setup & Management ---

    private fun setupLinkNavigator() {
        val panel = findViewById<View>(R.id.linkNavigatorPanel) ?: return
        displayModeHelper = DisplayModeHelper(this)

        // RecyclerView & Adapter
        linkNavigatorAdapter = LinkNavigatorAdapter { link ->
            linkNavigatorViewModel.onLinkTapped(link)
            collapseNavigator()
        }
        val rvLinks = panel.findViewById<RecyclerView>(R.id.rvLinks)
        rvLinks.layoutManager = LinearLayoutManager(this)
        rvLinks.adapter = linkNavigatorAdapter

        // Search text watcher
        val etSearch = panel.findViewById<com.google.android.material.textfield.TextInputEditText>(R.id.etLinkSearch)
        etSearch?.doAfterTextChanged { text ->
            linkNavigatorViewModel.setQuery(text?.toString() ?: "")
        }

        // Close button
        panel.findViewById<View>(R.id.btnCloseNavigator)?.setOnClickListener {
            collapseNavigator()
        }

        // BottomSheetBehavior setup for single screen mode
        val coordinator = findViewById<View>(R.id.navigatorCoordinator)
        try {
            navigatorBottomSheet = BottomSheetBehavior.from(panel)
            navigatorBottomSheet?.isHideable = true
            navigatorBottomSheet?.skipCollapsed = false
            navigatorBottomSheet?.state = BottomSheetBehavior.STATE_HIDDEN
            navigatorBottomSheet?.addBottomSheetCallback(object : BottomSheetBehavior.BottomSheetCallback() {
                override fun onStateChanged(bottomSheet: View, newState: Int) {
                    if (newState == BottomSheetBehavior.STATE_HIDDEN) {
                        coordinator?.visibility = View.GONE
                        panel.visibility = View.GONE
                    }
                }
                override fun onSlide(bottomSheet: View, slideOffset: Float) {}
            })
        } catch (e: Exception) {
            // Fallback if not inside CoordinatorLayout
        }

        // Entry point button in expanded controls
        findViewById<View>(R.id.btnPanelLinks)?.setOnClickListener {
            // Refresh extracted links when opening Links or the foldable's inline link panel.
            if (bottomScreenViewModel.selectedModuleId == LinkNavigatorModule.ID ||
                currentDisplayMode == DisplayModeHelper.Mode.FOLDABLE_DUAL_SCREEN) {
                val currentUrl = webView.url.orEmpty()
                if (currentUrl.isNotEmpty()) {
                    bottomScreenViewModel.page.value?.let { page ->
                        bottomScreenViewModel.publish(page.copy(status = BrowserPageState.Status.LOADING))
                    }
                    linkNavigatorViewModel.setLoading(true)
                    extractPageContent(webView, currentUrl)
                } else {
                    linkNavigatorViewModel.loadFromCache()
                }
            }
            expandNavigator()
            // Close active status bar panel
            findViewById<View>(R.id.expandedControls)?.visibility = View.GONE
            findViewById<View>(R.id.menuOverlay)?.visibility = View.GONE
        }

        // Display mode monitoring is paired with onStart/onStop so the companion
        // is recreated when this Activity returns from the background.

        // ViewModel Observers
        linkNavigatorViewModel.displayItems.observe(this) { items ->
            linkNavigatorAdapter.submitList(items)
        }

        linkNavigatorViewModel.isLoading.observe(this) { loading ->
            panel.findViewById<View>(R.id.shimmerGroup)?.visibility =
                if (loading) View.VISIBLE else View.GONE
        }

        linkNavigatorViewModel.navigateTo.observe(this) { url ->
            if (!url.isNullOrBlank()) {
                loadBrowserUrl(url)
                linkNavigatorViewModel.onNavigationHandled()
            }
        }
    }

    private fun setupNavigatorForMode(mode: DisplayModeHelper.Mode, panel: View) {
        if (mode != DisplayModeHelper.Mode.SINGLE_SCREEN) {
            moduleSheetHost?.close(preserveModuleState = true)
            moduleSheet?.dismiss()
        }
        val dragHandle = panel.findViewById<View>(R.id.sheetDragHandle)
        val coordinator = findViewById<View>(R.id.navigatorCoordinator)
        when (mode) {
            DisplayModeHelper.Mode.SECONDARY_DISPLAY -> {
                // Secondary physical screen (AYN Thor bottom screen):
                // Hide and dismiss in-window bottom sheet on primary screen
                navigatorBottomSheet?.state = BottomSheetBehavior.STATE_HIDDEN
                panel.visibility = View.GONE
                coordinator?.visibility = View.GONE

                val secondaryDisplay = displayModeHelper.getSecondaryDisplay()
                if (secondaryDisplay != null &&
                    (bottomScreenPresentation?.isShowing != true || bottomScreenPresentation?.display != secondaryDisplay)) {
                    dismissBottomScreen(retainBrowse = true)
                    val browse = browseModule ?: BrowseModule(privacyProfile, browserUserAgent, activityScope, { filteringReady.await() },
                        linkActions = { url, text, view, current -> showLinkActions(url, text, view, current) },
                        visit = { url, title -> if (!tearingDown) historyManager.logVisit(url, title) },
                        cacheIcon = { url, icon -> if (!isIncognito && !tearingDown) shortcutStore.cacheIcon(url, icon) },
                        openShortcuts = { openToolsModule(ShortcutsModule.ID) },
                        returnToModule = { id ->
                            if (bottomScreenModules.any { it.id == id }) openToolsModule(id)
                        }
                    ) { request, page ->
                        interceptBrowserRequest(request, page, primary = false)
                    }
                    browseModule = browse
                    bottomScreenPresentation = BottomScreenPresentation.createAndShow(
                        outerContext = this,
                        display = secondaryDisplay,
                        lifecycleOwner = this,
                        modules = bottomScreenModules + browse,
                        services = bottomScreenServices,
                        selectedId = bottomScreenViewModel.selectedModuleId,
                        secure = isIncognito,
                        onSelected = { bottomScreenViewModel.selectedModuleId = it }
                    )
                }
            }
            DisplayModeHelper.Mode.FOLDABLE_DUAL_SCREEN -> {
                dismissBottomScreen()
                coordinator?.visibility = View.VISIBLE
                panel.visibility = View.VISIBLE
                navigatorBottomSheet?.state = BottomSheetBehavior.STATE_EXPANDED
                navigatorBottomSheet?.isDraggable = false
                dragHandle?.visibility = View.GONE
            }
            DisplayModeHelper.Mode.SINGLE_SCREEN -> {
                dismissBottomScreen()
                navigatorBottomSheet?.isDraggable = true
                navigatorBottomSheet?.peekHeight =
                    (resources.displayMetrics.heightPixels * 0.5).toInt()
                dragHandle?.visibility = View.VISIBLE
            }
        }
    }

    private fun expandNavigator() {
        if (currentDisplayMode == DisplayModeHelper.Mode.SECONDARY_DISPLAY) {
            bottomScreenPresentation?.selectModule(bottomScreenViewModel.selectedModuleId)
            return
        }

        if (currentDisplayMode == DisplayModeHelper.Mode.SINGLE_SCREEN) {
            showModuleSheet()
            return
        }

        val coordinator = findViewById<View>(R.id.navigatorCoordinator)
        val panel = findViewById<View>(R.id.linkNavigatorPanel) ?: return
        coordinator?.visibility = View.VISIBLE
        panel.visibility = View.VISIBLE

        if (currentDisplayMode == DisplayModeHelper.Mode.SINGLE_SCREEN) {
            navigatorBottomSheet?.let { sheet ->
                sheet.state = BottomSheetBehavior.STATE_HALF_EXPANDED
            }
        } else {
            navigatorBottomSheet?.let { sheet ->
                sheet.state = BottomSheetBehavior.STATE_EXPANDED
            }
        }
    }

    /** The same module host as Thor, opened manually on single-screen devices. */
    private fun showModuleSheet() {
        if (moduleSheet?.isShowing == true) {
            moduleSheetHost?.selectModule(bottomScreenViewModel.selectedModuleId)
            return
        }
        val dialog = com.squirrelly.slimbrowser.ui.bottomscreen.moduleContentSheetDialog(this)
        if (isIncognito) dialog.window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        dialog.window?.decorView?.setViewTreeLifecycleOwner(this)
        val toolsContext = SettingsUi.context(dialog.context)
        val column = android.widget.LinearLayout(toolsContext).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setBackgroundColor(androidx.core.content.ContextCompat.getColor(toolsContext, R.color.settings_surface))
        }
        val host = com.squirrelly.slimbrowser.ui.bottomscreen.BottomScreenModuleHost(
            toolsContext, this, bottomScreenModules + SingleDisplayBrowseModule, object : BottomScreenServices {
                override val page = bottomScreenServices.page
                override fun createSearchShortcut() = bottomScreenServices.createSearchShortcut()
                override fun inspectNowPlaying(result: (com.squirrelly.slimbrowser.ui.bottomscreen.NowPlayingPage?) -> Unit) =
                    bottomScreenServices.inspectNowPlaying(result)
                override fun openUrl(url: String) {
                    bottomScreenServices.openUrl(url)
                    dialog.dismiss()
                }
                override fun showLinkActions(url: String, text: String?, anchor: View,
                                             extra: List<ModuleLinkAction>, feedback: (Int) -> Unit) {
                    this@MainActivity.showLinkActions(url, text, anchor, foregroundOpened = { dialog.dismiss() },
                        extra = extra, feedback = feedback)
                }
            },
            bottomScreenViewModel.selectedModuleId
        ) { bottomScreenViewModel.selectedModuleId = it }
        host.setCloseAction { dialog.dismiss() }
        column.addView(host, android.widget.LinearLayout.LayoutParams(
            android.view.ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        dialog.setContentView(column)
        column.layoutParams.height = (resources.displayMetrics.heightPixels * 0.8).toInt()
        // The sheet owns local module navigation; secondary-display hosts do not
        // register this callback and cannot consume the top video's Back action.
        val moduleBack = object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (!host.handleBack()) {
                    isEnabled = false
                    try { dialog.onBackPressedDispatcher.onBackPressed() }
                    finally { isEnabled = true }
                }
            }
        }
        dialog.onBackPressedDispatcher.addCallback(this, moduleBack)
        dialog.setOnDismissListener {
            moduleBack.remove()
            host.close()
            if (moduleSheet === dialog) {
                moduleSheet = null
                moduleSheetHost = null
            }
        }
        moduleSheet = dialog
        moduleSheetHost = host
        dialog.show()
        dialog.behavior.state = BottomSheetBehavior.STATE_EXPANDED
    }

    private fun openSettingsModule() = openToolsModule(SettingsModule.ID)

    private fun startElementInspector() {
        if (customView != null) {
            android.widget.Toast.makeText(this, R.string.inspector_exit_fullscreen, android.widget.Toast.LENGTH_LONG).show()
            return
        }
        moduleSheet?.dismiss()
        if (::primaryIdleDisplay.isInitialized) primaryIdleDisplay.wakeIfIdle()
        resetEdgeTouch()
        webView.post {
            if (!tearingDown && lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) {
                val inspector = elementInspector ?: ElementInspectorController(this, webView,
                    findViewById<android.widget.FrameLayout>(R.id.container), reserveToolbar = ::reserveInspectorToolbar, savedInteraction = {
                        privacyProfile.savedHides.site(SiteKey.fromUrl(webView.url.orEmpty())).restoreInteraction
                    }, savedHides = {
                        privacyProfile.savedHides.site(SiteKey.fromUrl(webView.url.orEmpty())).rules
                    }) { site, rule, restore ->
                        if (SiteKey.fromUrl(webView.url.orEmpty()) == site) {
                            privacyProfile.savePageActions(site, rule, restore)
                            reloadBrowserPage()
                        }
                    }.also { elementInspector = it }
                inspector.start()
            }
        }
    }
    internal fun reserveInspectorToolbar(height: Int) {
        inspectorToolbarInset = height.coerceAtLeast(0)
        val browser = findViewById<View>(R.id.swipeRefreshLayout) ?: return
        val header = findViewById<View>(R.id.statusBarHeader) ?: return
        val params = browser.layoutParams as android.widget.FrameLayout.LayoutParams
        val top = header.bottom + inspectorToolbarInset
        if (params.topMargin != top) { params.topMargin = top; browser.layoutParams = params }
    }

    private fun openToolsModule(id: String) {
        bottomScreenViewModel.selectedModuleId = id
        if (currentDisplayMode == DisplayModeHelper.Mode.SECONDARY_DISPLAY) {
            bottomScreenPresentation?.selectModule(id)
        } else {
            showModuleSheet()
        }
    }

    private fun closeSettingsTools() {
        if (currentDisplayMode == DisplayModeHelper.Mode.SECONDARY_DISPLAY) {
            bottomScreenPresentation?.selectModule(LinkNavigatorModule.ID)
        } else moduleSheet?.dismiss()
    }

    private fun collapseNavigator() {
        moduleSheet?.dismiss()
        val coordinator = findViewById<View>(R.id.navigatorCoordinator)
        val panel = findViewById<View>(R.id.linkNavigatorPanel) ?: return

        if (currentDisplayMode == DisplayModeHelper.Mode.SINGLE_SCREEN) {
            navigatorBottomSheet?.state = BottomSheetBehavior.STATE_HIDDEN
            panel.visibility = View.GONE
            coordinator?.visibility = View.GONE
        }
    }

    private fun publishBottomScreenFailure(url: String) {
        bottomScreenViewModel.publish(BrowserPageState(
            metadata = PageMetadata(url = url), status = BrowserPageState.Status.FAILED
        ))
        linkNavigatorViewModel.setLoading(false)
    }

    private fun isNavigatorVisible(): Boolean {
        if (moduleSheet?.isShowing == true) return true
        if (currentDisplayMode == DisplayModeHelper.Mode.SECONDARY_DISPLAY && bottomScreenPresentation?.isShowing == true) {
            return true
        }
        val coordinator = findViewById<View>(R.id.navigatorCoordinator)
        val panel = findViewById<View>(R.id.linkNavigatorPanel) ?: return false
        val isCoordinatorVisible = coordinator == null || coordinator.visibility == View.VISIBLE
        val isPanelVisible = panel.visibility == View.VISIBLE
        val isSheetNotHidden = navigatorBottomSheet == null || navigatorBottomSheet?.state != BottomSheetBehavior.STATE_HIDDEN
        return isCoordinatorVisible && isPanelVisible && isSheetNotHidden
    }

    override fun onDestroy() {
        tearingDown = true
        startupUpdateNotice?.dismiss(); startupUpdateNotice = null
        if (::displayModeHelper.isInitialized) displayModeHelper.stopListening()
        browserPlayback.resumeRecovery.cancel()
        elementInspector?.close()
        mainBrowserCsp?.close()
        fullscreenVideoInput?.close()
        savedElementHider?.close()
        dismissBottomScreen()
        getSharedPreferences("app_prefs", MODE_PRIVATE).unregisterOnSharedPreferenceChangeListener(settingsPreferenceListener)
        activityScope.cancel()
        if (isIncognito) {
            performIncognitoCleanup()
        } else {
             TabManager.saveState(this)
        }
        super.onDestroy()
        webView.destroy()
    }
}

internal fun allowsPrimaryIdleDuringVideo(paused: Boolean?, fullscreen: Boolean): Boolean =
    paused == true || (paused == null && !fullscreen)
