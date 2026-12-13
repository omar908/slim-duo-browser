package com.squirrelly.slimbrowser.ui.bottomscreen

import android.content.ClipboardManager
import android.content.Context
import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.LifecycleOwner
import androidx.savedstate.SavedStateRegistryOwner
import com.squirrelly.slimbrowser.R
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal class ShortcutsModule(
    private val store: () -> ShortcutStore,
    private val incognito: Boolean,
    private val currentPage: () -> Pair<String, String>,
    private val lowerPage: () -> Pair<String, String>?,
    private val savedStateOwner: SavedStateRegistryOwner,
    private val documents: ShortcutDocuments? = null,
    private val remote: (() -> RemoteShortcutCollections)? = null
) : BottomScreenModule {
    override val id = ID
    override val titleRes = R.string.shortcut_title
    override val iconRes = R.drawable.ic_module_shortcuts
    private val navigation = ShortcutNavigationState()
    internal fun requestCreateSearch() { if (!incognito) navigation.createSearchRequested = true }

    override fun createView(context: Context, parent: ViewGroup, lifecycleOwner: LifecycleOwner,
                            services: BottomScreenServices): View {
        val createSearch = navigation.createSearchRequested
        navigation.createSearchRequested = false
        if (createSearch) navigation.openSearchEditor()
        return moduleComposeView(context, id, lifecycleOwner, savedStateOwner) {
            if (incognito) Text(stringResource(R.string.shortcut_incognito), Modifier.padding(16.dp))
            else ShortcutGrid(store(), currentPage, lowerPage, services, navigation, documents, remote?.invoke())
        }
    }

    companion object { const val ID = "shortcuts" }
}

internal class ShortcutNavigationState {
    var createSearchRequested by mutableStateOf(false)
    val kind = mutableStateOf(ShortcutKind.PAGE)
    val settingsOpen = mutableStateOf(false)
    val screens = ShortcutKind.entries.associateWith { ShortcutScreenState() }
    fun openSearchEditor() {
        kind.value = ShortcutKind.SEARCH
        settingsOpen.value = false
        screens.getValue(ShortcutKind.SEARCH).apply {
            search.value = null; delete.value = null; menuId.value = null; invalidUrl.value = false
            draft.value = ShortcutDraft(null, "", "", ShortcutKind.SEARCH)
        }
    }
}

internal data class ShortcutDraft(val id: String?, val title: TextFieldValue, val url: TextFieldValue, val kind: ShortcutKind) {
    constructor(id: String?, title: String, url: String, kind: ShortcutKind) :
        this(id, TextFieldValue(title), TextFieldValue(url), kind)
}
internal data class ShortcutSearch(
    val shortcut: SavedShortcut,
    val above: Boolean,
    val query: TextFieldValue = TextFieldValue(),
    val clipboardEmpty: Boolean = false,
    val linkActions: Boolean = false
)

internal class ShortcutScreenState(initialDraft: ShortcutDraft? = null) {
    val draft = mutableStateOf(initialDraft)
    val search = mutableStateOf<ShortcutSearch?>(null)
    val delete = mutableStateOf<SavedShortcut?>(null)
    val invalidUrl = mutableStateOf(false)
    val menuId = mutableStateOf<String?>(null)
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
private fun ShortcutGrid(store: ShortcutStore, currentPage: () -> Pair<String, String>,
                         lowerPage: () -> Pair<String, String>?, services: BottomScreenServices,
                         navigation: ShortcutNavigationState, documents: ShortcutDocuments?, remote: RemoteShortcutCollections?) {
    val shortcuts by store.shortcuts.collectAsState()
    val context = LocalContext.current
    val anchor = LocalView.current
    val icons by store.iconRevision.collectAsState()
    val transfer = documents?.transfer?.ui?.collectAsState()?.value ?: ShortcutTransferUi()
    val remoteUi = remote?.state?.collectAsState()?.value ?: RemoteCollectionUi()
    val sources by store.remoteSources.collectAsState()
    var templateEditor by remember { mutableStateOf<ModuleInlineEditText?>(null) }
    val screens = navigation.screens
    var kind by navigation.kind
    var settingsOpen by navigation.settingsOpen
    var addExpanded by remember(kind, settingsOpen) { mutableStateOf(false) }
    val screen = screens.getValue(kind)
    var draft by screen.draft
    val reorder = remember(kind) { TileReorderState() }
    var search by screen.search
    var delete by screen.delete
    var invalidUrl by screen.invalidUrl
    var menuId by screen.menuId
    LaunchedEffect(navigation.createSearchRequested) {
        if (navigation.createSearchRequested) {
            navigation.openSearchEditor()
            navigation.createSearchRequested = false
        }
    }

    fun dismissKeyboard() {
        anchor.findFocus()?.clearFocus()
        context.getSystemService(android.view.inputmethod.InputMethodManager::class.java)?.hideSoftInputFromWindow(anchor.windowToken, 0)
    }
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
        add(ModuleLinkAction(if (shortcut.remoteSubscriptionId == null) R.string.shortcut_edit else R.string.remote_collection_copy) {
            draft = if (shortcut.remoteSubscriptionId == null) ShortcutDraft(shortcut.id, shortcut.title, shortcut.url, shortcut.kind)
                else ShortcutDraft(null, context.getString(R.string.remote_collection_copy_title, shortcut.title), shortcut.url, shortcut.kind)
        })
        add(ModuleLinkAction(if (shortcut.pinned) R.string.shortcut_unpin else R.string.shortcut_pin) {
            store.togglePinned(shortcut.id)
        })
        if (shortcut.remoteSubscriptionId == null) add(ModuleLinkAction(R.string.shortcut_delete) { delete = shortcut })
    }
    fun selectSection(choice: ShortcutKind?, settings: Boolean) {
        dismissKeyboard()
        menuId = null
        if (choice != null) kind = choice
        settingsOpen = settings
    }

