package com.squirrelly.slimbrowser.ui.bottomscreen

import android.content.Context
import android.text.format.DateUtils
import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.Divider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.squirrelly.slimbrowser.R
import com.squirrelly.slimbrowser.data.HistoryManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class HistoryModule(
    private val history: () -> HistoryManager,
    private val savedStateOwner: SavedStateRegistryOwner
) : BottomScreenModule {
    override val id = ID
    override val titleRes = R.string.bottom_screen_history

    override fun createView(context: Context, parent: ViewGroup, lifecycleOwner: LifecycleOwner,
                            services: BottomScreenServices): View = ComposeView(context).apply {
        tag = ID
        setViewTreeLifecycleOwner(lifecycleOwner)
        setViewTreeSavedStateRegistryOwner(savedStateOwner)
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnLifecycleDestroyed(lifecycleOwner))
        setContent {
            MaterialTheme(colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
                Surface(Modifier.fillMaxSize()) {
                    HistoryContent(history(), services::openUrl)
                }
            }
        }
    }

    companion object { const val ID = "history" }
}

@Composable
private fun HistoryContent(history: HistoryManager, openUrl: (String) -> Unit) {
    var query by remember { mutableStateOf("") }
    var domain by remember { mutableStateOf<String?>(null) }
    var deleteDomain by remember { mutableStateOf<String?>(null) }
    var revision by remember { mutableStateOf(0) }
    var groups by remember { mutableStateOf<List<HistoryManager.DomainGroup>>(emptyList()) }
    var pages by remember { mutableStateOf<List<HistoryManager.HistoryItem>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(query, domain, revision) {
        loading = true
        val selectedDomain = domain
        val search = query.trim()
        when {
            selectedDomain != null -> pages = withContext(Dispatchers.IO) { history.getHistoryForDomain(selectedDomain) }
            search.isNotEmpty() -> {
                delay(300)
                pages = withContext(Dispatchers.IO) { history.searchHistory(search) }
            }
            else -> groups = withContext(Dispatchers.IO) { history.getGroupedHistory() }
        }
        loading = false
    }

    Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        deleteDomain?.let { host ->
            // Keep confirmation in the host window, including on a secondary display.
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Text("Delete all history for $host?", style = MaterialTheme.typography.titleMedium)
                    Row {
                        TextButton(onClick = { deleteDomain = null }) { Text("Cancel") }
                        TextButton(onClick = {
                            deleteDomain = null
                            scope.launch {
                                withContext(Dispatchers.IO) { history.deleteDomain(host) }
                                revision++
                            }
                        }) { Text("Delete history") }
                    }
                }
            }
        }
        if (domain == null) {
            OutlinedTextField(
                value = query, onValueChange = { query = it },
                label = { Text("Search history") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                trailingIcon = if (query.isEmpty()) null else ({ TextButton(onClick = { query = "" }) { Text("Clear") } })
            )
        } else {
            TextButton(onClick = { domain = null }) { Text("Back to history") }
            Text(domain.orEmpty(), style = MaterialTheme.typography.titleMedium)
        }
        when {
            loading -> Text("Loading history…")
            domain == null && query.isBlank() -> {
                if (groups.isEmpty()) Text("No browsing history")
                LazyColumn {
                    items(groups, key = { it.domain }) { group ->
                        ListItem(
                            headlineContent = { Text(group.domain) },
                            supportingContent = { Text("${group.lastTitle} · ${group.visitCount}", maxLines = 2, overflow = TextOverflow.Ellipsis) },
                            trailingContent = { TextButton(onClick = { deleteDomain = group.domain }) { Text("Delete") } },
                            modifier = Modifier.clickable { domain = group.domain }
                        )
                        Divider()
                    }
                }
            }
            else -> {
                if (pages.isEmpty()) Text("No matching history")
                val sections = remember(pages) {
                    pages.groupBy { page ->
                        val title = page.title.trim()
                        val separator = listOf(" - ", " | ", " : ").firstOrNull { it in title }
                        if (separator != null) title.substringBefore(separator).trim()
                        else title.split(Regex("\\s+")).take(2).takeIf { it.size == 2 }?.joinToString(" ")
                    }
                }
                var collapsed by remember(sections) { mutableStateOf(emptySet<String>()) }
                LazyColumn {
                    sections.forEach { (section, entries) ->
                        if (section != null) item {
                            TextButton(onClick = {
                                collapsed = if (section in collapsed) collapsed - section else collapsed + section
                            }) { Text(if (section in collapsed) "▸ $section" else "▾ $section") }
                        }
                        if (section == null || section !in collapsed) items(entries) { page ->
                        ListItem(
                            headlineContent = { Text(page.title.ifBlank { page.url }, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                            supportingContent = { Text(page.url, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            trailingContent = {
                                Text(DateUtils.getRelativeTimeSpanString(page.timestamp, System.currentTimeMillis(),
                                    DateUtils.MINUTE_IN_MILLIS).toString())
                            },
                            modifier = Modifier.clickable { openUrl(page.url) }
                        )
                        Divider()
                        }
                    }
                }
            }
        }
    }

}
