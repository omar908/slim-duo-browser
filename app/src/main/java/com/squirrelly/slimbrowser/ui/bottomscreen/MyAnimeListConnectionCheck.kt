package com.squirrelly.slimbrowser.ui.bottomscreen

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import com.squirrelly.slimbrowser.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.security.SecureRandom

private const val CLIENT_ID = "c31115e9d822f01e74e9d69661710d66"
private const val REDIRECT = "com.squirrelly.slimbrowser://myanimelist-auth"
private const val AUTH_BASE = "https://myanimelist.net/v1/oauth2"
private const val PROFILE_URL = "https://api.myanimelist.net/v2/users/@me"

internal object MyAnimeListTracker {
    data class State(
        val account: String? = null,
        val cacheEnabled: Boolean = true,
        val cacheTimes: Map<String, Long> = emptyMap(),
        val savedLists: Set<String> = emptySet(),
        val pendingLists: Map<String, TrackerListSnapshot> = emptyMap(),
        val signingIn: Boolean = false,
        val busy: Boolean = false,
        val error: String? = null,
        val ratedEntries: List<TrackedAnime> = emptyList(),
        val loadedRated: Boolean = false,
        val ratedNextOffset: Int? = null,
        val ratedPageIds: List<Int> = emptyList(),
        val ratedRevision: Int = 0,
        val ratedDirty: Boolean = false,
        val listStatus: String = "watching",
        val listEntries: List<TrackedAnime> = emptyList(),
        val loadedList: Boolean = false,
        val nextOffset: Int? = null,
        val listRevision: Int = 0,
        val listPageIds: List<Int> = emptyList(),
        val searchResults: List<TrackedAnime>? = null,
        val searchQuery: String? = null,
        val searchNextOffset: Int? = null,
        val searchRevision: Int = 0,
        val searchPageIds: List<Int> = emptyList(),
        val season: AnimeSeason? = null,
        val seasonal: List<TrackedAnime> = emptyList(),
        val details: TrackedAnime? = null,
        val lookups: Map<CatalogKind, CatalogState> = emptyMap(),
        val catalogBrowse: CatalogState = CatalogState(),
        val catalogGenres: List<CatalogGenre>? = null,
        val catalogGenreFailure: String? = null,
        val castFor: Int? = null,
        val cast: List<AnimeCast> = emptyList(),
        val castFailure: String? = null,
        val progress: Map<Int, MyAnimeListProgress> = emptyMap()
    ) {
        fun catalog(scope: CatalogScope, kind: CatalogKind): CatalogState =
            if (scope == CatalogScope.BROWSE) catalogBrowse else lookups[kind] ?: CatalogState()

        fun withCatalog(scope: CatalogScope, kind: CatalogKind, value: CatalogState): State =
            if (scope == CatalogScope.BROWSE) copy(catalogBrowse = value)
            else copy(lookups = lookups + (kind to value))
    }
    private data class Attempt(val state: String, val verifier: String, val started: Long)

    private val updates = MutableStateFlow(State())
    val result = updates.asStateFlow()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val random = SecureRandom()
    private val api by lazy {
        MyAnimeListApi(OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
            .retryOnConnectionFailure(false).build())
    }
    private val catalog: TrackerCatalog by lazy {
        TenraiTrackerCatalog(OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
            .callTimeout(8, java.util.concurrent.TimeUnit.SECONDS).build())
    }
    private var attempt: Attempt? = null
    private var session: MyAnimeListTokens? = null
    private var restored = false
    private var networkAvailable: () -> Boolean = { true }
    private lateinit var vault: MyAnimeListTokenStore
    private lateinit var progressCache: MyAnimeListProgressCache
    private lateinit var listCache: TrackerListCache

    fun restore(context: Context) {
        if (restored || attempt != null || updates.value.busy) return
        restored = true
        networkAvailable = AndroidTrackerConnection(context.applicationContext)::online
        vault = MyAnimeListTokenStore(context.applicationContext)
        progressCache = MyAnimeListProgressCache(context.applicationContext)
        if(!::listCache.isInitialized)listCache = TrackerListCache(context.applicationContext)
        updates.value = updates.value.copy(busy = true, cacheEnabled = listCache.enabled)
        scope.launch {
            try {
                val saved = withContext(Dispatchers.IO) {
                    session = vault.read()
                    if(session == null) { listCache.clear();null } else listCache.restore()
                }
                if(session == null) { updates.value=State(cacheEnabled=listCache.enabled);return@launch }
                if(saved != null) {
                    val progress=withContext(Dispatchers.IO){progressCache.open(saved.id)}
                    var cached=updates.value.copy(account=saved.name,progress=progress)
                    listCache.get("home:${cached.listStatus}")?.let { cached=cached.applySnapshot("home:${cached.listStatus}",it,true) }
                    updates.value=cached
                }
                val account=withContext(Dispatchers.IO){authenticated(api::profile)}
                val changed=listCache.account?.id!=account.id
                val progress=withContext(Dispatchers.IO){listCache.open(account.id,account.name);progressCache.open(account.id)}
                updates.value=(if(changed)State(cacheEnabled=listCache.enabled)else updates.value)
                    .copy(account=account.name,progress=progress,busy=false,error=null)
            } catch(failure:MyAnimeListApi.Failure) {
                updates.value=(if(session==null)State(cacheEnabled=listCache.enabled)else updates.value)
                    .copy(busy=false,error=failure.message)
            }
        }
    }

