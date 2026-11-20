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
    BoxWithConstraints(Modifier.width(48.dp).fillMaxHeight()) {
        // Keep every action reachable when the sheet is shorter than the five touch targets.
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
            .height(maxOf(maxHeight, 256.dp)), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            TrackerTab.entries.forEach { tab ->
                val icon = when (tab) {
                    TrackerTab.WATCHING -> R.drawable.ic_tracker_home
                    TrackerTab.SEARCH -> R.drawable.ic_search
                    TrackerTab.DISCOVER -> R.drawable.ic_tracker_compass
                }
                TrackerRailAction(stringResource(tab.label), icon,
                    isSelected = !navigation.settingsOpen && navigation.tab == tab,
                    destination = true, onClick = { navigation.selectTab(tab) })
            }
            Spacer(Modifier.weight(1f))
            TrackerRailAction(stringResource(R.string.tracker_now_playing), R.drawable.ic_play_circle,
                isSelected = inspecting, enabled = canInspect, onClick = onNowPlaying)
            TrackerRailAction(stringResource(R.string.tracker_settings), R.drawable.ic_settings,
                isSelected = navigation.settingsOpen, destination = true,
                onClick = { navigation.settingsOpen = true })
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TrackerRailAction(
    label: String,
    icon: Int,
    isSelected: Boolean,
    enabled: Boolean = true,
    destination: Boolean = false,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    val (interaction, pressed) = rememberModuleButtonFeedback()
    val filled = isSelected || pressed
    Surface(shape = MaterialTheme.shapes.large,
        color = if (filled) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface) {
        Box(Modifier.size(48.dp)
            .semantics { contentDescription = label; selected = isSelected }
            .moduleImmediateFeedback(interaction, enabled)
            .combinedClickable(interactionSource = interaction, indication = LocalIndication.current,
                enabled = enabled, role = if (destination) Role.Tab else Role.Button,
                onLongClick = { Toast.makeText(context, label, Toast.LENGTH_SHORT).show() }, onClick = onClick),
            contentAlignment = Alignment.Center) {
            Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(24.dp),
                tint = when {
                    !enabled -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                    filled -> MaterialTheme.colorScheme.onPrimaryContainer
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                })
        }
    }
}

@Composable
internal fun TrackerSettings(
    account: String,
    full: Boolean,
    busy: Boolean,
    onFullChange: (Boolean) -> Unit,
    disconnect: () -> Unit
) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.tracker_settings), style = MaterialTheme.typography.titleLarge)
        Text(stringResource(R.string.tracker_presentation), style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ModuleButton(active = !full, onClick = { onFullChange(false) }) { Text(stringResource(R.string.tracker_minimal)) }
            ModuleButton(active = full, onClick = { onFullChange(true) }) { Text(stringResource(R.string.tracker_full)) }
        }
        Text(account, style = MaterialTheme.typography.titleMedium)
        ModuleButton(enabled = !busy, onClick = disconnect) {
            Text(stringResource(R.string.shortcut_tracker_disconnect))
        }
    }
}
