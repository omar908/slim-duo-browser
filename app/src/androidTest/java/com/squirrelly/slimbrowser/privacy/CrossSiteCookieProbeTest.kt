package com.squirrelly.slimbrowser.privacy

import android.os.Bundle
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.squirrelly.slimbrowser.network.NetworkManager
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Exercises WebView's default and both cookie directions in the proxy without external requests. */
@RunWith(AndroidJUnit4::class)
class CrossSiteCookieProbeTest {
    @Test fun compareWebViewAndProxyCookieHandling() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val cookies = CookieManager.getInstance()
        val trackerHost = "tracker-${java.util.UUID.randomUUID()}-probe.test"
        val tracker = "https://$trackerHost"
        val oldDns = NetworkManager.getSelectedDns(context).name
        val clientField = NetworkManager.javaClass.getDeclaredField("cachedClient").apply { isAccessible = true }
        val oldClient = clientField.get(NetworkManager)
        val proxyReads = java.util.concurrent.CopyOnWriteArrayList<String>()
        lateinit var web: WebView

        fun setCookie(value: String) {
            val done = CountDownLatch(1)
            instrumentation.runOnMainSync { cookies.setCookie(tracker, value) { done.countDown() } }
            assertTrue(done.await(10, TimeUnit.SECONDS))
        }

        fun page(mode: String, site: String, topLevel: String = "https://$site-cookie-probe.test/$mode"): String {
            val done = CountDownLatch(1)
            var result = ""
            instrumentation.runOnMainSync {
                web.webViewClient = object : WebViewClient() {
                    override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest): WebResourceResponse {
                        if (mode == "proxy" && request.url.host == trackerHost) {
                            return checkNotNull(NetworkManager.proxyRequest(context, request, topLevel))
                        }
                        val html = if (request.url.host == trackerHost) {
                            """<script>
                               const before = document.cookie.includes('probe_seed=1');
                               document.cookie = 'probe_js=1; Secure; SameSite=None; Path=/';
                               parent.postMessage('probe:' + before + ':' + document.cookie.includes('probe_js=1'), '*');
                               </script>"""
                        } else {
                            """<script>addEventListener('message', e => { document.title = e.data })</script>
                               <iframe src="$tracker/frame"></iframe>"""
                        }
                        return WebResourceResponse("text/html", "utf-8", 200, "OK",
                            mapOf("Cache-Control" to "no-store"), ByteArrayInputStream(html.toByteArray()))
                    }
                }
                web.webChromeClient = object : android.webkit.WebChromeClient() {
                    override fun onReceivedTitle(view: WebView?, title: String?) {
                        if (title?.startsWith("probe:") == true) {
                            result = title
                            done.countDown()
                        }
                    }
                }
                web.loadUrl(topLevel)
            }
            assertTrue("$mode fixture failed to complete on site $site", done.await(15, TimeUnit.SECONDS))
            return result
        }

        val seededCookie = "probe_seed=1; Secure; SameSite=None; Path=/"
        val expires = "; Secure; SameSite=None; Path=/; Max-Age=0"
        try {
            setCookie(seededCookie)
            assertTrue(cookies.getCookie(tracker).orEmpty().contains("probe_seed=1"))
            var allowsThirdParty = true
            instrumentation.runOnMainSync {
                web = WebView(context)
                web.settings.javaScriptEnabled = true
                allowsThirdParty = cookies.acceptThirdPartyCookies(web)
            }
            val nativeA = page("native", "alpha")
            val nativeB = page("native", "beta")
            assertFalse("WebView should block third-party cookies by default", allowsThirdParty)
            assertEquals("Native cross-site reads and writes on alpha", "probe:false:false", nativeA)
            assertEquals("Native cross-site reads and writes on beta", "probe:false:false", nativeB)

            NetworkManager.setSelectedDns(context, "Cloudflare")
            clientField.set(NetworkManager, OkHttpClient.Builder().addInterceptor { chain ->
                val request = chain.request()
                val header = request.header("Cookie").orEmpty()
                proxyReads.add(header)
                Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                    .header("Content-Type", "text/html; charset=utf-8")
                    .header("Cache-Control", "no-store")
                    .header("Set-Cookie", "probe_proxy=1; Secure; SameSite=None; Path=/")
                    .body("<script>if (parent === window) document.title = 'probe:proxy'; else parent.postMessage('probe:proxy', '*')</script>".toResponseBody())
                    .build()
            }.build())
            page("proxy", "alpha")
            val proxyWrites = cookies.getCookie(tracker).orEmpty().contains("probe_proxy=1")
            page("proxy", "beta")
            assertEquals("Both embedded frames must reach OkHttp", 2, proxyReads.size)
            assertTrue("Proxy should send no Cookie header in either cross-site frame", proxyReads.all { it.isEmpty() })
            assertFalse("Proxy should not store cross-site response cookies", proxyWrites)
            assertFalse("Second embed must also leave storage untouched",
                cookies.getCookie(tracker).orEmpty().contains("probe_proxy=1"))
            page("proxy", "tracker", "$tracker/first-party")
            assertTrue("First-party requests still send the stored login cookie", proxyReads.last().contains("probe_seed=1"))
            assertTrue("First-party response cookies are persisted", cookies.getCookie(tracker).orEmpty().contains("probe_proxy=1"))
            instrumentation.sendStatus(2, Bundle().apply {
                val process = if (android.os.Build.VERSION.SDK_INT >= 28) android.app.Application.getProcessName() else context.packageName
                putString("stream", "\nCookie probe ($process): thirdPartyAllowed=$allowsThirdParty; native alpha=$nativeA, beta=$nativeB (read:write); " +
                    "proxy sent seeded cookie on first embed=${proxyReads.first().contains("probe_seed=1")}; " +
                    "proxy saved cross-site response cookie=$proxyWrites; first-party send and save passed\n")
            })
        } finally {
            NetworkManager.setSelectedDns(context, oldDns)
            clientField.set(NetworkManager, oldClient)
            instrumentation.runOnMainSync { web.destroy() }
            listOf("probe_seed", "probe_js", "probe_proxy").forEach { setCookie("$it=$expires") }
        }
    }
}