    fun start(context: Context) {
        if (updates.value.busy || updates.value.account != null) return
        restored = true
        networkAvailable = AndroidTrackerConnection(context.applicationContext)::online
        vault = MyAnimeListTokenStore(context.applicationContext)
        progressCache = MyAnimeListProgressCache(context.applicationContext)
        if(!::listCache.isInitialized)listCache = TrackerListCache(context.applicationContext)
        if(!networkAvailable()) {
            updates.value=updates.value.copy(error=context.getString(com.squirrelly.slimbrowser.R.string.tracker_internet_required));return
        }
        val pending = Attempt(randomValue(), randomValue(), SystemClock.elapsedRealtime())
        val url = "$AUTH_BASE/authorize".toHttpUrl().newBuilder()
            .addQueryParameter("response_type", "code")
            .addQueryParameter("client_id", CLIENT_ID)
            .addQueryParameter("redirect_uri", REDIRECT)
            .addQueryParameter("state", pending.state)
            .addQueryParameter("code_challenge", pending.verifier)
            .addQueryParameter("code_challenge_method", "plain")
            .build()
        attempt = pending
        updates.value = State(signingIn = true)
        try {
            // A null session requests a browser-owned Custom Tab without pre-binding a provider.
            val extras = Bundle().apply { putBinder("android.support.customtabs.extra.SESSION", null) }
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url.toString()))
                .addCategory(Intent.CATEGORY_BROWSABLE)
                .putExtras(extras)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: ActivityNotFoundException) {
            attempt = null
            updates.value = State(error = "No browser is available for sign-in.")
        }
    }

    fun receive(uri: Uri?): Boolean {
        if (uri?.scheme != "com.squirrelly.slimbrowser" ||
            uri.encodedAuthority != "myanimelist-auth" || !uri.encodedPath.isNullOrEmpty()) return false
        val pending = attempt ?: return false
        if (uri.getQueryParameters("state").singleOrNull() != pending.state) return false
        attempt = null
        val code = uri.getQueryParameters("code").singleOrNull()
        if (SystemClock.elapsedRealtime() - pending.started > 10 * 60_000L) {
            updates.value = State(error = "Sign-in expired. Connect again.")
        } else if (uri.getQueryParameter("error") != null || code.isNullOrBlank()) {
            updates.value = State(error = "MyAnimeList did not authorize the connection.")
        } else {
            updates.value = State()
            runRequest {
                val tokens = api.exchange(code, pending.verifier)
                val account = api.profile(tokens.access)
                vault.write(tokens)
                session = tokens
                listCache.open(account.id, account.name)
                it.copy(account = account.name, progress = progressCache.open(account.id), cacheEnabled = listCache.enabled)
            }
        }
        return true
    }

    fun visitRated(defer:()->Boolean) {
        if(!::listCache.isInitialized || session==null || updates.value.busy || !requireInternet())return
        hydrate("rated")
        if(updates.value.pendingLists["rated"]!=null){if(!defer())applyPending("rated");return}
        if(!updates.value.ratedDirty && listCache.get("rated")?.fresh(listCache.now())==true)return
        val stage=!updates.value.ratedDirty
        runRequest(onSuccess={if(!defer())applyPending("rated")}) {readRated(it,0,stage)}
    }
    fun refreshRated()=runRequest {readRated(it,0,false)}
    fun loadMoreRated() {
        val state=updates.value
        if(state.pendingLists["rated"]!=null)return
        val offset=state.ratedNextOffset?:return
        runRequest {readRated(it,offset,false)}
    }
    private fun readRated(state:State,offset:Int,stage:Boolean):State {
        val page=authenticated{api.ratedEntries(it,offset)}
        return acceptPage(state,"rated",page.entries,page.nextOffset,offset,stage)
    }

    fun selectList(status: String) {
        val state=updates.value
        if(state.busy || state.listStatus==status)return
        if(!requireInternet())return
        updates.value=state.copy(listStatus=status,listEntries=emptyList(),loadedList=false,nextOffset=null,listPageIds=emptyList(),error=null)
        hydrate("home:$status")
    }

    fun visitHome(defer: () -> Boolean) {
        if(!::listCache.isInitialized || session==null || updates.value.busy)return
        if(!requireInternet())return
        val key="home:${updates.value.listStatus}"
        hydrate(key)
        if(updates.value.pendingLists[key]!=null){if(!defer())applyPending(key);return}
        if(listCache.get(key)?.fresh(listCache.now())==true)return
        fetchHome(defer)
    }
    fun refreshList() = runRequest { readList(it,0,stage=false) }
    private fun fetchHome(defer: () -> Boolean) {
        val key="home:${updates.value.listStatus}"
        runRequest(onSuccess={if(!defer())applyPending(key)}) { readList(it,0,stage=true) }
    }

    fun loadMore() {
        if(updates.value.pendingLists["home:${updates.value.listStatus}"]!=null)return
        val offset = updates.value.nextOffset ?: return
        runRequest { readList(it, offset) }
    }

    fun search(query: String, force: Boolean = false, defer: () -> Boolean = { false }) {
        val text=query.trim().take(64)
        if(text.isEmpty() || updates.value.busy)return
        if(!requireInternet())return
        val key="search:$text"
        if(updates.value.searchQuery!=text)updates.value=updates.value.copy(searchQuery=text,searchResults=null,searchNextOffset=null,searchPageIds=emptyList(),error=null)
        hydrate(key)
        if(!force && ::listCache.isInitialized && listCache.get(key)?.fresh(listCache.now())==true)return
        runRequest(onSuccess={if(!defer())applyPending(key)}) { readSearch(it,text,0,stage=!force) }
    }

    fun revisitSearch(query:String,defer:()->Boolean) {
        if(!::listCache.isInitialized || session==null)return
        val key="search:$query"
        if(updates.value.pendingLists[key]!=null){if(!defer())applyPending(key);return}
        search(query,defer=defer)
    }
    fun revisitSeason(season:AnimeSeason,defer:()->Boolean) {
        if(!::listCache.isInitialized || session==null)return
        val key="season:${season.year}:${season.season.name}"
        if(updates.value.pendingLists[key]!=null){if(!defer())applyPending(key);return}
        discover(season,defer=defer)
    }

    fun loadMoreSearch() {
        val state = updates.value
        val query = state.searchQuery ?: return
        if(state.pendingLists["search:$query"]!=null)return
        val offset = state.searchNextOffset ?: return
        runRequest { readSearch(it, query, offset) }
    }

    private fun readSearch(state: State, query: String, offset: Int, stage: Boolean = false): State {
        val page = authenticated { token -> api.search(token, query, offset) }
        val key="search:$query"
        return acceptPage(state,key,page.entries,page.nextOffset,offset,stage)
    }

    fun discover(season: AnimeSeason, force: Boolean = false, defer: () -> Boolean = { false }) {
        if(updates.value.busy)return
        if(!requireInternet())return
        val key="season:${season.year}:${season.season.name}"
        if(updates.value.season!=season)updates.value=updates.value.copy(season=season,seasonal=emptyList(),error=null)
        hydrate(key)
        if(!force && ::listCache.isInitialized && listCache.get(key)?.fresh(listCache.now())==true)return
        runRequest(onSuccess={if(!defer())applyPending(key)}) { state ->
            val entries=authenticated{api.seasonal(it,season)}
            acceptPage(state,key,entries,null,0,!force)
        }
    }

    fun searchCatalog(query: CatalogQuery, page: Int = 1, scope: CatalogScope = CatalogScope.SEARCH) {
        val state = updates.value
        if (state.busy) return
        if(!requireInternet())return
        val previous = state.catalog(scope, query.kind)
        val pending = if (page == 1) CatalogState(query = query, revision = previous.revision + 1) else previous.copy(failure = null)
        updates.value = state.withCatalog(scope, query.kind, pending)
        runRequest {
            try {
                val result = catalog.search(query, page)
                val entries = if (page == 1) result.entries else
                    (previous.entries.orEmpty() + result.entries).distinctBy { anime -> anime.id }
                it.withCatalog(scope, query.kind, pending.copy(entries = entries, nextPage = result.next, pageIds = result.entries.map { anime -> anime.id }))
            } catch (failure: TrackerCatalog.Failure) {
                it.withCatalog(scope, query.kind, pending.copy(failure = failure.message))
            }
        }
    }

    fun findCatalogNames(kind: CatalogKind, name: String) {
        val state = updates.value
        if (state.busy) return
        if(!requireInternet())return
        val pending = CatalogState(nameLookup = kind to name)
        updates.value = state.withCatalog(CatalogScope.SEARCH, kind, pending)
        runRequest {
            try {
                it.withCatalog(CatalogScope.SEARCH, kind, pending.copy(names = catalog.find(kind, name)))
            } catch (failure: TrackerCatalog.Failure) {
                it.withCatalog(CatalogScope.SEARCH, kind, pending.copy(failure = failure.message))
            }
        }
    }

    fun loadMoreCatalog(scope: CatalogScope, kind: CatalogKind) {
        val current = updates.value.catalog(scope, kind)
        val query = current.query ?: return
        val page = current.nextPage ?: return
        searchCatalog(query, page, scope)
    }

    fun restoreLookup(kind: CatalogKind, snapshot: CatalogState) {
        if (!updates.value.busy) updates.value = updates.value.withCatalog(CatalogScope.SEARCH, kind, snapshot)
    }

    fun loadCatalogGenres() = runRequest { state ->
        try {
            state.copy(catalogGenres = catalog.genres(), catalogGenreFailure = null)
        } catch (failure: TrackerCatalog.Failure) {
            state.copy(catalogGenreFailure = failure.message)
        }
    }

    fun loadCast(id: Int) {
        val state = updates.value
        if (state.busy) return
        if(!requireInternet())return
        updates.value = state.copy(castFor = id, cast = emptyList(), castFailure = null)
        runRequest {
            try {
                it.copy(cast = catalog.cast(id))
            } catch (failure: TrackerCatalog.Failure) {
                it.copy(castFailure = failure.message)
            }
        }
    }

    fun details(id: Int) = runRequest { state ->
        val details = authenticated { api.details(it, id) }
        state.withCachedProgress(listOf(details)).copy(details = details)
    }

    fun save(anime: TrackedAnime, watched: Int?, status: String? = null, score: Int? = null,
             onSaved: (TrackedAnime) -> Unit = {}) {
        var savedEntry: TrackedAnime? = null
        runRequest(onSuccess = { savedEntry?.let(onSaved) }) { state ->
            val response = authenticated { token -> api.update(token, anime, watched, status, score) }
            val saved = response.copy(personalScore=response.personalScore?:state.progress[response.id]?.personalScore)
            savedEntry = saved
            state.withCachedProgress(listOf(saved)).withListEntry(saved)
        }
    }

    fun remove(anime: TrackedAnime) = runRequest { state ->
        authenticated { token -> api.remove(token, anime.id) }
        val removed = anime.copy(watched = 0, status = null, personalScore = 0)
        state.withCachedProgress(listOf(removed)).withListEntry(removed)
    }

    private fun State.withListEntry(saved: TrackedAnime): State {
        fun TrackedAnime.withProgress() =
            if (id == saved.id) copy(watched = saved.watched, status = saved.status, personalScore = saved.personalScore) else this
        val remaining = listEntries.filterNot { it.id == saved.id }
        val updated = if (saved.status == listStatus) listOf(saved) + remaining else remaining
        if(::listCache.isInitialized)listCache.update(saved)
        return copy(cacheTimes=cacheTimes.mapValues{0L},pendingLists=emptyMap(),
            ratedEntries=trackerRatedRows(ratedEntries,saved),ratedDirty=true,
            listEntries = updated,
            nextOffset = nextOffset?.let { it + updated.size - listEntries.size },
            searchResults = searchResults?.map { it.withProgress() },
            seasonal = seasonal.map { it.withProgress() },
            details = details?.withProgress())
    }

    fun disconnect() {
        runRequest(requiresNetwork=false) {
            if(::listCache.isInitialized)listCache.clear()
            progressCache.clear()
            vault.clear()
            session = null
            State()
        }
    }

    private fun readList(state: State, offset: Int, stage: Boolean = false): State {
        val page=authenticated{api.listEntries(it,state.listStatus,offset)}
        return acceptPage(state,"home:${state.listStatus}",page.entries,page.nextOffset,offset,stage)
    }

    private fun State.rows(key:String):List<TrackedAnime> = when {
        key=="rated"->ratedEntries
        key.startsWith("home:")->listEntries
        key.startsWith("search:")->searchResults.orEmpty()
        else->seasonal
    }
    private fun State.applySnapshot(key:String,snapshot:TrackerListSnapshot,saved:Boolean):State {
        val base=copy(cacheTimes=cacheTimes+(key to snapshot.checkedAt),
            savedLists=if(saved)savedLists+key else savedLists-key,pendingLists=pendingLists-key)
        return when {
            key=="rated"->base.copy(ratedEntries=snapshot.entries,loadedRated=true,ratedNextOffset=snapshot.nextOffset,
                ratedPageIds=snapshot.pageIds,ratedRevision=ratedRevision+1,ratedDirty=snapshot.checkedAt==0L)
            key.startsWith("home:")->base.copy(listEntries=snapshot.entries,loadedList=true,
                nextOffset=snapshot.nextOffset,listPageIds=snapshot.pageIds,listRevision=listRevision+1)
            key.startsWith("search:")->base.copy(searchQuery=key.removePrefix("search:"),searchResults=snapshot.entries,
                searchNextOffset=snapshot.nextOffset,searchPageIds=snapshot.pageIds,searchRevision=searchRevision+1)
            else->base.copy(season=key.split(':').let{AnimeSeason(it[1].toInt(),Season.valueOf(it[2]))},seasonal=snapshot.entries)
        }
    }
    private fun hydrate(key:String) {
        if(!::listCache.isInitialized)return
        val state=updates.value
        val loaded=when {key=="rated"->state.loadedRated;key.startsWith("home:")->state.loadedList;key.startsWith("search:")->state.searchResults!=null;else->state.seasonal.isNotEmpty()}
        if(!loaded)listCache.get(key)?.let{updates.value=state.applySnapshot(key,it,true)}
    }
    fun applyPending(key:String) {
        val state=updates.value
        val snapshot=state.pendingLists[key]?:return
        val rows=state.rows(key)
        val applied=if(!trackerListOrderChanged(rows,snapshot)) snapshot.copy(entries=rows.map { row -> snapshot.entries.firstOrNull { it.id==row.id }?:row },
            nextOffset=when {key=="rated"->state.ratedNextOffset;key.startsWith("home:")->state.nextOffset;key.startsWith("search:")->state.searchNextOffset;else->null},
            pageIds=when {key=="rated"->state.ratedPageIds;key.startsWith("home:")->state.listPageIds;key.startsWith("search:")->state.searchPageIds;else->snapshot.pageIds}) else snapshot
        updates.value=state.applySnapshot(key,applied,false)
        if(::listCache.isInitialized && applied!==snapshot) {
            val cache=listCache
            scope.launch(Dispatchers.IO) { cache.complete(key,snapshot,applied) }
        }
    }
    fun setListCacheEnabled(enabled:Boolean) {
        if(!::listCache.isInitialized)return
        runRequest(requiresNetwork=false) { state ->
            listCache.setEnabled(enabled)
            if(enabled) {
                if(state.loadedRated)listCache.put("rated",TrackerListSnapshot(state.ratedEntries,state.ratedNextOffset,state.ratedPageIds,state.cacheTimes["rated"]?:0))
                if(state.loadedList)listCache.put("home:${state.listStatus}",TrackerListSnapshot(state.listEntries,state.nextOffset,state.listPageIds,state.cacheTimes["home:${state.listStatus}"]?:0))
                state.searchQuery?.takeIf{state.searchResults!=null}?.let { query ->
                    val key="search:$query";listCache.put(key,TrackerListSnapshot(state.searchResults.orEmpty(),state.searchNextOffset,state.searchPageIds,state.cacheTimes[key]?:0))
                }
                state.season?.let { season ->
                    val key="season:${season.year}:${season.season.name}";listCache.put(key,TrackerListSnapshot(state.seasonal,null,state.seasonal.map{it.id},state.cacheTimes[key]?:0))
                }
            }
            state.copy(cacheEnabled=enabled,pendingLists=emptyMap(),savedLists=emptySet())
        }
    }
    private fun acceptPage(state:State,key:String,page:List<TrackedAnime>,next:Int?,offset:Int,stage:Boolean):State {
        val now=if(::listCache.isInitialized)listCache.now()else System.currentTimeMillis()
        val old=state.rows(key)
        val cached=if(::listCache.isInitialized)listCache.get(key)else null
        fun merge(rows:List<TrackedAnime>):List<TrackedAnime> {
            val changes=page.associateBy{it.id}
            return (rows.map{changes[it.id]?:it}+page.filter{incoming->rows.none{it.id==incoming.id}}).distinctBy{it.id}
        }
        val persisted=TrackerListSnapshot(if(offset==0)page else merge(if(cached?.nextOffset==offset)cached.entries else old),next,page.map{it.id},
            if(offset==0)now else cached?.checkedAt?:state.cacheTimes[key]?:now)
        val base=state.withCachedListStatuses(page)
        if(offset==0 && stage && old.isNotEmpty() && trackerListChanged(old,persisted)) {
            if(::listCache.isInitialized)listCache.put(key,persisted)
            return base.copy(pendingLists=base.pendingLists+(key to persisted))
        }
        if(offset==0 && stage && old.isNotEmpty()) {
            // No new information: preserve the visible snapshot and its contiguous paging cursor.
            val ids=when {key=="rated"->state.ratedPageIds;key.startsWith("home:")->state.listPageIds;key.startsWith("search:")->state.searchPageIds;else->persisted.pageIds}
            val retained=persisted.copy(entries=old,pageIds=ids,nextOffset=when {
                key=="rated"->state.ratedNextOffset;key.startsWith("home:")->state.nextOffset;key.startsWith("search:")->state.searchNextOffset;else->null})
            if(::listCache.isInitialized)listCache.put(key,retained)
            return base.applySnapshot(key,retained,false)
        }
        if(::listCache.isInitialized)listCache.put(key,persisted)
        return base.applySnapshot(key,persisted.copy(entries=if(offset==0)page else merge(old)),false)
    }

    private fun State.withCachedListStatuses(entries: List<TrackedAnime>): State =
        withCachedProgress(entries.filter { it.status != null })

    private fun State.withCachedProgress(entries: List<TrackedAnime>): State {
        val confirmed = entries.associate { it.id to MyAnimeListProgress(it.status, it.watched, if(it.status==null)0 else it.personalScore?:progress[it.id]?.personalScore) }
        progressCache.update(confirmed)
        return copy(progress = progress + confirmed)
    }

    private fun <T> authenticated(call: (String) -> T): T {
        val tokens = session ?: throw MyAnimeListApi.Failure("Connect MyAnimeList to continue.")
        try {
            return call(tokens.access)
        } catch (failure: MyAnimeListApi.Failure) {
            if (failure.httpCode != 401) throw failure
        }
        val refreshed = try {
            api.refresh(tokens.refresh)
        } catch (failure: MyAnimeListApi.Failure) {
            if (failure.httpCode !in listOf(400, 401, 403)) throw failure
            if(::listCache.isInitialized)listCache.clear()
            progressCache.clear()
            vault.clear()
            session = null
            throw MyAnimeListApi.Failure("The MyAnimeList session expired. Connect again.")
        }
        vault.write(refreshed)
        session = refreshed
        return call(refreshed.access)
    }

    private fun requireInternet():Boolean {
        if(networkAvailable())return true
        updates.value=updates.value.copy(error="Internet connection required. Changes are not queued.")
        return false
    }

    private fun runRequest(onSuccess: () -> Unit = {}, requiresNetwork: Boolean = true, action: (State) -> State) {
        val previous = updates.value
        if (previous.busy) return
        if(requiresNetwork && !requireInternet())return
        updates.value = previous.copy(busy = true, error = null)
        scope.launch {
            updates.value = withContext(Dispatchers.IO) {
                try {
                    action(previous).copy(busy = false, error = null)
                } catch (failure: MyAnimeListApi.Failure) {
                    val retained = if (session == null) State(cacheEnabled=if(::listCache.isInitialized)listCache.enabled else true) else previous
                    retained.copy(busy = false, error = failure.message)
                }
            }
            // UI follow-ups run on Main only after confirmed progress/cache state is published.
            if (updates.value.error == null) onSuccess()
        }
    }

    private fun randomValue(): String = android.util.Base64.encodeToString(
        ByteArray(32).also(random::nextBytes),
        android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP or android.util.Base64.NO_PADDING
    )
}

class MyAnimeListCallbackActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (intent.action == Intent.ACTION_VIEW && MyAnimeListTracker.receive(intent.data)) {
            startActivity(Intent(this, MainActivity::class.java)
                .setAction(MyAnimeListTrackerModule.ACTION_RETURN)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        }
        finish()
    }
}

internal data class MyAnimeListAccount(val id: Long, val name: String)

internal data class MyAnimeListTokens(val access: String, val refresh: String)

internal data class TrackedAnime(
    val id: Int, val title: String, val total: Int, val watched: Int, val status: String?, val year: Int,
    val poster: String? = null, val genres: List<String> = emptyList(), val synopsis: String = "",
    val season: String = "", val airing: String = "", val largePoster: String? = null,
    val alternatives: List<String> = emptyList(), val information: AnimeInformation = AnimeInformation(),
    val genreIds: Map<String, Int> = emptyMap(), val related: List<RelatedAnime> = emptyList(),
    val personalScore: Int? = null
) {
    val titles: List<String> get() = (listOf(title) + alternatives).map(String::trim)
        .filter(String::isNotEmpty).distinct()
}

internal data class AnimeStudio(val id: Int, val name: String)

internal data class RelatedAnime(val anime: TrackedAnime, val relation: String)

internal data class AnimeInformation(
    val studios: List<AnimeStudio> = emptyList(), val score: Double? = null,
    val rank: Int = 0, val popularity: Int = 0, val type: String = "", val rating: String = "",
    val source: String = "", val start: String = "", val end: String = "", val episodeSeconds: Int = 0
)

