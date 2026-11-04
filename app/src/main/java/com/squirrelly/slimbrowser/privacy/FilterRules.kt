package com.squirrelly.slimbrowser.privacy

interface FilterRules : AutoCloseable {
    val acceptedRules: Int
    val skipped: List<SkippedFilterRule>
    val skippedRules: Int get() = skipped.size
    val canActivate: Boolean
    val hasScopedRules: Boolean get() = false
    val healthError: String? get() = null
    val compatibilityNotes: String? get() = null
    fun evaluate(request: FilterRequest): AdBlockRuleDecision
    fun evaluateFirstParty(request: FilterRequest): AdBlockRuleDecision = AdBlockRuleDecision(false)
    override fun close() {}
}

/** HOSTS keeps exact matching; all ABP parsing/precedence is delegated to upstream. */
class MaintainedFilterRules private constructor(internal val hosts: ExactHostsRules,
    internal val native: NativeFilterEngine?) : FilterRules {
    override val acceptedRules = hosts.acceptedRules + (native?.acceptedRules ?: 0)
    override val skipped = hosts.skipped + native?.skipped.orEmpty()
    override val skippedRules = hosts.skippedRules + (native?.skippedRules ?: 0)
    override val canActivate = hosts.canActivate && native?.canActivate != false
    override val hasScopedRules = native != null && native.acceptedRules > 0
    override val healthError get() = native?.healthError
    override val compatibilityNotes get() = native?.compatibilityNotes
    override fun evaluate(request: FilterRequest): AdBlockRuleDecision {
        check(canActivate)
        val result = native?.result(request)
        // A failed exception lookup must not turn a HOSTS block into overblocking.
        if (result?.failed == true) return AdBlockRuleDecision(false)
        if (result != null && (result.decision.blocked || result.exception)) return result.decision
        return hosts.evaluate(request)
    }
    override fun evaluateFirstParty(request: FilterRequest) = native?.evaluate(request) ?: AdBlockRuleDecision(false)
    override fun close() { native?.close() }
    companion object {
        internal fun restored(hosts: ExactHostsRules, native: NativeFilterEngine?): FilterRules =
            if (native == null) hosts else MaintainedFilterRules(hosts, native)
        fun compile(sources: List<FilterRuleInput>, validationOnly: Boolean = false): FilterRules {
            val hosts = ExactHostsRules.compile(sources.filter { it.format == FilterListFormat.HOSTS }, validationOnly)
            val abp = sources.filter { it.format == FilterListFormat.ABP }
            return if (abp.isEmpty()) hosts else MaintainedFilterRules(hosts, NativeFilterEngine.compile(abp, validationOnly))
        }
    }
}
