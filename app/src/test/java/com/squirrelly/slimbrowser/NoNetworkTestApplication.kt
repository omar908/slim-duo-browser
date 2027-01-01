package com.squirrelly.slimbrowser

import com.squirrelly.slimbrowser.network.ReleaseCheck
import com.squirrelly.slimbrowser.network.StartupUpdateChecks
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import okhttp3.ResponseBody.Companion.toResponseBody

/** Activity unit tests never contact the real release service; coordinator tests inject fixtures. */
class NoNetworkTestApplication : App() {
    internal override val releaseUpdateClient by lazy { unavailableReleaseClient() }
    override val startupUpdates by lazy {
        StartupUpdateChecks(StartupUpdateChecks.preferences(this), CoroutineScope(SupervisorJob() + Dispatchers.IO),
            check = { ReleaseCheck.Current })
    }
}

internal fun unavailableReleaseClient() = com.squirrelly.slimbrowser.network.ReleaseUpdateClient(
    okhttp3.OkHttpClient.Builder().addInterceptor { chain ->
        okhttp3.Response.Builder().request(chain.request()).protocol(okhttp3.Protocol.HTTP_1_1)
            .code(404).message("Controlled test fixture")
            .body("{}".toResponseBody()).build()
    }.build())
