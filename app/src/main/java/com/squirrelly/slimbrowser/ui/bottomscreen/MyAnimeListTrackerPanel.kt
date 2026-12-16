package com.squirrelly.slimbrowser.ui.bottomscreen

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.squirrelly.slimbrowser.R
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first

internal enum class TrackerTab(val label: Int) {
    WATCHING(R.string.tracker_home), RATED(R.string.tracker_rated), SEARCH(R.string.shortcut_search_tab), DISCOVER(R.string.tracker_discover)
}

private val listStatuses = listOf("watching", "completed", "on_hold", "dropped", "plan_to_watch")

internal data class EpisodeDraft(val baseline: Int, val input: TextFieldValue)

internal class TrackerSearchNavigation {
    var input by mutableStateOf(TextFieldValue())
    var airing by mutableStateOf<CatalogAiring?>(null)
    val position = LazyListState()
}

// Owned by the module so closing a presentation or switching modules can dispose the view.
internal class TrackerNavigationState {
    var settingsOpen by mutableStateOf(false)
    var tab by mutableStateOf(TrackerTab.WATCHING)
    var searchKind by mutableStateOf(CatalogKind.TITLE)
    private var searches = CatalogKind.entries.associateWith { TrackerSearchNavigation() }
    var query: TextFieldValue
        get() = searches.getValue(searchKind).input
        set(value) { searches.getValue(searchKind).input = value }
    var lookupAiring: CatalogAiring?
        get() = searches.getValue(searchKind).airing
        set(value) { searches.getValue(searchKind).airing = value }
    var genre by mutableStateOf<String?>(null)
    var catalogMode by mutableStateOf(false)
    var nowPlayingEpisode by mutableStateOf<Int?>(null)
    var catalogAiring by mutableStateOf<CatalogAiring?>(null)
    var catalogGenre by mutableStateOf<CatalogGenre?>(null)
    private data class CatalogOrigin(
        val anime: TrackedAnime, val tab: TrackerTab, val catalogMode: Boolean,
        val searchKind: CatalogKind, val input: TextFieldValue, val airing: CatalogAiring?,
        val lookup: CatalogState?, val scroll: LazyListState,
        val expandedInformation: Boolean, val expandedCast: Boolean
    )
    private var catalogOrigin by mutableStateOf<CatalogOrigin?>(null)
    val catalogOriginTitle: String? get() = catalogOrigin?.anime?.title

    val catalogOriginLookup: Pair<CatalogKind, CatalogState>?
        get() = catalogOrigin?.let { origin -> origin.lookup?.let { origin.searchKind to it } }

    fun rememberCatalogOrigin(lookup: CatalogState? = null) {
        val anime = selected ?: return
        catalogOrigin = CatalogOrigin(anime, tab, catalogMode, searchKind, query, lookupAiring,
            lookup, detailsPosition, expandedInformation, expandedCast)
    }

    fun returnToCatalogOrigin(): TrackedAnime? {
        val origin = catalogOrigin ?: return null
        catalogOrigin = null
        selected = origin.anime
        tab = origin.tab
        catalogMode = origin.catalogMode
        searchKind = origin.searchKind
        query = origin.input
        lookupAiring = origin.airing
        detailsPosition = origin.scroll
        expandedInformation = origin.expandedInformation
        expandedCast = origin.expandedCast
        return origin.anime
    }
    var selected by mutableStateOf<TrackedAnime?>(null)
        private set
    val drafts = mutableStateMapOf<Int, EpisodeDraft>()
    var expandedInformation by mutableStateOf(false)
    var expandedCast by mutableStateOf(false)
    private var listPositions = TrackerTab.entries.associateWith { LazyListState() }
    private val gridPositions = mutableMapOf<String,LazyListState>()
    fun gridPosition(columns:Int):LazyListState = gridPositions.getOrPut("$tab:$searchKind:$catalogMode:$columns"){LazyListState()}
    var detailsPosition = LazyListState()
        private set
    var catalogPosition = LazyListState()
        private set
    private var account: String? = null
    private data class DetailsOrigin(val anime: TrackedAnime, val scroll: LazyListState,
        val information: Boolean, val cast: Boolean, val episode: Int?)
    private val relatedOrigins = ArrayDeque<DetailsOrigin>()
    var restoredDetails by mutableStateOf<TrackedAnime?>(null)
        private set

    fun openRelated(source: TrackedAnime, target: TrackedAnime) {
        relatedOrigins.addLast(DetailsOrigin(source, detailsPosition, expandedInformation, expandedCast, nowPlayingEpisode))
        openDetails(target)
        // A detected episode belongs to the source show, not its sequel or prequel.
        nowPlayingEpisode = null
    }

    fun backFromDetails(): TrackedAnime? {
        val origin = relatedOrigins.removeLastOrNull()
        if (origin == null) { closeDetails(); return null }
        selected = origin.anime
        restoredDetails = origin.anime
        detailsPosition = origin.scroll
        expandedInformation = origin.information
        expandedCast = origin.cast
        nowPlayingEpisode = origin.episode
        return origin.anime
    }

    fun position(tab: TrackerTab): LazyListState =
        if (tab == TrackerTab.SEARCH) searches.getValue(searchKind).position else listPositions.getValue(tab)

    fun browseQuery(): CatalogQuery = catalogGenre?.let {
        CatalogQuery(CatalogKind.GENRE, it.name, it.id, catalogAiring)
    } ?: CatalogQuery(CatalogKind.TITLE, "", airing = catalogAiring)

    fun selectTab(choice: TrackerTab) {
        settingsOpen = false
        tab = choice
        closeDetails()
    }

    fun openDetails(anime: TrackedAnime) {
        restoredDetails = null
        expandedInformation = false
        expandedCast = false
        detailsPosition = LazyListState()
        selected = anime
    }

    fun closeDetails() {
        restoredDetails = null
        relatedOrigins.clear()
        selected = null
        expandedInformation = false
        expandedCast = false
    }