internal enum class Season { WINTER, SPRING, SUMMER, FALL }

internal data class AnimeSeason(val year: Int, val season: Season) {
    fun previous() = if (season == Season.WINTER) AnimeSeason(year - 1, Season.FALL)
        else AnimeSeason(year, Season.entries[season.ordinal - 1])

    companion object {
        fun current(): AnimeSeason = java.util.Calendar.getInstance().let {
            AnimeSeason(it.get(java.util.Calendar.YEAR), Season.entries[it.get(java.util.Calendar.MONTH) / 3])
        }
    }
}

internal class MyAnimeListApi(private val http: OkHttpClient) {
    private val transport = TrackerApiTransport(http)
    class Failure(message: String, val httpCode: Int? = null) : Exception(message)
    data class Page(val entries: List<TrackedAnime>, val nextOffset: Int?)

    fun exchange(code: String, verifier: String): MyAnimeListTokens =
        token("Sign-in", "authorization_code") {
            add("code", code)
            add("redirect_uri", REDIRECT)
            add("code_verifier", verifier)
        }

    fun refresh(refresh: String): MyAnimeListTokens =
        token("Token refresh", "refresh_token") { add("refresh_token", refresh) }

    private fun token(step: String, grant: String, fields: FormBody.Builder.() -> Unit): MyAnimeListTokens {
        val body = FormBody.Builder().add("client_id", CLIENT_ID).add("grant_type", grant).apply(fields).build()
        val result = request(step, Request.Builder().url("$AUTH_BASE/token").post(body).build())
        return MyAnimeListTokens(field(result, "access_token", step), field(result, "refresh_token", step))
    }

