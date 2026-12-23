package com.vmapps.stream.ui

import android.app.Application
import android.content.ComponentName
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.MoreExecutors
import com.vmapps.stream.data.ChannelProfile
import com.vmapps.stream.data.DownloadOption
import com.vmapps.stream.data.HistoryStore
import com.vmapps.stream.data.ResolvedStream
import com.vmapps.stream.data.SavedStreamItem
import com.vmapps.stream.data.SearchPlatform
import com.vmapps.stream.data.SettingsPrefs
import com.vmapps.stream.data.StreamMode
import com.vmapps.stream.data.StreamQuality
import com.vmapps.stream.data.StreamSearchResult
import com.vmapps.stream.data.StreamSettings
import com.vmapps.stream.data.UrlHelper
import com.vmapps.stream.engine.JsEngineCheck
import com.vmapps.stream.engine.NewPipeEngine
import com.vmapps.stream.engine.StreamExtractor
import com.vmapps.stream.service.PlaybackHolder
import com.vmapps.stream.service.PlaybackService
import com.vmapps.stream.update.AppUpdateChecker
import com.vmapps.stream.update.AppUpdateInfo
import com.yausername.youtubedl_android.YoutubeDL
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class StreamUiState(
    val selectedTab: Int = 0,
    val query: String = "",
    val searchPlatform: SearchPlatform = SearchPlatform.YOUTUBE,
    val results: List<StreamSearchResult> = emptyList(),
    val isSearching: Boolean = false,
    val isExtracting: Boolean = false,
    val hasSearched: Boolean = false,
    val activeMode: StreamMode = StreamMode.VIDEO,
    val activeQuality: StreamQuality = StreamQuality.Q720,
    val playbackSpeed: Float = 1.0f,
    val sleepMinutes: Int = 0,
    val isDownloading: Boolean = false,
    val downloadProgress: Int = 0,
    val downloadStatus: String? = null,
    val downloadErrorDetail: String? = null,
    val errorMessage: String? = null,
    val ytDlpVersion: String? = null,
    val ytDlpChecked: Boolean = false,
    val quickJsStatus: JsEngineCheck.Status = JsEngineCheck.Status.MISSING,
    val isUpdatingYtDlp: Boolean = false,
    val ytDlpStatusMessage: String? = null,
    val isCheckingUpdate: Boolean = false,
    val pendingUpdate: AppUpdateInfo? = null,
    val isDownloadingUpdate: Boolean = false,
    val updateProgress: Int? = null,
    val updateDownloadedBytes: Long = 0L,
    val updateTotalBytes: Long = -1L,
    val updateMessage: String? = null,
    val activeChannel: ChannelProfile? = null,
    val isLoadingChannel: Boolean = false,
    val isLoadingMoreChannel: Boolean = false,
    val channelError: String? = null,
    val activePlaylistName: String? = null,
    val activePlaylistVideos: List<StreamSearchResult> = emptyList(),
    val isLoadingPlaylist: Boolean = false
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val prefs = SettingsPrefs(application)
    private val historyStore = HistoryStore(application)
    val history: StateFlow<List<SavedStreamItem>> = historyStore.history
    val favorites: StateFlow<List<SavedStreamItem>> = historyStore.favorites
    private var sleepJob: Job? = null
    val settings: StateFlow<StreamSettings> = prefs.settingsFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = StreamSettings()
    )

    private val _uiState = MutableStateFlow(StreamUiState())
    val uiState: StateFlow<StreamUiState> = _uiState.asStateFlow()

    val currentStream: StateFlow<ResolvedStream?> = PlaybackHolder.currentStream
    val isPlaying: StateFlow<Boolean> = PlaybackHolder.isPlaying
    val isBuffering: StateFlow<Boolean> = PlaybackHolder.isBuffering
    val activePlayer = PlaybackHolder.activePlayer
    val playbackError: StateFlow<String?> = PlaybackHolder.playbackError

    private var controller: MediaController? = null

    init {
        connectMediaSession()
        refreshEngineInfo()
        observeClientRetries()
        viewModelScope.launch {
            val initial = prefs.settingsFlow.first()
            _uiState.value = _uiState.value.copy(
                activeQuality = initial.defaultQuality,
                activeMode = if (initial.audioOnlyDefault) StreamMode.AUDIO else StreamMode.VIDEO
            )
        }
    }

    private fun observeClientRetries() {
        viewModelScope.launch {
            PlaybackHolder.clientRetryEvent.collect { event ->
                val (stream, nextIndex) = event ?: return@collect
                PlaybackHolder.clearClientRetry()
                StreamExtractor.clearCachedMetadata(stream.sourceUrl)
                playUrl(
                    url = stream.sourceUrl,
                    forceAudioOnly = stream.isAudioOnly,
                    qualityOverride = _uiState.value.activeQuality,
                    resumePositionMs = activePlayer.value?.currentPosition ?: 0L,
                    clientIndex = nextIndex,
                    useCache = false
                )
            }
        }
    }

    private fun connectMediaSession() {
        val ctx = getApplication<Application>()
        val token = SessionToken(ctx, ComponentName(ctx, PlaybackService::class.java))
        val future = MediaController.Builder(ctx, token).buildAsync()
        future.addListener(
            {
                runCatching { controller = future.get() }
            },
            MoreExecutors.directExecutor()
        )
    }

    fun selectTab(index: Int) {
        _uiState.value = _uiState.value.copy(selectedTab = index, errorMessage = null)
    }

    fun updateQuery(text: String) {
        _uiState.value = _uiState.value.copy(query = text, errorMessage = null)
    }

    fun submitQueryOrLink(rawInput: String = _uiState.value.query) {
        val input = rawInput.trim()
        if (input.isBlank()) return
        val extractedUrl = UrlHelper.extractFirstUrl(input)
        if (extractedUrl != null && UrlHelper.isLikelyUrl(extractedUrl)) {
            playUrl(extractedUrl, forceAudioOnly = settings.value.audioOnlyDefault)
        } else {
            searchYouTube(input)
        }
    }

    fun selectSearchPlatform(platform: SearchPlatform) {
        if (_uiState.value.searchPlatform == platform) return
        _uiState.value = _uiState.value.copy(searchPlatform = platform, results = emptyList(), errorMessage = null)
        val q = _uiState.value.query.trim()
        if (q.isNotBlank() && !UrlHelper.isLikelyUrl(q)) {
            searchYouTube(q)
        }
    }

    fun searchYouTube(query: String) {
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                query = query,
                isSearching = true,
                hasSearched = true,
                errorMessage = null
            )
            StreamExtractor.searchByPlatform(ctx, query, _uiState.value.searchPlatform)
                .onSuccess { list ->
                    _uiState.value = _uiState.value.copy(results = list, isSearching = false)
                }
                .onFailure { err ->
                    _uiState.value = _uiState.value.copy(
                        isSearching = false,
                        errorMessage = err.message ?: "Search failed"
                    )
                }
        }
    }

    fun playUrl(
        url: String,
        forceAudioOnly: Boolean = false,
        qualityOverride: StreamQuality? = null,
        resumePositionMs: Long = 0L,
        clientIndex: Int = 0,
        useCache: Boolean = true
    ) {
        val ctx = getApplication<Application>()
        val targetQuality = qualityOverride ?: _uiState.value.activeQuality
        val targetMode = if (forceAudioOnly) StreamMode.AUDIO else StreamMode.VIDEO
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                isExtracting = true,
                errorMessage = null,
                activeMode = targetMode,
                activeQuality = targetQuality
            )
            StreamExtractor.resolveStream(ctx, url, targetQuality, forceAudioOnly, clientIndex, useCache)
                .onSuccess { resolved ->
                    PlaybackService.loadAndPlay(ctx, resolved, resumePositionMs)
                    historyStore.addToHistory(
                        SavedStreamItem(
                            url = resolved.sourceUrl,
                            title = resolved.title,
                            uploader = resolved.uploader,
                            durationSec = resolved.durationSec,
                            sourceHost = resolved.sourceHost,
                            isAudioOnly = resolved.isAudioOnly
                        )
                    )
                    val detectedPlatform = when (resolved.sourceHost) {
                        "SoundCloud" -> SearchPlatform.SOUNDCLOUD
                        "YouTube" -> SearchPlatform.YOUTUBE
                        else -> _uiState.value.searchPlatform
                    }
                    _uiState.value = _uiState.value.copy(
                        isExtracting = false,
                        selectedTab = 1,
                        searchPlatform = detectedPlatform
                    )
                }
                .onFailure { err ->
                    _uiState.value = _uiState.value.copy(
                        isExtracting = false,
                        errorMessage = err.message ?: "Unable to resolve stream"
                    )
                }
        }
    }

    fun switchMode(mode: StreamMode) {
        val stream = currentStream.value ?: run {
            _uiState.value = _uiState.value.copy(activeMode = mode)
            return
        }
        if ((mode == StreamMode.AUDIO) == stream.isAudioOnly) return
        val pos = activePlayer.value?.currentPosition ?: 0L
        playUrl(
            url = stream.sourceUrl,
            forceAudioOnly = mode == StreamMode.AUDIO,
            qualityOverride = _uiState.value.activeQuality,
            resumePositionMs = pos
        )
    }

    fun switchQuality(quality: StreamQuality) {
        val stream = currentStream.value ?: run {
            _uiState.value = _uiState.value.copy(activeQuality = quality)
            return
        }
        val pos = activePlayer.value?.currentPosition ?: 0L
        playUrl(
            url = stream.sourceUrl,
            forceAudioOnly = false,
            qualityOverride = quality,
            resumePositionMs = pos
        )
    }

    fun togglePlayPause() {
        val p = activePlayer.value ?: return
        if (p.isPlaying) p.pause() else p.play()
    }

    fun setPlaybackSpeed(speed: Float) {
        _uiState.value = _uiState.value.copy(playbackSpeed = speed)
        activePlayer.value?.setPlaybackSpeed(speed)
    }

    fun seekBy(deltaMs: Long) {
        val p = activePlayer.value ?: return
        val target = (p.currentPosition + deltaMs).coerceAtLeast(0L)
        p.seekTo(target)
    }

    fun retryCurrentStream() {
        val stream = currentStream.value ?: return
        StreamExtractor.clearCachedMetadata(stream.sourceUrl)
        playUrl(
            url = stream.sourceUrl,
            forceAudioOnly = stream.isAudioOnly,
            qualityOverride = _uiState.value.activeQuality,
            resumePositionMs = 0L,
            clientIndex = (stream.clientIndex + 1) % 3,
            useCache = false
        )
    }

    fun toggleFavorite(stream: ResolvedStream) {
        historyStore.toggleFavorite(
            SavedStreamItem(
                url = stream.sourceUrl,
                title = stream.title,
                uploader = stream.uploader,
                durationSec = stream.durationSec,
                sourceHost = stream.sourceHost,
                isAudioOnly = stream.isAudioOnly
            )
        )
    }

    fun clearHistory() {
        historyStore.clearHistory()
    }

    fun setSleepTimer(minutes: Int) {
        sleepJob?.cancel()
        sleepJob = null
        _uiState.value = _uiState.value.copy(sleepMinutes = minutes)
        if (minutes > 0) {
            sleepJob = viewModelScope.launch {
                delay(minutes * 60_000L)
                activePlayer.value?.pause()
                _uiState.value = _uiState.value.copy(sleepMinutes = 0)
            }
        }
    }

    fun startDownload(stream: ResolvedStream, option: DownloadOption) {
        if (_uiState.value.isDownloading) return
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                isDownloading = true,
                downloadProgress = 0,
                downloadStatus = "STARTED",
                downloadErrorDetail = null
            )
            StreamExtractor.downloadMedia(ctx, stream.sourceUrl, option) { pct ->
                _uiState.value = _uiState.value.copy(downloadProgress = pct)
            }.onSuccess {
                _uiState.value = _uiState.value.copy(
                    isDownloading = false,
                    downloadProgress = 100,
                    downloadStatus = "DONE"
                )
            }.onFailure { err ->
                _uiState.value = _uiState.value.copy(
                    isDownloading = false,
                    downloadStatus = "FAILED",
                    downloadErrorDetail = err.message ?: err::class.java.simpleName
                )
            }
        }
    }

    fun clearDownloadStatus() {
        _uiState.value = _uiState.value.copy(downloadStatus = null, downloadProgress = 0, downloadErrorDetail = null)
    }


    fun openChannel(channelUrl: String, fallbackName: String = "") {
        if (channelUrl.isBlank()) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                activeChannel = ChannelProfile(url = channelUrl, name = fallbackName.ifBlank { "Channel" }),
                isLoadingChannel = true,
                channelError = null
            )
            NewPipeEngine.loadChannel(channelUrl)
                .onSuccess { profile ->
                    _uiState.value = _uiState.value.copy(
                        activeChannel = profile,
                        isLoadingChannel = false,
                        channelError = null
                    )
                }
                .onFailure { err ->
                    _uiState.value = _uiState.value.copy(
                        isLoadingChannel = false,
                        channelError = err.message ?: "FAILED"
                    )
                }
        }
    }

    fun loadMoreChannelVideos() {
        val ch = _uiState.value.activeChannel ?: return
        if (_uiState.value.isLoadingMoreChannel || !ch.hasMoreVideos) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoadingMoreChannel = true)
            NewPipeEngine.loadMoreChannelVideos(ch.url, ch.name)
                .onSuccess { (extra, hasMore) ->
                    val merged = (ch.videos + extra).distinctBy { it.url }
                    _uiState.value = _uiState.value.copy(
                        activeChannel = ch.copy(videos = merged, hasMoreVideos = hasMore),
                        isLoadingMoreChannel = false
                    )
                }
                .onFailure {
                    _uiState.value = _uiState.value.copy(isLoadingMoreChannel = false)
                }
        }
    }

    fun openPlaylist(playlistUrl: String, playlistName: String) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                activePlaylistName = playlistName,
                activePlaylistVideos = emptyList(),
                isLoadingPlaylist = true
            )
            NewPipeEngine.loadPlaylistVideos(playlistUrl)
                .onSuccess { videos ->
                    _uiState.value = _uiState.value.copy(
                        activePlaylistVideos = videos,
                        isLoadingPlaylist = false
                    )
                }
                .onFailure {
                    _uiState.value = _uiState.value.copy(isLoadingPlaylist = false)
                }
        }
    }

    fun closePlaylist() {
        _uiState.value = _uiState.value.copy(
            activePlaylistName = null,
            activePlaylistVideos = emptyList(),
            isLoadingPlaylist = false
        )
    }

    fun closeChannel() {
        _uiState.value = _uiState.value.copy(
            activeChannel = null,
            isLoadingChannel = false,
            isLoadingMoreChannel = false,
            channelError = null,
            activePlaylistName = null,
            activePlaylistVideos = emptyList(),
            isLoadingPlaylist = false
        )
    }

    fun stopPlayback() {
        PlaybackService.stopPlayback()
    }

    fun refreshEngineInfo() {
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            val ver = StreamExtractor.getYtDlpVersion(ctx)
            val qjs = JsEngineCheck.status(ctx)
            _uiState.value = _uiState.value.copy(ytDlpVersion = ver, ytDlpChecked = true, quickJsStatus = qjs)
        }
    }

    fun updateYtDlp() {
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isUpdatingYtDlp = true, ytDlpStatusMessage = null)
            StreamExtractor.updateYtDlp(ctx)
                .onSuccess { status ->
                    val ver = StreamExtractor.getYtDlpVersion(ctx)
                    val msg = when (status) {
                        YoutubeDL.UpdateStatus.DONE -> "DONE"
                        else -> "UP_TO_DATE"
                    }
                    _uiState.value = _uiState.value.copy(
                        isUpdatingYtDlp = false,
                        ytDlpVersion = ver,
                        ytDlpChecked = true,
                        ytDlpStatusMessage = msg
                    )
                }
                .onFailure {
                    _uiState.value = _uiState.value.copy(
                        isUpdatingYtDlp = false,
                        ytDlpStatusMessage = "FAILED"
                    )
                }
        }
    }

    fun setTheme(key: String) = viewModelScope.launch { prefs.setThemeVariant(key) }
    fun setLanguage(code: String) = viewModelScope.launch { prefs.setLanguageCode(code) }
    fun setDefaultQuality(q: StreamQuality) = viewModelScope.launch {
        prefs.setDefaultQuality(q)
        _uiState.value = _uiState.value.copy(activeQuality = q)
    }
    fun setBackgroundAudio(enabled: Boolean) = viewModelScope.launch { prefs.setBackgroundAudio(enabled) }
    fun setAudioOnlyDefault(enabled: Boolean) = viewModelScope.launch { prefs.setAudioOnlyDefault(enabled) }

    fun checkForAppUpdate() {
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isCheckingUpdate = true, updateMessage = null)
            AppUpdateChecker.checkForUpdate(ctx)
                .onSuccess { info ->
                    _uiState.value = _uiState.value.copy(
                        isCheckingUpdate = false,
                        pendingUpdate = info,
                        updateMessage = if (info == null) "LATEST" else null
                    )
                }
                .onFailure {
                    _uiState.value = _uiState.value.copy(
                        isCheckingUpdate = false,
                        updateMessage = "FAILED"
                    )
                }
        }
    }

    fun dismissUpdateDialog() {
        if (_uiState.value.isDownloadingUpdate) return
        _uiState.value = _uiState.value.copy(
            pendingUpdate = null,
            updateProgress = null,
            updateDownloadedBytes = 0L,
            updateTotalBytes = -1L
        )
    }

    fun downloadOrInstallUpdate() {
        if (_uiState.value.isDownloadingUpdate) return
        val ctx = getApplication<Application>()
        val info = _uiState.value.pendingUpdate ?: return
        val cached = AppUpdateChecker.getCachedApkIfValid(ctx, info)
        if (cached != null) {
            // Immediately close update dialog and hand off to Android installer
            _uiState.value = _uiState.value.copy(
                pendingUpdate = null,
                isDownloadingUpdate = false,
                updateProgress = null,
                updateDownloadedBytes = 0L,
                updateTotalBytes = -1L
            )
            AppUpdateChecker.installOrRequestPermission(ctx, cached, info.versionCode)
            return
        }
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                isDownloadingUpdate = true,
                updateProgress = 0,
                updateDownloadedBytes = 0L,
                updateTotalBytes = -1L,
                updateMessage = null
            )
            AppUpdateChecker.downloadAndPrepareApk(ctx, info) { progress, downloaded, total ->
                _uiState.value = _uiState.value.copy(
                    updateProgress = progress,
                    updateDownloadedBytes = downloaded,
                    updateTotalBytes = total
                )
            }.onSuccess { file ->
                // Immediately dismiss dialog before launching installer so it never stays stuck at 100%
                _uiState.value = _uiState.value.copy(
                    pendingUpdate = null,
                    isDownloadingUpdate = false,
                    updateProgress = null,
                    updateDownloadedBytes = 0L,
                    updateTotalBytes = -1L
                )
                AppUpdateChecker.installOrRequestPermission(ctx, file, info.versionCode)
            }.onFailure {
                _uiState.value = _uiState.value.copy(
                    isDownloadingUpdate = false,
                    updateProgress = null,
                    updateDownloadedBytes = 0L,
                    updateTotalBytes = -1L,
                    updateMessage = "FAILED"
                )
            }
        }
    }

    override fun onCleared() {
        controller?.release()
        controller = null
        super.onCleared()
    }
}
