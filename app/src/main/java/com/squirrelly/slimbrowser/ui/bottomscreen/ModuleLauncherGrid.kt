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
    var editing by remember { mutableStateOf(false) }
    var moving by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.End) {
            ModuleButton(onClick = {
                editing = !editing
                moving = null
            }) {
                Text(stringResource(if (editing) R.string.bottom_screen_reorder_done else R.string.bottom_screen_reorder))
            }
        }
        if (editing) {
            Text(
                stringResource(if (moving == null) R.string.bottom_screen_reorder_pick else R.string.bottom_screen_reorder_place),
                Modifier.padding(horizontal = 12.dp),
                style = MaterialTheme.typography.bodyMedium
            )
        }
        LazyVerticalGrid(
            columns = GridCells.Adaptive(96.dp),
            modifier = Modifier.fillMaxSize().nestedScroll(rememberNestedScrollInteropConnection()),
            contentPadding = PaddingValues(12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(order, key = { it }) { id ->
                val module = registered.getValue(id)
                ModuleGridTile(stringResource(module.titleRes), id == if (editing) moving else activeId, {
                    if (!editing) select(id)
                    else {
                        val origin = moving
                        if (origin == null) moving = id
                        else {
                            if (origin != id) {
                                order = moveModuleTile(order, origin, id)
                                preferences.saveOrder(order)
                            }
                            moving = null
                        }
                    }
                }) {
                    Icon(painterResource(module.iconRes), contentDescription = null, Modifier.size(28.dp))
                }
            }
        }
    }
}

internal fun moveModuleTile(order: List<String>, origin: String, target: String): List<String> {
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