    fun profile(token: String): MyAnimeListAccount {
        val data = request("Account", authorized(token).url(PROFILE_URL).build())
        val id = data.optLong("id")
        if (id <= 0L) throw Failure("MyAnimeList did not return an account ID.")
        return MyAnimeListAccount(id, field(data, "name", "Account"))
    }

    fun listEntries(token: String, status: String, offset: Int): Page =
        list(token, "My List", "users/@me/animelist", offset, "list_status,$TITLE_FIELDS") {
            addQueryParameter("status", status)
            addQueryParameter("sort", "list_updated_at")
        }

    fun ratedEntries(token:String,offset:Int):Page {
        val page=list(token,"Rated","users/@me/animelist",offset,"list_status,$TITLE_FIELDS") {
            addQueryParameter("sort","list_score")
        }
        if(page.entries.any{it.personalScore==null})throw Failure("MyAnimeList did not return a personal score. Refresh Rated before retrying.")
        val rated=page.entries.filter{it.personalScore!!>0}
        return Page(rated,if(page.entries.any{it.personalScore==0})null else page.nextOffset)
    }

    fun search(token: String, query: String, offset: Int = 0): Page =
        list(token, "Search", "anime", offset, "my_list_status,$TITLE_FIELDS") {
            addQueryParameter("q", query)
        }

