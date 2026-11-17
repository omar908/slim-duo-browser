package com.squirrelly.slimbrowser.ui.bottomscreen

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.rememberNestedScrollInteropConnection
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
    val reorder = remember { TileReorderState() }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.End) {
            TileReorderButton(reorder)
        }
        TileReorderHint(reorder, Modifier.padding(horizontal = 12.dp))
        LazyVerticalGrid(
            columns = GridCells.Adaptive(96.dp),
            modifier = Modifier.fillMaxSize().nestedScroll(rememberNestedScrollInteropConnection()),
            contentPadding = PaddingValues(12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(order, key = { it }) { id ->
                val module = registered.getValue(id)
                ModuleGridTile(stringResource(module.titleRes), id == if (reorder.editing) reorder.selected else activeId, {
                    if (!reorder.editing) select(id)
                    else reorder.pick(id) { origin, target ->
                        order = moveTile(order, origin, target)
                        preferences.saveOrder(order)
                    }
                }) {
                    Icon(painterResource(module.iconRes), contentDescription = null, Modifier.size(28.dp))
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
internal fun TileReorderHint(reorder: TileReorderState, modifier: Modifier = Modifier, withinPinGroup: Boolean = false) {
    if (!reorder.editing) return
    val message = when {
        reorder.selected == null -> R.string.bottom_screen_reorder_pick
        withinPinGroup -> R.string.shortcut_reorder_place
        else -> R.string.bottom_screen_reorder_place
    }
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ModuleGridTile(title: String, active: Boolean, onClick: () -> Unit, icon: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().aspectRatio(1f).semantics { selected = active },
        colors = CardDefaults.cardColors(
            containerColor = if (active) colors.secondaryContainer else colors.surfaceVariant,
            contentColor = if (active) colors.onSecondaryContainer else colors.onSurfaceVariant
        )
    ) {
        Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally) {
            icon()
            Spacer(Modifier.height(6.dp))
            Text(title, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center, maxLines = 2,
                overflow = TextOverflow.Ellipsis)
        }
    }
}
