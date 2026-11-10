package com.squirrelly.slimbrowser.ui.bottomscreen

import android.content.Context
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.format.DateUtils
import android.view.MotionEvent
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import com.squirrelly.slimbrowser.R
import com.squirrelly.slimbrowser.ui.bottomscreen.BrowserPlayback.Action

internal class PlaybackModule(
    private val playback: BrowserPlayback,
    private val isFullscreen: () -> Boolean = { false },
    private val exitFullscreen: () -> Unit = {},
    private val browserWindow: Window? = null
) : BottomScreenModule {
    override val id = "playback"
    override val titleRes = R.string.bottom_screen_playback

    override fun createView(
        context: Context,
        parent: ViewGroup,
        lifecycleOwner: LifecycleOwner,
        services: BottomScreenServices
    ): View {
        val themedContext = moduleThemeContext(context)
        val panel = LinearLayout(themedContext).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(androidx.core.content.ContextCompat.getColor(themedContext, R.color.module_surface))
        }
        val dp = themedContext.resources.displayMetrics.density
        val inset = (12 * dp).toInt()
        panel.setPadding(inset, inset, inset, inset)
        val preview = TextView(themedContext).apply {
            visibility = View.GONE
            textSize = 28f
            gravity = Gravity.CENTER
            setTextColor(android.graphics.Color.WHITE)
            setBackgroundColor(0xDD000000.toInt())
            setPadding((20 * dp).toInt(), (8 * dp).toInt(), (20 * dp).toInt(), (8 * dp).toInt())
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        val status = TextView(themedContext).apply {
            setTextColor(androidx.core.content.ContextCompat.getColorStateList(themedContext, R.color.module_on_surface))
            setText(R.string.playback_unavailable)
            textSize = 14f
        }
        panel.addView(status)
        val time = TextView(themedContext).apply {
            setTextColor(status.textColors)
            minLines = 1
            textSize = 20f
        }
        val timeline = SeekBar(themedContext).apply {
            max = 10000
            isEnabled = false
            contentDescription = themedContext.getString(R.string.playback_timeline)
        }
        panel.addView(timeline)
        panel.addView(time, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val row = LinearLayout(themedContext)
        row.gravity = Gravity.CENTER_VERTICAL
        panel.addView(row)
        val fineRow = LinearLayout(themedContext)
        panel.addView(fineRow)
        fun button(label: Int, container: LinearLayout = row): Button = com.google.android.material.button.MaterialButton(themedContext).apply {
            setText(label)
            isEnabled = false
            isAllCaps = false
            cornerRadius = (24 * dp).toInt()
            minimumHeight = (48 * dp).toInt()
            container.addView(this, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = (3 * dp).toInt()
                marginEnd = (3 * dp).toInt()
            })
        }
        val back = button(R.string.playback_back)
        val toggle = button(R.string.playback_play)
        toggle.layoutParams = LinearLayout.LayoutParams(0, (68 * dp).toInt(), 2f)
        toggle.textSize = 20f
        toggle.isAllCaps = false
        toggle.setTextColor(android.graphics.Color.WHITE)
        fun actionTint(color: Int) =
            android.content.res.ColorStateList(
                arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf()),
                intArrayOf(0xFF555B65.toInt(), color)
            )
        val playTint = actionTint(0xFF244B91.toInt())
        val pauseTint = actionTint(0xFF215A52.toInt())
        toggle.backgroundTintList = playTint
        val forward = button(R.string.playback_forward)
        val fineBack = button(R.string.playback_fine_back, fineRow)
        val speed = button(R.string.playback_speed, fineRow)
        val fineForward = button(R.string.playback_fine_forward, fineRow)
        val fullscreenRow = LinearLayout(themedContext)
        panel.addView(fullscreenRow)
        val fullscreen = button(R.string.playback_fullscreen, fullscreenRow)
        val mute = button(R.string.playback_mute, fullscreenRow)
        val mutedTint = actionTint(0xFF8B401E.toInt())
        val unmutedTint = actionTint(0xFF39465A.toInt())
        mute.setTextColor(android.graphics.Color.WHITE)
        browserWindow?.let { window ->
            val adjustments = button(R.string.playback_adjustments, fullscreenRow)
            adjustments.isEnabled = true
            val sliders = LinearLayout(themedContext).apply {
                orientation = LinearLayout.VERTICAL
                visibility = View.GONE
            }
            panel.addView(sliders)
            val audio = themedContext.getSystemService(AudioManager::class.java)
            val stream = AudioManager.STREAM_MUSIC
            val minimum = if (Build.VERSION.SDK_INT >= 28) audio.getStreamMinVolume(stream) else 0
            val wheels = LinearLayout(themedContext).apply { orientation = LinearLayout.VERTICAL }
            sliders.addView(wheels)
            val volumeSteps = audio.getStreamMaxVolume(stream) - minimum
            val brightness = addPercentWheel(wheels, R.string.playback_brightness) { percent ->
                window.attributes = window.attributes.apply { screenBrightness = percent.coerceAtLeast(1) / 100f }
            }
            wheels.addView(View(themedContext).apply {
                setBackgroundColor(status.textColors.defaultColor)
                alpha = 0.3f
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp.toInt().coerceAtLeast(1)))
            val volume = addPercentWheel(wheels, R.string.playback_media_volume) { percent ->
                val level = kotlin.math.round(volumeSteps * percent / 100.0).toInt()
                audio.setStreamVolume(stream, minimum + level, 0)
            }
            volume.isEnabled = !audio.isVolumeFixed && volumeSteps > 0
            fun syncBrightness() {
                val override = window.attributes.screenBrightness
                val fraction = if (override >= 0f) override.toDouble()
                else Settings.System.getInt(themedContext.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128) / 255.0
                brightness.value = kotlin.math.round(fraction * 20).toInt().coerceIn(0, 20)
            }
            sliders.addView(Button(themedContext).apply {
                setText(R.string.playback_system_brightness)
                setOnClickListener {
                    window.attributes = window.attributes.apply {
                        screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                    }
                    syncBrightness()
                }
            })
            adjustments.setOnClickListener {
                if (sliders.visibility == View.VISIBLE) sliders.visibility = View.GONE
                else {
                    syncBrightness()
                    if (volumeSteps > 0) {
                        volume.value = kotlin.math.round((audio.getStreamVolume(stream) - minimum) * 20.0 / volumeSteps)
                            .toInt().coerceIn(0, 20)
                    }
                    sliders.visibility = View.VISIBLE
                }
            }
        }
        val diagnosticsToggle = com.google.android.material.button.MaterialButton(themedContext, null,
            com.google.android.material.R.attr.materialButtonOutlinedStyle).apply { setText(R.string.playback_show_diagnostics) }
        val diagnostics = TextView(themedContext).apply {
            setTextColor(status.textColors)
            visibility = View.GONE
        }
        panel.addView(diagnosticsToggle)
        panel.addView(diagnostics)
        var latestCounts: Pair<Long, Long>? = null
        var baseline: Pair<Long, Long>? = null
        val resetDiagnostics = Button(themedContext).apply {
            setText(R.string.playback_reset_diagnostics)
            visibility = View.GONE
        }
        panel.addView(resetDiagnostics)
        diagnosticsToggle.setOnClickListener {
            val show = diagnostics.visibility != View.VISIBLE
            diagnostics.visibility = if (show) View.VISIBLE else View.GONE
            resetDiagnostics.visibility = diagnostics.visibility
            diagnosticsToggle.setText(if (show) R.string.playback_hide_diagnostics else R.string.playback_show_diagnostics)
        }
        val handler = Handler(Looper.getMainLooper())
        var generation = 0
        var bounds: ClosedFloatingPointRange<Double>? = null
        var dragBounds: ClosedFloatingPointRange<Double>? = null
        var drag: PlaybackScrubGesture? = null
        var playbackPosition: Double? = null
        var dragStartPosition: Double? = null

        fun showTime(position: Double, range: ClosedFloatingPointRange<Double>) {
            time.text = themedContext.getString(R.string.playback_time,
                DateUtils.formatElapsedTime(position.toLong()), DateUtils.formatElapsedTime(range.endInclusive.toLong()))
        }

        fun render(state: BrowserPlayback.State?) {
            val dropped = state?.droppedFrames
            val total = state?.totalFrames
            val buffered = state?.bufferedAhead
            latestCounts = if (dropped != null && total != null) dropped to total else null
            val countsAtReset = baseline
            if (countsAtReset != null && dropped != null && total != null &&
                (dropped < countsAtReset.first || total < countsAtReset.second)) baseline = null
            diagnostics.text = listOf(
                if (dropped != null && total != null) themedContext.getString(R.string.playback_dropped_frames,
                    dropped - (baseline?.first ?: 0L), total - (baseline?.second ?: 0L))
                else themedContext.getString(R.string.playback_frames_unavailable),
                if (buffered != null) themedContext.getString(R.string.playback_buffered_ahead, buffered)
                else themedContext.getString(R.string.playback_buffer_unavailable)
            ).joinToString("\n")
            status.setText(when {
                state?.paused == null && state?.inaccessibleFrame == true -> R.string.playback_frame_unavailable
                state?.paused == null -> R.string.playback_unavailable
                state.paused == true -> R.string.playback_paused
                else -> R.string.playback_playing
            })
            toggle.setText(if (state?.paused == false) R.string.playback_pause else R.string.playback_play)
            toggle.backgroundTintList = if (state?.paused == false) pauseTint else playTint
            toggle.isEnabled = state?.paused != null
            back.isEnabled = state?.canSeek == true
            forward.isEnabled = back.isEnabled
            fineBack.isEnabled = back.isEnabled
            fineForward.isEnabled = back.isEnabled
            speed.isEnabled = state?.speed != null
            mute.isEnabled = state?.muted != null
            mute.setText(if (state?.muted == true) R.string.playback_unmute else R.string.playback_mute)
            mute.backgroundTintList = if (state?.muted == true) mutedTint else unmutedTint
            val fullscreenActive = isFullscreen()
            fullscreen.setText(if (fullscreenActive) R.string.playback_exit_fullscreen else R.string.playback_fullscreen)
            fullscreen.isEnabled = fullscreenActive || state?.paused != null
            speed.text = state?.speed?.let { themedContext.getString(R.string.playback_speed_value, it) }
                ?: themedContext.getString(R.string.playback_speed)
            val start = state?.start
            val end = state?.end
            val position = state?.position
            playbackPosition = position
            bounds = if (start != null && end != null && end > start && position != null) start..end else null
            timeline.isEnabled = bounds != null
            if (bounds == null) {
                dragBounds = null
                drag = null
                preview.visibility = View.GONE
            }
            if (dragBounds == null) {
                time.gravity = Gravity.START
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
        resetDiagnostics.setOnClickListener {
            baseline = latestCounts
            diagnostics.text = themedContext.getString(R.string.playback_diagnostics_reset)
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
        mute.setOnClickListener { refresh(Action.TOGGLE_MUTE) }
        fullscreen.setOnClickListener {
            if (isFullscreen()) {
                exitFullscreen()
                refresh(Action.STATUS)
            } else {
                refresh(Action.FULLSCREEN)
                handler.postDelayed({
                    if (!isFullscreen() && lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                        android.widget.Toast.makeText(themedContext, R.string.playback_fullscreen_tap, android.widget.Toast.LENGTH_SHORT).show()
                    }
                }, 500)
            }
        }
        speed.setOnClickListener {
            android.widget.PopupMenu(themedContext, speed).apply {
                BrowserPlayback.speeds.forEachIndexed { index, rate ->
                    menu.add(0, index, index, themedContext.getString(R.string.playback_speed_value, rate))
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
            override fun onStartTrackingTouch(seekBar: SeekBar) = Unit

            override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                val range = bounds ?: return
                val position = positionAt(progress, range)
                showTime(position, range)
                refresh(Action.SEEK, position)
            }

            override fun onStopTrackingTouch(seekBar: SeekBar) = Unit
        })
        timeline.setOnTouchListener { _, event ->
            val trackWidth = (timeline.width - timeline.paddingLeft - timeline.paddingRight).coerceAtLeast(1)
            val trackX = (event.x - timeline.paddingLeft) / trackWidth
            val fraction = if (timeline.layoutDirection == View.LAYOUT_DIRECTION_RTL) 1f - trackX else trackX
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    dragBounds = bounds ?: return@setOnTouchListener false
                    dragStartPosition = playbackPosition
                    drag = PlaybackScrubGesture(fraction, event.y, 32 * themedContext.resources.displayMetrics.density)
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
                    preview.visibility = View.GONE
                    timeline.isPressed = false
                    timeline.parent.requestDisallowInterceptTouchEvent(false)
                    if (event.actionMasked == MotionEvent.ACTION_UP && range != null && gesture != null) {
                        timeline.performClick()
                        refresh(Action.SEEK, positionAt(timeline.progress, range))
                    } else refresh(Action.STATUS)
                }
            }
            val gesture = drag
            val range = dragBounds
            if (gesture != null && range != null) {
                timeline.progress = (gesture.position * timeline.max).toInt()
                val position = positionAt(timeline.progress, range)
                val targetTime = DateUtils.formatElapsedTime(position.toLong())
                preview.text = targetTime
                dragStartPosition?.let { start ->
                    val offset = position - start
                    val elapsed = DateUtils.formatElapsedTime(kotlin.math.round(kotlin.math.abs(offset)).toLong())
                    val sign = if (offset < 0) "−" else "+"
                    preview.text = themedContext.getString(R.string.playback_scrub_offset, targetTime, sign, elapsed)
                }
                if (gesture.fine) preview.text = themedContext.getString(R.string.playback_fine_time, preview.text)
                preview.visibility = View.VISIBLE
            }
            true
        }
        lifecycleOwner.lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) { handler.post(poll) }
            override fun onStop(owner: LifecycleOwner) {
                handler.removeCallbacks(poll)
                generation++
                playback.clearFrameTarget()
                render(null)
            }
        })
        return FrameLayout(themedContext).apply {
            addView(ScrollView(themedContext).apply { addView(panel) }, FrameLayout.LayoutParams(-1, -1))
            addView(preview, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
                bottomMargin = (12 * dp).toInt()
            })
        }
    }

    private fun addPercentWheel(panel: LinearLayout, label: Int, update: (Int) -> Unit) =
        PlaybackPercentWheel(panel.context, label, update).also { panel.addView(it) }
}