    fun seasonal(token: String, season: AnimeSeason): List<TrackedAnime> {
        val entries = mutableListOf<TrackedAnime>()
        var offset = 0
        repeat(10) {
            val page = list(token, "Discover", "anime/season/${season.year}/${season.season.name.lowercase()}",
                offset, "my_list_status,$TITLE_FIELDS,genres", limit = 100) {
                addQueryParameter("sort", "anime_num_list_users")
            }
            entries += page.entries
            offset = page.nextOffset ?: return entries.distinctBy { it.id }
        }
        throw Failure("This season has too many results to filter.")
    }

    fun details(token: String, id: Int): TrackedAnime {
        val url = "https://api.myanimelist.net/v2/anime/$id".toHttpUrl().newBuilder()
            .addQueryParameter("fields", "my_list_status,$TITLE_FIELDS,genres,synopsis,status,studios," +
                "mean,rank,popularity,media_type,rating,source,start_date,end_date,average_episode_duration,related_anime").build()
        val data = request("Show details", authorized(token).url(url).build())
        return parseAnime(data, data.optJSONObject("my_list_status"))
            ?.takeIf { it.id == id } ?: throw Failure("MyAnimeList returned incomplete show details.")
    }

    private fun list(token: String, step: String, path: String, offset: Int, fields: String, limit: Int = 25,
                     parameters: okhttp3.HttpUrl.Builder.() -> Unit): Page {
        val url = "https://api.myanimelist.net/v2/$path".toHttpUrl().newBuilder()
            .addQueryParameter("limit", limit.toString()).addQueryParameter("offset", offset.toString())
            .addQueryParameter("fields", fields).apply(parameters).build()
        val response = request(step, authorized(token).url(url).build())
        val items = response.optJSONArray("data") ?: throw Failure("$step returned an incomplete response.")
        val entries = (0 until items.length()).mapNotNull { index ->
            val item = items.optJSONObject(index) ?: return@mapNotNull null
            val node = item.optJSONObject("node") ?: return@mapNotNull null
            parseAnime(node, item.optJSONObject("list_status") ?: node.optJSONObject("my_list_status"))
        }
        val next = response.optJSONObject("paging")?.optString("next").orEmpty()
        return Page(entries, if (next.isBlank()) null else offset + limit)
    }

