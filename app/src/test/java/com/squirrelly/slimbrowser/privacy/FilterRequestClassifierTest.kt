package com.squirrelly.slimbrowser.privacy

import org.junit.Assert.*
import org.junit.Test

class FilterRequestClassifierTest {
    @Test fun mainFrameWinsOverExtensionsAndHeaders() {
        assertEquals(FilterResourceType.DOCUMENT, FilterRequestClassifier.classify("https://example/player.js", true, mapOf("Sec-Fetch-Dest" to "script")))
    }
    @Test fun fetchDestinationWorksForExtensionlessResources() {
        assertEquals(FilterResourceType.FRAME, FilterRequestClassifier.classify("https://example/embed", false, mapOf("sec-fetch-dest" to "iframe")))
        assertEquals(FilterResourceType.MEDIA, FilterRequestClassifier.classify("https://example/stream", false, mapOf("Sec-Fetch-Dest" to "video")))
    }
    @Test fun queryStringsCannotFabricateAResourceType() {
        assertEquals(FilterResourceType.UNKNOWN, FilterRequestClassifier.classify("https://example/api?name=ads.js", false, emptyMap()))
        assertEquals(FilterResourceType.SCRIPT, FilterRequestClassifier.classify("https://example/ads.js?v=1", false, emptyMap()))
        assertEquals(FilterResourceType.MEDIA, FilterRequestClassifier.classify("https://example/stream.M3U8?token=abc", false, emptyMap()))
    }
    @Test fun htmlAcceptHeaderDoesNotInventAFrame() {
        assertEquals(FilterResourceType.UNKNOWN, FilterRequestClassifier.classify("https://example/api", false, mapOf("Accept" to "text/html")))
    }
}
