package com.squirrelly.slimbrowser.privacy

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

enum class FilterResourceType { DOCUMENT, SCRIPT, FRAME, FONT, MEDIA, IMAGE, STYLESHEET, XMLHTTPREQUEST, OTHER, UNKNOWN }
enum class FilterListFormat { HOSTS, ABP }
data class FilterRuleInput(val sourceId: String, val format: FilterListFormat, val lines: List<String> = emptyList(), val rawText: String? = null) {
    fun text(): String = rawText ?: lines.joinToString("\n")
    fun lineSequence(): Sequence<String> = rawText?.lineSequence() ?: lines.asSequence()
}
data class SkippedFilterRule(val sourceId: String, val line: Int, val reason: String, val exceptionRule: Boolean = false)
data class FilterRequest(val url: String, val topLevelUrl: String?, val type: FilterResourceType, val method: String? = null)

/**
 * Deliberately bounded phase-1 compiler, not full EasyList/uBlock compatibility.
 * No scriptlets, arbitrary regex, cosmetic rules, rewrites or unsupported options.
 */
class DomainFilterRules private constructor(
    private val rulesByHost: Map<String, List<Rule>>,
    override val acceptedRules: Int,
    override val skipped: List<SkippedFilterRule>
) : FilterRules {
    // Dropping an unsupported allow exception could turn a valid block into overblocking.
    // A future updater must retain its last good snapshot instead of activating this one.
    override val canActivate: Boolean = skipped.none { it.exceptionRule }
    private data class Rule(
        val host: ResourceHost,
        val subdomains: Boolean,
        val allow: Boolean,
        val path: String = "",
        val endAnchor: Boolean = false,
        val separator: Boolean = false,
        val includeTypes: Set<FilterResourceType> = emptySet(),
        val excludeTypes: Set<FilterResourceType> = emptySet(),
        val thirdParty: Boolean? = null,
        val includeSites: Set<ResourceHost> = emptySet(),
        val excludeSites: Set<ResourceHost> = emptySet(),
        val source: String,
        val line: Int
    ) {
        fun matches(request: FilterRequest, url: HttpUrl, page: HttpUrl?): Boolean {
            val requestHost = ResourceHost.from(url.host)?.value ?: return false
            if (requestHost != host.value && !(subdomains && isHostOrChild(requestHost, host.value))) return false
            if (includeTypes.isNotEmpty() && request.type !in includeTypes) return false
            // Negated type rules also require known type; UNKNOWN is never guessed into scope.
            if (excludeTypes.isNotEmpty() && (request.type == FilterResourceType.UNKNOWN || request.type in excludeTypes)) return false
            if (includeSites.isNotEmpty() || excludeSites.isNotEmpty()) {
                val pageHost = page?.host?.let { ResourceHost.from(it) }?.value ?: return false
                if (includeSites.isNotEmpty() && includeSites.none { isHostOrChild(pageHost, it.value) }) return false
                if (excludeSites.any { isHostOrChild(pageHost, it.value) }) return false
            }
            if (thirdParty != null) {
                val top = page ?: return false
                val requestParty = url.newBuilder().host(requestHost).build().topPrivateDomain() ?: requestHost
                val pageHost = ResourceHost.from(top.host)?.value ?: return false
                val pageParty = top.newBuilder().host(pageHost).build().topPrivateDomain() ?: pageHost
                if ((requestParty != pageParty) != thirdParty) return false
            }
            val target = url.encodedPath + (url.encodedQuery?.let { "?$it" } ?: "")
            if (!target.startsWith(path)) return false
            if (endAnchor && target != path) return false
            if (separator && target.length > path.length) {
                val next = target[path.length]
                if (next.isLetterOrDigit() || next in "_-.%") return false
            }
            return true
        }
    }

    override fun evaluate(request: FilterRequest): AdBlockRuleDecision {
        check(canActivate) { "Unsupported exception rules prevent safe activation of this filter snapshot" }
        val url = request.url.toHttpUrlOrNull() ?: return AdBlockRuleDecision(false)
        val host = ResourceHost.from(url.host)?.value ?: return AdBlockRuleDecision(false)
        val page = request.topLevelUrl?.toHttpUrlOrNull()
        var suffix = host
        var blocked: Rule? = null
        while (true) {
            for (rule in rulesByHost[suffix].orEmpty()) if (rule.matches(request, url, page)) {
                if (rule.allow) return AdBlockRuleDecision(false, "${rule.source}:${rule.line}", rule.source)
                if (blocked == null) blocked = rule
            }
            if ('.' !in suffix) break
            suffix = suffix.substringAfter('.')
        }
        return blocked?.let { AdBlockRuleDecision(true, "${it.source}:${it.line}", it.source) } ?: AdBlockRuleDecision(false)
    }

    companion object {
        private val typeOptions = mapOf(
            "script" to FilterResourceType.SCRIPT, "subdocument" to FilterResourceType.FRAME,
            "font" to FilterResourceType.FONT, "media" to FilterResourceType.MEDIA,
            "image" to FilterResourceType.IMAGE, "stylesheet" to FilterResourceType.STYLESHEET,
            "document" to FilterResourceType.DOCUMENT
        )

        fun compile(sources: List<FilterRuleInput>): DomainFilterRules {
            require(sources.all { it.sourceId.isNotBlank() } && sources.map { it.sourceId }.distinct().size == sources.size) {
                "Filter sources must have unique nonblank IDs"
            }
            val rules = mutableListOf<Rule>()
            val skipped = mutableListOf<SkippedFilterRule>()
            for (source in sources) source.lineSequence().forEachIndexed { index, line ->
                val text = line.trim()
                if (text.isBlank() || text.startsWith('!') || text.startsWith('[') ||
                    source.format == FilterListFormat.HOSTS && text.startsWith('#')) return@forEachIndexed
                try {
                    if (source.format == FilterListFormat.HOSTS) {
                        val tokens = text.substringBefore('#').trim().split(Regex("\\s+"))
                        val names = if (tokens.size == 1) tokens else {
                            require(tokens.first() in setOf("0.0.0.0", "127.0.0.1", "::")) { "Unsupported hosts address" }
                            tokens.drop(1)
                        }
                        val hosts = names.map { requireNotNull(ResourceHost.from(it)) { "Invalid hostname" } }
                        require(hosts.none { it.value == "localhost" || '.' !in it.value && ':' !in it.value }) { "Local or unqualified hostname" }
                        hosts.forEach { rules.add(Rule(it, false, false, source = source.sourceId, line = index + 1)) }
                    } else rules.add(parseAbp(text, source.sourceId, index + 1))
                } catch (e: IllegalArgumentException) {
                    skipped.add(SkippedFilterRule(source.sourceId, index + 1, e.message ?: "Unsupported rule",
                        source.format == FilterListFormat.ABP && text.startsWith("@@")))
                }
            }
            return DomainFilterRules(immutableMap(rules.groupBy { it.host.value }.mapValues { it.value.toList() }),
                rules.size, skipped.toList())
        }

        private fun parseAbp(raw: String, source: String, line: Int): Rule {
            val allow = raw.startsWith("@@")
            val text = if (allow) raw.substring(2) else raw
            require(text.startsWith("||")) { "Only domain-anchored ABP rules are supported" }
            val pieces = text.substring(2).split('$')
            require(pieces.size <= 2) { "Unsupported option syntax" }
            val pattern = pieces[0]
            require(pattern.none { it in "*#\\" || it.isWhitespace() }) { "Wildcards, cosmetics and escapes are unsupported" }
            val domain = pattern.takeWhile { it != '/' && it != '^' && it != '|' }
            val host = requireNotNull(ResourceHost.from(domain)) { "Invalid domain anchor" }
            val rest = pattern.substring(domain.length)
            require(rest == "^" || rest.startsWith('/')) { "Expected domain separator or literal path" }
            val endAnchor = rest.endsWith('|')
            val separator = rest.endsWith('^') && rest != "^"
            val path = if (rest == "^") "" else rest.removeSuffix("|").removeSuffix("^")
            require('^' !in path && '|' !in path) { "Embedded anchors are unsupported" }
            val includeTypes = mutableSetOf<FilterResourceType>()
            val excludeTypes = mutableSetOf<FilterResourceType>()
            val includeSites = mutableSetOf<ResourceHost>()
            val excludeSites = mutableSetOf<ResourceHost>()
            var thirdParty: Boolean? = null
            for (option in pieces.getOrNull(1)?.split(',').orEmpty()) {
                when {
                    option == "third-party" || option == "~third-party" -> {
                        val value = option == "third-party"
                        require(thirdParty == null || thirdParty == value) { "Contradictory party options" }
                        thirdParty = value
                    }
                    option.startsWith("domain=") -> {
                        for (entry in option.removePrefix("domain=").split('|')) {
                            val excluded = entry.startsWith('~')
                            val name = requireNotNull(ResourceHost.from(entry.removePrefix("~"))) { "Invalid page-domain restriction" }
                            if (excluded) excludeSites.add(name) else includeSites.add(name)
                        }
                    }
                    else -> {
                        val type = requireNotNull(typeOptions[option.removePrefix("~")]) { "Unsupported option: $option" }
                        if (option.startsWith('~')) excludeTypes.add(type) else includeTypes.add(type)
                    }
                }
            }
            require(includeTypes.intersect(excludeTypes).isEmpty()) { "Contradictory type options" }
            require(!(allow && FilterResourceType.DOCUMENT in includeTypes)) { "Page-wide document exceptions are unsupported" }
            return Rule(host, true, allow, path, endAnchor, separator, includeTypes.toSet(), excludeTypes.toSet(), thirdParty,
                includeSites.toSet(), excludeSites.toSet(), source, line)
        }

        private fun isHostOrChild(host: String, parent: String) = host == parent || host.endsWith(".$parent")
    }
}
