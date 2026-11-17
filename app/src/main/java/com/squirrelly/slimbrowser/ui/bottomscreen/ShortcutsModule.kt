package com.squirrelly.slimbrowser.ui.bottomscreen

import android.content.ClipboardManager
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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.rememberNestedScrollInteropConnection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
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
    override val id = ID
    override val titleRes = R.string.shortcut_title
    override val iconRes = R.drawable.ic_module_shortcuts

    override fun createView(context: Context, parent: ViewGroup, lifecycleOwner: LifecycleOwner,
                            services: BottomScreenServices): View =
        moduleComposeView(context, id, lifecycleOwner, savedStateOwner) {
            if (incognito) Text(stringResource(R.string.shortcut_incognito), Modifier.padding(16.dp))
            else ShortcutGrid(store(), currentPage, lowerPage, services)
        }

    companion object { const val ID = "shortcuts" }
}

private data class ShortcutDraft(val id: String?, val title: TextFieldValue, val url: TextFieldValue, val kind: ShortcutKind) {
    constructor(id: String?, title: String, url: String, kind: ShortcutKind) :
        this(id, TextFieldValue(title), TextFieldValue(url), kind)
}
private data class ShortcutSearch(
    val shortcut: SavedShortcut,
    val above: Boolean,
    val query: TextFieldValue = TextFieldValue(),
    val clipboardEmpty: Boolean = false,
    val linkActions: Boolean = false
)

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
private fun ShortcutGrid(store: ShortcutStore, currentPage: () -> Pair<String, String>,
                         lowerPage: () -> Pair<String, String>?, services: BottomScreenServices) {
    val shortcuts by store.shortcuts.collectAsState()
    val context = LocalContext.current
    val anchor = LocalView.current
    val icons by store.iconRevision.collectAsState()
    var draft by remember { mutableStateOf<ShortcutDraft?>(null) }
    var kind by remember { mutableStateOf(ShortcutKind.PAGE) }
    val reorder = remember(kind) { TileReorderState() }
    var search by remember { mutableStateOf<ShortcutSearch?>(null) }
    var delete by remember { mutableStateOf<SavedShortcut?>(null) }
    var invalidUrl by remember { mutableStateOf(false) }
    var menuId by remember { mutableStateOf<String?>(null) }
    val interop = rememberNestedScrollInteropConnection()

    fun open(url: String, above: Boolean) {
        if (!above && services.supportsBottomBrowsing) services.openOnBottom(url) else services.openUrl(url)
    }
    fun activate(shortcut: SavedShortcut, above: Boolean = false) {
        if (shortcut.kind == ShortcutKind.SEARCH) search = ShortcutSearch(shortcut, above)
        else open(shortcut.url, above)
    }
    fun customActions(shortcut: SavedShortcut): List<ModuleLinkAction> = buildList {
        if (services.supportsBottomBrowsing) add(ModuleLinkAction(R.string.shortcut_open_above) {
            activate(shortcut, above = true)
        })
        add(ModuleLinkAction(R.string.shortcut_edit) {
            draft = ShortcutDraft(shortcut.id, shortcut.title, shortcut.url, shortcut.kind)
        })
        add(ModuleLinkAction(if (shortcut.pinned) R.string.shortcut_unpin else R.string.shortcut_pin) {
            store.togglePinned(shortcut.id)
        })
        add(ModuleLinkAction(R.string.shortcut_delete) { delete = shortcut })
    }

    Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val edit = draft
        val query = search
        val removing = delete
        if (removing != null) {
            val title = if (removing.pinned) R.string.shortcut_delete_pinned_confirm else R.string.shortcut_delete_confirm
            Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
            Text(removing.title)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ModuleButton(onClick = { delete = null }) { Text(stringResource(android.R.string.cancel)) }
                ModuleButton(onClick = { store.delete(removing.id); delete = null }) {
                    Text(stringResource(if (removing.pinned) R.string.shortcut_delete_pinned else R.string.shortcut_delete))
                }
            }
        } else if (query != null) {
            Text(query.shortcut.title, style = MaterialTheme.typography.titleMedium)
            val target = shortcutSearchUrl(query.shortcut.url, query.query.text)
            fun submit(url: String) {
                if (query.linkActions) services.showLinkActions(url, query.shortcut.title, anchor)
                else {
                    search = null
                    open(url, query.above)
                }
            }
            fun paste(submitImmediately: Boolean) {
                val clip = context.getSystemService(ClipboardManager::class.java)?.primaryClip
                val text = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString()?.trim()
                if (text.isNullOrEmpty()) {
                    search = query.copy(clipboardEmpty = true)
                    return
                }
                val pastedTarget = if (submitImmediately) shortcutSearchUrl(query.shortcut.url, text) else null
                if (pastedTarget != null) submit(pastedTarget)
                else search = query.copy(query = TextFieldValue(text, TextRange(text.length)), clipboardEmpty = false)
            }
            OutlinedTextField(query.query, { search = query.copy(query = it, clipboardEmpty = false) },
                label = { Text(stringResource(R.string.shortcut_query)) }, singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { target?.let(::submit) }),
                supportingText = if (query.clipboardEmpty) {
                    { Text(stringResource(R.string.shortcut_clipboard_empty)) }
                } else null,
                modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ModuleButton(onClick = { paste(false) }) { Text(stringResource(R.string.shortcut_paste)) }
                if (!query.linkActions) {
                    ModuleButton(onClick = { paste(true) }) { Text(stringResource(R.string.shortcut_paste_and_search)) }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ModuleButton(onClick = { search = null }) { Text(stringResource(android.R.string.cancel)) }
                ModuleButton(enabled = target != null, onClick = { target?.let(::submit) }) {
                    Text(stringResource(if (query.linkActions) R.string.link_actions_title else R.string.shortcut_search_tab))
                }
            }
        } else if (edit != null) {
            val isSearch = edit.kind == ShortcutKind.SEARCH
            OutlinedTextField(edit.title, { draft = edit.copy(title = it) },
                label = { Text(stringResource(R.string.shortcut_name)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(edit.url, { draft = edit.copy(url = it); invalidUrl = false },
                label = { Text(stringResource(if (isSearch) R.string.shortcut_template else R.string.shortcut_url)) },
                singleLine = true, isError = invalidUrl,
                supportingText = when {
                    isSearch -> ({ Text(stringResource(R.string.shortcut_template_help)) })
                    invalidUrl -> ({ Text(stringResource(R.string.shortcut_invalid_url)) })
                    else -> null
                },
                modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ModuleButton(onClick = { draft = null; invalidUrl = false }) { Text(stringResource(android.R.string.cancel)) }
                ModuleButton(onClick = {
                    if (store.save(edit.id, edit.title.text, edit.url.text, edit.kind)) draft = null else invalidUrl = true
                }) { Text(stringResource(R.string.shortcut_save)) }
            }
        } else {
            TabRow(selectedTabIndex = kind.ordinal) {
                ShortcutKind.entries.forEach { tab ->
                    Tab(selected = kind == tab, onClick = { kind = tab; menuId = null }, text = {
                        Text(stringResource(if (tab == ShortcutKind.PAGE) R.string.shortcut_pages_tab else R.string.shortcut_search_tab))
                    })
                }
            }
            val visible = shortcuts.filter { it.kind == kind }.sortedByDescending { it.pinned }
            val groupSizes = visible.groupingBy { it.pinned }.eachCount()
            val selected = visible.firstOrNull { it.id == reorder.selected }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!reorder.editing) {
                    ModuleButton(onClick = {
                        val (title, url) = if (kind == ShortcutKind.PAGE) currentPage() else "" to ""
                        draft = ShortcutDraft(null, title, url, kind)
                    }) { Text(stringResource(R.string.shortcut_add)) }
                    if (kind == ShortcutKind.PAGE && services.supportsBottomBrowsing && lowerPage() != null) {
                        ModuleButton(onClick = {
                            lowerPage()?.let { (title, url) -> draft = ShortcutDraft(null, title, url, ShortcutKind.PAGE) }
                        }) { Text(stringResource(R.string.shortcut_save_lower)) }
                    }
                    if (kind == ShortcutKind.SEARCH && visible.none { it.url == MY_ANIME_LIST_TEMPLATE }) {
                        ModuleButton(onClick = {
                            draft = ShortcutDraft(null, "MyAnimeList", MY_ANIME_LIST_TEMPLATE, ShortcutKind.SEARCH)
                        }) { Text(stringResource(R.string.shortcut_my_anime_list)) }
                    }
                }
                TileReorderButton(reorder, enabled = groupSizes.values.any { it >= 2 })
            }
            TileReorderHint(reorder, withinPinGroup = true)
            if (visible.isEmpty()) Text(stringResource(if (kind == ShortcutKind.PAGE) R.string.shortcut_empty
                else R.string.shortcut_search_empty))
            LazyVerticalGrid(
                columns = GridCells.Adaptive(88.dp),
                modifier = Modifier.fillMaxSize().nestedScroll(interop),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(visible, key = { it.id }) { shortcut ->
                    Box {
                        val moving = reorder.editing && shortcut.id == reorder.selected
                        val eligible = !reorder.editing ||
                            ((groupSizes[shortcut.pinned] ?: 0) > 1 && (selected == null || selected.pinned == shortcut.pinned))
                        Card(
                            modifier = Modifier.fillMaxWidth().aspectRatio(1f).clip(MaterialTheme.shapes.medium)
                                .semantics { this.selected = moving }
                                .combinedClickable(enabled = eligible, onLongClick = if (reorder.editing) null else ({
                                    if (shortcut.kind == ShortcutKind.SEARCH) menuId = shortcut.id
                                    else services.showLinkActions(shortcut.url, shortcut.title, anchor, customActions(shortcut))
                                }), onClick = {
                                    if (reorder.editing) reorder.pick(shortcut.id, store::move) else activate(shortcut)
                                }),
                            colors = CardDefaults.cardColors(
                                containerColor = if (moving) MaterialTheme.colorScheme.secondaryContainer
                                    else MaterialTheme.colorScheme.surfaceVariant
                            )
                        ) {
                            Box(Modifier.fillMaxSize()) {
                                Column(
                                    Modifier.align(Alignment.Center).padding(6.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    val url = if (shortcut.kind == ShortcutKind.SEARCH) shortcutSearchUrl(shortcut.url, "preview")
                                        else shortcut.url
                                    val memoryIcon = remember(store, url, icons) { url?.let(store::memoryIcon) }
                                    val image = memoryIcon?.asImageBitmap() ?: key(store, url) {
                                        val diskIcon by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, url, icons) {
                                            value = url?.let { store.loadIcon(it) }?.asImageBitmap()
                                        }
                                        diskIcon
                                    }
                                    if (image != null) Image(image, contentDescription = null, Modifier.size(28.dp))
                                    else Icon(painterResource(R.drawable.ic_link), contentDescription = null, Modifier.size(28.dp))
                                    Text(shortcut.title, style = MaterialTheme.typography.labelMedium, maxLines = 2,
                                        overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                                }
                                if (shortcut.pinned) Text("●", Modifier.align(Alignment.TopEnd).padding(4.dp),
                                    color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                        DropdownMenu(expanded = menuId == shortcut.id, onDismissRequest = { menuId = null }) {
                            DropdownMenuItem(text = { Text(stringResource(R.string.link_actions_title)) }, onClick = {
                                menuId = null
                                search = ShortcutSearch(shortcut, above = false, linkActions = true)
                            })
                            customActions(shortcut).forEach { action ->
                                DropdownMenuItem(text = { Text(stringResource(action.label)) }, onClick = {
                                    menuId = null
                                    action.run()
                                })
                            }
                        }
                    }
                }
            }
        }
    }
}

private const val MY_ANIME_LIST_TEMPLATE = "https://myanimelist.net/anime.php?q={query}"
