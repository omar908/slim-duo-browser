package com.squirrelly.slimbrowser.network

/** WebResourceResponse exposes one value per header. CSP policies must stay comma-separated. */
object WebResponseHeaders {
    fun combine(headers: Iterable<Pair<String, String>>): Map<String, String> {
        val result = linkedMapOf<String, String>()
        headers.forEach { (name, value) ->
            val key = result.keys.firstOrNull { it.equals(name, true) } ?: name
            val previous = result[key]
            val separator = if (name.equals("Content-Security-Policy", true) ||
                name.equals("Content-Security-Policy-Report-Only", true)) ", " else "; "
            result[key] = if (previous == null) value else previous + separator + value
        }
        return result
    }
    fun withEnforcedPolicy(headers: Iterable<Pair<String, String>>, policy: String): Map<String, String> {
        require(policy.isNotBlank() && policy.length <= 32_768 && policy.none { it == '\r' || it == '\n' })
        return combine(headers.toList() + ("Content-Security-Policy" to policy))
    }
}
