package com.squirrelly.slimbrowser.ui.bottomscreen

import android.content.Context
import android.content.MutableContextWrapper
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.google.android.material.button.MaterialButton
import com.squirrelly.slimbrowser.R
import com.squirrelly.slimbrowser.ui.onLinkLongPress
import com.squirrelly.slimbrowser.privacy.BrowserNavigationPolicy
import com.squirrelly.slimbrowser.privacy.BrowserNoScriptPolicy
import com.squirrelly.slimbrowser.privacy.BrowserPageContext
import com.squirrelly.slimbrowser.privacy.ContentPolicyResolver
import com.squirrelly.slimbrowser.privacy.PrivacyProfile
import com.squirrelly.slimbrowser.privacy.SiteKey
import com.squirrelly.slimbrowser.privacy.SavedElementHider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.net.URLEncoder

/** In-session destination captured when a module hands a page to Browse. */
internal data class BrowseReturnSource(val moduleId: String, @androidx.annotation.StringRes val titleRes: Int,
    @androidx.annotation.StringRes val compactTitleRes: Int = titleRes)

/** One lower-screen page per presentation. The host can detach this view without destroying it. */
internal class BrowseModule(
    private val profile: PrivacyProfile,
    private val userAgent: String,
    private val scope: CoroutineScope,
    private val awaitFilters: suspend () -> Unit,
    private val linkActions: (String, String?, View, () -> Boolean) -> Unit = { _, _, _, _ -> },
    private val visit: (String, String?) -> Unit = { _, _ -> },
    private val cacheIcon: (String, android.graphics.Bitmap) -> Unit = { _, _ -> },
    private val openShortcuts: () -> Unit = {},
    private val returnToModule: (String) -> Unit = {},
    private val intercept: (WebResourceRequest, BrowserPageContext) -> WebResourceResponse?
) : BottomScreenModule, AutoCloseable {
    override val id = ID
    override val titleRes = R.string.bottom_screen_browse
    override val iconRes = R.drawable.ic_module_browse

    @Volatile private var page = BrowserPageContext(null, null)
    private var root: FrameLayout? = null
    private var displayContext: MutableContextWrapper? = null
    private var browser: WebView? = null
    private var savedHider: SavedElementHider? = null
    private var savedHideChanges: AutoCloseable? = null
    private var savedHidesUnavailable = false
    private var pendingUrl: String? = null
    private var navigation: Job? = null
    private var returnSource: BrowseReturnSource? = null
    private var sourceButton: MaterialButton? = null

    fun openFrom(url: String, source: BrowseReturnSource?) {
        if (url.toHttpUrlOrNull() == null) return
        returnSource = source?.takeIf { it.moduleId.isNotBlank() && it.moduleId != ID }
        syncSourceShortcut()
        open(url)
    }

    private fun syncSourceShortcut() {
        sourceButton?.apply {
            val source = returnSource
            visibility = if (source == null) View.GONE else View.VISIBLE
            if (source != null) {
                text = context.getString(source.compactTitleRes)
                contentDescription = context.getString(R.string.bottom_screen_browse_return_source, context.getString(source.titleRes))
                androidx.appcompat.widget.TooltipCompat.setTooltipText(this, contentDescription)
            }
        }
    }

    fun currentPage(): Pair<String, String>? {
        val view = browser ?: return null
        val url = view.url?.takeIf { it.toHttpUrlOrNull() != null } ?: return null
        return view.title.orEmpty() to url
    }

    fun open(url: String) {
        if (url.toHttpUrlOrNull() == null) return
        pendingUrl = url
        val view = browser ?: return
        navigation?.cancel()
        navigation = scope.launch {
            awaitFilters()
            if (browser === view && pendingUrl == url) {
                pendingUrl = null
                prepare(view, url)
                view.loadUrl(url)
            }
        }
    }

    override fun createView(context: Context, parent: ViewGroup, lifecycleOwner: LifecycleOwner,
                            services: BottomScreenServices): View {
        val retainedContext = displayContext ?: MutableContextWrapper(context).also { displayContext = it }
        retainedContext.baseContext = context
        val content = root ?: FrameLayout(retainedContext).also {
            it.addView(createBrowser(retainedContext), FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            root = it
        }
        lifecycleOwner.lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) { browser?.onResume() }
            override fun onStop(owner: LifecycleOwner) {
                browser?.onPause()
                val focus = content.findFocus()
                focus?.let {
                    context.getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(it.windowToken, 0)
                    it.clearFocus()
                }
            }
        })
        pendingUrl?.let(::open)
        return content
    }

    private fun createBrowser(context: Context): LinearLayout {
        val themed = moduleThemeContext(context)
        val view = IdleAwareWebView(themed).also { browser = it }
        savedHider = SavedElementHider(view)
        synchronizeSavedHides()
        // Replace future-document handlers immediately on edits, without changing/reloading
        // the retained page. This also covers renderer-initiated reloads and navigation.
        savedHideChanges = profile.savedHides.observeChanges { synchronizeSavedHides() }
        val address = ModuleInlineEditText(themed).apply {
            id = R.id.browseAddress
            setSingleLine()
            setHint(R.string.bottom_screen_browse_address)
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI
            imeOptions = EditorInfo.IME_ACTION_GO or EditorInfo.IME_FLAG_NO_FULLSCREEN or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            setOutline(com.google.android.material.color.MaterialColors.getColor(themed,
                com.google.android.material.R.attr.colorOutline, android.graphics.Color.GRAY))
            if (profile.incognito) imeOptions = imeOptions or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            setSelectAllOnFocus(true)
        }
        fun button(label: Int, action: () -> Unit) = MaterialButton(themed, null,
            com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            setText(label)
            minimumWidth = 0
            minWidth = 0
            setOnClickListener { action() }
        }
        fun submit() {
            val text = address.text.toString().trim()
            if (text.isEmpty()) return
            val url = when {
                text.toHttpUrlOrNull() != null -> text
                !text.any(Char::isWhitespace) && '.' in text && "://" !in text &&
                    "https://$text".toHttpUrlOrNull() != null -> "https://$text"
                else -> "https://www.google.com/search?q=" + URLEncoder.encode(text, "UTF-8")
            }
            context.getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(address.windowToken, 0)
            address.clearFocus()
            open(url)
        }
        address.setOnEditorActionListener { _, action, _ ->
            if (action != EditorInfo.IME_ACTION_GO) false else { submit(); true }
        }
        fun moveHistory(offset: Int) {
            val history = view.copyBackForwardList()
            val index = history.currentIndex + offset
            if (index in 0 until history.size) {
                navigation?.cancel()
                pendingUrl = null
                prepare(view, history.getItemAtIndex(index).url)
                view.goBackOrForward(offset)
            }
        }
        fun navigationIcon(idValue: Int, icon: Int, label: Int, action: () -> Unit) = androidx.appcompat.widget.AppCompatImageButton(themed).apply {
            id = idValue
            setImageResource(icon)
            contentDescription = context.getString(label)
            androidx.appcompat.widget.TooltipCompat.setTooltipText(this, contentDescription)
            val background = android.util.TypedValue()
            context.theme.resolveAttribute(androidx.appcompat.R.attr.selectableItemBackgroundBorderless, background, true)
            setBackgroundResource(background.resourceId)
            imageTintList = android.content.res.ColorStateList(arrayOf(intArrayOf(android.R.attr.state_enabled), intArrayOf()),
                intArrayOf(android.graphics.Color.WHITE, 0x61FFFFFF))
            val pad = (12 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad, pad, pad)
            setOnClickListener { action() }
        }
        val back = navigationIcon(R.id.browseBack, R.drawable.ic_arrow_back, R.string.bottom_screen_browse_back) { moveHistory(-1) }
        val forward = navigationIcon(R.id.browseForward, R.drawable.ic_arrow_forward, R.string.bottom_screen_browse_forward) { moveHistory(1) }
        val go = button(R.string.bottom_screen_browse_go) { submit() }.apply { id = R.id.browseGo }
        val close = button(R.string.bottom_screen_browse_close_icon) { closePage() }.apply {
            id = R.id.browseClose
            contentDescription = context.getString(R.string.bottom_screen_browse_close)
        }
        val pageActions = button(R.string.browse_page_actions_icon) {
            val captured = page
            val current = currentPage()
            val isCurrent = { browser === view && view.isAttachedToWindow && view.isShown && page == captured }
            if (current != null && isCurrent()) linkActions(current.second, null, view, isCurrent)
        }.apply {
            id = R.id.browsePageActions
            contentDescription = context.getString(R.string.browse_page_actions)
        }
        var queuedUrl: String? = null
        val queued = button(R.string.bottom_screen_browse_queued) { queuedUrl?.let(::open) }.apply {
            visibility = View.GONE
        }
        val returnButton = button(R.string.bottom_screen_browse_return_source) {
            val source = returnSource
            if (source != null) {
                returnSource = null
                syncSourceShortcut()
                returnToModule(source.moduleId)
            }
        }.apply {
            id = R.id.browseReturnChip
            minimumWidth = (48 * resources.displayMetrics.density + 0.5f).toInt()
            minWidth = minimumWidth
            isAllCaps = false
            setSingleLine(true)
            ellipsize = android.text.TextUtils.TruncateAt.END
            icon = androidx.appcompat.content.res.AppCompatResources.getDrawable(themed, R.drawable.ic_arrow_back)
            iconSize = (16 * resources.displayMetrics.density).toInt()
            iconPadding = (4 * resources.displayMetrics.density).toInt()
            cornerRadius = (24 * resources.displayMetrics.density).toInt()
            setPadding((8 * resources.displayMetrics.density).toInt(), 0, (8 * resources.displayMetrics.density).toInt(), 0)
        }
        sourceButton = returnButton
        syncSourceShortcut()
        val landing = FrameLayout(themed).apply {
            setBackgroundColor(android.graphics.Color.BLACK)
            val shortcuts = button(R.string.bottom_screen_browse_open_shortcuts, openShortcuts).apply {
                setTextColor(android.graphics.Color.WHITE)
                strokeColor = android.content.res.ColorStateList.valueOf(android.graphics.Color.LTGRAY)
            }
            addView(shortcuts, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, android.view.Gravity.CENTER))
        }
        fun sync(url: String?) {
            if (!address.hasFocus()) address.setText(url.orEmpty())
            back.isEnabled = view.canGoBack()
            forward.isEnabled = view.canGoForward()
            val hasPage = url?.toHttpUrlOrNull() != null
            close.isEnabled = hasPage
            pageActions.isEnabled = hasPage
            view.visibility = if (hasPage) View.VISIBLE else View.GONE
            landing.visibility = if (hasPage) View.GONE else View.VISIBLE
        }
        fun cacheCurrentIcon(url: String, icon: android.graphics.Bitmap?) {
            if (browser === view && url == view.url && url.toHttpUrlOrNull() != null && icon != null) {
                cacheIcon(url, icon)
            }
        }
        view.settings.apply {
            domStorageEnabled = true
            userAgentString = userAgent
            allowFileAccess = false
            allowContentAccess = false
        }
        view.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? =
                request?.let { intercept(it, page) }

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                if (!request.isForMainFrame) return false
                val url = request.url.toString()
                if (url.toHttpUrlOrNull() == null) return true
                if (BrowserNavigationPolicy.shouldQueue(url, page.url, true, request.hasGesture(),
                        profile.queueAutomaticNavigations)) {
                    queuedUrl = url
                    queued.visibility = View.VISIBLE
                    return true
                }
                prepare(view, url)
                return false
            }

            override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) {
                prepare(view, url)
                queuedUrl = null
                queued.visibility = View.GONE
                sync(url)
                cacheCurrentIcon(url, favicon)
            }

            override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
                if (browser === view && !isReload && url.toHttpUrlOrNull() != null) visit(url, view.title)
                sync(url)
            }

            override fun onPageFinished(view: WebView, url: String) {
                sync(url)
                cacheCurrentIcon(url, view.favicon)
            }
        }
        view.webChromeClient = object : android.webkit.WebChromeClient() {
            override fun onReceivedTitle(view: WebView, title: String?) {
                val url = view.url ?: return
                if (browser === view && url == page.url && url.toHttpUrlOrNull() != null && !title.isNullOrBlank()) {
                    visit(url, title)
                }
            }
            override fun onReceivedIcon(view: WebView, icon: android.graphics.Bitmap) {
                view.url?.let { cacheCurrentIcon(it, icon) }
            }
        }
        view.onLinkLongPress { requestHref ->
            val captured = page
            val isCurrent = { browser === view && view.isAttachedToWindow && view.isShown && page == captured }
            requestHref { url, text -> if (isCurrent()) linkActions(url, text, view, isCurrent) }
        }
        sync(null)
        return LinearLayout(themed).apply {
            orientation = LinearLayout.VERTICAL
            isFocusableInTouchMode = true
            for (control in listOf(go, pageActions, close)) {
                val pad = (8 * resources.displayMetrics.density).toInt()
                control.setPadding(pad, 0, pad, 0)
                control.setSingleLine(true)
            }
            addView(BrowseNavigationBar(themed, returnButton, back, forward, address, go, pageActions, close).apply {
                id = R.id.browseNavigation
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(LinearLayout(themed).apply {
                orientation = LinearLayout.VERTICAL
                addView(queued)
            })
            addView(view, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
            addView(landing, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        }
    }

    private fun prepare(view: WebView, url: String) {
        synchronizeSavedHides()
        page = BrowserPageContext(null, url, page.navigationId + 1)
        val snapshot = profile.store.snapshot
        view.settings.javaScriptEnabled = BrowserNoScriptPolicy.javaScriptEnabled(snapshot, page)
        view.settings.mediaPlaybackRequiresUserGesture = !ContentPolicyResolver.allowsPlaybackWithoutGesture(
            snapshot, SiteKey.fromUrl(url))
        view.settings.blockNetworkImage = view.context.getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
            .getBoolean("block_images", false)
    }

    private fun closePage() {
        val container = root ?: return
        destroyBrowser()
        container.removeAllViews()
        container.addView(createBrowser(container.context), FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    private fun destroyBrowser() {
        navigation?.cancel()
        pendingUrl = null
        savedHideChanges?.close()
        savedHideChanges = null
        savedHider?.close()
        savedHider = null
        savedHidesUnavailable = false
        browser?.let { view ->
            (view.parent as? ViewGroup)?.removeView(view)
            view.destroy()
        }
        browser = null
        page = BrowserPageContext(null, null, page.navigationId + 1)
    }

    private fun synchronizeSavedHides() {
        val available = savedHider?.synchronize(profile.savedHides.snapshot()) != false
        if (!available && !savedHidesUnavailable) browser?.let {
            android.widget.Toast.makeText(it.context, R.string.inspector_saved_unavailable,
                android.widget.Toast.LENGTH_LONG).show()
        }
        savedHidesUnavailable = !available
    }

    override fun close() {
        destroyBrowser()
        returnSource = null
        sourceButton = null
        root = null
        displayContext = null
    }

    companion object { const val ID = "browse" }
}

internal object SingleDisplayBrowseModule : BottomScreenModule {
    override val id = BrowseModule.ID
    override val titleRes = R.string.bottom_screen_browse
    override val iconRes = R.drawable.ic_module_browse

    override fun createView(context: Context, parent: ViewGroup, lifecycleOwner: LifecycleOwner,
                            services: BottomScreenServices): View = android.widget.TextView(context).apply {
        setText(R.string.bottom_screen_browse_requires_secondary)
        setTextColor(androidx.core.content.ContextCompat.getColor(context, R.color.settings_text))
        textSize = 16f
        gravity = android.view.Gravity.CENTER
        val padding = (16 * resources.displayMetrics.density).toInt()
        setPadding(padding, padding, padding, padding)
    }
}
