package com.squirrelly.slimbrowser.ui.bottomscreen

import android.content.Context
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.rememberNestedScrollInteropConnection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.LifecycleOwner
import androidx.savedstate.SavedStateRegistryOwner
import com.squirrelly.slimbrowser.R
import com.squirrelly.slimbrowser.data.TabManager
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

internal class TabsModule(
    private val savedStateOwner: SavedStateRegistryOwner,
    private val selectTab: (String) -> String?,
    private val closeTab: (String) -> (() -> Unit)?,
    private val newTab: () -> String?
) : BottomScreenModule {
    override val id = ID
    override val titleRes = R.string.bottom_screen_tabs

    override fun createView(context: Context, parent: ViewGroup, lifecycleOwner: LifecycleOwner,
                            services: BottomScreenServices): View {
        var tabs by mutableStateOf(TabManager.getTabs().map { it.copy() })
        var selected by mutableStateOf(TabManager.getCurrentTab()?.id)
        fun refresh() {
            tabs = TabManager.getTabs().map { it.copy() }
            selected = TabManager.getCurrentTab()?.id
        }
        services.page.observe(lifecycleOwner) { refresh() }
        return moduleComposeView(context, id, lifecycleOwner, savedStateOwner) {
            val snackbar = remember { SnackbarHostState() }
            val scope = rememberCoroutineScope()
            var undoJob by remember { mutableStateOf<Job?>(null) }
            Column(Modifier.padding(12.dp)) {
                Text("Tabs (${tabs.size})", style = MaterialTheme.typography.titleMedium)
                LazyColumn(
                    Modifier.weight(1f).padding(vertical = 8.dp)
                        .nestedScroll(rememberNestedScrollInteropConnection())
                ) {
                    items(tabs, key = { it.id }) { tab ->
                        ModuleListItem(
                            headlineContent = {
                                Text(tab.title.ifBlank { tab.url }, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            },
                            supportingContent = { Text(Uri.parse(tab.url).host ?: "Local") },
                            trailingContent = {
                                TextButton(onClick = {
                                    val undo = closeTab(tab.id) ?: return@TextButton
                                    refresh()
                                    undoJob?.cancel()
                                    undoJob = scope.launch {
                                        if (snackbar.showSnackbar("Tab closed", "Undo", duration = SnackbarDuration.Short) ==
                                            SnackbarResult.ActionPerformed) {
                                            undo()
                                            refresh()
                                        }
                                    }
                                }) { Text("Close") }
                            },
                            selected = selected == tab.id,
                            onClick = {
                                selectTab(tab.id)?.let(services::openUrl)
                                refresh()
                            }
                        )
                    }
                }
                SnackbarHost(snackbar)
                Button(
                    onClick = {
                        newTab()?.let(services::openUrl)
                        refresh()
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("New tab") }
            }
        }
    }

    companion object { const val ID = "tabs" }
}
