package com.squirrelly.slimbrowser.ui.bottomscreen

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.squirrelly.slimbrowser.R
import kotlinx.coroutines.launch

internal enum class TrackerTab(val label: Int) {
    WATCHING(R.string.tracker_home), SEARCH(R.string.shortcut_search_tab), DISCOVER(R.string.tracker_discover)
}

private val listStatuses = listOf("watching", "completed", "on_hold", "dropped", "plan_to_watch")

internal data class EpisodeDraft(val baseline: Int, val input: TextFieldValue)

// Owned by the module so closing a presentation or switching modules can dispose the view.
internal class TrackerNavigationState {
    var settingsOpen by mutableStateOf(false)
    var tab by mutableStateOf(TrackerTab.WATCHING)
    var query by mutableStateOf(TextFieldValue())
    var genre by mutableStateOf<String?>(null)
    var catalogMode by mutableStateOf(false)
    var nowPlayingEpisode by mutableStateOf<Int?>(null)
    var catalogText by mutableStateOf(TextFieldValue())
    var catalogKind by mutableStateOf(CatalogKind.TITLE)
    var catalogAiring by mutableStateOf<CatalogAiring?>(null)
    private data class CatalogOrigin(
        val anime: TrackedAnime, val tab: TrackerTab, val catalogMode: Boolean, val scroll: LazyListState,
        val expandedInformation: Boolean, val expandedCast: Boolean
    )
    private var catalogOrigin by mutableStateOf<CatalogOrigin?>(null)
    val catalogOriginTitle: String? get() = catalogOrigin?.anime?.title

    fun rememberCatalogOrigin() {
        val anime = selected ?: return
        catalogOrigin = CatalogOrigin(anime, tab, catalogMode, detailsPosition, expandedInformation, expandedCast)
    }

