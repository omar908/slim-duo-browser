# Prioritized product backlog

This backlog follows the [purpose and principles](purpose_and_principles.md). The current
WebView browser is the working baseline: the AdBlock rework has already substantially
improved the browsing experience in user testing. This is a direction for discussion and
incremental work, not a commitment to implement every possible feature.

## Active priorities

Work in this order, refining scope through discussion and observed device behavior.

| Priority | Focus | Desired outcome and initial scope |
| --- | --- | --- |
| 1 | Everyday browsing UX review | Identify and refine friction in navigation, tabs, address/search entry, back behavior, playback and fullscreen on Pixel and Thor. Use the current app as the baseline; measure specific issues as they arise. |
| 2 | Unexpected redirects and popups | Diagnose rare unwanted cross-site navigation, then address its causes while preserving intentional links, login and player flows. Start with bounded navigation diagnostics that distinguish popups, redirects and user actions. Do not assume full NoScript is required or add blanket confirmation for every cross-site navigation. |
| 3 | Second-screen refinement | Improve Links, module switching and background/foreground restoration on Thor while preserving a complete single-screen experience. Include outstanding Thor panel validation. |
| 4 | Site recovery and control clarity | Make active settings understandable and temporary site recovery straightforward. Preserve independent AdBlock and NoScript controls and clearly distinguish saved from temporary choices. |

## Requirements across every step

Reliability and performance are continuing acceptance requirements, not a later backlog phase.
Preserve working filtering, site compatibility, responsiveness, session behavior and incognito
isolation as each priority advances. Use regression checks appropriate to the change and
validate relevant behavior on Pixel/Thor. Concrete regressions become explicit work items
when observed; do not expand this into an unbounded optimization or measurement project.

## Candidate, deferred and paused work

| Status | Work | Revisit condition |
| --- | --- | --- |
| Candidate | Exception-aware cosmetic filtering | Evaluate its browsing benefit and implementation cost before scheduling. Ordinary selectors/exceptions do not imply a commitment to procedural filtering or scriptlets. |
| Deferred | Deeper NoScript execution controls | Revisit for a demonstrated browsing problem that existing filtering, page-level JavaScript controls or targeted navigation handling cannot adequately address. Existing supported controls remain available and maintained. |
| Paused | GeckoView policy lab and engine evaluation | Retain the isolated prototype and findings on `codex/geckoview-policy-lab`. Resume only after the active work is addressed and an explicit reconsideration. WebView remains the production foundation; no engine migration is scheduled. |

Historical technical plans may describe additional possibilities. Their presence does not
override the statuses or priorities here. Keep observed problems, proposed ideas and committed
implementation scope distinct as this backlog evolves.
