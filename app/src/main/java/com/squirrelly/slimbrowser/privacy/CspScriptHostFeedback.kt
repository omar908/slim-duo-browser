package com.squirrelly.slimbrowser.privacy

/** Request-layer evidence only. It cannot prove script execution or a CSP execution denial. */
data class CspScriptHostFeedback(val requests: Long, val adBlockDenials: Long, val noScriptDenials: Long) {
    companion object {
        fun from(page: BrowserPageContext, snapshot: ObservedResourceSnapshot, host: ResourceHost): CspScriptHostFeedback? {
            if (snapshot.page != ObservationPage.from(page)) return null
            var requests = 0L; var ads = 0L; var scripts = 0L
            fun add(a: Long, b: Long) = a + b.coerceIn(0, Long.MAX_VALUE - a)
            snapshot.rows.filter { it.key.host == host && it.key.type == FilterResourceType.SCRIPT }.forEach {
                requests = add(requests, it.observed)
                ads = add(ads, it.adBlockBlocked)
                scripts = add(scripts, it.noScriptBlocked)
            }
            return CspScriptHostFeedback(requests, ads, scripts)
        }
    }
}