    fun returnToCatalogOrigin(): TrackedAnime? {
        val origin = catalogOrigin ?: return null
        catalogOrigin = null
        selected = origin.anime
        tab = origin.tab
        catalogMode = origin.catalogMode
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
    var detailsPosition = LazyListState()
        private set
    var catalogPosition = LazyListState()
        private set
    private var account: String? = null

    fun position(tab: TrackerTab): LazyListState = listPositions.getValue(tab)

    fun selectTab(choice: TrackerTab) {
        settingsOpen = false
        tab = choice
        closeDetails()
    }

    fun openDetails(anime: TrackedAnime) {
        expandedInformation = false
        expandedCast = false
        detailsPosition = LazyListState()
        selected = anime
    }

    fun closeDetails() {
        selected = null
        expandedInformation = false
        expandedCast = false
    }

    fun bindAccount(name: String?) {
        if (account != null && account != name) {
            settingsOpen = false
            tab = TrackerTab.WATCHING
            query = TextFieldValue()
            genre = null
            nowPlayingEpisode = null
            catalogMode = false
            catalogText = TextFieldValue()
            catalogKind = CatalogKind.TITLE
            catalogAiring = null
            catalogOrigin = null
            closeDetails()
            drafts.clear()
            listPositions = TrackerTab.entries.associateWith { LazyListState() }
            detailsPosition = LazyListState()
            catalogPosition = LazyListState()
        }
        account = name
    }
}

@OptIn(ExperimentalLayoutApi::class)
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
    var tab by navigation::tab
    var query by navigation::query
    var catalogMode by navigation::catalogMode
    var poster by remember { mutableStateOf<TrackedAnime?>(null) }
    val account = state.account
    var showNowPlaying by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { MyAnimeListTracker.restore(context) }
    LaunchedEffect(account) {
        navigation.bindAccount(account)
        if (account != null && !state.loadedList) MyAnimeListTracker.refreshList()
    }
    LaunchedEffect(tab, catalogMode, account, state.busy) {
        if (tab == TrackerTab.DISCOVER && !catalogMode && account != null &&
            state.season == null && !state.busy && state.error == null) {
            MyAnimeListTracker.discover(AnimeSeason.current())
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
            query = TextFieldValue(suggestion.title, TextRange(suggestion.title.length))
            MyAnimeListTracker.search(suggestion.title)
        }
    }

    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        TrackerSidebar(navigation, !state.busy, showNowPlaying, onNowPlaying = { showNowPlaying = true })
        Divider(Modifier.fillMaxHeight().width(1.dp), color = MaterialTheme.colorScheme.outlineVariant)
        Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (navigation.settingsOpen) {
                TrackerSettings(account, full, state.busy, onFullChange = {
                    full = it
                    preferences.edit().putBoolean("full_view", it).apply()
                }, disconnect = MyAnimeListTracker::disconnect)
            } else {
                TrackerBody(navigation, state, full, viewPoster = { poster = it }, openMal = openMal)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TrackerBody(
    navigation: TrackerNavigationState,
    state: MyAnimeListTracker.State,
    full: Boolean,
    viewPoster: (TrackedAnime) -> Unit,
    openMal: (String) -> Unit
) {
    var tab by navigation::tab
    var query by navigation::query
    var genre by navigation::genre
    var catalogMode by navigation::catalogMode
    var catalogText by navigation::catalogText
    val drafts = navigation.drafts
    val uiScope = rememberCoroutineScope()
    val openDetails = navigation.selected
    fun openCatalog(query: CatalogQuery) {
        navigation.rememberCatalogOrigin()
        catalogMode = true
        tab = TrackerTab.DISCOVER
        navigation.closeDetails()
        uiScope.launch { navigation.catalogPosition.scrollToItem(0) }
        MyAnimeListTracker.searchCatalog(query.copy(airing = navigation.catalogAiring))
    }
    if (openDetails != null) {
        ModuleButton(onClick = navigation::closeDetails) { Text(stringResource(R.string.tracker_back)) }
        val details = state.details?.takeIf { it.id == openDetails.id }
        val anime = details ?: openDetails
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
                        openMal = openMal, viewPoster = { viewPoster(anime) })
                }
                if (details != null) item {
                    Column(Modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (details.status != null) TrackerStatusEditor(details, state.busy)
                        if (details.airing.isNotBlank()) Text(animeStatusLabel(details.airing))
                        TrackerShowInformation(details, navigation.expandedInformation, { navigation.expandedInformation = it },
                            onCatalog = ::openCatalog, enabled = !state.busy)
                        ModuleButton(enabled = !state.busy, active = navigation.expandedCast, onClick = {
                            navigation.expandedCast = !navigation.expandedCast
                            if (navigation.expandedCast && state.castFor != details.id) MyAnimeListTracker.loadCast(details.id)
                        }) {
                            Text(stringResource(if (navigation.expandedCast) R.string.tracker_hide_cast else R.string.tracker_cast))
                        }
                        if (details.status != null) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            TrackerRemoveEntry(details, state.busy)
                        }
                    }
                } else if (!state.busy) item {
                    ModuleButton(onClick = { MyAnimeListTracker.details(anime.id) }) {
                        Text(stringResource(R.string.tracker_retry_details))
                    }
                }
                if (details != null && navigation.expandedCast) {
                    if (state.castFor == details.id) {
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
            }
        }
        return
    }

    val season = state.season ?: AnimeSeason.current()
    val catalogVisible = tab == TrackerTab.DISCOVER && catalogMode
    val scroll = if (catalogVisible) navigation.catalogPosition else navigation.position(tab)
    val entries = when (tab) {
        TrackerTab.WATCHING -> state.listEntries
        TrackerTab.SEARCH -> state.searchResults.orEmpty()
        TrackerTab.DISCOVER -> if (catalogVisible) state.catalogResults.orEmpty()
            else state.seasonal.filter { genre == null || genre in it.genres }
    }
    val searchResults = state.searchResults

    // Keep the native editor attached while the lazy results scroll.
    if (tab == TrackerTab.SEARCH) {
        TrackerSearch(query, state.busy, { query = it; navigation.nowPlayingEpisode = null }) {
            uiScope.launch { scroll.scrollToItem(0) }
            MyAnimeListTracker.search(it)
        }
    } else if (catalogVisible) {
        key(navigation.catalogKind) {
            TrackerSearch(catalogText, state.busy, { catalogText = it },
                label = catalogKindLabel(navigation.catalogKind)) { text ->
                uiScope.launch { scroll.scrollToItem(0) }
                val name = text.trim().take(120)
                when (val kind = navigation.catalogKind) {
                    CatalogKind.TITLE -> openCatalog(CatalogQuery(kind, name))
                    else -> MyAnimeListTracker.findCatalogNames(kind, name)
                }
            }
        }
    }

    ModuleScrollableList(Modifier.fillMaxSize(), scroll) {
        item(key = "controls") {
            when (tab) {
                TrackerTab.WATCHING -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TrackerMenu(stringResource(R.string.tracker_list_tab, animeStatusLabel(state.listStatus)),
                        enabled = !state.busy) { close ->
                        listStatuses.forEach { status ->
                            DropdownMenuItem(text = { Text(animeStatusLabel(status)) }, onClick = {
                                close()
                                if (status != state.listStatus) {
                                    uiScope.launch { scroll.scrollToItem(0) }
                                    MyAnimeListTracker.selectList(status)
                                }
                            })
                        }
                    }
                    ModuleButton(enabled = !state.busy, onClick = MyAnimeListTracker::refreshList) {
                        Text(stringResource(R.string.tracker_refresh_list))
                    }
                }
                TrackerTab.SEARCH -> Unit
                TrackerTab.DISCOVER -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (catalogVisible) {
                        navigation.catalogOriginTitle?.let { title ->
                            ModuleButton(enabled = !state.busy, onClick = {
                                navigation.returnToCatalogOrigin()?.let { anime ->
                                    if (state.details?.id != anime.id) MyAnimeListTracker.details(anime.id)
                                }
                            }) { Text(stringResource(R.string.tracker_back_to_show, title)) }
                        }
                        ModuleButton(onClick = { catalogMode = false }) {
                            Text(stringResource(R.string.tracker_back_to_seasonal))
                        }
                        state.catalogQuery?.takeIf { it.label.isNotBlank() }?.let {
                            Text(stringResource(R.string.tracker_catalog_query_label, catalogKindLabel(it.kind), it.label),
                                style = MaterialTheme.typography.titleSmall)
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TrackerMenu(catalogKindLabel(navigation.catalogKind), enabled = !state.busy) { close ->
                                listOf(CatalogKind.TITLE, CatalogKind.STUDIO, CatalogKind.VOICE_ACTOR).forEach { kind ->
                                    DropdownMenuItem(text = { Text(catalogKindLabel(kind)) }, onClick = {
                                        navigation.catalogKind = kind
                                        catalogText = TextFieldValue()
                                        close()
                                    })
                                }
                            }
                            TrackerMenu(catalogAiringLabel(navigation.catalogAiring), enabled = !state.busy &&
                                state.catalogNameLookup == null) { close ->
                                (listOf(null) + CatalogAiring.entries).forEach { airing ->
                                    DropdownMenuItem(text = { Text(catalogAiringLabel(airing)) }, onClick = {
                                        navigation.catalogAiring = airing
                                        close()
                                        uiScope.launch { scroll.scrollToItem(0) }
                                        MyAnimeListTracker.searchCatalog(
                                            (state.catalogQuery ?: CatalogQuery(CatalogKind.TITLE, "")).copy(airing = airing))
                                    })
                                }
                            }
                        }
                    } else {
                        DiscoverFilters(season, state.seasonal, genre, state.busy,
                            onSeason = {
                                genre = null
                                uiScope.launch { scroll.scrollToItem(0) }
                                MyAnimeListTracker.discover(it)
                            }, onGenre = {
                                genre = it
                                uiScope.launch { scroll.scrollToItem(0) }
                            })
                        ModuleButton(onClick = { catalogMode = true }) {
                            Text(stringResource(R.string.tracker_search_catalog))
                        }
                    }
                }
            }
        }
        navigation.nowPlayingEpisode?.takeIf { tab == TrackerTab.SEARCH }?.let { episode ->
            item(key = "episode_hint") { TrackerEpisodeHint(episode) }
        }
        val catalogQuery = state.catalogQuery
        val catalogFailure = state.catalogFailure
        if (catalogVisible && catalogQuery != null && catalogFailure != null) item(key = "catalog_fallback") {
            CatalogFallback(catalogFailure, !state.busy, {
                MyAnimeListTracker.searchCatalog(catalogQuery, state.nextCatalogPage ?: 1)
            }) { openMal(catalogQuery.malUrl()) }
        }
        val nameLookup = state.catalogNameLookup
        if (catalogVisible && nameLookup != null) {
            if (catalogFailure != null) item(key = "name_lookup_failure") {
                CatalogFallback(catalogFailure, !state.busy, {
                    MyAnimeListTracker.findCatalogNames(nameLookup.first, nameLookup.second)
                }) { openMal(catalogNameMalUrl(nameLookup.first, nameLookup.second)) }
            } else if (state.catalogNameResults.isEmpty() && !state.busy) item(key = "name_lookup_empty") {
                Text(stringResource(R.string.shortcut_tracker_no_matches))
            }
            items(state.catalogNameResults, key = { "name_${it.id}" }) { match ->
                ModuleButton(enabled = !state.busy, onClick = { openCatalog(match) }) { Text(match.label) }
            }
        }
        if (entries.isEmpty() && !state.busy && !(catalogVisible && catalogFailure != null)) item(key = "empty") {
            when (tab) {
                TrackerTab.WATCHING -> if (state.loadedList) Text(stringResource(R.string.tracker_empty_list))
                TrackerTab.SEARCH -> if (searchResults != null) Text(stringResource(R.string.shortcut_tracker_no_matches))
                TrackerTab.DISCOVER -> if (if (catalogVisible) state.catalogResults != null else state.season != null) {
                    Text(stringResource(R.string.shortcut_tracker_no_matches))
                    if (catalogVisible && catalogQuery != null) {
                        if (catalogQuery.airing != null) ModuleButton(onClick = {
                            navigation.catalogAiring = null
                            MyAnimeListTracker.searchCatalog(catalogQuery.copy(airing = null))
                        }) { Text(stringResource(R.string.tracker_catalog_any_airing)) }
                        ModuleButton(onClick = { openMal(catalogQuery.malUrl()) }) {
                            Text(stringResource(R.string.tracker_open_mal))
                        }
                    }
                }
            }
        }
        items(entries, key = { it.id }) { anime ->
            TrackerEntry(anime, full, state.busy, drafts[anime.id], { drafts[anime.id] = it },
                openMal = openMal, viewPoster = { viewPoster(anime) }, catalogOnly = catalogVisible, catalogProgress = state.progress[anime.id]) {
                navigation.openDetails(anime)
                MyAnimeListTracker.details(anime.id)
            }
        }
        if (tab == TrackerTab.WATCHING && state.nextOffset != null) item(key = "more") {
            ModuleButton(enabled = !state.busy, onClick = MyAnimeListTracker::loadMore) {
                Text(stringResource(R.string.shortcut_tracker_more))
            }
        }
        if (catalogVisible && state.nextCatalogPage != null && catalogFailure == null) item(key = "catalog_more") {
            ModuleButton(enabled = !state.busy, onClick = MyAnimeListTracker::loadMoreCatalog) {
                Text(stringResource(R.string.shortcut_tracker_more))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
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
private fun TrackerRemoveEntry(anime: TrackedAnime, busy: Boolean) {
    val anchor = LocalView.current
    ModuleButton(enabled = !busy, onClick = {
        showTrackerDialog(anchor, moduleAlertBuilder(anchor.context)
            .setTitle(anchor.context.getString(R.string.tracker_remove_confirm_title, anime.title))
            .setMessage(R.string.tracker_remove_confirm_message)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.tracker_remove) { _, _ -> MyAnimeListTracker.remove(anime) })
            ?.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE)?.setTextColor(android.graphics.Color.rgb(255, 180, 171))
    }) {
        Text(stringResource(R.string.tracker_remove), color = MaterialTheme.colorScheme.error)
    }
}

