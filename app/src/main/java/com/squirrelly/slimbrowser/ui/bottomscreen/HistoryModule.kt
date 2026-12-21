package com.squirrelly.slimbrowser.ui.bottomscreen

import android.content.Context
import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.savedstate.SavedStateRegistryOwner
import com.squirrelly.slimbrowser.R
import com.squirrelly.slimbrowser.data.HistoryManager
import com.squirrelly.slimbrowser.data.HistoryOptions
import com.squirrelly.slimbrowser.network.SiteDataCleanup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class HistorySessionModel : ViewModel() {
    var session: HistorySession? = null
    override fun onCleared() { session?.close() }
}

internal class HistoryModule(
    private val history: () -> HistoryManager,
    private val savedStateOwner: SavedStateRegistryOwner
) : BottomScreenModule {
    override val id = ID
    override val titleRes = R.string.bottom_screen_history
    override val iconRes = R.drawable.ic_history
    internal var session: HistorySession? = null
        private set
    override fun onUserLeave() { session?.onUserLeave() }

    override fun createView(context: Context, parent: ViewGroup, lifecycleOwner: LifecycleOwner,
                            services: BottomScreenServices): View {
        val state = settingsSession()
        state.onEnter()
        return moduleComposeView(context, id, lifecycleOwner, savedStateOwner) {
            HistoryContent(state, services, lifecycleOwner)
        }
    }
    internal fun showSettings(anchor: View) = showHistoryOptions(anchor, settingsSession())

    private fun settingsSession(): HistorySession = session ?: run {
            val manager = history()
            val key = "history-navigation"
            val restored = if (manager.privateSession) null else savedStateOwner.savedStateRegistry.consumeRestoredStateForKey(key)
            val model = (savedStateOwner as? ViewModelStoreOwner)?.let { ViewModelProvider(it)[HistorySessionModel::class.java] }
            (model?.session ?: HistorySession(manager, restored)).also { created ->
                model?.session = created
                session = created
                if (!manager.privateSession) savedStateOwner.savedStateRegistry.registerSavedStateProvider(key) { created.snapshot() ?: android.os.Bundle() }
                if (model == null) savedStateOwner.lifecycle.addObserver(object : DefaultLifecycleObserver {
                    override fun onDestroy(owner: LifecycleOwner) { created.close() }
                })
            }
        }
    companion object { const val ID = "history" }
}

@Composable
private fun HistoryOverflowIcon(description: String, enabled: Boolean = true, active: Boolean = false, onClick: () -> Unit) {
    ModuleButton(onClick, Modifier.size(48.dp), enabled = enabled, active = active) {
        Icon(painterResource(R.drawable.ic_more_vert), description, Modifier.size(24.dp))
    }
}

