package com.squirrelly.slimbrowser.ui.bottomscreen

import android.os.Handler
import android.os.Looper
import android.webkit.WebView
import androidx.webkit.JavaScriptReplyProxy
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import java.util.UUID
import org.json.JSONObject

internal class BrowserPlayback(
    private val onPlaying: () -> Unit = {},
    private val onToggleRequested: () -> Unit = {},
    private val currentView: () -> WebView?
) {
    val resumeRecovery = PlaybackResumeRecovery(currentView)
    enum class Action { STATUS, TOGGLE, BACK, FORWARD, FINE_BACK, FINE_FORWARD, SEEK, SPEED, FULLSCREEN, TOGGLE_MUTE, QUALITY, CAPTIONS, SKIP_SCENE }

    data class State(
        val paused: Boolean?, val canSeek: Boolean, val inaccessibleFrame: Boolean = false,
        val position: Double? = null, val start: Double? = null, val end: Double? = null,
        val speed: Double? = null, val muted: Boolean? = null,
        val droppedFrames: Long? = null, val totalFrames: Long? = null,
        val bufferedAhead: Double? = null, val duration: Double? = null,
        val qualityLevels: List<String> = emptyList(), val currentQuality: Int? = null,
        val skipScene: SkipScene? = null,
        val captionTracks: List<String> = emptyList(), val currentCaption: Int? = null
    ) {
        val canSkipScene: Boolean get() = skipScene == SkipScene.READY
    }

    enum class SkipScene { READY, INACTIVE, OUTSIDE_PLAYER, HOST_PAGE, NOT_FOUND }

    private fun readState(data: JSONObject) = State(
        if (data.isNull("paused")) null else data.getBoolean("paused"),
        data.getBoolean("canSeek"), data.optBoolean("inaccessibleFrame"),
        data.optDouble("position").takeIf { it.isFinite() && it >= 0 },
        data.optDouble("start").takeIf { it.isFinite() && it >= 0 },
        data.optDouble("end").takeIf { it.isFinite() && it >= 0 },
        data.optDouble("speed").takeIf { it.isFinite() && it > 0 },
        if (data.isNull("muted")) null else data.getBoolean("muted"),
        data.optLong("droppedFrames", -1).takeIf { it >= 0 },
        data.optLong("totalFrames", -1).takeIf { it >= 0 },
        data.optDouble("bufferedAhead").takeIf { it.isFinite() && it >= 0 },
        data.optDouble("duration").takeIf { it.isFinite() && it > 0 },
        data.optJSONArray("qualityLevels")?.let { levels ->
            List(minOf(levels.length(), 16)) { levels.optString(it).take(32) }
        }.orEmpty(),
        data.optInt("currentQuality", -1).takeIf { it in 0..15 },
        SkipScene.entries.firstOrNull { it.name == data.optString("skipScene") },
        data.optJSONArray("captionTracks")?.let { tracks ->
            List(minOf(tracks.length(), 16)) { tracks.optString(it).take(32) }
        }.orEmpty(),
        data.optInt("currentCaption", -1).takeIf { it in 0..15 }
    )

    private data class Frame(val reply: JavaScriptReplyProxy, val state: State)
    private data class StatusRequest(val view: WebView, val url: String?, val callbacks: MutableList<(State?) -> Unit>)

    private val handler = Handler(Looper.getMainLooper())
    private var installedView: WebView? = null
    private var probe: String? = null
    private var candidate: Frame? = null
    private var target: Frame? = null
    private var statusRequest: StatusRequest? = null

    fun install(view: WebView) {
        resumeRecovery.install(view)
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER) ||
            !WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) return

        // This bridge exposes only status intake and sends fixed media commands back to the reporting frame.
        val origins = setOf("*")
        WebViewCompat.addWebMessageListener(view, "slimPlaybackFrame", origins) { source, message, origin, main, reply ->
            val token = probe ?: return@addWebMessageListener
            if (main || origin.scheme !in listOf("http", "https") ||
                source !== currentView() || !source.settings.javaScriptEnabled) return@addWebMessageListener
            val payload = message.data ?: return@addWebMessageListener
            if (payload.length > 4096 || !payload.startsWith("$token:")) return@addWebMessageListener
            val state = runCatching { readState(JSONObject(payload.substringAfter(':'))) }.getOrNull()
                ?: return@addWebMessageListener
            if (state.paused == null) return@addWebMessageListener
            val previous = candidate
            if (previous == null || (previous.state.paused == true && state.paused == false) ||
                (previous.state.paused == state.paused && target?.reply === reply)) {
                candidate = Frame(reply, state)
            }
        }
        WebViewCompat.addDocumentStartJavaScript(view, frameScript, origins)
        installedView = view
    }

    fun clearFrameTarget() {
        probe = null
        candidate = null
        target = null
        statusRequest = null
    }

    fun update(action: Action, value: Double? = null, result: (State?) -> Unit) {
        // Wake before renderer work: an idle cover makes the WebView invisible, so waiting
        // for a later status poll can leave playback running underneath the cover.
        if (action == Action.TOGGLE) onToggleRequested()
        val view = currentView()
        if (action != Action.STATUS || view == null || !view.settings.javaScriptEnabled) {
            requestPlayback(action, value, result)
            return
        }
        val url = view.url
        statusRequest?.takeIf { it.view === view && it.url == url }?.let {
            it.callbacks += result
            return
        }
        val pending = StatusRequest(view, url, mutableListOf(result))
        statusRequest = pending
        requestPlayback(action, value) { state ->
            if (statusRequest === pending) statusRequest = null
            if (state?.paused == false) onPlaying()
            pending.callbacks.forEach { it(state) }
        }
    }

    private fun requestPlayback(action: Action, value: Double?, result: (State?) -> Unit) {
        if ((action == Action.SEEK && (value == null || !value.isFinite() || value < 0)) ||
            (action == Action.SPEED && value !in speeds) ||
            ((action == Action.QUALITY || action == Action.CAPTIONS) &&
                (value == null || value !in 0.0..15.0 || value % 1.0 != 0.0))) {
            result(null)
            return
        }
        val view = currentView()
        if (view == null || !view.settings.javaScriptEnabled) {
            clearFrameTarget()
            result(null)
            return
        }
        val url = view.url
        if (action != Action.STATUS) {
            val frame = target
            if (frame != null) {
                frame.reply.postMessage(if (value == null) action.name else "${action.name}:$value")
                result(frame.state)
                return
            }
        }
        val token = if (action == Action.STATUS && installedView === view) UUID.randomUUID().toString() else null
        if (token != null) {
            probe = token
            candidate = null
        }
        val broadcast = if (token == null) "" else """
            for (const child of ($frameTargetsFunction)()) child.postMessage('slim-playback:$token', '*');
        """
        view.evaluateJavascript(script(action, value, broadcast)) { response ->
            if (currentView() !== view || view.url != url || !view.settings.javaScriptEnabled) {
                result(null)
                return@evaluateJavascript
            }
            val localData = runCatching { JSONObject(response) }.getOrNull()
            val local = localData?.let { runCatching { readState(it) }.getOrNull() }
            if (token == null) {
                result(local)
                return@evaluateJavascript
            }
            // Frame replies travel asynchronously across renderer boundaries.
            handler.postDelayed({
                if (probe != token || currentView() !== view || view.url != url || !view.settings.javaScriptEnabled) {
                    result(null)
                } else {
                    val frame = candidate
                    target = frame?.takeIf {
                        local?.paused != false && (local?.paused == null || it.state.paused == false || target?.reply === it.reply)
                    }
                    probe = null
                    candidate = null
                    val selected = target?.state ?: local
                    result(if (target != null && selected?.skipScene == SkipScene.NOT_FOUND &&
                        localData?.optBoolean("hostSkipControl") == true) {
                        selected.copy(skipScene = SkipScene.HOST_PAGE)
                    } else selected)
                }
            }, 250)
        }
    }

    companion object {
        val speeds = listOf(1.0, 1.5, 2.0, 3.0, 4.0)

        // Shadow-tree iframes are not exposed by window.frames on WebView.
        // Use the same discovery for the top-level probe and each nested relay.
        private val frameTargetsFunction = """
            () => {
                const targets = new Set();
                for (let i = 0; i < frames.length; i++) targets.add(frames[i]);
                function collect(root) {
                    for (const element of root.querySelectorAll('*')) {
                        if ((element.localName === 'iframe' || element.localName === 'frame') && element.contentWindow)
                            targets.add(element.contentWindow);
                        if (element.shadowRoot) collect(element.shadowRoot);
                    }
                }
                collect(document);
                return targets;
            }
        """.trimIndent()

        private val frameScript: String
            get() = """
            (() => {
                if (window === window.top || !window.slimPlaybackFrame) return;
                const bridge = window.slimPlaybackFrame;
                const media = $mediaFunction;
                window.addEventListener('message', event => {
                    if (event.source !== window.parent || typeof event.data !== 'string' ||
                        !/^slim-playback:[0-9a-f-]{36}$/.test(event.data)) return;
                    for (const child of ($frameTargetsFunction)()) child.postMessage(event.data, '*');
                    const state = media('STATUS', false);
                    if (state.paused !== null) {
                        bridge.postMessage(event.data.slice(14) + ':' + JSON.stringify(state));
                    }
                });
                bridge.onmessage = event => {
                    const [action, argument] = event.data.split(':');
                    media(action, false, Number(argument));
                };
            })();
        """.trimIndent()

        private val mediaFunction = """
            ((action, includeFrames, value) => {
                const videos = [];
                const roots = [];
                let inaccessibleFrame = false;
                function collect(root) {
                    roots.push(root);
                    for (const element of root.querySelectorAll('*')) {
                        if (element.localName === 'video') videos.push(element);
                        if (element.shadowRoot) collect(element.shadowRoot);
                        if (includeFrames && (element.localName === 'iframe' || element.localName === 'frame')) {
                            if (element.contentDocument) collect(element.contentDocument);
                            else if (element.contentWindow) inaccessibleFrame = true;
                        }
                    }
                }
                collect(document);
                const usable = videos.filter(video => video.readyState >= 1 && !video.ended);
                const video = usable.find(video => !video.paused)
                    || usable.find(video => video.currentTime > 0) || usable[0];
                const controls = 'button, [role="button"], .skip-intro, .skip-outro, .skip-button, .skip-btn, #skip-intro, #skip-outro';
                const isSceneControl = element => {
                    if (element.closest('a, .jw-skip, .jw-ad')) return false;
                    return [element.getAttribute('aria-label'), element.getAttribute('title'), element.textContent]
                        .some(label => /^skip\s+(?:the\s+)?(?:intro(?:duction)?|outro|ending)[.!]?$/i.test(label?.trim() || ''));
                };
                const isAvailable = element => {
                    if (element.closest('[hidden], [inert], [aria-hidden="true"], [aria-disabled="true"]') ||
                        element.matches(':disabled') || !element.getClientRects().length) return false;
                    const style = element.ownerDocument.defaultView.getComputedStyle(element);
                    return style.visibility === 'visible' && style.pointerEvents !== 'none' &&
                        element.checkVisibility?.({checkOpacity: true, checkVisibilityCSS: true}) !== false;
                };
                const sceneControlsIn = doc => roots.filter(root => (root.ownerDocument || root) === doc)
                    .flatMap(root => Array.from(root.querySelectorAll(controls)).filter(isSceneControl));
                const hostSkipControl = includeFrames && action === 'STATUS' && inaccessibleFrame &&
                    sceneControlsIn(document).some(isAvailable);
                if (!video) return { paused: null, canSeek: false, inaccessibleFrame, hostSkipControl };
                let qualityLevels = [];
                let currentQuality = null;
                const frame = video.ownerDocument.defaultView;
                function closestInPlayer(element, selector) {
                    for (let node = element; node; node = node.getRootNode().host) {
                        const match = node.closest(selector);
                        if (match) return match;
                    }
                    return null;
                }
                const jwContainer = video.closest('.jwplayer[id]');
                const playerContainer = closestInPlayer(video,
                    '.jwplayer, .video-js, .plyr, .artplayer-app, .dplayer, .fluid_video_wrapper, [data-shaka-player-container]'
                );
                const scope = playerContainer || video.parentElement || video.getRootNode();
                const controlsInFrame = sceneControlsIn(video.ownerDocument);
                const sceneControls = controlsInFrame.filter(element => {
                    for (let node = element; node; node = node.getRootNode().host) {
                        if (scope.contains(node)) return true;
                    }
                    return false;
                });
                const skipButton = sceneControls.find(isAvailable);
                const skipScene = skipButton ? 'READY' :
                    controlsInFrame.some(
                        element => !sceneControls.includes(element) && isAvailable(element)
                    ) ? 'OUTSIDE_PLAYER' : sceneControls.length ? 'INACTIVE' : 'NOT_FOUND';
                if (jwContainer && typeof frame?.jwplayer === 'function') {
                    try {
                        const player = frame.jwplayer(jwContainer.id);
                        if (player.getContainer() === jwContainer && typeof player.setCurrentQuality === 'function') {
                            const levels = player.getQualityLevels();
                            if (Array.isArray(levels) && levels.length > 1) {
                                qualityLevels = levels.slice(0, 16).map((level, index) =>
                                    String(level?.label || (level?.height ? level.height + 'p' : index + 1)).slice(0, 32));
                                if (action === 'QUALITY' && Number.isInteger(value) && value >= 0 && value < qualityLevels.length) {
                                    player.setCurrentQuality(value);
                                }
                                currentQuality = player.getCurrentQuality();
                            }
                        }
                    } catch (_) {
                        // Player APIs may be unavailable while the embed is loading.
                    }
                }
                // Vidstack exposes its quality list on the owning <media-player>, including
                // cross-origin embeds reached through the existing frame-local controller.
                // Use the public API, never menu text, stream URLs or private HLS internals.
                if (!qualityLevels.length) {
                    try {
                        const player = closestInPlayer(video, 'media-player');
                        const list = player?.qualities;
                        const levels = list?.readonly === false && typeof list.toArray === 'function'
                            ? list.toArray() : null;
                        if (Array.isArray(levels) && levels.length > 1) {
                            const hasAuto = typeof list.autoSelect === 'function';
                            const offset = hasAuto ? 1 : 0;
                            const choices = levels.slice(0, 16 - offset);
                            qualityLevels = (hasAuto ? ['Auto'] : []).concat(choices.map((level, index) =>
                                String(level?.height > 0 ? level.height + 'p' : level?.width > 0
                                    ? level.width + 'w' : 'Quality ' + (index + 1)).slice(0, 32)));
                            if (action === 'QUALITY' && Number.isInteger(value) && value >= 0 && value < qualityLevels.length) {
                                if (hasAuto && value === 0) list.autoSelect();
                                else choices[value - offset].selected = true;
                            }
                            const selected = choices.findIndex(level => level.selected === true);
                            currentQuality = hasAuto && list.auto === true ? 0 :
                                list.auto !== true && selected >= 0 ? selected + offset : null;
                        }
                    } catch (_) {
                        // Loading, unsupported and read-only providers leave Quality unavailable.
                    }
                }
                let captionTracks = [];
                let currentCaption = null;
                const captionChoices = (tracks, current, select) => {
                    captionTracks = tracks.slice(0, 16).map((track, index) =>
                        String(track?.label || track?.language || index).slice(0, 32));
                    if (action === 'CAPTIONS' && Number.isInteger(value) && value >= 0 && value < captionTracks.length) {
                        select(value);
                    }
                    currentCaption = current();
                };
                try {
                    const player = jwContainer && typeof frame?.jwplayer === 'function' ? frame.jwplayer(jwContainer.id) : null;
                    const tracks = player?.getContainer() === jwContainer && jwContainer &&
                        typeof player.setCurrentCaptions === 'function' ? player.getCaptionsList() : null;
                    if (Array.isArray(tracks) && tracks.length > 1) {
                        captionChoices(tracks, () => player.getCurrentCaptions(), index => player.setCurrentCaptions(index));
                    } else {
                        const nativeTracks = Array.from(video.textTracks || []).filter(
                            track => track.kind === 'captions' || track.kind === 'subtitles'
                        );
                        if (nativeTracks.length) {
                            captionChoices([null, ...nativeTracks], () => nativeTracks.findIndex(
                                track => track.mode === 'showing'
                            ) + 1, index => nativeTracks.forEach((track, i) => {
                                track.mode = i + 1 === index ? 'showing' : 'disabled';
                            }));
                        }
                    }
                } catch (_) {
                    captionTracks = [];
                    currentCaption = null;
                }
                const canSeek = video.seekable.length > 0;
                switch (action) {
                    case 'SKIP_SCENE':
                        skipButton?.click();
                        break;
                    case 'TOGGLE_MUTE':
                        video.muted = !video.muted;
                        break;
                    case 'FULLSCREEN':
                        // Site controls often sit beside the video inside the player wrapper.
                        const vidstack = closestInPlayer(video, 'media-player');
                        const player = vidstack || video.closest(
                            '.jwplayer, .video-js, .plyr, .artplayer-app, .dplayer, .fluid_video_wrapper, [data-shaka-player-container]'
                        ) || video;
                        // Vidstack's media target keeps its own layout/state/controls in sync;
                        // fullscreening its raw video/provider can show native controls instead.
                        const requestFullscreen = vidstack && typeof vidstack.enterFullscreen === 'function'
                            ? () => vidstack.enterFullscreen('media')
                            : typeof player.requestFullscreen === 'function' ? () => player.requestFullscreen() : null;
                        if (requestFullscreen) {
                            const doc = video.ownerDocument;
                            const frameWindow = doc.defaultView;
                            const focusVideo = () => {
                                if (!video.isConnected) return;
                                const focusTarget = vidstack || video;
                                const addedTabIndex = !focusTarget.hasAttribute('tabindex');
                                if (addedTabIndex) focusTarget.tabIndex = -1;
                                focusTarget.focus({ preventScroll: true });
                                if (addedTabIndex) focusTarget.removeAttribute('tabindex');
                            };
                            const onFullscreenChange = () => {
                                focusVideo();
                                if (!doc.fullscreenElement) doc.removeEventListener('fullscreenchange', onFullscreenChange);
                            };
                            const enter = () => {
                                try {
                                    return Promise.resolve(requestFullscreen()).then(() => {
                                        focusVideo();
                                        if (doc.fullscreenElement) doc.addEventListener('fullscreenchange', onFullscreenChange);
                                    });
                                } catch (error) { return Promise.reject(error); }
                            };
                            enter().catch(() => {
                                const retry = event => {
                                    if (!event.isTrusted || !video.isConnected) return;
                                    frameWindow.removeEventListener('click', retry, true);
                                    enter().catch(() => {});
                                };
                                frameWindow.addEventListener('click', retry, true);
                                frameWindow.setTimeout(() => frameWindow.removeEventListener('click', retry, true), 5000);
                            });
                        }
                        break;
                    case 'TOGGLE':
                        if (video.paused) video.play().catch(() => {});
                        else video.pause();
                        break;
                    case 'SPEED':
                        if ([1, 1.5, 2, 3, 4].includes(value)) video.playbackRate = value;
                        break;
                    case 'SEEK':
                    case 'FINE_BACK':
                    case 'FINE_FORWARD':
                    case 'BACK':
                    case 'FORWARD':
                        if (canSeek) {
                            const offsets = {BACK: -10, FORWARD: 10, FINE_BACK: -1, FINE_FORWARD: 1};
                            const target = action === 'SEEK' ? value : video.currentTime + offsets[action];
                            if (!Number.isFinite(target)) break;
                            let closest = null;
                            for (let i = 0; i < video.seekable.length; i++) {
                                const time = Math.max(video.seekable.start(i), Math.min(target, video.seekable.end(i)));
                                if (closest === null || Math.abs(time - target) < Math.abs(closest - target)) closest = time;
                            }
                            if (closest !== null) video.currentTime = closest;
                        }
                        break;
                }
                const quality = video.getVideoPlaybackQuality?.();
                const position = video.currentTime;
                const buffered = video.buffered;
                let bufferedAhead = 0;
                for (let i = 0; i < buffered.length; i++) {
                    if (buffered.start(i) <= position && position < buffered.end(i)) {
                        bufferedAhead = buffered.end(i) - position;
                        break;
                    }
                }
                return {
                    paused: video.paused, canSeek, position: video.currentTime,
                    start: canSeek ? video.seekable.start(0) : null,
                    end: canSeek ? video.seekable.end(video.seekable.length - 1) : null,
                    speed: video.playbackRate, muted: video.muted, bufferedAhead,
                    duration: Number.isFinite(video.duration) ? video.duration : null, qualityLevels, currentQuality,
                    skipScene, hostSkipControl, captionTracks, currentCaption,
                    droppedFrames: quality?.droppedVideoFrames, totalFrames: quality?.totalVideoFrames
                };
            })
        """.trimIndent()

        private fun script(action: Action, value: Double?, broadcast: String) = """
            (() => {
                $broadcast
                return ($mediaFunction)('${action.name}', true, ${value?.takeIf { it.isFinite() } ?: "null"});
            })();
        """.trimIndent()
    }
}
