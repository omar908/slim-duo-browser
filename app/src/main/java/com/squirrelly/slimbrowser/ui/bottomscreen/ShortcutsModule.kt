package com.squirrelly.slimbrowser.ui.bottomscreen

import android.content.Context
import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.rememberNestedScrollInteropConnection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.LifecycleOwner
import androidx.savedstate.SavedStateRegistryOwner
import com.squirrelly.slimbrowser.R

internal class ShortcutsModule(
    private val store: () -> ShortcutStore,
    private val incognito: Boolean,
    private val currentPage: () -> Pair<String, String>,
    private val lowerPage: () -> Pair<String, String>?,
    private val savedStateOwner: SavedStateRegistryOwner
) : BottomScreenModule {
    override val id = "shortcuts"
    override val titleRes = R.string.shortcut_title

    override fun createView(context: Context, parent: ViewGroup, lifecycleOwner: LifecycleOwner,
                            services: BottomScreenServices): View =
        moduleComposeView(context, id, lifecycleOwner, savedStateOwner) {
            if (incognito) Text(stringResource(R.string.shortcut_incognito), Modifier.padding(16.dp))
            else ShortcutGrid(store(), currentPage, lowerPage, services)
        }
}

private data class ShortcutDraft(val id: String?, val title: String, val url: String)

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ShortcutGrid(store: ShortcutStore, currentPage: () -> Pair<String, String>,
                         lowerPage: () -> Pair<String, String>?, services: BottomScreenServices) {
    val shortcuts by store.shortcuts.collectAsState()
    val icons by store.iconRevision.collectAsState()
    var draft by remember { mutableStateOf<ShortcutDraft?>(null) }
    var invalidUrl by remember { mutableStateOf(false) }
    var menuId by remember { mutableStateOf<String?>(null) }
    val interop = rememberNestedScrollInteropConnection()

    Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val edit = draft
        if (edit != null) {
            OutlinedTextField(edit.title, { draft = edit.copy(title = it) },
                label = { Text(stringResource(R.string.shortcut_name)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(edit.url, { draft = edit.copy(url = it); invalidUrl = false },
                label = { Text(stringResource(R.string.shortcut_url)) }, singleLine = true, isError = invalidUrl,
                supportingText = if (invalidUrl) ({ Text(stringResource(R.string.shortcut_invalid_url)) }) else null,
                modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ModuleButton(onClick = { draft = null; invalidUrl = false }) { Text(stringResource(android.R.string.cancel)) }
                ModuleButton(onClick = {
                    if (store.save(edit.id, edit.title, edit.url)) draft = null else invalidUrl = true
                }) { Text(stringResource(R.string.shortcut_save)) }
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ModuleButton(onClick = {
                    val (title, url) = currentPage()
                    draft = ShortcutDraft(null, title, url)
                }) { Text(stringResource(R.string.shortcut_add)) }
                if (services.supportsBottomBrowsing && lowerPage() != null) {
                    ModuleButton(onClick = {
                        lowerPage()?.let { (title, url) -> draft = ShortcutDraft(null, title, url) }
                    }) { Text(stringResource(R.string.shortcut_save_lower)) }
                }
            }
            if (shortcuts.isEmpty()) Text(stringResource(R.string.shortcut_empty))
            LazyVerticalGrid(
                columns = GridCells.Adaptive(88.dp),
                modifier = Modifier.fillMaxSize().nestedScroll(interop),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(shortcuts.sortedByDescending { it.pinned }, key = { it.id }) { shortcut ->
                    Box {
                        Card(
                            modifier = Modifier.fillMaxWidth().aspectRatio(1f).clip(MaterialTheme.shapes.medium)
                                .combinedClickable(onLongClick = { menuId = shortcut.id }, onClick = {
                                    if (services.supportsBottomBrowsing) services.openOnBottom(shortcut.url)
                                    else services.openUrl(shortcut.url)
                                }),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                        ) {
                            Box(Modifier.fillMaxSize()) {
                                Column(
                                    Modifier.align(Alignment.Center).padding(6.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    val icon = remember(icons, shortcut.url) { store.icon(shortcut.url)?.asImageBitmap() }
                                    if (icon != null) Image(icon, contentDescription = null, Modifier.size(28.dp))
                                    else Icon(painterResource(R.drawable.ic_link), contentDescription = null, Modifier.size(28.dp))
                                    Text(shortcut.title, style = MaterialTheme.typography.labelMedium, maxLines = 2,
                                        overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                                }
                                if (shortcut.pinned) Text("●", Modifier.align(Alignment.TopEnd).padding(4.dp),
                                    color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                        DropdownMenu(expanded = menuId == shortcut.id, onDismissRequest = { menuId = null }) {
                            if (services.supportsBottomBrowsing) {
                                DropdownMenuItem(text = { Text(stringResource(R.string.shortcut_open_above)) }, onClick = {
                                    menuId = null
                                    services.openUrl(shortcut.url)
                                })
                            }
                            DropdownMenuItem(text = { Text(stringResource(R.string.shortcut_edit)) }, onClick = {
                                menuId = null
                                draft = ShortcutDraft(shortcut.id, shortcut.title, shortcut.url)
                            })
                            DropdownMenuItem(text = {
                                Text(stringResource(if (shortcut.pinned) R.string.shortcut_unpin else R.string.shortcut_pin))
                            }, onClick = { menuId = null; store.togglePinned(shortcut.id) })
                            DropdownMenuItem(text = { Text(stringResource(R.string.shortcut_delete)) },
                                onClick = { menuId = null; store.delete(shortcut.id) })
                        }
                    }
                }
            }
        }
    }
}
