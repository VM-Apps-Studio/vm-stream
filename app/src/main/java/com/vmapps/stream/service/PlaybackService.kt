package com.vmapps.stream.service

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.common.MimeTypes
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.vmapps.stream.MainActivity
import com.vmapps.stream.data.ResolvedStream
import com.vmapps.stream.data.SubtitleOption
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

object PlaybackHolder {
    private val _activePlayer = MutableStateFlow<ExoPlayer?>(null)
    val activePlayer: StateFlow<ExoPlayer?> = _activePlayer.asStateFlow()

    private val _currentStream = MutableStateFlow<ResolvedStream?>(null)
    val currentStream: StateFlow<ResolvedStream?> = _currentStream.asStateFlow()

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _isBuffering = MutableStateFlow(false)
    val isBuffering: StateFlow<Boolean> = _isBuffering.asStateFlow()

    private val _playbackError = MutableStateFlow<String?>(null)
    val playbackError: StateFlow<String?> = _playbackError.asStateFlow()

    private val _mediaEndedEvent = MutableStateFlow(0L)
    val mediaEndedEvent: StateFlow<Long> = _mediaEndedEvent.asStateFlow()

    fun notifyMediaEnded() {
        _mediaEndedEvent.value = System.currentTimeMillis()
    }

    private val _clientRetryEvent = MutableStateFlow<Pair<ResolvedStream, Int>?>(null)
    val clientRetryEvent: StateFlow<Pair<ResolvedStream, Int>?> = _clientRetryEvent.asStateFlow()

    @Volatile
    internal var pendingStream: Pair<ResolvedStream, Long>? = null

    @Volatile
    internal var fallbackTriedForUrl: String? = null

    @Volatile
    internal var autoRefreshTriedForKey: String? = null

    @Volatile
    internal var lastRenderedSourceUrl: String? = null

    @Volatile
    private var activePlayerViewRef: java.lang.ref.WeakReference<androidx.media3.ui.PlayerView>? = null

    fun attachPlayerView(view: androidx.media3.ui.PlayerView, player: ExoPlayer) {
        val previous = activePlayerViewRef?.get()
        if (previous != null && previous !== view && previous.player === player) {
            previous.player = null
        }
        activePlayerViewRef = java.lang.ref.WeakReference(view)
        if (view.player !== player) {
            view.player = player
        }
    }

    fun detachPlayerViewIfOwner(view: androidx.media3.ui.PlayerView) {
        val currentOwner = activePlayerViewRef?.get()
        if (currentOwner === view) {
            activePlayerViewRef = null
            view.player = null
        }
    }

    internal fun attach(player: ExoPlayer?) {
        if (player == null) {
            activePlayerViewRef = null
            lastRenderedSourceUrl = null
        }
        _activePlayer.value = player
    }

    fun updateStream(stream: ResolvedStream?) {
        _currentStream.value = stream
    }

    internal fun updatePlaying(playing: Boolean) {
        _isPlaying.value = playing
    }

    internal fun updateBuffering(buffering: Boolean) {
        _isBuffering.value = buffering
    }

    internal fun updateError(message: String?) {
        _playbackError.value = message
    }

    internal fun requestClientRetry(stream: ResolvedStream, nextClientIndex: Int) {
        _clientRetryEvent.value = stream to nextClientIndex
    }

    fun clearClientRetry() {
        _clientRetryEvent.value = null
    }
}