    fun bindAccount(name: String?) {
        if (account != null && account != name) {
            settingsOpen = false
            tab = TrackerTab.WATCHING
            searches = CatalogKind.entries.associateWith { TrackerSearchNavigation() }
            searchKind = CatalogKind.TITLE
            genre = null
            nowPlayingEpisode = null
            catalogMode = false
            catalogAiring = null
            catalogGenre = null
            catalogOrigin = null
            closeDetails()
            drafts.clear()
            gridPositions.clear()
            listPositions = TrackerTab.entries.associateWith { LazyListState() }
            detailsPosition = LazyListState()
            catalogPosition = LazyListState()
        }
        account = name
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
internal fun MyAnimeListTrackerPanel(
    navigation: TrackerNavigationState,
    inspectNowPlaying: ((NowPlayingPage?) -> Unit) -> Unit = { it(null) },
    openMal: (String) -> Unit
) {
    val context = LocalContext.current
    val state by MyAnimeListTracker.result.collectAsState()
    val preferences = remember(context) {
        context.applicationContext.getSharedPreferences("myanimelist_tracker", Context.MODE_PRIVATE)
    }
    var full by remember { mutableStateOf(preferences.getBoolean("full_view", false)) }
    val display=remember(context.applicationContext){TrackerGridPreferences(context.applicationContext)}
    var tab by navigation::tab
    var query by navigation::query
    var catalogMode by navigation::catalogMode
    var poster by remember { mutableStateOf<TrackedAnime?>(null) }
    var visits by remember { mutableStateOf(0) }
    val owner=androidx.compose.ui.platform.LocalLifecycleOwner.current
    val host=LocalView.current
    DisposableEffect(owner,host) {
        val observer=androidx.lifecycle.LifecycleEventObserver { _,event ->
            if(event==androidx.lifecycle.Lifecycle.Event.ON_START && host.isShown)visits++
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    val account = state.account
    var showNowPlaying by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { MyAnimeListTracker.restore(context) }
    LaunchedEffect(account) {
        navigation.bindAccount(account)

    }
    LaunchedEffect(tab, catalogMode, account, state.busy, navigation.settingsOpen) {
        if (tab == TrackerTab.DISCOVER && !navigation.settingsOpen && account != null &&
            !state.busy && state.error == null) {
            if (catalogMode && state.catalogBrowse.entries == null && state.catalogBrowse.failure == null) {
                MyAnimeListTracker.searchCatalog(navigation.browseQuery(), scope = CatalogScope.BROWSE)
            } else if (!catalogMode && state.season == null) {
                MyAnimeListTracker.discover(AnimeSeason.current())
            }
        }
    }
    state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (account == null) {
        Text(stringResource(R.string.shortcut_tracker_title), style = MaterialTheme.typography.titleMedium)
        if (state.signingIn) Text(stringResource(R.string.shortcut_tracker_sign_in))
        ModuleButton(enabled = !state.busy, onClick = { MyAnimeListTracker.start(context) }) {
            Text(stringResource(R.string.shortcut_tracker_connect))
        }
        return
    }
    poster?.let {
        TrackerPosterViewer(it) { poster = null }
        return
    }

    if (showNowPlaying) {
        NowPlayingDialog(inspectNowPlaying, onDismiss = { showNowPlaying = false }) { suggestion ->
            showNowPlaying = false
            navigation.closeDetails()
            navigation.settingsOpen = false
            navigation.nowPlayingEpisode = suggestion.episode
            tab = TrackerTab.SEARCH
            navigation.searchKind = CatalogKind.TITLE
            query = TextFieldValue(suggestion.title, TextRange(suggestion.title.length))
            MyAnimeListTracker.search(suggestion.title)
        }
    }

    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        TrackerSidebar(navigation, !state.busy, showNowPlaying, onNowPlaying = { showNowPlaying = true })
        Divider(Modifier.fillMaxHeight().width(1.dp), color = MaterialTheme.colorScheme.outlineVariant)
        BoxWithConstraints(Modifier.weight(1f).fillMaxHeight()) {
        val availableWidth=maxWidth.value
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (navigation.settingsOpen) {
                TrackerSettings(account, full, state.busy, onFullChange = {
                    full = it
                    preferences.edit().putBoolean("full_view", it).apply()
                }, disconnect = MyAnimeListTracker::disconnect, cacheEnabled = state.cacheEnabled,
                    onCacheChange = MyAnimeListTracker::setListCacheEnabled, display=display)
            } else {
                TrackerBody(navigation, state, full, visits, display, availableWidth, viewPoster = { poster = it }, openMal = openMal)
            }
        }
    }
}

}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun TrackerBody(
    navigation: TrackerNavigationState,
    state: MyAnimeListTracker.State,
    full: Boolean,
    visits: Int,
    display: TrackerGridPreferences,
    availableWidth: Float,
    viewPoster: (TrackedAnime) -> Unit,
    openMal: (String) -> Unit
) {
    var tab by navigation::tab
    var query by navigation::query
    var genre by navigation::genre
    var catalogMode by navigation::catalogMode
    val drafts = navigation.drafts
    val uiScope = rememberCoroutineScope()
    val openDetails = navigation.selected
    fun openCatalog(query: CatalogQuery) {
        navigation.rememberCatalogOrigin(state.lookups[navigation.searchKind])
        navigation.searchKind = query.kind
        navigation.query = if (query.kind in listOf(CatalogKind.STUDIO, CatalogKind.VOICE_ACTOR)) {
            TextFieldValue(query.label, TextRange(query.label.length))
        } else TextFieldValue()
        tab = TrackerTab.SEARCH
        navigation.closeDetails()
        uiScope.launch { navigation.position(TrackerTab.SEARCH).scrollToItem(0) }
        MyAnimeListTracker.searchCatalog(query.copy(airing = navigation.lookupAiring))
    }
    if (openDetails != null) {
        val details = state.details?.takeIf { it.id == openDetails.id }
            ?: navigation.restoredDetails?.takeIf { it.id == openDetails.id }
        val anime = details ?: openDetails
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically) {
            ModuleButton(enabled = !state.busy, onClick = {
                navigation.backFromDetails()?.let { MyAnimeListTracker.details(it.id) }
            }) { Text(stringResource(R.string.tracker_back)) }
            if (details?.status != null) TrackerDetailsOverflow(details, state.busy)
        }
        LaunchedEffect(details?.id, details?.status) {
            if (details != null && details.status == null) drafts.remove(details.id)
        }
        key(anime.id) {
            ModuleScrollableList(Modifier.fillMaxSize(), navigation.detailsPosition) {
                navigation.nowPlayingEpisode?.let { episode ->
                    item(key = "episode_hint") { TrackerEpisodeHint(episode) }
                }
                item {
                    TrackerEntry(anime, full, state.busy || details == null, drafts[anime.id], { drafts[anime.id] = it },
                        openMal = openMal, viewPoster = { viewPoster(anime) }, detectedEpisode = navigation.nowPlayingEpisode)
                }
                if (details != null) item {
                    Column(Modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (details.status != null) {
                            TrackerStatusEditor(details, state.busy)
                            TrackerRatingAction(details,state.busy)
                        }
                        if (details.airing.isNotBlank()) Text(animeStatusLabel(details.airing))
                        TrackerShowInformation(details, navigation.expandedInformation, { navigation.expandedInformation = it },
                            onCatalog = ::openCatalog, enabled = !state.busy)
                        ModuleButton(enabled = !state.busy, active = navigation.expandedCast, onClick = {
                            navigation.expandedCast = !navigation.expandedCast
                            if (navigation.expandedCast && state.castFor != details.id) MyAnimeListTracker.loadCast(details.id)
                        }) {
                            Text(stringResource(if (navigation.expandedCast) R.string.tracker_hide_cast else R.string.tracker_cast))
                        }
                    }
                } else if (!state.busy) item {
                    ModuleButton(onClick = { MyAnimeListTracker.details(anime.id) }) {
                        Text(stringResource(R.string.tracker_retry_details))
                    }
                }
                if (details != null && navigation.expandedCast) {
                    if (state.busy && (state.castFor != details.id || state.cast.isEmpty())) item(key = "cast_loading") {
                        Row(Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                            Text(stringResource(R.string.tracker_cast_loading))
                        }
                    } else if (state.castFor == details.id) {
                        val error = state.castFailure
                        when {
                            error != null -> item {
                                CatalogFallback(error, !state.busy, { MyAnimeListTracker.loadCast(details.id) }) {
                                    openMal("https://myanimelist.net/anime/${details.id}/_/characters")
                                }
                            }
                            state.cast.isEmpty() && !state.busy -> item { Text(stringResource(R.string.tracker_no_cast)) }
                            else -> items(state.cast, key = { "cast_${it.character.id}" }) { member ->
                                TrackerCastRow(member, full, !state.busy, ::openCatalog)
                            }
                        }
                    } else if (!state.busy) item {
                        ModuleButton(onClick = { MyAnimeListTracker.loadCast(details.id) }) {
                            Text(stringResource(R.string.tracker_retry_cast))
                        }
                    }
                }
                if (details != null && details.related.isNotEmpty()) {
                    item { Text(stringResource(R.string.tracker_related), style = MaterialTheme.typography.titleMedium) }
                    items(details.related, key = { "related_${it.anime.id}" }) { related ->
                        TrackerRelatedRow(related, full, !state.busy, onClick = {
                            navigation.openRelated(details, related.anime)
                            MyAnimeListTracker.details(related.anime.id)
                        })
                    }
                }
            }
        }
        return
    }

    val season = state.season ?: AnimeSeason.current()
    val catalogVisible = tab == TrackerTab.DISCOVER && catalogMode
    val scope = if (catalogVisible) CatalogScope.BROWSE else CatalogScope.SEARCH
    val source = state.catalog(scope, navigation.searchKind)
    LaunchedEffect(state.catalogBrowse.query) {
        state.catalogBrowse.query?.let { saved ->
            navigation.catalogAiring = saved.airing
            navigation.catalogGenre = if (saved.kind == CatalogKind.GENRE) CatalogGenre(saved.id, saved.label) else null
        }
    }
    LaunchedEffect(navigation.searchKind, state.lookups[navigation.searchKind]?.query) {
        state.lookups[navigation.searchKind]?.query?.let { navigation.lookupAiring = it.airing }
    }
    val publicResults = catalogVisible || tab == TrackerTab.SEARCH && navigation.searchKind != CatalogKind.TITLE
    val columns=trackerGridColumns(availableWidth,display.columns)
    val scroll = if(display.grid)navigation.gridPosition(columns) else if (catalogVisible) navigation.catalogPosition else navigation.position(tab)
    var filtersOpen by remember(tab, catalogMode, navigation.searchKind) { mutableStateOf(false) }
    val entries = when (tab) {
        TrackerTab.WATCHING -> state.listEntries
        TrackerTab.RATED -> state.ratedEntries
        TrackerTab.SEARCH -> if (publicResults) source.entries.orEmpty() else state.searchResults.orEmpty()
        TrackerTab.DISCOVER -> if (catalogVisible) source.entries.orEmpty()
            else state.seasonal.filter { genre == null || genre in it.genres }
    }

    val gridRows=if(display.grid)entries.chunked(columns)else emptyList()
    val visibleRows:Map<Any,List<Int>> = gridRows.associate{TrackerGridRowKey(it.first().id) to it.map{anime->anime.id}}
    val officialKey = when {
        tab == TrackerTab.WATCHING -> "home:${state.listStatus}"
        tab == TrackerTab.RATED -> "rated"
        tab == TrackerTab.SEARCH && !publicResults -> state.searchQuery?.let { "search:$it" }
        tab == TrackerTab.DISCOVER && !catalogMode -> state.season?.let { "season:${it.year}:${it.season.name}" }
        else -> null
    }
    val refreshHost=LocalView.current
    val refreshLifecycle=androidx.compose.ui.platform.LocalLifecycleOwner.current.lifecycle
    val requestTab=tab
    val requestKind=navigation.searchKind
    val requestCatalog=catalogMode
    fun deferUpdates():Boolean {
        val visible=refreshHost.isShown && refreshLifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED) &&
            navigation.selected==null && !navigation.settingsOpen && navigation.tab==requestTab &&
            navigation.searchKind==requestKind && navigation.catalogMode==requestCatalog
        val dirty=navigation.drafts.any { (_,draft)->draft.input.text.toIntOrNull()!=draft.baseline }
        val latest=MyAnimeListTracker.result.value
        val pending=latest.pendingLists[officialKey]?:return !visible || dirty
        val rows=when {tab==TrackerTab.RATED->latest.ratedEntries;tab==TrackerTab.WATCHING->latest.listEntries;tab==TrackerTab.SEARCH->latest.searchResults.orEmpty();else->latest.seasonal}
        return trackerShouldDeferListUpdate(rows,pending,scroll.firstVisibleItemIndex>0 || scroll.firstVisibleItemScrollOffset>0,dirty,visible)
    }
    LaunchedEffect(tab, catalogMode, state.account, state.listStatus, navigation.searchKind, visits) {
        MyAnimeListTracker.result.first { !it.busy }
        when {
            tab == TrackerTab.WATCHING -> MyAnimeListTracker.visitHome(::deferUpdates)
            tab == TrackerTab.RATED -> MyAnimeListTracker.visitRated(::deferUpdates)
            tab == TrackerTab.SEARCH && !publicResults -> state.searchQuery?.let { MyAnimeListTracker.revisitSearch(it,::deferUpdates) }
            tab == TrackerTab.DISCOVER && !catalogMode -> state.season?.let { MyAnimeListTracker.revisitSeason(it,::deferUpdates) }
        }
    }
    val nextCursor = when {
        publicResults -> source.nextPage?.toString()
        tab == TrackerTab.WATCHING -> state.nextOffset?.toString()
        tab == TrackerTab.RATED -> state.ratedNextOffset?.toString()
        tab == TrackerTab.SEARCH -> state.searchNextOffset?.toString()
        else -> null
    }
    val pageSource = "${state.account}:" + when {
        publicResults -> "$scope:${source.query}:${source.revision}"
        tab == TrackerTab.WATCHING -> "list:${state.listStatus}:${state.listRevision}"
        tab == TrackerTab.RATED -> "rated:${state.ratedRevision}"
        else -> "search:${state.searchQuery}:${state.searchRevision}"
    }
    val pageFailure = state.error != null || publicResults && source.failure != null || state.pendingLists[officialKey] != null
    fun loadNextPage() {
        when {
            publicResults -> MyAnimeListTracker.loadMoreCatalog(scope, navigation.searchKind)
            tab == TrackerTab.WATCHING -> MyAnimeListTracker.loadMore()
            tab == TrackerTab.RATED -> MyAnimeListTracker.loadMoreRated()
            tab == TrackerTab.SEARCH -> MyAnimeListTracker.loadMoreSearch()
            else -> Unit
        }
    }
    val latestPageIds = when {
        publicResults -> source.pageIds
        tab == TrackerTab.WATCHING -> state.listPageIds
        tab == TrackerTab.RATED -> state.ratedPageIds
        else -> state.searchPageIds
    }
    TrackerAutoPagination(scroll, nextCursor?.let { TrackerPageRequest(pageSource, it, trackerPrefetchIds(latestPageIds)) },
        state.busy, pageFailure, ::loadNextPage, visibleRows)
    val layoutAction: @Composable () -> Unit = {TrackerLayoutMenu(display.grid,display::chooseGrid)}

