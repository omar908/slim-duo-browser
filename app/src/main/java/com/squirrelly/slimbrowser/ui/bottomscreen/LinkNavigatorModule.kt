package com.squirrelly.slimbrowser.ui.bottomscreen

import android.content.Context
import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.LifecycleOwner
import androidx.savedstate.SavedStateRegistryOwner
import com.squirrelly.slimbrowser.R
import com.squirrelly.slimbrowser.ui.LinkNavigatorViewModel
import com.squirrelly.slimbrowser.ui.NavigatorItem

/** Shows extracted page links and routes selections to the browser. */
class LinkNavigatorModule(
    private val viewModel: LinkNavigatorViewModel,
    private val savedStateOwner: SavedStateRegistryOwner
) : BottomScreenModule {
    override val id = ID
    override val titleRes = R.string.bottom_screen_links
    override val iconRes = R.drawable.ic_link

    override fun createView(context: Context, parent: ViewGroup, lifecycleOwner: LifecycleOwner,
                            services: BottomScreenServices): View {
        var status by mutableStateOf(BrowserPageState.Status.IDLE)
        var links by mutableStateOf<List<NavigatorItem>>(emptyList())
        viewModel.displayItems.observe(lifecycleOwner) { links = it }
        services.page.observe(lifecycleOwner) { page ->
            status = page.status
            viewModel.setLoading(status == BrowserPageState.Status.LOADING)
            viewModel.loadLinks(page.links)
        }
        return moduleComposeView(context, id, lifecycleOwner, savedStateOwner) {
            var query by remember { mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(viewModel.query)) }
            Column(Modifier.padding(12.dp)) {
                ModuleTextField(
                    value = query,
                    onValueChange = idleAwareTextChange {
                        query = it
                        viewModel.setQuery(it.text)
                    },
                    label = context.getString(R.string.module_search_links),
                    imeAction = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH,
                    onSubmit = viewModel::setQuery,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
                )
                when (status) {
                    BrowserPageState.Status.LOADING -> LinearProgressIndicator(Modifier.fillMaxWidth())
                    BrowserPageState.Status.SCRIPTS_DISABLED -> Text("Page links are unavailable while JavaScript is blocked.")
                    else -> if (links.isEmpty()) Text("No links found")
                }
                ModuleScrollableList {
                    items(links) { item ->
                        when (item) {
                            is NavigatorItem.Header -> Text(item.title,
                                Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.titleSmall)
                            is NavigatorItem.LinkRow -> {
                                val link = item.link
                                ModuleListItem(
                                    headlineContent = { Text(link.text.ifBlank { link.href }, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                                    supportingContent = { Text(link.href, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                    trailingContent = if (link.isExternal) ({ Text("↗") }) else null,
                                    onClick = { services.openUrl(link.href) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    companion object { const val ID = "links" }
}
