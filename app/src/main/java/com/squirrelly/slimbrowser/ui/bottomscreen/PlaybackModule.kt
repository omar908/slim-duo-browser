package com.squirrelly.slimbrowser.ui.bottomscreen

import android.content.Context
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.format.DateUtils
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.rememberNestedScrollInteropConnection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.savedstate.SavedStateRegistryOwner
import com.squirrelly.slimbrowser.R
import com.squirrelly.slimbrowser.ui.bottomscreen.BrowserPlayback.Action
import kotlin.math.roundToInt

internal class PlaybackModule(
    private val playback: BrowserPlayback,
    private val savedStateOwner: SavedStateRegistryOwner,
    private val isFullscreen: () -> Boolean = { false },
    private val exitFullscreen: () -> Unit = {},
    private val browserWindow: Window? = null
) : BottomScreenModule {
    override val id = "playback"
    override val titleRes = R.string.bottom_screen_playback
    override val iconRes = R.drawable.ic_play_circle

    override fun createView(context: Context, parent: ViewGroup, lifecycleOwner: LifecycleOwner,
                            services: BottomScreenServices): View {
        val handler = Handler(Looper.getMainLooper())
        var state by mutableStateOf<BrowserPlayback.State?>(null)
        var fullscreen by mutableStateOf(isFullscreen())
        var generation = 0
        fun refresh(action: Action, value: Double? = null) {
            val request = ++generation
            playback.update(action, value) { result ->
                if (request == generation && lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                    state = result
                    fullscreen = isFullscreen()
                }
            }
        }

        val poll = object : Runnable {
            override fun run() {
                refresh(Action.STATUS)
                handler.postDelayed(this, 1000)
            }
        }
        lifecycleOwner.lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) { handler.post(poll) }
            override fun onStop(owner: LifecycleOwner) {
                handler.removeCallbacks(poll)
                generation++
                playback.clearFrameTarget()
                state = null
            }
        })

        return moduleComposeView(context, id, lifecycleOwner, savedStateOwner) {
            PlaybackPanel(state, fullscreen, browserWindow, playback.resumeRecovery, ::refresh) {
                if (isFullscreen()) {
                    exitFullscreen()
                    fullscreen = isFullscreen()
                    refresh(Action.STATUS)
                } else {
                    refresh(Action.FULLSCREEN)
                    handler.postDelayed({
                        if (!isFullscreen() && lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                            Toast.makeText(context, R.string.playback_fullscreen_tap, Toast.LENGTH_SHORT).show()
                        }
                    }, 500)
                }
            }
        }
    }
}