@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {

    private var player: ExoPlayer? = null
    private var mediaSession: MediaSession? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private var bufferingWatchdog: Runnable? = null

    override fun onCreate() {
        super.onCreate()
        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                /* minBufferMs = */ 25_000,
                /* maxBufferMs = */ 50_000,
                /* bufferForPlaybackMs = */ 1_000,
                /* bufferForPlaybackAfterRebufferMs = */ 2_500
            )
            .setBackBuffer(
                /* backBufferDurationMs = */ 15_000,
                /* retainBackBufferFromKeyframe = */ true
            )
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()

        val renderersFactory = DefaultRenderersFactory(this)
            .setEnableDecoderFallback(true)

        val exoPlayer = ExoPlayer.Builder(this, renderersFactory)
            .setLoadControl(loadControl)
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()

        exoPlayer.addListener(object : Player.Listener {
            override fun onRenderedFirstFrame() {
                PlaybackHolder.lastRenderedSourceUrl = PlaybackHolder.currentStream.value?.sourceUrl
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                PlaybackHolder.updatePlaying(isPlaying)
                if (isPlaying) {
                    PlaybackHolder.updateError(null)
                    PlaybackHolder.updateBuffering(false)
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) {
                    PlaybackHolder.notifyMediaEnded()
                }
                val isBuf = playbackState == Player.STATE_BUFFERING
                PlaybackHolder.updateBuffering(isBuf)
                bufferingWatchdog?.let { mainHandler.removeCallbacks(it) }
                bufferingWatchdog = null
                if (isBuf) {
                    val watchdog = Runnable {
                        if (exoPlayer.playbackState != Player.STATE_BUFFERING) return@Runnable
                        val cur = PlaybackHolder.currentStream.value ?: return@Runnable
                        val fb = cur.fallbackProgressiveUrl
                        val nearStart = exoPlayer.currentPosition < 3_000L
                        if (nearStart && cur.isMerged && !fb.isNullOrBlank() &&
                            PlaybackHolder.fallbackTriedForUrl != cur.sourceUrl
                        ) {
                            PlaybackHolder.fallbackTriedForUrl = cur.sourceUrl
                            val downgraded = cur.copy(
                                videoUrl = fb,
                                audioUrl = null,
                                fallbackProgressiveUrl = null,
                                isMerged = false,
                                qualityLabel = "Direct"
                            )
                            playOnPlayer(exoPlayer, downgraded, exoPlayer.currentPosition.coerceAtLeast(0L))
                        }
                    }
                    bufferingWatchdog = watchdog
                    mainHandler.postDelayed(watchdog, 18_000L)
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                PlaybackHolder.updateBuffering(false)
                val cur = PlaybackHolder.currentStream.value
                val fb = cur?.fallbackProgressiveUrl
                if (cur != null && cur.isMerged && !fb.isNullOrBlank() &&
                    PlaybackHolder.fallbackTriedForUrl != cur.sourceUrl
                ) {
                    PlaybackHolder.fallbackTriedForUrl = cur.sourceUrl
                    val downgraded = cur.copy(
                        videoUrl = fb,
                        audioUrl = null,
                        fallbackProgressiveUrl = null,
                        isMerged = false,
                        qualityLabel = "Direct"
                    )
                    playOnPlayer(exoPlayer, downgraded, exoPlayer.currentPosition.coerceAtLeast(0L))
                } else if (cur != null && isRecoverableNetworkOrExpiredError(error)) {
                    val refreshKey = "${cur.sourceUrl}@${exoPlayer.currentPosition / 30_000L}"
                    if (PlaybackHolder.autoRefreshTriedForKey != refreshKey &&
                        com.vmapps.stream.data.SearchPlatform.fromUrl(cur.sourceUrl) != null
                    ) {
                        PlaybackHolder.autoRefreshTriedForKey = refreshKey
                        PlaybackHolder.requestClientRetry(cur, 0)
                    } else if (cur.clientIndex < 2 && com.vmapps.stream.data.SearchPlatform.fromUrl(cur.sourceUrl) != null) {
                        PlaybackHolder.requestClientRetry(cur, cur.clientIndex + 1)
                    } else {
                        PlaybackHolder.updateError(describePlaybackError(error))
                    }
                } else {
                    val detailed = describePlaybackError(error)
                    if (cur != null && cur.clientIndex < 2 && com.vmapps.stream.data.SearchPlatform.fromUrl(cur.sourceUrl) != null) {
                        PlaybackHolder.requestClientRetry(cur, cur.clientIndex + 1)
                    } else {
                        PlaybackHolder.updateError(detailed)
                    }
                }
            }
        })

        val sessionActivityIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            sessionActivityIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        player = exoPlayer
        mediaSession = MediaSession.Builder(this, exoPlayer)
            .setSessionActivity(pendingIntent)
            .build()
        PlaybackHolder.attach(exoPlayer)

        // Play any stream queued before service finished starting
        PlaybackHolder.pendingStream?.let { (stream, pos) ->
            PlaybackHolder.pendingStream = null
            playOnPlayer(exoPlayer, stream, pos)
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? =
        mediaSession

    override fun onTaskRemoved(rootIntent: Intent?) {
        val p = player
        if (p == null || !p.playWhenReady || p.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        bufferingWatchdog?.let { mainHandler.removeCallbacks(it) }
        bufferingWatchdog = null
        PlaybackHolder.attach(null)
        PlaybackHolder.updatePlaying(false)
        mediaSession?.run {
            player.release()
            release()
        }
        mediaSession = null
        player = null
        super.onDestroy()
    }

    companion object {
        private fun fastRetryPolicy(): LoadErrorHandlingPolicy = object : DefaultLoadErrorHandlingPolicy(2) {
            override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
                return if (loadErrorInfo.errorCount <= 1) 400L else 800L
            }
        }

        private fun isRecoverableNetworkOrExpiredError(error: PlaybackException): Boolean {
            if (error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
                error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT
            ) return true
            var cause: Throwable? = error.cause
            while (cause != null) {
                if (cause is java.net.UnknownHostException) return true
                if (cause is HttpDataSource.InvalidResponseCodeException &&
                    (cause.responseCode == 403 || cause.responseCode == 410 || cause.responseCode == 404)
                ) return true
                cause = cause.cause
            }
            return false
        }

        private fun describePlaybackError(error: PlaybackException): String {
            var cause: Throwable? = error.cause
            while (cause != null) {
                if (cause is java.net.UnknownHostException) {
                    return "Network connection dropped. Please check your internet and tap Retry."
                }
                if (cause is HttpDataSource.InvalidResponseCodeException) {
                    return if (cause.responseCode == 403 || cause.responseCode == 410) {
                        "Stream link expired. Tap Retry to refresh."
                    } else {
                        "HTTP ${cause.responseCode} · ${cause.responseMessage ?: "Stream rejected"}"
                    }
                }
                cause = cause.cause
            }
            return error.errorCodeName.replace("ERROR_CODE_", "").replace('_', ' ')
        }

        private const val DEFAULT_USER_AGENT =
            com.vmapps.stream.engine.NewPipeDownloader.USER_AGENT

        private val BLOCKED_HEADERS = setOf(
            "accept-encoding", "connection", "host", "content-length", "range", "transfer-encoding"
        )

        private fun buildHttpFactory(headers: Map<String, String>): DefaultHttpDataSource.Factory {
            val ua = headers.entries.firstOrNull {
                it.key.equals("User-Agent", ignoreCase = true)
            }?.value ?: DEFAULT_USER_AGENT
            val safeHeaders = headers.filterKeys { key ->
                val lower = key.lowercase()
                lower !in BLOCKED_HEADERS && lower != "user-agent"
            }
            return DefaultHttpDataSource.Factory()
                .setUserAgent(ua)
                .setAllowCrossProtocolRedirects(true)
                .setDefaultRequestProperties(safeHeaders)
                .setConnectTimeoutMs(8_000)
                .setReadTimeoutMs(12_000)
        }

        private fun playOnPlayer(exo: ExoPlayer, stream: ResolvedStream, startPositionMs: Long) {
            if (PlaybackHolder.lastRenderedSourceUrl != stream.sourceUrl) {
                PlaybackHolder.lastRenderedSourceUrl = null
            }
            PlaybackHolder.updateError(null)
            PlaybackHolder.updateStream(stream)

            val metadata = MediaMetadata.Builder()
                .setTitle(stream.title)
                .setArtist(stream.uploader)
                .build()

            if (stream.isOffline) {
                val uriStr = stream.videoUrl ?: stream.audioUrl ?: return
                val item = MediaItem.Builder()
                    .setUri(uriStr)
                    .setMediaMetadata(metadata)
                    .build()
                exo.setMediaItem(item)
                if (startPositionMs > 0L) {
                    exo.seekTo(startPositionMs)
                }
                exo.prepare()
                exo.playWhenReady = true
                return
            }

            val activeSubtitle = stream.selectedSubtitleId?.let { id ->
                stream.subtitles.firstOrNull { it.id == id }
            }
            val mediaSource = when {
                stream.isAudioOnly && !stream.audioUrl.isNullOrBlank() -> {
                    createAdaptiveMediaSource(stream.audioUrl, stream.audioHeaders, metadata, null)
                }
                stream.isMerged && !stream.videoUrl.isNullOrBlank() && !stream.audioUrl.isNullOrBlank() -> {
                    MergingMediaSource(
                        createAdaptiveMediaSource(stream.videoUrl, stream.videoHeaders, metadata, activeSubtitle),
                        createAdaptiveMediaSource(stream.audioUrl, stream.audioHeaders, null, null)
                    )
                }
                else -> {
                    val url = stream.videoUrl ?: stream.audioUrl ?: return
                    val headers = if (stream.videoUrl != null) stream.videoHeaders else stream.audioHeaders
                    createAdaptiveMediaSource(url, headers, metadata, activeSubtitle)
                }
            }

            exo.setMediaSource(mediaSource)
            if (startPositionMs > 0L) {
                exo.seekTo(startPositionMs)
            }
            exo.prepare()
            exo.playWhenReady = true
        }

        private fun isHlsUrl(url: String): Boolean {
            val lower = url.lowercase()
            return ".m3u8" in lower ||
                "playlist.m3u8" in lower ||
                "application/x-mpegurl" in lower ||
                "application/vnd.apple.mpegurl" in lower
        }

        private fun createAdaptiveMediaSource(
            url: String,
            headers: Map<String, String>,
            metadata: MediaMetadata? = null,
            subtitle: SubtitleOption? = null
        ): MediaSource {
            val builder = MediaItem.Builder().setUri(url)
            if (metadata != null) builder.setMediaMetadata(metadata)
            if (subtitle != null) {
                val subCfg = MediaItem.SubtitleConfiguration.Builder(android.net.Uri.parse(subtitle.url))
                    .setMimeType(subtitle.mimeType)
                    .setLanguage(subtitle.languageTag)
                    .setLabel(subtitle.label)
                    .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                    .build()
                builder.setSubtitleConfigurations(listOf(subCfg))
            }
            val hls = isHlsUrl(url)
            if (hls) builder.setMimeType(MimeTypes.APPLICATION_M3U8)
            val item = builder.build()
            val httpFactory = buildHttpFactory(headers)
            return if (hls) {
                HlsMediaSource.Factory(httpFactory)
                    .setLoadErrorHandlingPolicy(fastRetryPolicy())
                    .createMediaSource(item)
            } else {
                DefaultMediaSourceFactory(httpFactory)
                    .setLoadErrorHandlingPolicy(fastRetryPolicy())
                    .createMediaSource(item)
            }
        }

        fun loadAndPlay(context: Context, stream: ResolvedStream, startPositionMs: Long = 0L) {
            PlaybackHolder.fallbackTriedForUrl = null
            val exo = PlaybackHolder.activePlayer.value
            if (exo != null) {
                playOnPlayer(exo, stream, startPositionMs)
            } else {
                PlaybackHolder.pendingStream = stream to startPositionMs
                PlaybackHolder.updateStream(stream)
                runCatching {
                    context.startService(Intent(context, PlaybackService::class.java))
                }
            }
        }

        fun stopPlayback() {
            PlaybackHolder.pendingStream = null
            PlaybackHolder.fallbackTriedForUrl = null
            PlaybackHolder.autoRefreshTriedForKey = null
            PlaybackHolder.lastRenderedSourceUrl = null
            PlaybackHolder.updateError(null)
            val exo = PlaybackHolder.activePlayer.value ?: return
            exo.stop()
            exo.clearMediaItems()
            PlaybackHolder.updateStream(null)
            PlaybackHolder.updatePlaying(false)
            PlaybackHolder.updateBuffering(false)
        }
    }
}