    fun reloadBrowse() {
        uiScope.launch { scroll.scrollToItem(0) }
        MyAnimeListTracker.searchCatalog(navigation.browseQuery(), scope = CatalogScope.BROWSE)
    }

    LaunchedEffect(filtersOpen, catalogVisible, state.busy, state.catalogGenres, state.catalogGenreFailure) {
        if (filtersOpen && catalogVisible && !state.busy &&
            state.catalogGenres == null && state.catalogGenreFailure == null) {
            MyAnimeListTracker.loadCatalogGenres()
        }
    }

    if (tab == TrackerTab.SEARCH) {
        val searchKinds = listOf(CatalogKind.TITLE, CatalogKind.STUDIO, CatalogKind.VOICE_ACTOR)
        val inputKind = navigation.searchKind.takeIf { it in searchKinds } ?: CatalogKind.TITLE
        key(inputKind) {
            TrackerSearch(query, state.busy, {
                if (navigation.searchKind !in searchKinds) navigation.searchKind = CatalogKind.TITLE
                query = it
                navigation.nowPlayingEpisode = null
            }, label = catalogKindLabel(inputKind), trailing = layoutAction, leading = {
                TrackerMenu(catalogKindLabel(inputKind), enabled = !state.busy) { close ->
                    searchKinds.forEach { kind ->
                        DropdownMenuItem(text = { Text(catalogKindLabel(kind)) }, onClick = {
                            navigation.searchKind = kind
                            close()
                        })
                    }
                }
            }) { text ->
                uiScope.launch { scroll.scrollToItem(0) }
                when (inputKind) {
                    CatalogKind.STUDIO, CatalogKind.VOICE_ACTOR ->
                        MyAnimeListTracker.findCatalogNames(inputKind, text.trim().take(120))
                    else -> {
                        navigation.searchKind = CatalogKind.TITLE
                        query = TextFieldValue(text, TextRange(text.length))
                        MyAnimeListTracker.search(text,force=true)
                    }
                }
            }
        }
    } else if (tab == TrackerTab.DISCOVER) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            FilterChip(selected = !catalogMode, onClick = { catalogMode = false },
                label = { Text(stringResource(R.string.tracker_seasonal)) }, modifier = Modifier.weight(1f))
            FilterChip(selected = catalogMode, onClick = { catalogMode = true },
                label = { Text(stringResource(R.string.tracker_catalog)) }, modifier = Modifier.weight(1f))
            ModuleButton(active = filtersOpen, onClick = { filtersOpen = !filtersOpen }) {
                Text(stringResource(R.string.tracker_filters))
            }
            layoutAction()
        }
    }

    if(tab == TrackerTab.RATED) Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
        Text(stringResource(R.string.tracker_rated_order),Modifier.weight(1f),style=MaterialTheme.typography.labelLarge)
        ModuleIconButton(stringResource(R.string.tracker_refresh_list),enabled=!state.busy,onClick={uiScope.launch{scroll.scrollToItem(0)};MyAnimeListTracker.refreshRated()}) {
            Icon(painterResource(R.drawable.ic_tracker_refresh),null,Modifier.size(24.dp))
        }
        ModuleIconButton(stringResource(R.string.tracker_list_back_top),enabled=scroll.firstVisibleItemIndex>0||scroll.firstVisibleItemScrollOffset>0,onClick={uiScope.launch{scroll.animateScrollToItem(0)}}) {
            Icon(painterResource(R.drawable.ic_tracker_top),null,Modifier.size(24.dp))
        }
        layoutAction()
    }
    if(tab == TrackerTab.WATCHING) {
        TrackerHomeControls(state.listStatus,state.busy,
            scroll.firstVisibleItemIndex > 0 || scroll.firstVisibleItemScrollOffset > 0,
            select = { status -> if(status!=state.listStatus) { uiScope.launch { scroll.scrollToItem(0) };MyAnimeListTracker.selectList(status) } },
            refresh = { uiScope.launch { scroll.scrollToItem(0) };MyAnimeListTracker.refreshList() },
            top = { uiScope.launch { scroll.animateScrollToItem(0) } },
            updatesAvailable = state.pendingLists[officialKey]!=null,
            applyUpdates = { officialKey?.let(MyAnimeListTracker::applyPending);uiScope.launch { scroll.scrollToItem(0) } }, layoutAction=layoutAction)
    }
    officialKey?.let { key ->
        if(state.pendingLists[key]!=null && tab!=TrackerTab.WATCHING) ModuleButton(active=true,enabled=!state.busy,onClick={
            MyAnimeListTracker.applyPending(key);uiScope.launch { scroll.scrollToItem(0) }
        }) { Text(stringResource(R.string.tracker_list_update_available)) }
        else if(state.pendingLists[key]==null && key in state.savedLists) {
            val checked=state.cacheTimes[key]?:0L
            Text(if(checked>0)stringResource(R.string.tracker_list_saved_at,
                android.text.format.DateUtils.getRelativeTimeSpanString(checked,System.currentTimeMillis(),android.text.format.DateUtils.MINUTE_IN_MILLIS).toString())
                else stringResource(R.string.tracker_list_saved),style=MaterialTheme.typography.labelSmall,
                color=MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    val hasListControls = tab==TrackerTab.SEARCH && (navigation.catalogOriginTitle!=null || publicResults && source.query!=null) ||
        tab==TrackerTab.DISCOVER && (!catalogMode || filtersOpen || navigation.catalogGenre!=null || navigation.catalogAiring!=null)
    ModuleScrollableList(Modifier.fillMaxSize(), scroll) {
        if(hasListControls) item(key = "controls") {
            when (tab) {
                TrackerTab.WATCHING, TrackerTab.RATED -> Unit
                TrackerTab.SEARCH -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    navigation.catalogOriginTitle?.let { title ->
                        ModuleButton(enabled = !state.busy, onClick = {
                            val originalLookup = navigation.catalogOriginLookup
                            navigation.returnToCatalogOrigin()?.let { anime ->
                                originalLookup?.let { MyAnimeListTracker.restoreLookup(it.first, it.second) }
                                if (state.details?.id != anime.id) MyAnimeListTracker.details(anime.id)
                            }
                        }) { Text(stringResource(R.string.tracker_back_to_show, title)) }
                    }
                    if (publicResults && source.query != null) {
                        Text(stringResource(R.string.tracker_catalog_query_label,
                            catalogKindLabel(source.query.kind), source.query.label),
                            style = MaterialTheme.typography.titleSmall)
                        ModuleButton(active = filtersOpen, enabled = !state.busy,
                            onClick = { filtersOpen = !filtersOpen }) { Text(stringResource(R.string.tracker_filters)) }
                        if (filtersOpen) CatalogAiringMenu(navigation.lookupAiring, !state.busy) { airing ->
                            navigation.lookupAiring = airing
                            uiScope.launch { scroll.scrollToItem(0) }
                            MyAnimeListTracker.searchCatalog(source.query.copy(airing = airing))
                        }
                        navigation.lookupAiring?.let {
                            TrackerFilterChip(catalogAiringLabel(it), !state.busy) {
                                navigation.lookupAiring = null
                                MyAnimeListTracker.searchCatalog(source.query.copy(airing = null))
                            }
                        }
                    }
                }
                TrackerTab.DISCOVER -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (!catalogMode) {
                        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                        Text(season.label(),Modifier.weight(1f),style=MaterialTheme.typography.titleSmall)
                        ModuleIconButton(stringResource(R.string.tracker_refresh_list),enabled=!state.busy,
                            onClick={MyAnimeListTracker.discover(season,force=true)}) {
                            Icon(painterResource(R.drawable.ic_tracker_refresh),null,Modifier.size(24.dp))
                        }
                        }
                    }
                    if (filtersOpen) {
                        if (catalogMode) {
                            TrackerMenu(navigation.catalogGenre?.name ?: stringResource(R.string.tracker_all_genres),
                                enabled = !state.busy && state.catalogGenres != null) { close ->
                                DropdownMenuItem(text = { Text(stringResource(R.string.tracker_all_genres)) },
                                    onClick = { close(); navigation.catalogGenre = null; reloadBrowse() })
                                state.catalogGenres.orEmpty().forEach { option ->
                                    DropdownMenuItem(text = { Text(option.name) }, onClick = {
                                        close()
                                        navigation.catalogGenre = option
                                        reloadBrowse()
                                    })
                                }
                            }
                            CatalogAiringMenu(navigation.catalogAiring, !state.busy) {
                                navigation.catalogAiring = it
                                reloadBrowse()
                            }
                            state.catalogGenreFailure?.let { error ->
                                Text(error, color = MaterialTheme.colorScheme.error)
                                ModuleButton(enabled = !state.busy, onClick = MyAnimeListTracker::loadCatalogGenres) {
                                    Text(stringResource(R.string.tracker_catalog_retry))
                                }
                            }
                        } else DiscoverFilters(season, state.seasonal, genre, state.busy,
                            onSeason = {
                                genre = null
                                uiScope.launch { scroll.scrollToItem(0) }
                                MyAnimeListTracker.discover(it)
                            }, onGenre = {
                                genre = it
                                uiScope.launch { scroll.scrollToItem(0) }
                            })
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (catalogMode) {
                            navigation.catalogGenre?.let {
                                TrackerFilterChip(it.name, !state.busy) {
                                    navigation.catalogGenre = null
                                    reloadBrowse()
                                }
                            }
                            navigation.catalogAiring?.let {
                                TrackerFilterChip(catalogAiringLabel(it), !state.busy) {
                                    navigation.catalogAiring = null
                                    reloadBrowse()
                                }
                            }
                        } else genre?.let {
                            TrackerFilterChip(it, !state.busy) {
                                genre = null
                                uiScope.launch { scroll.scrollToItem(0) }
                            }
                        }
                    }
                }
            }
        }
        navigation.nowPlayingEpisode?.takeIf { tab == TrackerTab.SEARCH }?.let { episode ->
            item(key = "episode_hint") { TrackerEpisodeHint(episode) }
        }
        if (publicResults && source.failure != null) item(key = "catalog_fallback") {
            CatalogFallback(source.failure, !state.busy, {
                val name = source.nameLookup
                if (name != null) MyAnimeListTracker.findCatalogNames(name.first, name.second)
                else source.query?.let { MyAnimeListTracker.searchCatalog(it, source.nextPage ?: 1, scope) }
            }) {
                openMal(source.nameLookup?.let { catalogNameMalUrl(it.first, it.second) }
                    ?: source.query?.malUrl() ?: "https://myanimelist.net/anime.php")
            }
        }
        if (publicResults && source.nameLookup != null) {
            if (source.names.isEmpty() && source.failure == null && !state.busy) item(key = "names_empty") {
                Text(stringResource(R.string.shortcut_tracker_no_matches))
            }
            items(source.names, key = { "name_${it.id}" }) { match ->
                ModuleButton(enabled = !state.busy, onClick = {
                    uiScope.launch { scroll.scrollToItem(0) }
                    MyAnimeListTracker.searchCatalog(match.copy(airing = navigation.lookupAiring))
                }) { Text(match.label) }
            }
        } else if (entries.isEmpty() && !state.busy &&
            (if (publicResults) source.entries != null && source.failure == null
             else if (tab == TrackerTab.RATED) state.loadedRated
             else if (tab == TrackerTab.WATCHING) state.loadedList
             else if (tab == TrackerTab.SEARCH) state.searchResults != null else state.season != null)) {
            item(key = "empty") {
                Text(stringResource(if (tab == TrackerTab.RATED) R.string.tracker_rated_empty
                    else if (tab == TrackerTab.WATCHING) R.string.tracker_empty_list
                    else R.string.shortcut_tracker_no_matches))
                if (publicResults && source.query != null) ModuleButton(onClick = { openMal(source.query.malUrl()) }) {
                    Text(stringResource(R.string.tracker_open_mal))
                }
            }
        }
        if(display.grid) items(gridRows,key={TrackerGridRowKey(it.first().id)}) { row ->
            Row(Modifier.fillMaxWidth().padding(bottom=8.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                row.forEach { anime ->
                    TrackerGridTile(anime,state.busy,publicResults,state.progress[anime.id],Modifier.weight(1f),openMal=openMal,
                        openDetails={navigation.openDetails(anime);MyAnimeListTracker.details(anime.id)})
                }
                repeat(columns-row.size){Spacer(Modifier.weight(1f))}
            }
        } else {
        items(entries, key = { it.id }) { anime ->
            TrackerEntry(anime, full, state.busy, drafts[anime.id], { drafts[anime.id] = it },
                openMal = openMal, viewPoster = { viewPoster(anime) }, catalogOnly = publicResults,
                catalogProgress = state.progress[anime.id],
                detectedEpisode = navigation.nowPlayingEpisode?.takeIf { tab == TrackerTab.SEARCH && navigation.searchKind == CatalogKind.TITLE }) {
                navigation.openDetails(anime)
                MyAnimeListTracker.details(anime.id)
            }
        }
        }
        if (nextCursor != null && state.error != null && state.pendingLists[officialKey]==null && !(publicResults && source.failure != null)) item(key = "page_retry") {
            ModuleButton(enabled = !state.busy, onClick = ::loadNextPage) {
                Text(stringResource(R.string.tracker_catalog_retry))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun CatalogFallback(error: String, enabled: Boolean, retry: () -> Unit, openMal: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(error, color = MaterialTheme.colorScheme.error)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ModuleButton(enabled = enabled, onClick = retry) { Text(stringResource(R.string.tracker_catalog_retry)) }
            ModuleButton(onClick = openMal) { Text(stringResource(R.string.tracker_open_mal)) }
        }
    }
}

@Composable
internal fun TrackerDetailsOverflow(anime: TrackedAnime, busy: Boolean,
                                    remove: () -> Unit = { MyAnimeListTracker.remove(anime) }) {
    val anchor = LocalView.current
    var expanded by remember(anime.id) { mutableStateOf(false) }
    if (anime.status == null) return
    Box {
        IconButton(enabled = !busy, onClick = { expanded = true }) {
            Icon(painterResource(R.drawable.ic_more_vert), stringResource(R.string.tracker_details_actions))
        }
        DropdownMenu(expanded = expanded && !busy, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(text = { Text(stringResource(R.string.tracker_remove), color = MaterialTheme.colorScheme.error) },
                onClick = { expanded = false; showTrackerRemove(anchor, anime, remove) })
        }
    }
}

internal fun showTrackerRemove(anchor: android.view.View, anime: TrackedAnime, remove: () -> Unit) {
    showTrackerDialog(anchor, moduleAlertBuilder(anchor.context)
        .setTitle(anchor.context.getString(R.string.tracker_remove_confirm_title, anime.title))
        .setMessage(R.string.tracker_remove_confirm_message)
        .setNegativeButton(android.R.string.cancel, null)
        .setPositiveButton(R.string.tracker_remove) { _, _ -> remove() })
        ?.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE)?.setTextColor(android.graphics.Color.rgb(255, 180, 171))
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun TrackerStatusEditor(anime: TrackedAnime, busy: Boolean) {
    val current = anime.status ?: return
    var draft by remember(anime.id, current) { mutableStateOf(current) }
    Text(stringResource(R.string.tracker_list_status), style = MaterialTheme.typography.titleSmall)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TrackerMenu(animeStatusLabel(draft), enabled = !busy) { close ->
            listStatuses.forEach { status ->
                DropdownMenuItem(text = { Text(animeStatusLabel(status)) }, onClick = { draft = status; close() })
            }
        }
        if (draft != current) {
            ModuleButton(enabled = !busy, onClick = { MyAnimeListTracker.save(anime, null, draft) }) {
                Text(stringResource(R.string.tracker_save_status))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun TrackerSearch(query: TextFieldValue, busy: Boolean, setQuery: (TextFieldValue) -> Unit,
                          label: String = stringResource(R.string.shortcut_tracker_title_query),
                          leading: (@Composable () -> Unit)? = null, trailing: (@Composable () -> Unit)? = null, submit: (String) -> Unit) {
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    var emptyClipboard by remember { mutableStateOf(false) }
    fun search(text: String) {
        if (busy || text.isBlank()) return
        focus.clearFocus()
        submit(text)
    }
    fun paste(searchNow: Boolean) {
        val clip = context.getSystemService(ClipboardManager::class.java)?.primaryClip
        val text = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString()?.trim()
        emptyClipboard = text.isNullOrEmpty()
        if (!text.isNullOrEmpty()) {
            setQuery(TextFieldValue(text, TextRange(text.length)))
            if (searchNow) search(text)
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (leading == null) Text(label, style = MaterialTheme.typography.labelMedium)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            leading?.invoke()
            TrackerTextField(query, { setQuery(it); emptyClipboard = false }, label,
                modifier = Modifier.weight(1f), onSubmit = ::search)
        }
        if (emptyClipboard) Text(stringResource(R.string.shortcut_clipboard_empty))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ModuleButton(enabled = !busy && query.text.isNotBlank(), onClick = { search(query.text) }) {
                Text(stringResource(R.string.shortcut_search_tab))
            }
            ModuleButton(enabled = !busy, onClick = { paste(false) }) { Text(stringResource(R.string.shortcut_paste)) }
            ModuleButton(enabled = !busy, onClick = { paste(true) }) {
                Text(stringResource(R.string.shortcut_paste_and_search))
            }
            trailing?.invoke()
        }
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun DiscoverFilters(season: AnimeSeason, entries: List<TrackedAnime>, genre: String?, busy: Boolean,
                            onSeason: (AnimeSeason) -> Unit, onGenre: (String?) -> Unit) {
    val seasons = remember(season) { generateSequence(AnimeSeason.current(), AnimeSeason::previous).take(12).toList() }
    val genres = remember(entries) { entries.flatMap { it.genres }.distinct().sorted() }
    val allGenres = stringResource(R.string.tracker_all_genres)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TrackerMenu(season.label(), enabled = !busy) { close ->
            seasons.forEach { option ->
                DropdownMenuItem(text = { Text(option.label()) }, onClick = { close(); onSeason(option) })
            }
        }
        TrackerMenu(genre ?: allGenres, enabled = !busy && genres.isNotEmpty()) { close ->
            DropdownMenuItem(text = { Text(allGenres) }, onClick = { close(); onGenre(null) })
            genres.forEach { option ->
                DropdownMenuItem(text = { Text(option) }, onClick = { close(); onGenre(option) })
            }
        }
    }
}

@Composable
private fun AnimeSeason.label(): String = stringResource(when (season) {
    Season.WINTER -> R.string.tracker_winter
    Season.SPRING -> R.string.tracker_spring
    Season.SUMMER -> R.string.tracker_summer
    Season.FALL -> R.string.tracker_fall
}, year)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TrackerHomeControls(status:String,busy:Boolean,scrolled:Boolean,
    select:(String)->Unit,refresh:()->Unit,top:()->Unit,
    updatesAvailable:Boolean=false,applyUpdates:()->Unit={},layoutAction:(@Composable ()->Unit)?=null) {
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(4.dp),verticalAlignment=Alignment.Top) {
        FlowRow(Modifier.weight(1f),horizontalArrangement=Arrangement.spacedBy(4.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
            TrackerMenu(animeStatusLabel(status)+" ▾",enabled=!busy) { close ->
                listStatuses.forEach { choice -> DropdownMenuItem(text={Text(animeStatusLabel(choice))},onClick={close();select(choice)}) }
            }
            if(updatesAvailable)ModuleButton(active=true,enabled=!busy,onClick=applyUpdates) {
                Text(stringResource(R.string.tracker_updates_available))
            }
        }
        Row(horizontalArrangement=Arrangement.spacedBy(4.dp)) {
        ModuleIconButton(stringResource(R.string.tracker_refresh_list),enabled=!busy,onClick=refresh) {
            Icon(painterResource(R.drawable.ic_tracker_refresh),null,Modifier.size(24.dp))
        }
        ModuleIconButton(stringResource(R.string.tracker_list_back_top),enabled=scrolled,onClick=top) {
            Icon(painterResource(R.drawable.ic_tracker_top),null,Modifier.size(24.dp))
        }
        layoutAction?.invoke()
        }
    }
}

@Composable
private fun TrackerMenu(label: String, enabled: Boolean = true,
                        content: @Composable ColumnScope.(close: () -> Unit) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        ModuleButton(enabled = enabled, onClick = { expanded = true }) { Text(label) }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            content { expanded = false }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
internal fun TrackerEntry(anime: TrackedAnime, full: Boolean, busy: Boolean, draft: EpisodeDraft?,
                         setDraft: (EpisodeDraft) -> Unit, openMal: (String) -> Unit,
                         viewPoster: () -> Unit, catalogOnly: Boolean = false, catalogProgress: MyAnimeListProgress? = null,
                         detectedEpisode: Int? = null,
                         openDetails: (() -> Unit)? = null) {
    val anchor = LocalView.current
    val createSearchShortcut = LocalTrackerCreateSearchShortcut.current
    val episodeExpanded = remember(anime.id, anime.watched) { mutableStateOf(false) }
    val body: @Composable () -> Unit = {
        Column(Modifier.fillMaxWidth().padding(vertical = if (openDetails != null) 0.dp else 8.dp),
            verticalArrangement = Arrangement.spacedBy(if (openDetails != null) 0.dp else 6.dp)) {
            Column(Modifier.clickable { showTrackerTitles(anchor, anime, openMal, createSearchShortcut) }
                .padding(horizontal = 8.dp, vertical = if (openDetails != null) 4.dp else 10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(anime.title,
                    style = if (full) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleSmall,
                    minLines = if (openDetails != null) 2 else 1,
                    maxLines = if (openDetails != null) 2 else Int.MAX_VALUE,
                    overflow = if (openDetails != null) androidx.compose.ui.text.style.TextOverflow.Ellipsis
                        else androidx.compose.ui.text.style.TextOverflow.Clip)
                val metadata = listOfNotNull(anime.year.takeIf { it > 0 }?.toString(),
                    anime.total.takeIf { it > 0 && (openDetails == null || catalogOnly || anime.status == null) }?.let { stringResource(R.string.tracker_episode_total, it) },
                    anime.status?.let { animeStatusLabel(it) })
                val score = if(catalogOnly)catalogProgress?.personalScore else anime.personalScore
                val withScore = metadata + (if(!catalogOnly || catalogProgress!=null)listOf(trackerScoreLabel(score))else emptyList())
                if (withScore.isNotEmpty()) Text(withScore.joinToString(" · "), style = MaterialTheme.typography.bodySmall)
            }
            if (catalogOnly) {
                CatalogProgressPill(catalogProgress)
            } else if (anime.status == null) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ModuleButton(enabled = !busy, onClick = { MyAnimeListTracker.save(anime, null, "watching") }) {
                        Text(stringResource(R.string.shortcut_tracker_add))
                    }
                    ModuleButton(enabled = !busy, onClick = { MyAnimeListTracker.save(anime, null, "plan_to_watch") }) {
                        Text(stringResource(R.string.tracker_plan_to_watch))
                    }
                }
            } else EpisodeControls(anime, busy, draft, setDraft, collapsible = openDetails != null, expansion = episodeExpanded)
        }
    }
    val content: @Composable () -> Unit = {
        val detailsClick = if (openDetails == null) Modifier else Modifier.clickable(enabled = !busy, onClick = openDetails)
        Row(Modifier.fillMaxWidth().heightIn(min = 96.dp).then(detailsClick),
            verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { body() }
            Spacer(Modifier.width(8.dp))
                Column(Modifier.width(96.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                val mal: @Composable () -> Unit = {
                    TrackerActionButton(stringResource(R.string.tracker_open_mal), onClick = { openMal("https://myanimelist.net/anime/${anime.id}") }) {
                        Text(stringResource(R.string.tracker_mal), style = MaterialTheme.typography.titleMedium)
                    }
                }
                val reddit: @Composable () -> Unit = {
                    TrackerRedditButton(if (catalogOnly && catalogProgress != null) anime.copy(watched = catalogProgress.watched) else anime,
                        detectedEpisode, open = openMal)
                }
                val search: @Composable () -> Unit = {
                    TrackerActionButton(stringResource(R.string.tracker_search_using), onClick = {
                        showTrackerSearchShortcuts(anchor, anime, openMal, createSearchShortcut)
                    }) { Icon(painterResource(R.drawable.ic_search), null, Modifier.size(28.dp)) }
                }
                    Row { mal(); TrackerActionButton(stringResource(R.string.tracker_open_details), !busy && openDetails != null, { openDetails?.invoke() }) {
                        Icon(painterResource(R.drawable.ic_tracker_info), null, Modifier.size(32.dp),
                            tint = if (!busy && openDetails != null) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f))
                    } }
                    Row { reddit(); search() }
            }
        }
    }
    if (full) Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val posterWidth = if (maxWidth < 400.dp) 64.dp else 86.dp
            Box(Modifier.fillMaxWidth().padding(start = posterWidth)) { content() }
            Box(Modifier.matchParentSize()) {
                val posterClick = if (anime.poster != null || anime.largePoster != null) Modifier.clickable(onClick = viewPoster)
                    else Modifier
                TrackerPoster(anime.poster ?: anime.largePoster, Modifier.width(posterWidth).fillMaxHeight().then(posterClick))
            }
        }
    } else {
        content()
        Divider()
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun EpisodeControls(anime: TrackedAnime, busy: Boolean, draft: EpisodeDraft?, setDraft: (EpisodeDraft) -> Unit, collapsible: Boolean = false, expansion: MutableState<Boolean>) {
    val anchor = LocalView.current
    val saved = anime.watched.toString()
    val input = draft?.takeIf { it.baseline == anime.watched }?.input ?: TextFieldValue(saved, TextRange(saved.length))
    val text = input.text
    val count = text.toIntOrNull()
    val max = anime.total.takeIf { it > 0 } ?: Int.MAX_VALUE
    val diff = count?.minus(anime.watched)
    val focus = LocalFocusManager.current
    fun stage(value: TextFieldValue) = setDraft(EpisodeDraft(anime.watched, value))
    fun stageCount(value: Int) {
        val digits = value.toString()
        stage(TextFieldValue(digits, TextRange(digits.length)))
    }
    var expanded by expansion
    val progress = if (anime.total > 0) stringResource(R.string.shortcut_tracker_progress_total, anime.watched, anime.total)
        else stringResource(R.string.shortcut_tracker_progress, anime.watched)
    val updateLabel = stringResource(R.string.tracker_update_episode_description)
    if (collapsible) {
        val pending = if (text != saved) " (${text.ifEmpty { "?" }}${if (diff != null && diff != 0) ", ${if (diff > 0) "+$diff" else "−${-diff}"}" else ""})" else ""
        val actionLabel = if (expanded) stringResource(android.R.string.cancel) else stringResource(R.string.tracker_update_episodes)
        FlowRow(modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .clickable(enabled = !busy, role = androidx.compose.ui.semantics.Role.Button) {
                if (expanded) {
                    focus.clearFocus()
                    stage(TextFieldValue(saved, TextRange(saved.length)))
                }
                expanded = !expanded
            }.padding(horizontal = 8.dp, vertical = 8.dp)
            .semantics { contentDescription = if (expanded) actionLabel else updateLabel },
            horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("$progress$pending", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            Text(actionLabel, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.border(1.dp, MaterialTheme.colorScheme.primary,
                    androidx.compose.foundation.shape.RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 2.dp))
        }
        if (!expanded) return
    } else Text(progress)
    val decrease = stringResource(R.string.tracker_decrease_episode)
    val increase = stringResource(R.string.tracker_increase_episode)
    val countLabel = stringResource(R.string.tracker_count)
    val controls: @Composable (Boolean) -> Unit = { compact ->
        Row(Modifier.widthIn(max = 176.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 8.dp),
              verticalAlignment = Alignment.CenterVertically) {
            ModuleButton(modifier = Modifier.size(44.dp, 56.dp).semantics { contentDescription = decrease },
                enabled = !busy && count != null && count > 0, onClick = { count?.let { stageCount(it - 1) } }) {
                Text("−")
            }
            ModuleTextField(input, idleAwareTextChange { value -> if (value.text.length <= 10 && value.text.all(Char::isDigit)) stage(value) },
                modifier = Modifier.weight(1f, fill = false).width(72.dp).height(56.dp)
                    .semantics { contentDescription = countLabel }, enabled = !busy, label = countLabel, showHint = false,
                gravity = android.view.Gravity.CENTER, maxLength = 10,
                isError = count != null && count > max,
                inputType = android.text.InputType.TYPE_CLASS_NUMBER,
                imeAction = android.view.inputmethod.EditorInfo.IME_ACTION_DONE)
            ModuleButton(modifier = Modifier.size(44.dp, 56.dp).semantics { contentDescription = increase },
                enabled = !busy && count != null && count < max, onClick = { count?.let { stageCount(it + 1) } }) {
                Text("+")
            }
        }
    }
    val confirmation: @Composable (Boolean) -> Unit = { compact ->
        if (text != saved) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (diff != null && diff != 0) {
                    Text(if (diff > 0) "+$diff" else "−${-diff}", color = MaterialTheme.colorScheme.primary)
                }
                ModuleButton(enabled = !busy && count != null && count in 0..max && diff != 0, onClick = {
                    focus.clearFocus()
                    count?.let { watched ->
                        val account = MyAnimeListTracker.result.value.account
                        saveEpisodesOfferingCompletion(anime, watched,
                            save = { entry, episodes, done -> MyAnimeListTracker.save(entry, episodes, onSaved = done) },
                            offer = { confirmed ->
                                showTrackerCompletion(anchor, confirmed, isCurrent = {
                                    val current = MyAnimeListTracker.result.value
                                    account != null && current.account == account && !current.busy &&
                                        current.progress[confirmed.id] == MyAnimeListProgress(confirmed.status, confirmed.watched, confirmed.personalScore)
                                }, ratedComplete = { score -> MyAnimeListTracker.save(confirmed, null, "completed", score=score) }) { MyAnimeListTracker.save(confirmed, null, "completed") }
                            })
                    }
                }) {
                    Text(if (count != null && !compact) stringResource(R.string.tracker_save_watched, count)
                        else stringResource(R.string.shortcut_save))
                }
            }
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        val narrow = maxWidth < 176.dp
        if (maxWidth >= 288.dp) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                controls(false)
                confirmation(true)
            }
        } else Column {
            controls(narrow)
            confirmation(false)
        }
    }
}

@Composable
private fun animeStatusLabel(status: String): String = when (status) {
    "watching" -> stringResource(R.string.shortcut_tracker_watching)
    "plan_to_watch" -> stringResource(R.string.tracker_plan_to_watch)
    "completed" -> stringResource(R.string.tracker_completed)
    "on_hold" -> stringResource(R.string.tracker_on_hold)
    "dropped" -> stringResource(R.string.tracker_dropped)
    "currently_airing" -> stringResource(R.string.tracker_airing)
    "finished_airing" -> stringResource(R.string.tracker_finished_airing)
    "not_yet_aired" -> stringResource(R.string.tracker_not_yet_aired)
    else -> status.replace('_', ' ').replaceFirstChar { it.titlecase() }
}

@Composable
internal fun TrackerPoster(url: String?, modifier: Modifier) {
    val bitmap by produceState(initialValue = null as android.graphics.Bitmap?, url) {
        value = url?.let { MyAnimeListPosters.load(it) }
    }
    val image = bitmap
    if (image != null) Image(image.asImageBitmap(), contentDescription = null, modifier = modifier, contentScale = ContentScale.Crop)
    else Surface(modifier, color = MaterialTheme.colorScheme.surfaceVariant) {}
}

@Composable
internal fun TrackerRelatedRow(related: RelatedAnime, full: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val posterDescription = stringResource(R.string.tracker_related_poster, related.anime.title)
    ModuleButton(enabled = enabled, onClick = onClick) {
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            if (full) TrackerPoster(related.anime.poster ?: related.anime.largePoster,
                Modifier.size(48.dp, 72.dp).semantics { contentDescription = posterDescription })
            Column(Modifier.weight(1f)) {
                Text(related.relation, style = MaterialTheme.typography.labelMedium)
                Text(related.anime.title)
            }
        }
    }
}

@Composable
private fun catalogKindLabel(kind: CatalogKind): String = stringResource(when (kind) {
    CatalogKind.TITLE -> R.string.shortcut_tracker_title_query
    CatalogKind.GENRE -> R.string.tracker_catalog_genre
    CatalogKind.STUDIO -> R.string.tracker_catalog_studio
    CatalogKind.CHARACTER -> R.string.tracker_catalog_character
    CatalogKind.VOICE_ACTOR -> R.string.tracker_catalog_voice_actor
})

@Composable
private fun catalogAiringLabel(airing: CatalogAiring?): String = stringResource(when (airing) {
    null -> R.string.tracker_catalog_any_airing
    CatalogAiring.AIRING -> R.string.tracker_airing
    CatalogAiring.FINISHED -> R.string.tracker_finished_airing
    CatalogAiring.UPCOMING -> R.string.tracker_catalog_upcoming
})

@Composable
private fun CatalogProgressPill(progress: MyAnimeListProgress?) {
    val status = progress?.status
    val unknown = stringResource(R.string.tracker_catalog_progress_unknown)
    val label = when {
        progress == null -> "?"
        status == null -> stringResource(R.string.tracker_catalog_not_on_list)
        else -> stringResource(R.string.tracker_catalog_progress, animeStatusLabel(status), progress.watched)
    }
    Surface(
        modifier = if (progress == null) Modifier.semantics { contentDescription = unknown } else Modifier,
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceVariant
    ) {
        Text(label, Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
            style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun TrackerEpisodeHint(episode: Int) {
    Text(stringResource(R.string.tracker_now_playing_episode, episode),
        style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun CatalogAiringMenu(value: CatalogAiring?, enabled: Boolean, select: (CatalogAiring?) -> Unit) {
    TrackerMenu(catalogAiringLabel(value), enabled) { close ->
        (listOf(null) + CatalogAiring.entries).forEach { airing ->
            DropdownMenuItem(text = { Text(catalogAiringLabel(airing)) },
                onClick = { close(); select(airing) })
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TrackerFilterChip(label: String, enabled: Boolean, remove: () -> Unit) {
    val removeLabel = stringResource(R.string.tracker_remove_filter)
    InputChip(selected = true, onClick = remove, enabled = enabled,
        label = { Text(label) }, trailingIcon = { Text("×") },
        modifier = Modifier.semantics { contentDescription = "$label, $removeLabel" })
}
