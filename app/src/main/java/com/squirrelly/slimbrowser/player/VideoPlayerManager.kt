package com.squirrelly.slimbrowser.player

import android.content.Context
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.upstream.DefaultAllocator
import com.squirrelly.slimbrowser.network.NetworkManager
import java.io.File

/**
 * Manages the ExoPlayer instance with performance optimizations.
 * 1. Hardware Acceleration (MediaCodec).
 * 2. Pre-buffering and Lazy Loading logic.
 * 3. Network stack integration.
 */
class VideoPlayerManager(private val context: Context) {

    private var player: ExoPlayer? = null
    private var lastHeaders: Map<String, String>? = null
    
    // Cache for video content to reduce network usage
    private val downloadCacheDir: File by lazy { File(context.cacheDir, "video_cache") }

    fun initializePlayer(listener: Player.Listener? = null, headers: Map<String, String>? = null): ExoPlayer {
        lastHeaders = headers
        if (player != null) return player!!

        // 1. Hardware Acceleration Strategy
        // EXTENSION_RENDERER_MODE_OFF ensures we use Android's MediaCodec (GPU)
        // instead of software decoders (CPU).
        val renderersFactory = DefaultRenderersFactory(context)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF)
            .setEnableDecoderFallback(true) // Fallback only if hardware completely fails

        // 2. Load Control (Buffering Strategy)
        // "Start buffering video as soon as the link is tapped." => Aggressive start
        val loadControl = DefaultLoadControl.Builder()
            .setAllocator(DefaultAllocator(true, C.DEFAULT_BUFFER_SEGMENT_SIZE))
            .setBufferDurationsMs(
                3000,  // Min buffer before start (aggressive fast start)
                50000, // Max buffer
                1000,  // Buffer for playback start
                2000   // Buffer for rebuffer
            )
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()

        // 3. Network Stack Integration
        // Use our optimized OkHttpClient for video segments
        val okHttpDataSourceFactory = OkHttpDataSource.Factory(NetworkManager.provideOkHttpClient(context))
        headers?.let { okHttpDataSourceFactory.setDefaultRequestProperties(it) }

        val dataSourceFactory = DefaultDataSource.Factory(
            context,
            okHttpDataSourceFactory
        )

        player = ExoPlayer.Builder(context)
            .setRenderersFactory(renderersFactory)
            .setLoadControl(loadControl)
            .setMediaSourceFactory(
                androidx.media3.exoplayer.source.DefaultMediaSourceFactory(dataSourceFactory)
            )
            .build()
            
        listener?.let { player?.addListener(it) }
        
        return player!!
    }

    fun playUrl(url: String, headers: Map<String, String>? = null) {
        player?.apply {
            val mediaItem = if (headers != null) {
                MediaItem.Builder()
                    .setUri(url)
                    .setCustomCacheKey(url)
                    .build()
                // Note: headers are handled by the dataSourceFactory above
            } else {
                MediaItem.fromUri(url)
            }
            
            setMediaItem(mediaItem)
            prepare()
            playWhenReady = true // "One-tap play"
        }
    }

    fun release() {
        player?.release()
        player = null
    }

    fun pause() {
        player?.pause()
    }

    companion object {
        val VIDEO_EXTENSIONS = listOf(
            ".mp4", ".m4v", ".3gp", ".webm", ".mkv", // Standard
            ".m3u8", ".mpd", // Streaming
            ".mov", ".avi", ".flv", ".ts", ".wmv" // Legacy/Other
        )

        fun isVideoUrl(url: String): Boolean {
            val lowerUrl = url.lowercase()
            return VIDEO_EXTENSIONS.any { ext -> 
                lowerUrl.endsWith(ext) || lowerUrl.contains("$ext?") 
            }
        }
    }
}
