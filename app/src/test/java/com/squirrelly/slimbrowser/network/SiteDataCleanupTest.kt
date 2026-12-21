package com.squirrelly.slimbrowser.network

import okhttp3.Cache
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

class SiteDataCleanupTest {
    @Test fun scopesToARegistrableSiteAndPreservesPrivateSuffixBoundaries() {
        assertEquals("example.co.uk", SiteDataCleanup.siteForHost("video.example.co.uk"))
        assertEquals("example.github.io", SiteDataCleanup.siteForHost("www.example.github.io"))
    }

    @Test fun rejectsNonDomainsAndPublicSuffixes() {
        for (host in listOf("Unknown", "co.uk", "github.io", "example.org/path", "user@example.org")) {
            assertNull(host, SiteDataCleanup.siteForHost(host))
        }
    }

    @Test fun expiresOnlyProxyCacheEntriesThatBelongToTheSelectedSite() {
        val other = "https://example.co.uk.evil.test/video"
        val neighbor = "https://other.co.uk/video"
        val entries = mutableListOf("https://example.co.uk/", "http://media.example.co.uk/video", other, neighbor)
        val cache = mock<Cache>()
        whenever(cache.urls()).thenReturn(entries.iterator())
        SiteDataCleanup.clearProxyCache(cache, "example.co.uk")
        assertEquals(listOf(other, neighbor), entries)
    }
}
