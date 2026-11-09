package com.squirrelly.slimbrowser.ui

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

/** Recognizes an inward swipe, then selects from fixed targets in viewport-local dp. */
internal class EdgeNavigationGesture {
    enum class Action { BACK, FORWARD, CANCEL }
    data class Regions(val left: Boolean, val width: Float, val top: Float, val bottom: Float,
                       val cancelY: Float, val forwardStart: Float, val forwardEnd: Float) {
        val edgeX: Float get() = xFromEdge(0f)
        val forwardNearWidth: Float get() = minOf(24f, width * 0.24f)
        val forwardFarWidth: Float get() = minOf(96f, width * 0.55f)
        fun xFromEdge(distance: Float) = if (left) distance else width - distance

        fun actionAt(x: Float, y: Float): Action {
            val inward = abs(x - edgeX)
            val vertical = y - cancelY
            if (inward * inward + vertical * vertical <= CANCEL_RADIUS_DP * CANCEL_RADIUS_DP) return Action.CANCEL
            val progress = (y - forwardStart) / (forwardEnd - forwardStart)
            if (progress !in 0f..1f) return Action.BACK
            val limit = forwardNearWidth + (forwardFarWidth - forwardNearWidth) * sqrt(progress)
            return if (inward <= limit) Action.FORWARD else Action.BACK
        }
    }
    data class Preview(val regions: Regions, val action: Action, val ready: Boolean, val cancelArmed: Boolean)

    private var startX = 0f
    private var startY = 0f
    private var width = 0f
    private var top = 0f
    private var bottom = 0f
    private var left = true
    private var active = false
    private var regions: Regions? = null
    private var action = Action.BACK
    private var ready = false
    private var furthestInward = 0f
    private var cancelArmed = false

    fun begin(x: Float, y: Float, width: Float, top: Float, bottom: Float): Boolean {
        cancel()
        if (width < 104f || bottom - top < CANCEL_RADIUS_DP * 2 || y !in top..bottom) return false
        left = when (x) {
            in 0f..EDGE_DP -> true
            in (width - EDGE_DP)..width -> false
            else -> return false
        }
        startX = x
        startY = y
        this.width = width
        this.top = top
        this.bottom = bottom
        regions = null
        action = Action.BACK
        ready = false
        furthestInward = 0f
        cancelArmed = false
        active = true
        return true
    }

    fun move(x: Float, y: Float): Preview? {
        if (!active) return null
        val inward = (x - startX) * if (left) 1 else -1
        furthestInward = max(furthestInward, inward)
        val vertical = y - startY
        val shown = regions ?: run {
            if (inward < -8 || (abs(vertical) > 16 && abs(vertical) > max(inward, 8f) * 1.732f)) {
                cancel()
                return null
            }
            if (inward < ENTRY_DP) return null
            createRegions(vertical * ENTRY_DP / inward).also { regions = it }
        }
        val hit = shown.actionAt(x, y)
        if (inward >= COMMIT_DP || hit == Action.FORWARD || furthestInward - inward >= 12f) cancelArmed = true
        action = if (hit == Action.CANCEL && !cancelArmed) Action.BACK else hit
        ready = action != Action.CANCEL && (inward >= COMMIT_DP || cancelArmed)
        return Preview(shown, action, ready, cancelArmed)
    }

    private fun createRegions(entryVertical: Float): Regions {
        val initialY = startY + entryVertical
        val preferDown = if (abs(entryVertical) >= 5f) entryVertical < 0 else initialY < (top + bottom) / 2
        val down = when {
            initialY - TARGET_SPACING_DP < top + TARGET_RADIUS_DP -> true
            initialY + TARGET_SPACING_DP > bottom - TARGET_RADIUS_DP -> false
            else -> preferDown
        }
        val rowTop = top + TARGET_RADIUS_DP + if (down) 0f else TARGET_SPACING_DP
        val rowBottom = bottom - TARGET_RADIUS_DP - if (down) TARGET_SPACING_DP else 0f
        val row = initialY.coerceIn(rowTop, rowBottom)
        val cancelY = row.coerceIn(top + CANCEL_RADIUS_DP, bottom - CANCEL_RADIUS_DP)
        val forwardEnd = if (down) bottom else top
        val forwardStart = if (down) minOf(row + 38f, bottom - 40f) else maxOf(row - 38f, top + 40f)
        return Regions(left, width, top, bottom, cancelY, forwardStart, forwardEnd)
    }

    fun finish(): Action? {
        val result = action.takeIf { active && ready }
        cancel()
        return result
    }

    fun cancel() { active = false }

    companion object {
        const val EDGE_DP = 24f
        private const val TARGET_RADIUS_DP = 24f
        const val CANCEL_RADIUS_DP = 60f
        private const val TARGET_SPACING_DP = 62f
        private const val ENTRY_DP = 24f
        private const val COMMIT_DP = 60f
    }
}