    private fun parseAnime(node: JSONObject, listStatus: JSONObject?, includeRelated: Boolean = true): TrackedAnime? {
        val id = node.optInt("id")
        val title = node.optString("title")
        if (id <= 0 || title.isBlank()) return null
        val season = node.optJSONObject("start_season")
        val picture = node.optJSONObject("main_picture")
        val alternatives = node.optJSONObject("alternative_titles")
        val synonyms = alternatives?.optJSONArray("synonyms")?.let { values ->
            (0 until values.length()).mapNotNull { values.opt(it) as? String }
        }.orEmpty()
        val genres = node.optJSONArray("genres")?.let { values ->
            (0 until values.length()).mapNotNull { values.optJSONObject(it)?.optString("name")?.takeIf(String::isNotBlank) }
        }.orEmpty()
        val genreIds = node.optJSONArray("genres")?.let { values ->
            (0 until values.length()).mapNotNull { index ->
                val genre = values.optJSONObject(index) ?: return@mapNotNull null
                val id = genre.optInt("id")
                val name = genre.optString("name")
                if (id > 0 && name.isNotBlank()) name to id else null
            }.toMap()
        }.orEmpty()
        return TrackedAnime(id, title, node.optInt("num_episodes"), listStatus?.optInt("num_episodes_watched") ?: 0,
            listStatus?.optString("status")?.takeIf(String::isNotBlank), season?.optInt("year") ?: 0,
            picture?.optString("medium")?.takeIf(String::isNotBlank),
            genres, node.optString("synopsis"), season?.optString("season").orEmpty(), node.optString("status"),
            largePoster = picture?.optString("large")?.takeIf(String::isNotBlank),
            alternatives = listOfNotNull(alternatives?.opt("en") as? String, alternatives?.opt("ja") as? String) + synonyms,
            personalScore = listStatus?.optInt("score", -1)?.takeIf { it in 0..10 },
            information = AnimeInformation(
                studios = node.optJSONArray("studios")?.let { values ->
                    (0 until values.length()).mapNotNull { index ->
                        val studio = values.optJSONObject(index) ?: return@mapNotNull null
                        val studioId = studio.optInt("id")
                        val name = studio.optString("name")
                        if (studioId > 0 && name.isNotBlank()) AnimeStudio(studioId, name) else null
                    }
                }.orEmpty(),
                score = node.optDouble("mean").takeIf { it in 0.0..10.0 && it > 0 },
                rank = node.optInt("rank"), popularity = node.optInt("popularity"),
                type = node.opt("media_type") as? String ?: "", rating = node.opt("rating") as? String ?: "",
                source = node.opt("source") as? String ?: "", start = node.opt("start_date") as? String ?: "",
                end = node.opt("end_date") as? String ?: "", episodeSeconds = node.optInt("average_episode_duration")
            ), genreIds = genreIds, related = if (!includeRelated) emptyList() else
                node.optJSONArray("related_anime")?.let { values ->
                    (0 until values.length()).mapNotNull { index ->
                        val item = values.optJSONObject(index) ?: return@mapNotNull null
                        val other = item.optJSONObject("node")?.let { parseAnime(it, null, false) }
                            ?.takeIf { it.id != id } ?: return@mapNotNull null
                        val label = (item.opt("relation_type_formatted") as? String)?.takeIf(String::isNotBlank)
                            ?: (item.opt("relation_type") as? String)?.replace('_', ' ')?.takeIf(String::isNotBlank)
                            ?: "Related"
                        RelatedAnime(other, label)
                    }.distinctBy { it.anime.id }
                }.orEmpty())
    }