@Composable
private fun PlaybackPanel(
    state: BrowserPlayback.State?,
    fullscreen: Boolean,
    browserWindow: Window?,
    recovery: PlaybackResumeRecovery,
    dispatch: (Action, Double?) -> Unit,
    toggleFullscreen: () -> Unit
) {
    val playing = state?.paused == false
    val seekEnabled = state?.canSeek == true
    var preview by remember { mutableStateOf<String?>(null) }
    var speedMenu by remember { mutableStateOf(false) }
    var qualityMenu by remember { mutableStateOf(false) }
    var captionsMenu by remember { mutableStateOf(false) }
    var adjustment by remember { mutableStateOf<PlaybackAdjustment?>(null) }
    val (playInteraction, playPressed) = rememberModuleButtonFeedback()
    val (muteInteraction, mutePressed) = rememberModuleButtonFeedback()
    val seek = { position: Double -> dispatch(Action.SEEK, position) }
    val showPreview = { text: String? -> preview = text }

    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize()
                .nestedScroll(rememberNestedScrollInteropConnection())
                .verticalScroll(rememberScrollState())
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (state?.paused == null) {
                val message = if (state?.inaccessibleFrame == true) R.string.playback_frame_unavailable
                    else R.string.playback_unavailable
                Text(stringResource(message), style = MaterialTheme.typography.labelLarge)
            }
            AndroidView(
                factory = { PlaybackTimeline(moduleThemeContext(it), seek, showPreview) },
                modifier = Modifier.fillMaxWidth().height(64.dp),
                update = { it.update(state) }
            )
            val position = state?.position
            val duration = state?.duration
            val total = duration ?: state?.end
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    if (position != null && total != null) {
                        Text(stringResource(R.string.playback_time, DateUtils.formatElapsedTime(position.toLong()),
                            DateUtils.formatElapsedTime(total.toLong())), style = MaterialTheme.typography.titleMedium)
                    }
                }
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                    if (position != null && duration != null) {
                        val remaining = kotlin.math.ceil((duration - position).coerceAtLeast(0.0)).toLong()
                        Text(stringResource(R.string.playback_time_left, DateUtils.formatElapsedTime(remaining)),
                            style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.End)
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    PlaybackAction(
                        state?.speed?.let { stringResource(R.string.playback_speed_value, it) }
                            ?: stringResource(R.string.playback_speed),
                        state?.speed != null, Modifier.fillMaxWidth(), active = speedMenu
                    ) { speedMenu = true }
                    DropdownMenu(expanded = speedMenu, onDismissRequest = { speedMenu = false }) {
                        BrowserPlayback.speeds.forEach { rate ->
                            DropdownMenuItem(text = { Text(stringResource(R.string.playback_speed_value, rate)) }, onClick = {
                                speedMenu = false
                                dispatch(Action.SPEED, rate)
                            })
                        }
                    }
                }
                Box(Modifier.weight(1f)) {
                    val tracks = state?.captionTracks.orEmpty()
                    val selectedTrack = state?.currentCaption
                    PlaybackAction(stringResource(R.string.playback_cc), tracks.size > 1, Modifier.fillMaxWidth(),
                        active = captionsMenu || (selectedTrack ?: 0) > 0) { captionsMenu = true }
                    DropdownMenu(expanded = captionsMenu && tracks.size > 1, onDismissRequest = { captionsMenu = false }) {
                        tracks.forEachIndexed { index, track ->
                            val label = if (index == 0) stringResource(R.string.playback_cc_off) else track
                            DropdownMenuItem(text = { Text(if (index == selectedTrack) "✓ $label" else label) }, onClick = {
                                captionsMenu = false
                                dispatch(Action.CAPTIONS, index.toDouble())
                            })
                        }
                    }
                }
                Box(Modifier.weight(1f)) {
                    val qualities = state?.qualityLevels.orEmpty()
                    val quality = state?.currentQuality
                    PlaybackAction(
                        quality?.let { qualities.getOrNull(it) } ?: stringResource(R.string.playback_quality),
                        qualities.isNotEmpty(), Modifier.fillMaxWidth(), active = qualityMenu
                    ) { qualityMenu = true }
                    DropdownMenu(expanded = qualityMenu && qualities.isNotEmpty(), onDismissRequest = { qualityMenu = false }) {
                        qualities.forEachIndexed { index, label ->
                            DropdownMenuItem(
                                text = { Text(if (index == quality) "✓ $label" else label) },
                                onClick = {
                                    qualityMenu = false
                                    dispatch(Action.QUALITY, index.toDouble())
                                }
                            )
                        }
                    }
                }
                PlaybackAction(stringResource(R.string.playback_skip_scene), state?.canSkipScene == true,
                    Modifier.weight(1.35f)) { dispatch(Action.SKIP_SCENE, null) }
            }

            BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                val playSize = (maxWidth * 0.48f).coerceAtMost(160.dp)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).height(maxOf(playSize, 108.dp)),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.SpaceEvenly) {
                        PlaybackAction(stringResource(R.string.playback_back), seekEnabled, Modifier) {
                            dispatch(Action.BACK, null)
                        }
                        PlaybackAction(stringResource(R.string.playback_fine_back), seekEnabled, Modifier) {
                            dispatch(Action.FINE_BACK, null)
                        }
                    }
                    Button(
                        onClick = { dispatch(Action.TOGGLE, null) },
                        interactionSource = playInteraction,
                        enabled = state?.paused != null,
                        modifier = Modifier.size(playSize).moduleImmediateFeedback(playInteraction, state?.paused != null),
                        shape = CircleShape,
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (playPressed) MaterialTheme.colorScheme.primaryContainer
                                else if (playing) Color(0xFF215A52) else MaterialTheme.colorScheme.primary,
                            contentColor = if (playPressed) MaterialTheme.colorScheme.onPrimaryContainer
                                else if (playing) Color.White else MaterialTheme.colorScheme.onPrimary
                        )
                    ) {
                        Icon(
                            painterResource(if (playing) R.drawable.ic_playback_pause else R.drawable.ic_playback_play),
                            contentDescription = stringResource(if (playing) R.string.playback_pause else R.string.playback_play),
                            modifier = Modifier.size(playSize * 0.42f)
                        )
                    }
                    Column(Modifier.weight(1f).height(maxOf(playSize, 108.dp)),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.SpaceEvenly) {
                        PlaybackAction(stringResource(R.string.playback_forward), seekEnabled, Modifier) {
                            dispatch(Action.FORWARD, null)
                        }
                        PlaybackAction(stringResource(R.string.playback_fine_forward), seekEnabled, Modifier) {
                            dispatch(Action.FINE_FORWARD, null)
                        }
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                PlaybackAction(
                    stringResource(if (fullscreen) R.string.playback_exit_fullscreen else R.string.playback_fullscreen),
                    fullscreen || state?.paused != null, Modifier.weight(1f), onClick = toggleFullscreen
                )
                Button(
                    onClick = { dispatch(Action.TOGGLE_MUTE, null) },
                    interactionSource = muteInteraction,
                    enabled = state?.muted != null,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).moduleImmediateFeedback(muteInteraction, state?.muted != null),
                    contentPadding = ButtonDefaults.TextButtonContentPadding,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (mutePressed) MaterialTheme.colorScheme.primaryContainer
                            else if (state?.muted == true) Color(0xFF8B401E) else MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = if (mutePressed) MaterialTheme.colorScheme.onPrimaryContainer
                            else if (state?.muted == true) Color.White else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                ) { Text(stringResource(if (state?.muted == true) R.string.playback_unmute else R.string.playback_mute)) }
                if (browserWindow != null) {
                    PlaybackAction(stringResource(R.string.playback_brightness_button), true, Modifier.weight(1f),
                        active = adjustment == PlaybackAdjustment.BRIGHTNESS) {
                        adjustment = if (adjustment == PlaybackAdjustment.BRIGHTNESS) null else PlaybackAdjustment.BRIGHTNESS
                    }
                    PlaybackAction(stringResource(R.string.playback_volume_button), true, Modifier.weight(1f),
                        active = adjustment == PlaybackAdjustment.VOLUME) {
                        adjustment = if (adjustment == PlaybackAdjustment.VOLUME) null else PlaybackAdjustment.VOLUME
                    }
                }
            }
            when (adjustment) {
                PlaybackAdjustment.BRIGHTNESS -> browserWindow?.let { PlaybackBrightness(it) }
                PlaybackAdjustment.VOLUME -> PlaybackVolume()
                null -> Unit
            }
            PlaybackDiagnostics(state, recovery)
        }

        preview?.let {
            Surface(
                modifier = Modifier.align(Alignment.BottomCenter).padding(12.dp),
                shape = MaterialTheme.shapes.large,
                color = Color.Black.copy(alpha = 0.87f), contentColor = Color.White
            ) {
                Text(it, Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
            }
        }
    }
}

