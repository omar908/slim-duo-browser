package com.squirrelly.slimbrowser.ui.bottomscreen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.Divider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.rememberNestedScrollInteropConnection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.squirrelly.slimbrowser.R

@Composable
internal fun <T> PinnedTileGrid(
    entries: List<T>, tileKey: (T) -> String, isPinned: (T) -> Boolean, minTileSize: Dp,
    padding: PaddingValues = PaddingValues(0.dp), tile: @Composable (T) -> Unit
) {
    val (pinned, regular) = entries.partition(isPinned)
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minTileSize),
        modifier = Modifier.fillMaxSize().nestedScroll(rememberNestedScrollInteropConnection()),
        contentPadding = padding,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (pinned.isNotEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }, contentType = "pin_heading") {
                Text(stringResource(R.string.tile_grid_pinned), Modifier.semantics { heading() },
                    style = MaterialTheme.typography.labelLarge)
            }
            items(pinned, key = tileKey) { tile(it) }
            if (regular.isNotEmpty()) {
                // A full-span item forces the next tile onto a fresh row even with partial pinned rows.
                item(span = { GridItemSpan(maxLineSpan) }, contentType = "pin_divider") {
                    Divider(Modifier.padding(vertical = 4.dp))
                }
            }
        }
        items(regular, key = tileKey) { tile(it) }
    }
}

@Composable
internal fun PinnedTileBadge(modifier: Modifier) {
    val label = stringResource(R.string.tile_grid_pinned)
    Text("●", modifier.padding(4.dp).semantics { contentDescription = label },
        color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelSmall)
}
