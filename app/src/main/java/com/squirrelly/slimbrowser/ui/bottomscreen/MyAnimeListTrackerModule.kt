package com.squirrelly.slimbrowser.ui.bottomscreen

import android.content.Context
import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.LifecycleOwner
import androidx.savedstate.SavedStateRegistryOwner
import com.squirrelly.slimbrowser.R

internal class MyAnimeListTrackerModule(
    private val incognito: Boolean,
    private val savedStateOwner: SavedStateRegistryOwner
) : BottomScreenModule {
    override val id = ID
    override val titleRes = R.string.tracker_module_title
    override val iconRes = R.drawable.ic_module_tracker
    private val navigation by lazy { TrackerNavigationState() }
    private val entry = TrackerEntrySession()

    override fun onUserLeave() { entry.leave() }

    internal fun openSettings() { navigation.settingsOpen = true }

    override fun createView(context: Context, parent: ViewGroup, lifecycleOwner: LifecycleOwner,
                            services: BottomScreenServices): View =
        moduleComposeView(context, id, lifecycleOwner, savedStateOwner) {
            androidx.compose.runtime.CompositionLocalProvider(LocalTrackerCreateSearchShortcut provides services::createSearchShortcut) {
            Column(Modifier.fillMaxSize().padding(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (incognito) Text(stringResource(R.string.tracker_module_incognito))
                else {
                    val connection=androidx.compose.runtime.remember(context.applicationContext) { AndroidTrackerConnection(context) }
                    TrackerInternetGate(entry,connection) {
                        MyAnimeListTrackerPanel(navigation, inspectNowPlaying = services::inspectNowPlaying) { url ->
                            if (services.supportsBottomBrowsing) services.openOnBottom(url) else services.openUrl(url)
                        }
                    }
                }
            }
            }
        }

    companion object {
        const val ID = "myanimelist_tracker"
        const val ACTION_RETURN = "com.squirrelly.slimbrowser.action.RETURN_TO_TRACKER"
    }
}