@Composable
private fun HistoryContent(session: HistorySession, services: BottomScreenServices, lifecycleOwner: LifecycleOwner) {
    val anchor = LocalView.current
    val listing = session.listing
    val host = session.domain
    val grouped = session.grouped
    val input = if (host == null) session.search.input else listing.input
    var deleteDomain by remember { mutableStateOf<String?>(null) }
    var confirmSiteCleanup by remember { mutableStateOf<Pair<String, String>?>(null) }
    var deleteEntries by remember { mutableStateOf<Set<Long>?>(null) }
    var loadRequest by remember { mutableStateOf(0) }
    val configuration = session.configurationRevision
    val currentResults = listing.loadedQuery == input.text.trim() && listing.loadedHost == host
    val sections = remember(listing.pages) { listing.pages.groupBy { historyTitleSection(it.title) } }
    var menuOpen by remember(host, listing) { mutableStateOf(false) }

    LaunchedEffect(listing, input.text.trim(), loadRequest, configuration) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            session.history.changes.collectLatest {
                if (input.text.isNotBlank()) delay(300)
                session.load(listing, host, input.text.trim(), grouped)
            }
        }
    }
    deleteDomain?.let { domain ->
        DisposableEffect(domain, anchor) {
            val site = if (session.history.privateSession) null else SiteDataCleanup.supportedSite(domain)
            val builder = moduleAlertBuilder(anchor.context)
                .setTitle("Delete history for $domain?")
                .setMessage("This removes every saved history entry for this domain, including entries outside the current search. Website data, cookies and site settings are kept. You can undo this deletion during this app session.")
                .setNegativeButton(android.R.string.cancel) { _, _ -> deleteDomain = null }
                .setPositiveButton("Delete history") { _, _ -> deleteDomain = null; session.remove(host = domain) }
            if (site != null) builder.setNeutralButton("Also clear site data…") { _, _ ->
                deleteDomain = null
                confirmSiteCleanup = domain to site
            }
            val dialog = showTrackerDialog(anchor, builder)
            dialog?.setOnCancelListener { deleteDomain = null }
            onDispose { dialog?.dismiss() }
        }
    }
    confirmSiteCleanup?.let { (domain, site) ->
        DisposableEffect(domain, site, anchor) {
            val context = anchor.context.applicationContext
            val dialog = showTrackerDialog(anchor, moduleAlertBuilder(anchor.context)
                .setTitle("Delete history and clear site data?")
                .setMessage("This deletes history for $domain and clears cookies, cache and website storage for $site and its subdomains. You may be signed out. Undo restores history entries only.")
                .setNegativeButton(android.R.string.cancel) { _, _ -> confirmSiteCleanup = null }
                .setPositiveButton("Delete and clear") { _, _ ->
                    confirmSiteCleanup = null
                    session.remove(host = domain, clearSiteData = { SiteDataCleanup.clear(context, site) })
                })
            dialog?.setOnCancelListener { confirmSiteCleanup = null }
            onDispose { dialog?.dismiss() }
        }
    }
    deleteEntries?.let { ids ->
        DisposableEffect(ids, anchor) {
            val dialog = showTrackerDialog(anchor, moduleAlertBuilder(anchor.context)
                .setTitle("Delete ${ids.size} history ${if (ids.size == 1) "entry" else "entries"}?")
                .setMessage("Website data is kept. You can undo this deletion during this app session.")
                .setNegativeButton(android.R.string.cancel) { _, _ -> deleteEntries = null }
                .setPositiveButton("Delete") { _, _ -> deleteEntries = null; session.remove(ids) })
            dialog?.setOnCancelListener { deleteEntries = null }
            onDispose { dialog?.dismiss() }
        }
    }
    Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (host != null) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                ModuleButton(onClick = session::back) { Text("Back") }
                Text(host, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            TrackerTextField(input, session::updateQuery, if (host == null) "Search all history" else "Search this domain",
                Modifier.weight(1f), showHint = true, onSubmit = { loadRequest++ })
            if (input.text.isNotEmpty()) ModuleButton(onClick = { session.updateQuery(TextFieldValue()) }) { Text("Clear") }
            Box {
                HistoryOverflowIcon(stringResource(R.string.history_menu), enabled = !session.busy, active = menuOpen) { menuOpen = true }
                DropdownMenu(expanded = menuOpen && !session.busy, onDismissRequest = { menuOpen = false }) {
                    if (!grouped && !listing.selecting) DropdownMenuItem(
                        text = { Text("Select entries") },
                        enabled = listing.pages.isNotEmpty() && currentResults && !listing.loading,
                        onClick = { menuOpen = false; listing.selecting = true })
                    if (host != null) DropdownMenuItem(
                        text = { Text(stringResource(R.string.history_delete_domain), color = MaterialTheme.colorScheme.error) },
                        onClick = { menuOpen = false; deleteDomain = host })
                    DropdownMenuItem(text = { Text(stringResource(R.string.history_options)) },
                        onClick = { menuOpen = false; showHistoryOptions(anchor, session) })
                }
            }
        }
        if (!grouped) {
            if (listing.selecting) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ModuleButton(onClick = { listing.selected = listing.pages.map { it.id }.toSet() }, modifier = Modifier.weight(1f), enabled = !listing.loading) { Text("Select loaded") }
                    ModuleButton(onClick = { deleteEntries = listing.selected.toSet() }, modifier = Modifier.weight(1f), enabled = listing.selected.isNotEmpty() && !session.busy) {
                        Text("Delete (${listing.selected.size})", color = MaterialTheme.colorScheme.error)
                    }
                    ModuleButton(onClick = listing::stopSelecting, modifier = Modifier.weight(1f)) { Text("Cancel") }
                }
            }
        }
        if (listing.error) Row {
            Text("History could not be loaded.", modifier = Modifier.weight(1f))
            ModuleButton(onClick = { loadRequest++ }) { Text("Retry") }
        }
        if (listing.loading && listing.groups.isEmpty() && listing.pages.isEmpty()) Text("Loading history…")
        // Do not measure an empty list against a restored scroll index before its
        // first data load; LazyColumn would otherwise clamp that index back to zero.
        if (listing.loadedRevision < 0 && !listing.error) Spacer(Modifier.weight(1f))
        else ModuleScrollableList(Modifier.weight(1f).fillMaxWidth(), state = listing.position) {
            if (grouped) {
                if (!listing.loading && listing.groups.isEmpty()) item { Text("No browsing history") }
                items(listing.groups, key = { "domain:${it.domain}" }) { group ->
                    var domainMenu by remember(group.domain) { mutableStateOf(false) }
                    ModuleListItem(
                        headlineContent = { Text(group.domain) },
                        supportingContent = { Text("${group.lastTitle} · ${group.visitCount} saved pages", maxLines = 2, overflow = TextOverflow.Ellipsis) },
                        trailingContent = {
                            Box {
                                HistoryOverflowIcon(stringResource(R.string.history_domain_actions, group.domain), !session.busy, domainMenu) { domainMenu = true }
                                DropdownMenu(expanded = domainMenu && !session.busy, onDismissRequest = { domainMenu = false }) {
                                    DropdownMenuItem(text = { Text("Open domain") }, onClick = {
                                        domainMenu = false; session.openDomain(group.domain)
                                    })
                                    DropdownMenuItem(text = { Text(stringResource(R.string.history_delete_domain), color = MaterialTheme.colorScheme.error) }, onClick = {
                                        domainMenu = false; deleteDomain = group.domain
                                    })
                                }
                            }
                        },
                        onLongClick = { domainMenu = true },
                        onClick = { session.openDomain(group.domain) }
                    )
                }
            } else {
                if (!listing.loading && listing.pages.isEmpty()) item { Text("No matching history") }
                sections.forEach { (section, entries) ->
                    if (section != null) item(key = "section:$section") {
                        ModuleButton(onClick = {
                            listing.collapsed = if (section in listing.collapsed) listing.collapsed - section else listing.collapsed + section
                        }) { Text(if (section in listing.collapsed) "▸ $section" else "▾ $section") }
                    }
                    if (section == null || section !in listing.collapsed) items(entries, key = { "page:${it.id}" }) { page ->
                        val actions = {
                            if (currentResults && !listing.loading && !session.busy) services.showLinkActions(page.url, page.title, anchor, listOf(
                                ModuleLinkAction(R.string.history_delete_entry) { deleteEntries = setOf(page.id) },
                                ModuleLinkAction(R.string.history_select_entry) { listing.selecting = true; listing.toggle(page.id) }
                            ))
                        }
                        ModuleListItem(
                            headlineContent = { Text(page.title.ifBlank { page.url }, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                            supportingContent = { Text(page.url, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            trailingContent = {
                                if (listing.selecting) Checkbox(page.id in listing.selected, { listing.toggle(page.id) }, enabled = !session.busy)
                                else HistoryOverflowIcon(stringResource(R.string.history_entry_actions, page.title.ifBlank { page.url }),
                                    enabled = currentResults && !listing.loading && !session.busy, onClick = actions)
                            },
                            selected = page.id in listing.selected,
                            onLongClick = actions,
                            onClick = { if (currentResults && !listing.loading && !session.busy) {
                                if (listing.selecting) listing.toggle(page.id) else services.openUrl(page.url)
                            } }
                        )
                    }
                }
            }
            item(key = "paging-footer") {
                Column {
                    val shown = if (grouped) listing.groups.size else listing.pages.size
                    Text("$shown of ${listing.total} ${if (grouped) "domains" else "saved pages"}", style = MaterialTheme.typography.labelMedium)
                    if (listing.more) ModuleButton(onClick = { listing.requestedBatches++; loadRequest++ }, enabled = !listing.loading) {
                        Text(if (listing.loading) "Loading…" else "Load more")
                    }
                }
            }
        }
        session.message?.let { message ->
            Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = MaterialTheme.shapes.medium) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Text(message, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    if (session.undoToken != null) ModuleButton(onClick = { session.undo() }, enabled = !session.busy) { Text("Undo") }
                    ModuleButton(onClick = session::dismissUndo, enabled = !session.busy) { Text("Dismiss") }
                }
            }
        }
    }
}