    Row(Modifier.fillMaxSize().padding(6.dp)) {
        val fileFlow = transfer.busy || transfer.preview != null || remoteUi.busy || remoteUi.preview != null
        val canNavigate = !fileFlow
        ModuleSidebar(160.dp) {
            ModuleRailAction(stringResource(R.string.shortcut_pages_tab), R.drawable.ic_module_shortcuts,
                isSelected = !settingsOpen && !fileFlow && kind == ShortcutKind.PAGE, enabled = canNavigate, destination = true,
                onClick = { selectSection(ShortcutKind.PAGE, false) })
            ModuleRailAction(stringResource(R.string.shortcut_search_tab), R.drawable.ic_search,
                isSelected = !settingsOpen && !fileFlow && kind == ShortcutKind.SEARCH, enabled = canNavigate, destination = true,
                onClick = { selectSection(ShortcutKind.SEARCH, false) })
            Spacer(Modifier.weight(1f))
            ModuleRailAction(stringResource(R.string.shortcut_settings), R.drawable.ic_settings,
                isSelected = settingsOpen || fileFlow, enabled = canNavigate, destination = true,
                onClick = { selectSection(null, true) })
        }
        Divider(Modifier.fillMaxHeight().width(1.dp), color = MaterialTheme.colorScheme.outlineVariant)
        Column(Modifier.weight(1f).fillMaxHeight().padding(start = 8.dp, top = 6.dp, bottom = 6.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val edit = draft
        val query = search
        val removing = delete
        transfer.notice?.let { Text(stringResource(it)) }
        transfer.imported?.let { Text(stringResource(R.string.shortcut_file_imported, it)) }
        if (settingsOpen) {
            remoteUi.error?.let { Text(it,color=MaterialTheme.colorScheme.error) }
            remoteUi.notice?.let { Text(stringResource(it)) }
        }
        val preview = transfer.preview
        val remotePreview = remoteUi.preview
        if (remoteUi.busy) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Text(stringResource(R.string.remote_collection_busy))
        } else if (remotePreview != null) {
            Text(stringResource(R.string.remote_collection_preview),style=MaterialTheme.typography.titleMedium)
            Text(remotePreview.collection.name,maxLines=2,overflow=TextOverflow.Ellipsis)
            Text(stringResource(R.string.remote_collection_changes,remotePreview.added,remotePreview.changed,remotePreview.removed))
            Text(stringResource(R.string.remote_collection_preview_help),style=MaterialTheme.typography.bodySmall)
            ModuleScrollableList(Modifier.weight(1f)) {
                items(remotePreview.addedEntries,key={"add:${it.id}"}) { Text("+ ${it.title}\n${it.url}",Modifier.padding(vertical=4.dp),maxLines=3,overflow=TextOverflow.Ellipsis) }
                items(remotePreview.changedEntries,key={"change:${it.id}"}) { Text("↻ ${it.title}\n${it.url}",Modifier.padding(vertical=4.dp),maxLines=3,overflow=TextOverflow.Ellipsis) }
                items(remotePreview.removedEntries,key={"remove:${it.id}"}) { Text("− ${it.title}\n${it.url}",Modifier.padding(vertical=4.dp),maxLines=3,overflow=TextOverflow.Ellipsis) }
            }
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                ModuleButton(onClick={remote?.cancelPreview()}){Text(stringResource(android.R.string.cancel))}
                ModuleButton(onClick={remote?.applyPreview()}){Text(stringResource(R.string.remote_collection_apply))}
            }
        } else if (transfer.busy) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Text(stringResource(R.string.shortcut_file_busy))
        } else if (preview != null) {
            val plan = store.previewImport(preview)
            Text(stringResource(R.string.shortcut_import_preview), style = MaterialTheme.typography.titleMedium)
            Text(preview.name)
            Text(stringResource(R.string.shortcut_import_counts, plan.additions.size, plan.duplicates, plan.conflicts, plan.invalid))
            Text(stringResource(R.string.shortcut_import_explanation), style = MaterialTheme.typography.bodySmall)
            ModuleScrollableList(Modifier.weight(1f)) {
                items(plan.additions, key = { it.id }) { item ->
                    Column(Modifier.padding(vertical = 6.dp)) {
                        Text(item.title)
                        Text("${item.kind.name} · ${item.url}", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ModuleButton(onClick = { documents?.transfer?.cancel() }) { Text(stringResource(android.R.string.cancel)) }
                ModuleButton(enabled = plan.additions.isNotEmpty(), onClick = { documents?.transfer?.confirm(store) }) {
                    Text(stringResource(R.string.shortcut_import_confirm))
                }
            }
        } else if (settingsOpen) {
            ModuleScrollableList(Modifier.weight(1f).fillMaxWidth()) { item { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.shortcut_settings), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(R.string.shortcut_files_description), style = MaterialTheme.typography.bodySmall)
            if (documents != null) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ModuleButton(onClick = documents::importFile) { Text(stringResource(R.string.shortcut_import_json)) }
                ModuleButton(onClick = documents::exportFile) { Text(stringResource(R.string.shortcut_export_json)) }
            }
            if (remote != null) RemoteCollectionsSettings(store,remote,anchor)
            } } }
        } else if (removing != null) {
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
                dismissKeyboard()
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
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            ModuleTextField(query.query, idleAwareTextChange { search = query.copy(query = it, clipboardEmpty = false) },
                label = stringResource(R.string.shortcut_query), clearable = true, imeAction = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH,
                onSubmit = { typed -> shortcutSearchUrl(query.shortcut.url, typed)?.let(::submit) }, modifier = Modifier.weight(1f))
                ModuleIconButton(stringResource(R.string.shortcut_paste), onClick = { paste(false) }) {
                    Icon(painterResource(R.drawable.ic_paste), null, Modifier.size(24.dp))
                }
            }
            if (query.clipboardEmpty) Text(stringResource(R.string.shortcut_clipboard_empty))
            ShortcutSearchActions(target != null, query.linkActions,
                cancel = { dismissKeyboard(); search = null },
                pasteAndSearch = { paste(true) }, submit = { target?.let(::submit) })
        } else if (edit != null) {
            val isSearch = edit.kind == ShortcutKind.SEARCH
            ModuleScrollableList(Modifier.weight(1f).fillMaxWidth()) { item { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.shortcut_name), style = MaterialTheme.typography.labelMedium)
            ModuleTextField(edit.title, idleAwareTextChange { draft = draft?.copy(title = it) },
                label = stringResource(R.string.shortcut_name), modifier = Modifier.fillMaxWidth())
            Text(stringResource(if (isSearch) R.string.shortcut_template else R.string.shortcut_url), style = MaterialTheme.typography.labelMedium)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            ModuleTextField(edit.url, idleAwareTextChange { draft = draft?.copy(url = it); invalidUrl = false },
                label = stringResource(if (isSearch) R.string.shortcut_template else R.string.shortcut_url),
                inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI,
                editorReady = { templateEditor = it }, modifier = Modifier.weight(1f))
            if (isSearch) ModuleButton(enabled = !edit.url.text.contains("{query}"),
                modifier = Modifier.width(80.dp).height(56.dp).semantics { contentDescription = context.getString(R.string.shortcut_insert_query) },
                onClick = { templateEditor?.insertQuery() }) {
                Text(stringResource(R.string.shortcut_query_token), maxLines = 1)
            }
            }
            if (isSearch) {
                Text(stringResource(R.string.shortcut_template_help), style = MaterialTheme.typography.bodySmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ModuleButton(onClick = { showShortcutTemplateEditor(anchor, edit.url) {
                        draft = draft?.copy(url = it); invalidUrl = false
                    } }) { Text(stringResource(R.string.shortcut_expand_template)) }
                }
            }
            if (invalidUrl) Text(stringResource(R.string.shortcut_invalid_url), color = MaterialTheme.colorScheme.error)
            } } }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ModuleButton(onClick = { draft = null; invalidUrl = false }) { Text(stringResource(android.R.string.cancel)) }
                ModuleButton(onClick = {
                    if (store.save(edit.id, edit.title.text, edit.url.text, edit.kind)) draft = null else invalidUrl = true
                }) { Text(stringResource(R.string.shortcut_save)) }
            }
        } else {
            val visible = shortcuts.filter { it.kind == kind }
            val groupSizes = visible.groupingBy { it.pinned }.eachCount()
            val selected = visible.firstOrNull { it.id == reorder.selected }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!reorder.editing) {
                    if (kind == ShortcutKind.PAGE) Box {
                        ModuleButton(active = addExpanded, onClick = { addExpanded = true }, modifier = Modifier.semantics {
                            contentDescription = context.getString(R.string.shortcut_pages_add_description)
                        }) {
                            Text(stringResource(R.string.shortcut_pages_add))
                            Icon(painterResource(R.drawable.ic_module_dropdown), null, Modifier.padding(start = 4.dp).size(18.dp))
                        }
                        DropdownMenu(expanded = addExpanded, onDismissRequest = { addExpanded = false }) {
                            DropdownMenuItem(text = { Text(stringResource(R.string.shortcut_save_main_page)) },
                                enabled = currentPage().second.toHttpUrlOrNull() != null, onClick = {
                                    addExpanded = false
                                    currentPage().takeIf { it.second.toHttpUrlOrNull() != null }?.let { (title, url) ->
                                        draft = ShortcutDraft(null, title, url, ShortcutKind.PAGE); invalidUrl = false
                                    }
                                })
                            if (services.supportsBottomBrowsing && lowerPage()?.second?.toHttpUrlOrNull() != null) {
                                DropdownMenuItem(text = { Text(stringResource(R.string.shortcut_save_bottom_page)) }, onClick = {
                                    addExpanded = false
                                    lowerPage()?.takeIf { it.second.toHttpUrlOrNull() != null }?.let { (title, url) ->
                                        draft = ShortcutDraft(null, title, url, ShortcutKind.PAGE); invalidUrl = false
                                    }
                                })
                            }
                            DropdownMenuItem(text = { Text(stringResource(R.string.shortcut_new_page)) }, onClick = {
                                addExpanded = false; draft = ShortcutDraft(null, "", "", ShortcutKind.PAGE); invalidUrl = false
                            })
                        }
                    } else {
                    ModuleButton(onClick = {
                        draft = ShortcutDraft(null, "", "", ShortcutKind.SEARCH)
                    }) { Text(stringResource(R.string.shortcut_add)) }
                    }
                    if (kind == ShortcutKind.SEARCH && visible.none { it.url == MY_ANIME_LIST_TEMPLATE }) {
                        ModuleButton(onClick = {
                            draft = ShortcutDraft(null, "MyAnimeList", MY_ANIME_LIST_TEMPLATE, ShortcutKind.SEARCH)
                        }) { Text(stringResource(R.string.shortcut_my_anime_list)) }
                    }
                }
                TileReorderButton(reorder, enabled = groupSizes.values.any { it >= 2 })
            }
            TileReorderHint(reorder)
            if (visible.isEmpty()) Text(stringResource(if (kind == ShortcutKind.PAGE) R.string.shortcut_empty
                else R.string.shortcut_search_empty))
            PinnedTileGrid(visible, SavedShortcut::id, SavedShortcut::pinned, 88.dp) { shortcut ->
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
                            if (shortcut.pinned) PinnedTileBadge(Modifier.align(Alignment.TopEnd))
                            shortcut.remoteSubscriptionId?.let { sourceId ->
                                val sourceName=sources.firstOrNull{it.id==sourceId}?.name.orEmpty()
                                Text("↻",Modifier.align(Alignment.TopStart).padding(4.dp)
                                    .semantics{contentDescription=context.getString(R.string.remote_collection_managed,sourceName)},
                                    color=MaterialTheme.colorScheme.primary)
                            }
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
