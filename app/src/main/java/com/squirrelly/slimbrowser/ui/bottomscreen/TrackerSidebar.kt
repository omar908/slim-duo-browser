package com.squirrelly.slimbrowser.ui.bottomscreen

import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.squirrelly.slimbrowser.R

@Composable
internal fun TrackerSidebar(
    navigation: TrackerNavigationState,
    canInspect: Boolean,
    inspecting: Boolean,
    onNowPlaying: () -> Unit
) {
    ModuleSidebar(320.dp) {
            TrackerTab.entries.forEach { tab ->
                val icon = when (tab) {
                    TrackerTab.WATCHING -> R.drawable.ic_tracker_home
                    TrackerTab.RATED -> R.drawable.ic_tracker_star
                    TrackerTab.SEARCH -> R.drawable.ic_search
                    TrackerTab.DISCOVER -> R.drawable.ic_tracker_compass
                }
                ModuleRailAction(stringResource(tab.label), icon,
                    isSelected = !navigation.settingsOpen && navigation.tab == tab,
                    destination = true, onClick = { navigation.selectTab(tab) })
            }
            Spacer(Modifier.weight(1f))
            ModuleRailAction(stringResource(R.string.tracker_now_playing), R.drawable.ic_play_circle,
                isSelected = inspecting, enabled = canInspect, onClick = onNowPlaying)
            ModuleRailAction(stringResource(R.string.tracker_settings), R.drawable.ic_settings,
                isSelected = navigation.settingsOpen, destination = true,
                onClick = { navigation.settingsOpen = true })
    }
}

@Composable
internal fun TrackerSettings(
    account: String,
    full: Boolean,
    busy: Boolean,
    onFullChange: (Boolean) -> Unit,
    disconnect: () -> Unit,
    cacheEnabled: Boolean = true,
    onCacheChange: (Boolean) -> Unit = {},
    display: TrackerGridPreferences? = null
) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.tracker_settings), style = MaterialTheme.typography.titleLarge)
        Text(stringResource(R.string.tracker_presentation), style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ModuleButton(active = !full, onClick = { onFullChange(false) }) { Text(stringResource(R.string.tracker_minimal)) }
            ModuleButton(active = full, onClick = { onFullChange(true) }) { Text(stringResource(R.string.tracker_full)) }
        }
        if(display!=null)TrackerGridSettings(display)
        Text(account, style = MaterialTheme.typography.titleMedium)
        val cacheLabel=stringResource(R.string.tracker_cache_lists)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.tracker_cache_lists),style=MaterialTheme.typography.titleSmall)
                Text(stringResource(R.string.tracker_cache_lists_help),style=MaterialTheme.typography.bodySmall,
                    color=MaterialTheme.colorScheme.onSurfaceVariant)
            }
            androidx.compose.material3.Switch(checked=cacheEnabled,onCheckedChange=onCacheChange,enabled=!busy,
                modifier=Modifier.semantics{contentDescription=cacheLabel})
        }
        ModuleButton(enabled = !busy, onClick = disconnect) {
            Text(stringResource(R.string.shortcut_tracker_disconnect))
        }
    }
}
