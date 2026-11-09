package com.squirrelly.slimbrowser.ui.bottomscreen

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.text.format.DateUtils
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import com.squirrelly.slimbrowser.R
import com.squirrelly.slimbrowser.ui.bottomscreen.BrowserPlayback.Action

internal class PlaybackModule(private val playback: BrowserPlayback) : BottomScreenModule {
    override val id = "playback"
    override val titleRes = R.string.bottom_screen_playback

    override fun createView(
        context: Context,
        parent: ViewGroup,
        lifecycleOwner: LifecycleOwner,
        services: BottomScreenServices
    ): View {
        val panel = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val status = TextView(context).apply {
            setTextColor(androidx.core.content.ContextCompat.getColorStateList(context, R.color.settings_text))
            setText(R.string.playback_unavailable)
        }
        panel.addView(status)
        val time = TextView(context).apply { setTextColor(status.textColors) }
        panel.addView(time)
        val timeline = SeekBar(context).apply {
            max = 10000
            isEnabled = false
            contentDescription = context.getString(R.string.playback_timeline)
        }
        panel.addView(timeline)
        val row = LinearLayout(context)
        panel.addView(row)
        val fineRow = LinearLayout(context)
        panel.addView(fineRow)
        fun button(label: Int, container: LinearLayout = row): Button = Button(context).apply {
            setText(label)
            isEnabled = false
            container.addView(this, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }
        val back = button(R.string.playback_back)
        val toggle = button(R.string.playback_play)
        val forward = button(R.string.playback_forward)
        val fineBack = button(R.string.playback_fine_back, fineRow)
        val speed = button(R.string.playback_speed, fineRow)
        val fineForward = button(R.string.playback_fine_forward, fineRow)
        val handler = Handler(Looper.getMainLooper())
        var generation = 0
        var bounds: ClosedFloatingPointRange<Double>? = null
        var dragBounds: ClosedFloatingPointRange<Double>? = null

        fun showTime(position: Double, range: ClosedFloatingPointRange<Double>) {
            time.text = context.getString(R.string.playback_time,
                DateUtils.formatElapsedTime(position.toLong()), DateUtils.formatElapsedTime(range.endInclusive.toLong()))
        }

        fun render(state: BrowserPlayback.State?) {
            status.setText(when {
                state?.paused == null && state?.inaccessibleFrame == true -> R.string.playback_frame_unavailable
                state?.paused == null -> R.string.playback_unavailable
                state.paused == true -> R.string.playback_paused
                else -> R.string.playback_playing
            })
            toggle.setText(if (state?.paused == false) R.string.playback_pause else R.string.playback_play)
            toggle.isEnabled = state?.paused != null
            back.isEnabled = state?.canSeek == true
            forward.isEnabled = back.isEnabled
            fineBack.isEnabled = back.isEnabled
            fineForward.isEnabled = back.isEnabled
            speed.isEnabled = state?.speed != null
            speed.text = state?.speed?.let { context.getString(R.string.playback_speed_value, it) }
                ?: context.getString(R.string.playback_speed)
            val start = state?.start
            val end = state?.end
            val position = state?.position
            bounds = if (start != null && end != null && end > start && position != null) start..end else null
            timeline.isEnabled = bounds != null
            if (bounds == null) dragBounds = null
            if (dragBounds == null) {
                val range = bounds
                if (range != null && position != null) {
                    showTime(position, range)
                    timeline.progress = (((position - range.start) / (range.endInclusive - range.start))
                        .coerceIn(0.0, 1.0) * timeline.max).toInt()
                } else {
                    time.text = ""
                    timeline.progress = 0
                }
            }
        }

        fun refresh(action: Action, value: Double? = null) {
            val request = ++generation
            playback.update(action, value) { state ->
                if (request == generation && lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                    render(state)
                }
            }
        }

        val poll = object : Runnable {
            override fun run() {
                refresh(Action.STATUS)
                handler.postDelayed(this, 1000)
            }
        }
        back.setOnClickListener { refresh(Action.BACK) }
        toggle.setOnClickListener { refresh(Action.TOGGLE) }
        forward.setOnClickListener { refresh(Action.FORWARD) }
        fineBack.setOnClickListener { refresh(Action.FINE_BACK) }
        fineForward.setOnClickListener { refresh(Action.FINE_FORWARD) }
        speed.setOnClickListener {
            android.widget.PopupMenu(context, speed).apply {
                BrowserPlayback.speeds.forEachIndexed { index, rate ->
                    menu.add(0, index, index, context.getString(R.string.playback_speed_value, rate))
                }
                setOnMenuItemClickListener {
                    refresh(Action.SPEED, BrowserPlayback.speeds[it.itemId])
                    true
                }
                show()
            }
        }
        fun positionAt(progress: Int, range: ClosedFloatingPointRange<Double>) =
            range.start + (range.endInclusive - range.start) * progress / timeline.max

        timeline.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onStartTrackingTouch(seekBar: SeekBar) { dragBounds = bounds }

            override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                val range = dragBounds ?: bounds ?: return
                val position = positionAt(progress, range)
                showTime(position, range)
                if (dragBounds == null) refresh(Action.SEEK, position)
            }

            override fun onStopTrackingTouch(seekBar: SeekBar) {
                val range = dragBounds ?: return
                dragBounds = null
                refresh(Action.SEEK, positionAt(seekBar.progress, range))
            }
        })
        lifecycleOwner.lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) { handler.post(poll) }
            override fun onStop(owner: LifecycleOwner) {
                handler.removeCallbacks(poll)
                generation++
                playback.clearFrameTarget()
                render(null)
            }
        })
        return ScrollView(context).apply { addView(panel) }
    }
}