@OptIn(ExperimentalLayoutApi::class)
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TrackerSearch(query: TextFieldValue, busy: Boolean, setQuery: (TextFieldValue) -> Unit,
                          label: String = stringResource(R.string.shortcut_tracker_title_query), submit: (String) -> Unit) {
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
        Text(label, style = MaterialTheme.typography.labelMedium)
        TrackerTextField(query, { setQuery(it); emptyClipboard = false }, label,
            modifier = Modifier.fillMaxWidth(), onSubmit = ::search)
        if (emptyClipboard) Text(stringResource(R.string.shortcut_clipboard_empty))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ModuleButton(enabled = !busy && query.text.isNotBlank(), onClick = { search(query.text) }) {
                Text(stringResource(R.string.shortcut_search_tab))
            }
            ModuleButton(enabled = !busy, onClick = { paste(false) }) { Text(stringResource(R.string.shortcut_paste)) }
            ModuleButton(enabled = !busy, onClick = { paste(true) }) {
                Text(stringResource(R.string.shortcut_paste_and_search))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TrackerEntry(anime: TrackedAnime, full: Boolean, busy: Boolean, draft: EpisodeDraft?,
                         setDraft: (EpisodeDraft) -> Unit, openMal: (String) -> Unit,
                         viewPoster: () -> Unit, catalogOnly: Boolean = false, catalogProgress: MyAnimeListProgress? = null,
                         openDetails: (() -> Unit)? = null) {
    val context = LocalContext.current
    val anchor = LocalView.current
    val body: @Composable () -> Unit = {
        Column(Modifier.fillMaxWidth().padding(horizontal = if (full) 10.dp else 0.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Column(Modifier.clickable { showTrackerTitles(anchor, anime) }
                .padding(horizontal = 8.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(anime.title,
                    style = if (full) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleSmall)
                val metadata = listOfNotNull(anime.year.takeIf { it > 0 }?.toString(),
                    anime.total.takeIf { it > 0 }?.let { stringResource(R.string.tracker_episode_total, it) },
                    anime.status?.let { animeStatusLabel(it) })
                if (metadata.isNotEmpty()) Text(metadata.joinToString(" · "), style = MaterialTheme.typography.bodySmall)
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
            } else EpisodeControls(anime, busy, draft, setDraft)
        }
    }
    val content: @Composable () -> Unit = {
        val railWidth = 60.dp
        val detailsClick = if (openDetails == null) Modifier else Modifier.clickable(enabled = !busy, onClick = openDetails)
        Box(Modifier.fillMaxWidth().heightIn(min = 120.dp).then(detailsClick)) {
            Box(Modifier.fillMaxWidth().padding(end = railWidth + 8.dp)) { body() }
            Box(Modifier.matchParentSize()) {
                Column(Modifier.align(Alignment.CenterEnd).width(railWidth).fillMaxHeight(),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                if (openDetails != null) {
                    IconButton(modifier = Modifier.size(56.dp), enabled = !busy, onClick = openDetails) {
                        Icon(painterResource(R.drawable.ic_tracker_info), stringResource(R.string.tracker_open_details),
                            Modifier.size(42.dp), tint = MaterialTheme.colorScheme.primary)
                    }
                }
                TextButton(onClick = { openMal("https://myanimelist.net/anime/${anime.id}") },
                    modifier = Modifier.size(56.dp)
                        .semantics { contentDescription = context.getString(R.string.tracker_open_mal) },
                    contentPadding = PaddingValues(0.dp)) {
                    Text(stringResource(R.string.tracker_mal), style = MaterialTheme.typography.titleMedium)
                }
                }
            }
        }
    }
    if (full) Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val posterWidth = if (maxWidth < 350.dp) 64.dp else 86.dp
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
private fun EpisodeControls(anime: TrackedAnime, busy: Boolean, draft: EpisodeDraft?, setDraft: (EpisodeDraft) -> Unit) {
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
    Text(if (anime.total > 0) stringResource(R.string.shortcut_tracker_progress_total, anime.watched, anime.total)
        else stringResource(R.string.shortcut_tracker_progress, anime.watched))
    val decrease = stringResource(R.string.tracker_decrease_episode)
    val increase = stringResource(R.string.tracker_increase_episode)
    val countLabel = stringResource(R.string.tracker_count)
    val controls: @Composable () -> Unit = {
        Row(Modifier.widthIn(max = 176.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
              verticalAlignment = Alignment.CenterVertically) {
            ModuleButton(modifier = Modifier.size(44.dp, 56.dp).semantics { contentDescription = decrease },
                enabled = !busy && count != null && count > 0, onClick = { count?.let { stageCount(it - 1) } }) {
                Text("−")
            }
            OutlinedTextField(input, { value -> if (value.text.length <= 10 && value.text.all(Char::isDigit)) stage(value) },
                modifier = Modifier.weight(1f, fill = false).width(72.dp).height(56.dp)
                    .semantics { contentDescription = countLabel }, enabled = !busy, singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(textAlign = TextAlign.Center),
                isError = count != null && count > max,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }))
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
                    count?.let { MyAnimeListTracker.save(anime, it) }
                }) {
                    Text(if (count != null && !compact) stringResource(R.string.tracker_save_watched, count)
                        else stringResource(R.string.shortcut_save))
                }
            }
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp)) {
        if (maxWidth >= 288.dp) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                controls()
                confirmation(true)
            }
        } else Column {
            controls()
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