internal fun showHistoryOptions(anchor: View, session: HistorySession) {
    val options = session.history.options
    fun limitLabel(value: Int) = if (value == 0) "Unlimited (default)" else if (value == 50_000) "50,000 pages · heavy use" else "${java.text.NumberFormat.getIntegerInstance().format(value)} pages"
    showTrackerDialog(anchor, moduleAlertBuilder(anchor.context).setTitle("History options")
        .setItems(arrayOf("Saved page limit: ${limitLabel(options.retention)}", "Advanced",
            "Remember where I left off: ${if (options.rememberPosition) "On" else "Off"}")) { _, which ->
            if (which == 2) {
                showTrackerDialog(anchor, moduleAlertBuilder(anchor.context).setTitle("When reopening History")
                    .setSingleChoiceItems(arrayOf("Start at domain overview (default)", "Remember where I left off"),
                        if (options.rememberPosition) 1 else 0) { dialog, index ->
                        dialog.dismiss(); session.rememberPosition(index == 1)
                    }.setNegativeButton(android.R.string.cancel, null))
            } else if (which == 1) {
                showTrackerDialog(anchor, moduleAlertBuilder(anchor.context).setTitle("Advanced History settings")
                    .setItems(arrayOf("Load batch: ${options.batchSize} pages")) { _, _ ->
                val choices = HistoryOptions.BATCH_CHOICES
                showTrackerDialog(anchor, moduleAlertBuilder(anchor.context).setTitle("Pages per load")
                    .setSingleChoiceItems(choices.map { "$it pages" }.toTypedArray(), choices.indexOf(options.batchSize)) { dialog, index ->
                        dialog.dismiss(); session.configure(options.retention, choices[index])
                    }.setNegativeButton(android.R.string.cancel, null))
                    }.setNegativeButton(android.R.string.cancel, null))
            } else {
                val choices = HistoryOptions.RETENTION_CHOICES
                showTrackerDialog(anchor, moduleAlertBuilder(anchor.context).setTitle("Maximum saved pages")
                    .setSingleChoiceItems(choices.map(::limitLabel).toTypedArray(), choices.indexOf(options.retention)) { dialog, index ->
                        dialog.dismiss()
                        val limit = choices[index]
                        session.scope.launch {
                            val count = try { withContext(Dispatchers.IO) { session.history.count() } }
                            catch (error: kotlinx.coroutines.CancellationException) { throw error }
                            catch (_: Exception) { session.reportError(); return@launch }
                            if (limit > 0 && count > limit) {
                                showTrackerDialog(anchor, moduleAlertBuilder(anchor.context).setTitle("Apply history limit?")
                                    .setMessage("You have $count saved pages. Keep the newest $limit pages and permanently remove older entries? Future visits will maintain this limit. This cleanup cannot be undone; website data is kept.")
                                    .setNegativeButton(android.R.string.cancel, null)
                                    .setPositiveButton("Apply limit") { _, _ -> session.configure(limit, options.batchSize) })
                            } else session.configure(limit, options.batchSize)
                        }
                    }.setNegativeButton(android.R.string.cancel, null))
            }
        }.setNegativeButton("Close", null))
}
