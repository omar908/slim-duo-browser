package com.squirrelly.slimbrowser.privacy

import org.junit.Assert.*
import org.junit.Test

class PolicyIdentityTest {
    @Test fun originIgnoresCredentialsPathQueryAndFragment_andCanonicalizesHostAndDefaultPort() {
        assertEquals(SiteKey.fromUrl("https://example.com"), SiteKey.fromUrl("HTTPS://user:secret@EXAMPLE.COM.:443/watch?q=1#fragment"))
        assertEquals("https://example.com", SiteKey.fromUrl("https://example.com/a")!!.origin)
        assertEquals("http://example.com", SiteKey.fromUrl("http://example.com:80")!!.origin)
    }
    @Test fun distinctSchemePortAndSubdomainStayDistinct() {
        val site = SiteKey.fromUrl("https://example.com")
        for (other in listOf("http://example.com", "https://example.com:8443", "https://sub.example.com", "https://notexample.com"))
            assertNotEquals(site, SiteKey.fromUrl(other))
    }
    @Test fun idnIpv4AndIpv6AreCanonical() {
        assertEquals(SiteKey.fromUrl("https://xn--bcher-kva.example"), SiteKey.fromUrl("https://bücher.example"))
        assertEquals(ResourceHost.from("bücher.example."), ResourceHost.from("XN--BCHER-KVA.EXAMPLE"))
        assertEquals("https://[::1]", SiteKey.fromUrl("https://[0:0:0:0:0:0:0:1]:443/path")!!.origin)
        assertEquals(ResourceHost.from("::1"), ResourceHost.from("[::1]"))
        assertEquals("http://127.0.0.1:8080", SiteKey.fromUrl("http://127.0.0.1:8080")!!.origin)
    }
    @Test fun invalidOrUnsupportedOriginsHaveNoSitePolicyKey() {
        for (value in listOf("", "about:blank", "data:text/html,test", "file:///tmp/page", "javascript:void(0)", "https://", "https://example.com:99999"))
            assertNull(value, SiteKey.fromUrl(value))
    }
    @Test fun resourceKeysRejectUrlsPortsWildcardsCredentialsPathsAndEmptyLabels() {
        for (value in listOf("", "https://example.com", "example.com/path", "user@example.com", "*.example.com", "example.com:443", "[::1]:443", "example..com", "a b.example"))
            assertNull(value, ResourceHost.from(value))
    }
}