@Composable
private fun PlaybackAction(
    label: String,
    enabled: Boolean,
    modifier: Modifier,
    active: Boolean? = null,
    onClick: () -> Unit
) {
    val actionModifier = if (active == null) modifier else modifier.semantics { selected = active }
    ModuleButton(onClick = onClick, modifier = actionModifier, enabled = enabled, active = active == true) {
        Text(label, textAlign = TextAlign.Center)
    }
}

@Composable
private fun PlaybackDiagnostics(state: BrowserPlayback.State?, recovery: PlaybackResumeRecovery) {
    val anchor = androidx.compose.ui.platform.LocalView.current
    var review by remember { mutableStateOf<PlaybackResumeRecovery.Review?>(null) }
    review?.let { selected ->
        androidx.compose.runtime.DisposableEffect(selected, anchor) {
            val dialog = showTrackerDialog(anchor, moduleAlertBuilder(anchor.context)
                .setTitle(R.string.playback_fix_stutter)
                .setMessage(R.string.playback_fix_confirm)
                .setNegativeButton(android.R.string.cancel) { _, _ -> review = null }
                .setPositiveButton(R.string.playback_fix_reset) { _, _ ->
                    review = null
                    recovery.reset(selected)
                })
            dialog?.setOnCancelListener { review = null }
            onDispose { dialog?.dismiss() }
        }
    }
    var expanded by remember { mutableStateOf(false) }
    var baseline by remember { mutableStateOf<Pair<Long, Long>?>(null) }
    val dropped = state?.droppedFrames
    val total = state?.totalFrames
    val counts = if (dropped != null && total != null) dropped to total else null
    val reference = baseline?.takeIf { counts != null && counts.first >= it.first && counts.second >= it.second }
    if (counts != null && baseline != null && reference == null) {
        androidx.compose.runtime.SideEffect { baseline = null }
    }

    PlaybackAction(
        stringResource(if (expanded) R.string.playback_hide_diagnostics else R.string.playback_show_diagnostics),
        true, Modifier, active = expanded
    ) {
        expanded = !expanded
    }
    if (expanded) {
        Text(if (counts == null) stringResource(R.string.playback_frames_unavailable)
            else stringResource(R.string.playback_dropped_frames,
                counts.first - (reference?.first ?: 0), counts.second - (reference?.second ?: 0)))
        val buffered = state?.bufferedAhead
        Text(if (buffered == null) stringResource(R.string.playback_buffer_unavailable)
            else stringResource(R.string.playback_buffered_ahead, buffered))
        state?.skipScene?.let { status ->
            Text(stringResource(when (status) {
                BrowserPlayback.SkipScene.READY -> R.string.playback_skip_ready
                BrowserPlayback.SkipScene.INACTIVE -> R.string.playback_skip_inactive
                BrowserPlayback.SkipScene.OUTSIDE_PLAYER -> R.string.playback_skip_outside
                BrowserPlayback.SkipScene.HOST_PAGE -> R.string.playback_skip_host_page
                BrowserPlayback.SkipScene.NOT_FOUND -> R.string.playback_skip_not_found
            }))
        }
        PlaybackAction(stringResource(R.string.playback_reset_diagnostics), true, Modifier) { baseline = counts }
        PlaybackAction(stringResource(R.string.playback_fix_stutter), !recovery.busy, Modifier) {
            recovery.inspect { if (anchor.isAttachedToWindow) review = it }
        }
        recovery.message?.let { Text(stringResource(it), style = MaterialTheme.typography.bodyMedium) }
        if (recovery.busy) {
            PlaybackAction(stringResource(R.string.playback_fix_cancel), true, Modifier) {
                recovery.cancel(R.string.playback_fix_cancelled)
            }
        }
    }
}

