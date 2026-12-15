package com.squirrelly.slimbrowser.ui

import com.squirrelly.slimbrowser.ui.bottomscreen.trackerPrefetchIds
import com.squirrelly.slimbrowser.ui.bottomscreen.TrackerPageGate
import com.squirrelly.slimbrowser.ui.bottomscreen.TrackerPageRequest
import org.junit.Assert.*
import org.junit.Test

class TrackerAutoPaginationTest {
    private val request=TrackerPageRequest("account:watching:1","25",listOf(23,24,25))
    @Test fun prefetchUsesSecondHalfOfLatestBatchInsteadOfWholeList() {
        assertEquals((13..25).toList(),trackerPrefetchIds((1..25).toList()))
        assertEquals((38..50).toList(),trackerPrefetchIds((26..50).toList()))
        assertEquals(listOf(54,55),trackerPrefetchIds((51..55).toList()).takeLast(2))
        assertEquals(listOf(53,54,55),trackerPrefetchIds((51..55).toList()))
        assertEquals(listOf(1),trackerPrefetchIds(listOf(1)))
        assertEquals(emptyList<Int>(),trackerPrefetchIds(emptyList()))
        assertEquals(listOf(3,4),trackerPrefetchIds(listOf(1,2,2,3,4)))
    }
    @Test fun onlyNearEndClaimsOnceDespiteRecompositionAndBusyTransitions() {
        val gate=TrackerPageGate()
        assertFalse(gate.claim(request,false,false,false))
        assertFalse(gate.claim(request,true,true,false))
        assertTrue(gate.claim(request,true,false,false))
        assertFalse(gate.claim(request,true,false,false))
        assertFalse(gate.claim(request,true,true,false))
        assertFalse(gate.claim(request,true,false,false))
        val next=request.copy(cursor="50",trailingIds=listOf(48,49,50))
        assertFalse(gate.claim(next,false,false,false))
        assertTrue(gate.claim(next,true,false,false))
    }
    @Test fun failureEndAndEmptyListDoNotClaimAndNewSourceOrRefreshCanLoad() {
        val gate=TrackerPageGate()
        assertFalse(gate.claim(null,true,false,false))
        assertFalse(gate.claim(request.copy(trailingIds=emptyList()),true,false,false))
        assertFalse(gate.claim(request,true,false,true))
        assertTrue(gate.claim(request,true,false,false))
        assertFalse(gate.claim(request,true,false,true))
        assertFalse(gate.claim(request,true,false,false))
        assertTrue(gate.claim(request.copy(source="account:completed:1"),true,false,false))
        assertTrue(gate.claim(request.copy(source="account:watching:2"),true,false,false))
        assertTrue(gate.claim(request.copy(source="other:watching:1"),true,false,false))
    }
}
