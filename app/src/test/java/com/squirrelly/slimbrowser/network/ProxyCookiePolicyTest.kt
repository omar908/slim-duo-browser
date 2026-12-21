package com.squirrelly.slimbrowser.network

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProxyCookiePolicyTest {
    private val asset = "https://media.example.co.uk/video".toHttpUrl()

    @Test fun preservesTopLevelAndSchemefulSameSiteRequests() {
        assertTrue(ProxyCookiePolicy.allowsCookies(asset, null, true, emptyMap()))
        assertTrue(ProxyCookiePolicy.allowsCookies(asset, "https://www.example.co.uk", false, emptyMap()))
    }

    @Test fun suppressesCrossSiteAndUnknownSubresources() {
        for (page in listOf(null, "about:blank", "https://outside.co.uk", "http://www.example.co.uk")) {
            assertFalse(ProxyCookiePolicy.allowsCookies(asset, page, false, emptyMap()))
        }
        assertFalse(ProxyCookiePolicy.allowsCookies("https://a.github.io".toHttpUrl(),
            "https://b.github.io", false, emptyMap()))
    }

    @Test fun checksFrameInitiatorHintsEvenWhenDestinationMatchesTopSite() {
        assertFalse(ProxyCookiePolicy.allowsCookies(asset, "https://www.example.co.uk", false,
            mapOf("sec-fetch-site" to "cross-site")))
        assertFalse(ProxyCookiePolicy.allowsCookies(asset, "https://www.example.co.uk", false,
            mapOf("referer" to "https://outside.co.uk/frame")))
    }
}