private enum class PlaybackAdjustment { BRIGHTNESS, VOLUME }

@Composable
private fun PlaybackBrightness(window: Window) {
    val context = LocalContext.current
    fun brightnessStep(): Int {
        val override = window.attributes.screenBrightness
        val fraction = if (override >= 0f) override.toDouble()
        else Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128) / 255.0
        return (fraction * 20).roundToInt().coerceIn(0, 20)
    }

    var brightness by remember(window) { mutableStateOf(brightnessStep()) }
    AndroidView(
        factory = {
            PlaybackPercentWheel(moduleThemeContext(it), R.string.playback_brightness) { percent ->
                brightness = percent / 5
                window.attributes = window.attributes.apply { screenBrightness = percent.coerceAtLeast(1) / 100f }
            }
        },
        update = { if (it.value != brightness) it.value = brightness },
        modifier = Modifier.fillMaxWidth()
    )
    PlaybackAction(stringResource(R.string.playback_system_brightness), true, Modifier) {
        window.attributes = window.attributes.apply {
            screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        }
        brightness = brightnessStep()
    }
}

@Composable
private fun PlaybackVolume() {
    val context = LocalContext.current
    val audio = remember(context) { context.getSystemService(AudioManager::class.java) }
    val stream = AudioManager.STREAM_MUSIC
    val minimum = if (Build.VERSION.SDK_INT >= 28) audio.getStreamMinVolume(stream) else 0
    val volumeSteps = audio.getStreamMaxVolume(stream) - minimum
    var volume by remember(audio, volumeSteps, minimum) {
        mutableStateOf(if (volumeSteps > 0)
            ((audio.getStreamVolume(stream) - minimum) * 20.0 / volumeSteps).roundToInt().coerceIn(0, 20) else 0)
    }
    AndroidView(
        factory = {
            PlaybackPercentWheel(moduleThemeContext(it), R.string.playback_media_volume) { percent ->
                volume = percent / 5
                audio.setStreamVolume(stream, minimum + (volumeSteps * percent / 100.0).roundToInt(), 0)
            }
        },
        update = {
            it.isEnabled = !audio.isVolumeFixed && volumeSteps > 0
            if (it.value != volume) it.value = volume
        },
        modifier = Modifier.fillMaxWidth()
    )
}
