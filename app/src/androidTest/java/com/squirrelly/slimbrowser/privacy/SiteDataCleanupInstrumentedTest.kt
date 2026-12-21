package com.squirrelly.slimbrowser.privacy

import android.webkit.CookieManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.squirrelly.slimbrowser.network.SiteDataCleanup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withContext
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID
import kotlin.coroutines.resume

@RunWith(AndroidJUnit4::class)
class SiteDataCleanupInstrumentedTest {
    @Test fun clearingOneSiteRemovesItsSubdomainCookiesAndKeepsAnotherSite() = runBlocking {
        val domain = "cleanup-${UUID.randomUUID()}.test"
        val sibling = "cleanup-control-${UUID.randomUUID()}.test"
        assumeTrue("Installed WebView does not support site deletion",
            SiteDataCleanup.supportedSite("www.$domain") == domain)
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val cookies = CookieManager.getInstance()
        val sites = listOf("www.$domain", "play.$domain", sibling)
        suspend fun setCookie(site: String, value: String) = withContext(Dispatchers.Main) {
            suspendCancellableCoroutine { continuation ->
                cookies.setCookie("https://$site/", value) { continuation.resume(it) }
            }
        }
        try {
            withTimeout(15_000) {
                sites.forEach { assertTrue(setCookie(it, "probe=1; Secure; Path=/")) }
                SiteDataCleanup.clear(context, domain)
            }
            assertTrue(cookies.getCookie("https://www.$domain/").isNullOrEmpty())
            assertTrue(cookies.getCookie("https://play.$domain/").isNullOrEmpty())
            assertTrue(cookies.getCookie("https://$sibling/").orEmpty().contains("probe=1"))
        } finally {
            withTimeout(10_000) {
                sites.forEach { setCookie(it, "probe=; Secure; Path=/; Max-Age=0") }
            }
        }
    }
}
