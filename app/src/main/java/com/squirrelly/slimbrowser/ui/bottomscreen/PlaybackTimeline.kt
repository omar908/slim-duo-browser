package com.squirrelly.slimbrowser.ui.bottomscreen

import android.content.Context
import android.text.format.DateUtils
import android.view.MotionEvent
import android.view.View
import android.widget.SeekBar
import androidx.appcompat.widget.AppCompatSeekBar
import com.squirrelly.slimbrowser.R

internal class PlaybackTimeline(
    context: Context,
    private val onSeek: (Double) -> Unit,
    private val onPreview: (String?) -> Unit
) : AppCompatSeekBar(context) {
    private var bounds: ClosedFloatingPointRange<Double>? = null
    private var dragBounds: ClosedFloatingPointRange<Double>? = null
    private var drag: PlaybackScrubGesture? = null
    private var playbackPosition: Double? = null
    private var dragStartPosition: Double? = null
    private var lastState: BrowserPlayback.State? = null

    init {
        max = 10000
        isEnabled = false
        contentDescription = context.getString(R.string.playback_timeline)
        val timeline = this
        fun positionAt(progress: Int, range: ClosedFloatingPointRange<Double>) =
            range.start + (range.endInclusive - range.start) * progress / timeline.max

        setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onStartTrackingTouch(seekBar: SeekBar) = Unit

            override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                val range = bounds ?: return
                val position = positionAt(progress, range)

                onSeek(position)
            }

            override fun onStopTrackingTouch(seekBar: SeekBar) = Unit
        })
        setOnTouchListener { _, event ->
            val trackWidth = (timeline.width - timeline.paddingLeft - timeline.paddingRight).coerceAtLeast(1)
            val trackX = (event.x - timeline.paddingLeft) / trackWidth
            val fraction = if (timeline.layoutDirection == View.LAYOUT_DIRECTION_RTL) 1f - trackX else trackX
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    dragBounds = bounds ?: return@setOnTouchListener false
                    dragStartPosition = playbackPosition
                    drag = PlaybackScrubGesture(fraction, event.y, 32 * context.resources.displayMetrics.density)
                    timeline.parent.requestDisallowInterceptTouchEvent(true)
                    timeline.isPressed = true
                }
                MotionEvent.ACTION_MOVE -> drag?.move(fraction, event.y)
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> {
                    val range = dragBounds
                    val gesture = drag
                    drag = null
                    dragBounds = null
                    dragStartPosition = null
                    onPreview(null)
                    timeline.isPressed = false
                    timeline.parent.requestDisallowInterceptTouchEvent(false)
                    if (event.actionMasked == MotionEvent.ACTION_UP && range != null && gesture != null) {
                        timeline.performClick()
                        onSeek(positionAt(timeline.progress, range))
                    } else update(lastState)
                }
            }
            val gesture = drag
            val range = dragBounds
            if (gesture != null && range != null) {
                timeline.progress = (gesture.position * timeline.max).toInt()
                val position = positionAt(timeline.progress, range)
                val targetTime = DateUtils.formatElapsedTime(position.toLong())
                var preview = targetTime
                dragStartPosition?.let { start ->
                    val offset = position - start
                    val elapsed = DateUtils.formatElapsedTime(kotlin.math.round(kotlin.math.abs(offset)).toLong())
                    val sign = if (offset < 0) "−" else "+"
                    preview = context.getString(R.string.playback_scrub_offset, targetTime, sign, elapsed)
                }
                if (gesture.fine) preview = context.getString(R.string.playback_fine_time, preview)
                onPreview(preview)
            }
            true
        }
    }

    fun update(state: BrowserPlayback.State?) {
        lastState = state
        val start = state?.start
        val end = state?.end
        val position = state?.position
        playbackPosition = position
        val range = if (start != null && end != null && end > start && position != null) start..end else null
        bounds = range
        isEnabled = range != null
        if (range == null) {
            if (drag != null) {
                parent?.requestDisallowInterceptTouchEvent(false)
                isPressed = false
                onPreview(null)
            }
            dragBounds = null
            drag = null
        }
        if (dragBounds == null) {
            progress = if (range != null && position != null) {
                (((position - range.start) / (range.endInclusive - range.start)).coerceIn(0.0, 1.0) * max).toInt()
            } else 0
        }
    }
}
