package com.squirrelly.slimbrowser.privacy

/** Opt-in preset derived from the maintainer's tested Reddit app-prompt hides. */
object RedditPageFix {
    const val ORIGIN = "https://www.reddit.com"
    // The complete nine-rule combination copied from the maintainer's tested Pixel setup.
    // Keep the saved paths as-is; this is opt-in and exact-origin, not a global annoyance list.
    val rules: List<SavedHideRule> = listOf(
        listOf("div#configured-xpromo-e3a2efa4_e1ac_11f1_a1ee_dad18a81ba75", "div.dialog-overlay"),
        listOf("a.app-link"),
        listOf("img.m-0.rounded-4"),
        listOf("p.text-body-1"),
        listOf("div.flex.gap-md"),
        listOf("h1.text-title-1"),
        listOf("div#configured-xpromo-d7677970_dd77_11f1_a8d2_8689a1946182", "div.dialog-overlay"),
        listOf("rpl-modal-card.bg-transparent"),
        listOf("div.rpl-bottom-sheet.configured-xpromo", "div.dialog-overlay")
    ).map { requireNotNull(SavedHideRule.from(it)) }

    fun supports(site: SiteKey?): Boolean = site?.origin == ORIGIN

    fun isApplied(site: SiteKey?, state: SavedHideSite): Boolean =
        supports(site) && state.enabled && state.restoreInteraction && state.rules.containsAll(rules)

    /** Returns false without writing when already applied; existing manual rules are retained. */
    fun apply(store: SavedElementHides, site: SiteKey): Boolean {
        require(supports(site)) { "Reddit fix is only available for $ORIGIN" }
        if (isApplied(site, store.site(site))) return false
        // The shared store validates capacity and commits atomically, deduplicating identical rules.
        store.mergeActions(site, rules, restoreInteraction = true)
        return true
    }
}
