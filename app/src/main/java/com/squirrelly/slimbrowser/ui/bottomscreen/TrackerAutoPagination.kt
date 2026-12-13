package com.squirrelly.slimbrowser.ui.bottomscreen

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.*
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.collect

/** Stable source/cursor identity prevents recomposition or a non-advancing page from looping. */
internal data class TrackerPageRequest(val source: String, val cursor: String, val trailingIds: List<Int>)

/** Start prefetch at entry 13 of a 25-entry page, using the actual latest batch. */
internal fun trackerPrefetchIds(pageIds: List<Int>): List<Int> =
    pageIds.distinct().let { it.drop(it.size / 2) }

internal class TrackerPageGate {
    private var source: String? = null
    private val attempted = mutableSetOf<String>()
    fun claim(request: TrackerPageRequest?, nearEnd: Boolean, busy: Boolean, failed: Boolean): Boolean {
        if (request == null) return false
        if (source != request.source) { source = request.source; attempted.clear() }
        return nearEnd && !busy && !failed && request.trailingIds.isNotEmpty() && attempted.add(request.cursor)
    }
}

@Composable
internal fun TrackerAutoPagination(scroll: LazyListState, request: TrackerPageRequest?,
    busy: Boolean, failed: Boolean, load: () -> Unit) {
    val gate = remember { TrackerPageGate() }
    val latestLoad = rememberUpdatedState(load)
    LaunchedEffect(scroll, request, busy, failed) {
        if (request == null || busy || failed || request.trailingIds.isEmpty()) return@LaunchedEffect
        snapshotFlow { scroll.layoutInfo.visibleItemsInfo.any { it.key in request.trailingIds } }
            .distinctUntilChanged().collect { nearEnd ->
                if (gate.claim(request, nearEnd, busy, failed)) latestLoad.value()
            }
    }
}
