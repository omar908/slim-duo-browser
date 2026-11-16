package com.squirrelly.slimbrowser.ui.bottomscreen

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.squirrelly.slimbrowser.R

@Composable
internal fun MyAnimeListTrackerPanel() {
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val state by MyAnimeListTracker.result.collectAsState()
    var searchMode by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var edit by remember { mutableStateOf<TrackedAnime?>(null) }
    var episode by remember { mutableStateOf("") }
    val account = state.account
    LaunchedEffect(Unit) { MyAnimeListTracker.restore(context) }
    LaunchedEffect(account) {
        if (account != null && !state.loadedWatching) MyAnimeListTracker.refreshWatching()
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

    val selected = edit
    if (selected != null) {
        val count = episode.toIntOrNull()
        Text(selected.title, style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(episode, { episode = it }, singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.shortcut_tracker_episodes)) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ModuleButton(onClick = { edit = null }) { Text(stringResource(android.R.string.cancel)) }
            ModuleButton(
                enabled = !state.busy && count != null && count >= 0 &&
                    (selected.total <= 0 || count <= selected.total),
                onClick = {
                    edit = null
                    focus.clearFocus()
                    MyAnimeListTracker.save(selected, count, add = false)
                }
            ) { Text(stringResource(R.string.shortcut_save)) }
        }
        return
    }

    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically) {
        Text(account, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        ModuleButton(enabled = !state.busy, onClick = {
            searchMode = false
            query = ""
            MyAnimeListTracker.disconnect()
        }) { Text(stringResource(R.string.shortcut_tracker_disconnect)) }
    }
    TabRow(selectedTabIndex = if (searchMode) 1 else 0) {
        Tab(selected = !searchMode, onClick = { searchMode = false },
            text = { Text(stringResource(R.string.shortcut_tracker_watching)) })
        Tab(selected = searchMode, onClick = { searchMode = true },
            text = { Text(stringResource(R.string.shortcut_tracker_search_add)) })
    }
    if (searchMode) {
        fun search() {
            if (state.busy || query.isBlank()) return
            focus.clearFocus()
            MyAnimeListTracker.search(query)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(query, { query = it }, modifier = Modifier.weight(1f),
                singleLine = true, label = { Text(stringResource(R.string.shortcut_tracker_title_query)) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { search() }))
            ModuleButton(enabled = !state.busy && query.isNotBlank(), onClick = ::search) {
                Text(stringResource(R.string.shortcut_search_tab))
            }
        }
    }
    val entries = if (searchMode) state.searchResults.orEmpty() else state.watching
    ModuleScrollableList(Modifier.fillMaxSize()) {
        if (!searchMode) item {
            ModuleButton(enabled = !state.busy, onClick = MyAnimeListTracker::refreshWatching) {
                Text(stringResource(R.string.shortcut_tracker_refresh))
            }
        }
        if (entries.isEmpty() && !state.busy &&
            (if (searchMode) state.searchResults != null else state.loadedWatching)) item {
            Text(stringResource(if (searchMode) R.string.shortcut_tracker_no_matches else R.string.shortcut_tracker_empty))
        }
        items(entries, key = { it.id }) { anime ->
            Column(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(anime.title, style = MaterialTheme.typography.titleSmall)
                if (anime.year > 0) Text(anime.year.toString(), style = MaterialTheme.typography.bodySmall)
                if (anime.status != null) {
                    Text(if (anime.total > 0) stringResource(R.string.shortcut_tracker_progress_total, anime.watched, anime.total)
                        else stringResource(R.string.shortcut_tracker_progress, anime.watched))
                }
                ModuleButton(enabled = !state.busy, onClick = {
                    if (anime.status == null) MyAnimeListTracker.save(anime, watched = null, add = true)
                    else {
                        episode = anime.watched.toString()
                        edit = anime
                    }
                }) {
                    Text(stringResource(if (anime.status == null) R.string.shortcut_tracker_add else R.string.shortcut_tracker_update))
                }
            }
        }
        if (!searchMode && state.nextOffset != null) item {
            ModuleButton(enabled = !state.busy, onClick = MyAnimeListTracker::loadMore) {
                Text(stringResource(R.string.shortcut_tracker_more))
            }
        }
    }
}
