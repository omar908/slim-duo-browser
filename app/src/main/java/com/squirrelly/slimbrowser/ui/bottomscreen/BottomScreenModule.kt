package com.squirrelly.slimbrowser.ui.bottomscreen

import android.content.Context
import android.view.View
import android.view.ViewGroup
import androidx.annotation.StringRes
import androidx.annotation.DrawableRes
import androidx.lifecycle.LiveData
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import com.squirrelly.slimbrowser.data.ExtractedLink
import com.squirrelly.slimbrowser.data.PageMetadata

/** In-process page data. Body text is the existing extracted preview, not the full DOM. */
data class BrowserPageState(
    val metadata: PageMetadata = PageMetadata(),
    val links: List<ExtractedLink> = emptyList(),
    val status: Status = Status.IDLE
) {
    enum class Status { IDLE, LOADING, READY, FAILED, SCRIPTS_DISABLED }
}

/** Capabilities available to built-in modules; modules never receive the WebView or Activity. */
interface BottomScreenServices {
    val page: LiveData<BrowserPageState>
    fun inspectNowPlaying(result: (NowPlayingPage?) -> Unit) { result(null) }
    fun showModuleSettings(id: String, anchor: View) = Unit
    /** Open the normal Shortcuts module directly in its Search template editor. */
    fun createSearchShortcut() = Unit
    fun openUrl(url: String)
    val supportsBottomBrowsing: Boolean get() = false
    fun openOnBottom(url: String) = Unit
    fun showLinkActions(url: String, text: String?, anchor: View,
                        extra: List<ModuleLinkAction> = emptyList(), feedback: (Int) -> Unit = {}) = Unit
}

data class ModuleLinkAction(@StringRes val label: Int, val run: () -> Unit)

/** Register trusted, compiled-in modules with stable unique IDs. Called on the main thread. */
interface BottomScreenModule {
    val id: String
    @get:StringRes val titleRes: Int
    @get:DrawableRes val iconRes: Int get() = com.squirrelly.slimbrowser.R.drawable.ic_modules

    /** User left this module by switching tools or closing a foreground host. */
    fun onUserLeave() = Unit

    /** Local navigation consumed by a single-screen host before closing its sheet. */
    fun onBack(): Boolean = false

    /** Use the supplied display-themed context and observe only with this mount's owner. */
    fun createView(
        context: Context,
        parent: ViewGroup,
        lifecycleOwner: LifecycleOwner,
        services: BottomScreenServices
    ): View
}

/** Activity-scoped state survives Presentation recreation and configuration changes. */
class BottomScreenViewModel : ViewModel() {
    private val mutablePage = MutableLiveData(BrowserPageState())
    val page: LiveData<BrowserPageState> = mutablePage
    // Empty/removed IDs are resolved to the first registration by the generic host.
    var selectedModuleId: String = ""

    fun publish(state: BrowserPageState) {
        mutablePage.value = state.copy(links = state.links.toList())
    }
}