    fun update(token: String, anime: TrackedAnime, watched: Int?, status: String? = null, score: Int? = null): TrackedAnime {
        require(score == null || score in 0..10)
        val body = FormBody.Builder().apply {
            if (status != null) add("status", status)
            if (watched != null) add("num_watched_episodes", watched.toString())
            if (score != null) add("score", score.toString())
        }.build()
        val request = listStatusRequest(token, anime.id)
            .patch(body).build()
        val data = request("Save progress", request, replaySafe = true)
        val saved = data.optInt("num_episodes_watched", -1)
        val savedStatus = field(data, "status", "Save progress")
        if (saved < 0) throw Failure("MyAnimeList did not return an episode count. Refresh before retrying.")
        val confirmedScore = data.optInt("score", -1).takeIf { it in 0..10 }
        if(score != null && confirmedScore != score)throw Failure("MyAnimeList did not confirm the requested rating. Refresh before retrying.")
        return anime.copy(watched = saved, status = savedStatus, personalScore = confirmedScore ?: anime.personalScore)
    }

    fun remove(token: String, id: Int) {
        execute("Remove from My List", listStatusRequest(token, id).delete().build()) { }
    }

    private fun listStatusRequest(token: String, id: Int) =
        authorized(token).url("https://api.myanimelist.net/v2/anime/$id/my_list_status")

    private fun authorized(token: String) = Request.Builder().header("Authorization", "Bearer $token")

    private fun field(data: JSONObject, key: String, step: String): String =
        data.optString(key).takeIf { it.isNotBlank() } ?: throw Failure("$step returned an incomplete response.")

    private fun request(step: String, request: Request, replaySafe: Boolean = request.method == "GET"): JSONObject = execute(step, request, replaySafe) {
        JSONObject(it.body?.string().orEmpty())
    }

    private fun <T> execute(step: String, request: Request, replaySafe: Boolean = request.method in listOf("GET", "DELETE"), read: (okhttp3.Response) -> T): T {
        try {
            return transport.execute(request, replaySafe) { response ->
                if (!response.isSuccessful) throw Failure("$step failed (HTTP ${response.code}).", response.code)
                read(response)
            }
        } catch (_: java.io.IOException) {
            throw Failure("$step could not reach MyAnimeList.")
        } catch (_: org.json.JSONException) {
            throw Failure("$step returned an invalid response.")
        }
    }

    private companion object {
        const val TITLE_FIELDS = "num_episodes,start_season,main_picture,alternative_titles"
    }
}
