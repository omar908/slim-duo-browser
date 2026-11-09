package com.squirrelly.slimbrowser.ui.bottomscreen

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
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
        val row = LinearLayout(context)
        panel.addView(row)
        fun button(label: Int): Button = Button(context).apply {
            setText(label)
            isEnabled = false
            row.addView(this, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }
        val back = button(R.string.playback_back)
        val toggle = button(R.string.playback_play)
        val forward = button(R.string.playback_forward)
        val handler = Handler(Looper.getMainLooper())
        var generation = 0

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
        }

        fun refresh(action: Action) {
            val request = ++generation
            playback.update(action) { state ->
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
        lifecycleOwner.lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) { handler.post(poll) }
            override fun onStop(owner: LifecycleOwner) {
                handler.removeCallbacks(poll)
                generation++
                playback.clearFrameTarget()
                render(null)
            }
        })
        return panel
    }
}
