package com.squirrelly.slimbrowser.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import com.squirrelly.slimbrowser.R
import com.squirrelly.slimbrowser.ui.EdgeNavigationGesture.Action
import com.squirrelly.slimbrowser.ui.EdgeNavigationGesture.Regions

/** Draws the same partition used by the gesture recognizer. Coordinates are in dp. */
class GestureRegionOverlay(context: Context, attrs: AttributeSet) : View(context, attrs) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var preview: EdgeNavigationGesture.Preview? = null
    private var available: Set<Action> = emptySet()
    private var paths: Map<Action, Path> = emptyMap()

    internal fun show(next: EdgeNavigationGesture.Preview, canBack: Boolean, canForward: Boolean) {
        if (preview?.regions != next.regions) paths = buildPaths(next.regions)
        preview = next
        contentDescription = context.getString(when (next.action) {
            Action.BACK -> R.string.gesture_back
            Action.FORWARD -> R.string.gesture_forward
            Action.CANCEL -> R.string.gesture_cancel
        })
        available = buildSet {
            if (canBack) add(Action.BACK)
            if (canForward) add(Action.FORWARD)
            if (next.cancelArmed) add(Action.CANCEL)
        }
        visibility = VISIBLE
        invalidate()
    }

    private fun buildPaths(region: Regions): Map<Action, Path> {
        val viewport = Path().apply { addRect(0f, region.top, region.width, region.bottom, Path.Direction.CW) }
        val cancel = Path().apply {
            addCircle(region.edgeX, region.cancelY, EdgeNavigationGesture.CANCEL_RADIUS_DP, Path.Direction.CW)
            op(viewport, Path.Op.INTERSECT)
        }
        val forward = Path().apply {
            val nearX = region.xFromEdge(region.forwardNearWidth)
            moveTo(region.edgeX, region.forwardStart)
            lineTo(nearX, region.forwardStart)
            // Inward travel is linear and vertical travel grows quadratically, like a thumb arc.
            quadTo((nearX + region.xFromEdge(region.forwardFarWidth)) / 2, region.forwardStart,
                region.xFromEdge(region.forwardFarWidth), region.forwardEnd)
            lineTo(region.edgeX, region.forwardEnd)
            close()
            op(cancel, Path.Op.DIFFERENCE)
        }
        val back = Path(viewport).apply {
            op(cancel, Path.Op.DIFFERENCE)
            op(forward, Path.Op.DIFFERENCE)
        }
        return mapOf(Action.BACK to back, Action.FORWARD to forward, Action.CANCEL to cancel)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val current = preview ?: return
        val density = resources.displayMetrics.density
        val save = canvas.save()
        canvas.scale(density, density)
        for (action in Action.entries) if (action != current.action) drawRegion(canvas, current, action)
        drawRegion(canvas, current, current.action)
        canvas.restoreToCount(save)
    }

    private fun drawRegion(canvas: Canvas, current: EdgeNavigationGesture.Preview, action: Action) {
        val path = paths.getValue(action)
        val region = current.regions
        val active = action == current.action
        val color = when (action) {
            Action.BACK -> 0x006EA8FF
            Action.FORWARD -> 0x005CE4CA
            Action.CANCEL -> 0x00FF7272
        }
        val labelX = region.xFromEdge(when (action) {
            Action.BACK -> region.width * 0.48f
            Action.FORWARD -> region.forwardFarWidth * 0.5f
            Action.CANCEL -> 28f
        })
        val labelY = when (action) {
            Action.FORWARD -> region.forwardStart + (region.forwardEnd - region.forwardStart) * 0.76f
            else -> region.cancelY
        }
        paint.style = Paint.Style.FILL
        if (active) {
            paint.shader = RadialGradient(labelX, labelY, if (action == Action.CANCEL) 84f else 170f,
                color or 0xE6000000.toInt(), color or 0x72000000, Shader.TileMode.CLAMP)
            canvas.drawPath(path, paint)
            paint.shader = null
        } else {
            paint.color = color or 0x38000000
            canvas.drawPath(path, paint)
        }
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = if (active) 2.5f else 1f
        paint.color = color or (if (active) 0xFF000000.toInt() else 0x70000000)
        canvas.drawPath(path, paint)
        paint.style = Paint.Style.FILL
        paint.textAlign = Paint.Align.CENTER
        paint.textSize = 13f * resources.configuration.fontScale
        val label = context.getString(when (action) {
            Action.BACK -> if (action in available) R.string.gesture_back else R.string.gesture_back_unavailable
            Action.FORWARD -> if (action in available) R.string.gesture_forward else R.string.gesture_forward_unavailable
            Action.CANCEL -> R.string.gesture_cancel
        })
        val halfWidth = paint.measureText(label) / 2 + 6f
        val centerX = labelX.coerceIn(halfWidth, maxOf(halfWidth, region.width - halfWidth))
        val halfHeight = (paint.descent() - paint.ascent()) / 2 + 3f
        val centerY = labelY.coerceIn(region.top + halfHeight, maxOf(region.top + halfHeight, region.bottom - halfHeight))
        paint.color = 0xEA101820.toInt()
        canvas.drawRoundRect(centerX - halfWidth, centerY - halfHeight,
            centerX + halfWidth, centerY + halfHeight, 6f, 6f, paint)
        paint.color = if (active) 0xFFFFFFFF.toInt() else color or 0xFF000000.toInt()
        canvas.drawText(label, centerX, centerY - (paint.ascent() + paint.descent()) / 2, paint)
    }
}
