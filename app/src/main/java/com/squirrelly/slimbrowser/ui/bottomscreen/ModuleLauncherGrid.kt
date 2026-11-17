package com.squirrelly.slimbrowser.ui.bottomscreen

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.squirrelly.slimbrowser.R

@Composable
internal fun ModuleLauncherGrid(
    modules: List<BottomScreenModule>, activeId: String?, preferences: ModulePreferences, select: (String) -> Unit
) {
    val registered = remember(modules) { modules.associateBy { it.id } }
    var order by remember(registered) { mutableStateOf(preferences.orderedIds(registered.keys.toList())) }
    var pinned by remember(preferences) { mutableStateOf(preferences.pinnedModules) }
    val reorder = remember { TileReorderState() }
    var menuId by remember { mutableStateOf<String?>(null) }
    val groupSizes = order.groupingBy { it in pinned }.eachCount()
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.End) {
            TileReorderButton(reorder, enabled = groupSizes.values.any { it >= 2 })
        }
        TileReorderHint(reorder, Modifier.padding(horizontal = 12.dp))
        PinnedTileGrid(order, { it }, { it in pinned }, 96.dp, PaddingValues(12.dp)) { id ->
            val module = registered.getValue(id)
            val isPinned = id in pinned
            val selected = reorder.selected
            val eligible = !reorder.editing || ((groupSizes[isPinned] ?: 0) > 1 &&
                (selected == null || (selected in pinned) == isPinned))
            Box {
                ModuleGridTile(
                    stringResource(module.titleRes), id == if (reorder.editing) selected else activeId,
                    pinned = isPinned, enabled = eligible,
                    onLongClick = if (reorder.editing) null else ({ menuId = id }),
                    onClick = {
                        if (!reorder.editing) select(id)
                        else reorder.pick(id) { origin, target ->
                            order = moveTileInGroup(order, origin, target) { (it in pinned) == isPinned }
                            preferences.saveOrder(order)
                        }
                    }
                ) {
                    Icon(painterResource(module.iconRes), contentDescription = null, Modifier.size(28.dp))
                }
                DropdownMenu(expanded = menuId == id, onDismissRequest = { menuId = null }) {
                    DropdownMenuItem(text = { Text(stringResource(if (isPinned) R.string.shortcut_unpin
                        else R.string.shortcut_pin)) }, onClick = {
                        pinned = if (isPinned) pinned - id else pinned + id
                        preferences.pinnedModules = pinned
                        menuId = null
                    })
                }
            }
        }
    }
}

internal class TileReorderState {
    var editing by mutableStateOf(false)
        private set
    var selected by mutableStateOf<String?>(null)
        private set

    fun toggle() {
        editing = !editing
        selected = null
    }

    fun pick(id: String, move: (String, String) -> Unit) {
        val origin = selected
        selected = if (origin == null) id else null
        if (origin != null && origin != id) move(origin, id)
    }
}

@Composable
internal fun TileReorderButton(reorder: TileReorderState, enabled: Boolean = true) {
    ModuleButton(enabled = enabled || reorder.editing, onClick = reorder::toggle) {
        Text(stringResource(if (reorder.editing) R.string.bottom_screen_reorder_done else R.string.bottom_screen_reorder))
    }
}

@Composable
internal fun TileReorderHint(reorder: TileReorderState, modifier: Modifier = Modifier) {
    if (!reorder.editing) return
    val message = if (reorder.selected == null) R.string.bottom_screen_reorder_pick
        else R.string.tile_grid_reorder_within_group
    Text(stringResource(message), modifier, style = MaterialTheme.typography.bodyMedium)
}

internal fun moveTile(order: List<String>, origin: String, target: String): List<String> {
    val index = order.indexOf(target)
    if (index < 0 || origin == target || origin !in order) return order
    return order.toMutableList().apply {
        remove(origin)
        add(index, origin)
    }
}

internal fun moveTileInGroup(order: List<String>, origin: String, target: String, inGroup: (String) -> Boolean): List<String> {
    val group = order.filter(inGroup)
    val moved = moveTile(group, origin, target)
    if (moved == group) return order
    val replacements = moved.iterator()
    return order.map { if (inGroup(it)) replacements.next() else it }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ModuleGridTile(title: String, active: Boolean, pinned: Boolean, enabled: Boolean,
                           onLongClick: (() -> Unit)?, onClick: () -> Unit, icon: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Card(
        modifier = Modifier.fillMaxWidth().aspectRatio(1f).clip(MaterialTheme.shapes.medium)
            .semantics { selected = active }
            .combinedClickable(enabled = enabled, onLongClick = onLongClick, onClick = onClick),
        colors = CardDefaults.cardColors(
            containerColor = if (active) colors.secondaryContainer else colors.surfaceVariant,
            contentColor = if (active) colors.onSecondaryContainer else colors.onSurfaceVariant
        )
    ) {
        Box(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally) {
                icon()
                Spacer(Modifier.height(6.dp))
                Text(title, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center, maxLines = 2,
                    overflow = TextOverflow.Ellipsis)
            }
            if (pinned) PinnedTileBadge(Modifier.align(Alignment.TopEnd))
        }
    }
}
