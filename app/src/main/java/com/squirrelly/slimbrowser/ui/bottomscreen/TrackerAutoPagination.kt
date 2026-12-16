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

internal fun trackerPageNearEnd(keys:List<Any>,trailing:List<Int>,rows:Map<Any,List<Int>>):Boolean =
    keys.any{key->key in trailing || rows[key].orEmpty().any{it in trailing}}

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
    busy: Boolean, failed: Boolean, load: () -> Unit, visibleRows: Map<Any,List<Int>> = emptyMap()) {
    val gate = remember { TrackerPageGate() }
    val latestLoad = rememberUpdatedState(load)
    LaunchedEffect(scroll, request, busy, failed, visibleRows) {
        if (request == null || busy || failed || request.trailingIds.isEmpty()) return@LaunchedEffect
        snapshotFlow { trackerPageNearEnd(scroll.layoutInfo.visibleItemsInfo.map{it.key},request.trailingIds,visibleRows) }
            .distinctUntilChanged().collect { nearEnd ->
                if (gate.claim(request, nearEnd, busy, failed)) latestLoad.value()
            }
    }
}
