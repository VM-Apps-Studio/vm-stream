package com.vmapps.stream.service

import android.app.PendingIntent
import android.content.Intent
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.vmapps.stream.MainActivity
import com.vmapps.stream.data.ResolvedStream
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

    internal fun attach(player: ExoPlayer?) {
        _activePlayer.value = player
    }

    internal fun updateStream(stream: ResolvedStream?) {
        _currentStream.value = stream
    }

    internal fun updatePlaying(playing: Boolean) {
        _isPlaying.value = playing
    }
}

@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {

    private var player: ExoPlayer? = null
    private var mediaSession: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        val exoPlayer = ExoPlayer.Builder(this)
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()

        exoPlayer.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                PlaybackHolder.updatePlaying(isPlaying)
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
        private const val DEFAULT_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0 Mobile Safari/537.36"

        fun loadAndPlay(stream: ResolvedStream, startPositionMs: Long = 0L) {
            val exo = PlaybackHolder.activePlayer.value ?: return
            val headers = stream.httpHeaders
            val userAgent = headers.entries.firstOrNull {
                it.key.equals("User-Agent", ignoreCase = true)
            }?.value ?: DEFAULT_USER_AGENT

            val httpFactory = DefaultHttpDataSource.Factory()
                .setUserAgent(userAgent)
                .setAllowCrossProtocolRedirects(true)
                .setDefaultRequestProperties(headers)
                .setConnectTimeoutMs(15_000)
                .setReadTimeoutMs(30_000)

            val metadata = MediaMetadata.Builder()
                .setTitle(stream.title)
                .setArtist(stream.uploader)
                .build()

            val mediaSource = when {
                stream.isAudioOnly && !stream.audioUrl.isNullOrBlank() -> {
                    val item = MediaItem.Builder()
                        .setUri(stream.audioUrl)
                        .setMediaMetadata(metadata)
                        .build()
                    ProgressiveMediaSource.Factory(httpFactory).createMediaSource(item)
                }
                stream.isMerged && !stream.videoUrl.isNullOrBlank() && !stream.audioUrl.isNullOrBlank() -> {
                    val videoItem = MediaItem.Builder()
                        .setUri(stream.videoUrl)
                        .setMediaMetadata(metadata)
                        .build()
                    val audioItem = MediaItem.Builder()
                        .setUri(stream.audioUrl)
                        .build()
                    val factory = ProgressiveMediaSource.Factory(httpFactory)
                    MergingMediaSource(
                        factory.createMediaSource(videoItem),
                        factory.createMediaSource(audioItem)
                    )
                }
                else -> {
                    val url = stream.videoUrl ?: stream.audioUrl ?: return
                    val item = MediaItem.Builder()
                        .setUri(url)
                        .setMediaMetadata(metadata)
                        .build()
                    ProgressiveMediaSource.Factory(httpFactory).createMediaSource(item)
                }
            }

            PlaybackHolder.updateStream(stream)
            exo.setMediaSource(mediaSource)
            if (startPositionMs > 0L) {
                exo.seekTo(startPositionMs)
            }
            exo.prepare()
            exo.playWhenReady = true
        }

        fun stopPlayback() {
            val exo = PlaybackHolder.activePlayer.value ?: return
            exo.stop()
            exo.clearMediaItems()
            PlaybackHolder.updateStream(null)
            PlaybackHolder.updatePlaying(false)
        }
    }
}
