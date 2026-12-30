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
import com.vmapps.stream.data.DownloadStage
import com.vmapps.stream.data.DownloadTask
import com.vmapps.stream.engine.DownloadNotificationHelper
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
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
import com.vmapps.stream.engine.NewPipeEngine
import com.vmapps.stream.engine.StreamExtractor
import com.vmapps.stream.service.PlaybackHolder
import com.vmapps.stream.service.PlaybackService
import com.vmapps.stream.update.AppUpdateChecker
import com.vmapps.stream.update.AppUpdateInfo
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import com.vmapps.stream.engine.CacheCleaner

data class StreamUiState(
    val selectedTab: Int = 0,
    val query: String = "",
    val searchPlatform: SearchPlatform = SearchPlatform.YOUTUBE,
    val results: List<StreamSearchResult> = emptyList(),
    val searchSuggestions: List<String> = emptyList(),
    val isSearching: Boolean = false,
    val isExtracting: Boolean = false,
    val loadingUrl: String? = null,
    val hasSearched: Boolean = false,
    val activeMode: StreamMode = StreamMode.VIDEO,
    val activeQuality: StreamQuality = StreamQuality.Q720,
    val playbackSpeed: Float = 1.0f,
    val sleepMinutes: Int = 0,
    val downloadTasks: List<DownloadTask> = emptyList(),
    val showDownloads: Boolean = false,
    val showHistory: Boolean = false,
    val detectedClipboardUrl: String? = null,
    val detectedClipboardHost: String = "",
    val focusSearchTick: Int = 0,
    val resumeToastText: String? = null,
    val downloadToastText: String? = null,
    val downloadToastIsDone: Boolean = false,
    val downloadToastUri: String? = null,
    val downloadToastMime: String? = null,
    val errorMessage: String? = null,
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
    val hasMoreSearchResults: Boolean = false,
    val isLoadingMoreSearch: Boolean = false,
    val activePlaylistUrl: String? = null,
    val hasMorePlaylistVideos: Boolean = false,
    val isLoadingMorePlaylist: Boolean = false,
    val hasMoreRelated: Boolean = true,
    val isLoadingMoreRelated: Boolean = false,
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
    private var progressSaverJob: Job? = null
    private var lastHandledClipboardUrl: String? = null
    private var lastHandledClipboardTimestampMs: Long = -1L
    private var clipboardDetectedAtMs: Long = 0L
    private val downloadJobs = mutableMapOf<String, Job>()
    private val notifIdSeq = AtomicInteger(4000)
    private var dismissedUpdateVersionCode: Long? = null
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
        observeClientRetries()
        runStartupMaintenance()
        runCatching {
            val savedDownloads = historyStore.loadDownloads()
            if (savedDownloads.isNotEmpty()) {
                _uiState.value = _uiState.value.copy(downloadTasks = savedDownloads)
            }
        }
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

    private var suggestionJob: Job? = null

    fun updateQuery(text: String) {
        val trimmed = text.trim()
        suggestionJob?.cancel()
        if (trimmed.length < 2 || UrlHelper.isLikelyUrl(trimmed)) {
            _uiState.value = _uiState.value.copy(
                query = text,
                searchSuggestions = emptyList(),
                errorMessage = null
            )
            return
        }
        val urlDetectedPlatform = if (UrlHelper.isLikelyUrl(trimmed)) SearchPlatform.fromUrl(trimmed) else null
        val activePlatform = urlDetectedPlatform ?: _uiState.value.searchPlatform
        _uiState.value = _uiState.value.copy(
            query = text,
            searchPlatform = activePlatform,
            errorMessage = null
        )
        suggestionJob = viewModelScope.launch {
            delay(250L)
            val list = NewPipeEngine.getSearchSuggestions(trimmed, platform = activePlatform)
            if (_uiState.value.query.trim() == trimmed) {
                _uiState.value = _uiState.value.copy(searchSuggestions = list)
            }
        }
    }

    fun submitQueryOrLink(rawInput: String = _uiState.value.query) {
        suggestionJob?.cancel()
        val input = rawInput.trim()
        if (input.isBlank()) return
        _uiState.value = _uiState.value.copy(searchSuggestions = emptyList())
        val extractedUrl = UrlHelper.extractFirstUrl(input)
        if (extractedUrl != null && UrlHelper.isLikelyUrl(extractedUrl)) {
            playUrl(extractedUrl, forceAudioOnly = settings.value.audioOnlyDefault)
        } else {
            searchYouTube(input)
        }
    }

    fun selectSearchPlatform(platform: SearchPlatform) {
        if (_uiState.value.searchPlatform == platform) return
        suggestionJob?.cancel()
        searchJob?.cancel()
        _uiState.value = _uiState.value.copy(searchPlatform = platform, results = emptyList(), searchSuggestions = emptyList(), errorMessage = null)
        val q = _uiState.value.query.trim()
        if (q.isNotBlank() && !UrlHelper.isLikelyUrl(q)) {
            searchYouTube(q)
        }
    }

    private var searchJob: Job? = null

    fun searchYouTube(query: String) {
        val ctx = getApplication<Application>()
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                query = query,
                isSearching = true,
                hasSearched = true,
                hasMoreSearchResults = false,
                isLoadingMoreSearch = false,
                errorMessage = null
            )
            StreamExtractor.searchByPlatform(ctx, query, _uiState.value.searchPlatform)
                .onSuccess { list ->
                    if (!isActive) return@onSuccess
                    _uiState.value = _uiState.value.copy(
                        results = list,
                        isSearching = false,
                        hasMoreSearchResults = NewPipeEngine.hasMoreSearchResults(),
                        isLoadingMoreSearch = false
                    )
                }
                .onFailure { err ->
                    if (!isActive || err is kotlinx.coroutines.CancellationException) return@onFailure
                    _uiState.value = _uiState.value.copy(
                        isSearching = false,
                        errorMessage = err.message ?: "Search failed"
                    )
                }
        }
    }

    fun loadMoreSearchResults() {
        val st = _uiState.value
        if (st.isLoadingMoreSearch || st.isSearching || !st.hasMoreSearchResults || st.results.size >= 250) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoadingMoreSearch = true)
            NewPipeEngine.searchMore()
                .onSuccess { (extra, hasMore) ->
                    val merged = (_uiState.value.results + extra).distinctBy { it.url }.take(250)
                    _uiState.value = _uiState.value.copy(
                        results = merged,
                        hasMoreSearchResults = hasMore && merged.size < 250,
                        isLoadingMoreSearch = false
                    )
                }
                .onFailure {
                    _uiState.value = _uiState.value.copy(isLoadingMoreSearch = false)
                }
        }
    }

    private var playJob: Job? = null
    private var relatedJob: Job? = null
    private var relatedSeededForUrl: String? = null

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
        playJob?.cancel()
        relatedJob?.cancel()
        relatedSeededForUrl = null
        playJob = viewModelScope.launch {
            val instantPlatform = SearchPlatform.fromUrl(url) ?: _uiState.value.searchPlatform
            _uiState.value = _uiState.value.copy(
                isExtracting = true,
                loadingUrl = url,
                errorMessage = null,
                searchPlatform = instantPlatform,
                activeMode = targetMode,
                activeQuality = targetQuality
            )
            StreamExtractor.resolveStream(ctx, url, targetQuality, forceAudioOnly, clientIndex, useCache)
                .onSuccess { resolved ->
                    if (!isActive) return@onSuccess
                    val savedPos = if (resumePositionMs == 0L) {
                        historyStore.getSavedPosition(resolved.sourceUrl)
                    } else 0L
                    val durMs = resolved.durationSec * 1000L
                    val shouldAutoResume = resumePositionMs == 0L && savedPos >= 5_000L && (durMs <= 0L || savedPos < durMs - 10_000L)
                    val startAt = if (resumePositionMs > 0L) resumePositionMs else if (shouldAutoResume) savedPos else 0L
                    PlaybackService.loadAndPlay(ctx, resolved, startAt)
                    startProgressSaver()
                    val resumeLabel = if (shouldAutoResume) {
                        ctx.getString(com.vmapps.stream.R.string.resumed_from_format, UrlHelper.formatDuration(savedPos / 1000L))
                    } else null
                    historyStore.addToHistory(
                        SavedStreamItem(
                            url = resolved.sourceUrl,
                            title = resolved.title,
                            uploader = resolved.uploader,
                            durationSec = resolved.durationSec,
                            sourceHost = resolved.sourceHost,
                            isAudioOnly = resolved.isAudioOnly,
                            thumbnailUrl = resolved.thumbnailUrl,
                            watchedAtMs = System.currentTimeMillis()
                        )
                    )
                    val detectedPlatform = SearchPlatform.fromHost(resolved.sourceHost)
                        ?: _uiState.value.searchPlatform
                    _uiState.value = _uiState.value.copy(
                        isExtracting = false,
                        loadingUrl = null,
                        selectedTab = 1,
                        searchPlatform = detectedPlatform,
                        hasMoreRelated = !resolved.isOffline,
                        isLoadingMoreRelated = false,
                        resumeToastText = resumeLabel
                    )
                    if (resolved.relatedItems.isEmpty() && resolved.title.isNotBlank()) {
                        viewModelScope.launch {
                            val q = resolved.title.take(45)
                            NewPipeEngine.searchYouTube(q, 12).onSuccess { list ->
                                val filtered = list.filter { it.url != resolved.sourceUrl }
                                if (filtered.isNotEmpty() && currentStream.value?.sourceUrl == resolved.sourceUrl) {
                                    PlaybackHolder.currentStream.value?.let { cur ->
                                        PlaybackHolder.updateStream(cur.copy(relatedItems = filtered))
                                    }
                                }
                            }
                        }
                    }
                }
                .onFailure { err ->
                    _uiState.value = _uiState.value.copy(
                        isExtracting = false,
                        loadingUrl = null,
                        errorMessage = err.message ?: "Unable to resolve stream"
                    )
                }
        }
    }

    fun loadMoreRelatedVideos() {
        val cur = PlaybackHolder.currentStream.value ?: return
        if (cur.isOffline || cur.title.isBlank()) return
        val st = _uiState.value
        if (st.isLoadingMoreRelated || !st.hasMoreRelated || cur.relatedItems.size >= 120) return
        val targetUrl = cur.sourceUrl
        val isReset = relatedSeededForUrl != targetUrl
        val query = cur.title.take(45)
        relatedJob?.cancel()
        relatedJob = viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoadingMoreRelated = true)
            NewPipeEngine.fetchMoreRelated(query, reset = isReset)
                .onSuccess { (extra, hasMore) ->
                    if (!isActive || PlaybackHolder.currentStream.value?.sourceUrl != targetUrl) return@onSuccess
                    relatedSeededForUrl = targetUrl
                    PlaybackHolder.currentStream.value?.let { latest ->
                        val merged = (latest.relatedItems + extra)
                            .filter { it.url != targetUrl }
                            .distinctBy { it.url }
                            .take(120)
                        PlaybackHolder.updateStream(latest.copy(relatedItems = merged))
                        _uiState.value = _uiState.value.copy(
                            hasMoreRelated = hasMore && merged.size < 120,
                            isLoadingMoreRelated = false
                        )
                    }
                }
                .onFailure {
                    if (!isActive) return@onFailure
                    _uiState.value = _uiState.value.copy(isLoadingMoreRelated = false)
                }
        }
    }

    fun playLocalDownload(task: DownloadTask) {
        val ctx = getApplication<Application>()
        val uriStr = task.savedUri
        if (uriStr.isNullOrBlank()) {
            _uiState.value = _uiState.value.copy(
                downloadToastText = ctx.getString(com.vmapps.stream.R.string.offline_file_missing),
                downloadToastIsDone = false
            )
            return
        }
        val uri = android.net.Uri.parse(uriStr)
        val exists = runCatching {
            ctx.contentResolver.openAssetFileDescriptor(uri, "r")?.use { true } ?: false
        }.getOrDefault(false)
        if (!exists) {
            _uiState.value = _uiState.value.copy(
                downloadToastText = ctx.getString(com.vmapps.stream.R.string.offline_file_missing),
                downloadToastIsDone = false
            )
            return
        }
        val isAudio = task.option.isAudio
        val resolved = ResolvedStream(
            sourceUrl = uriStr,
            title = task.title,
            uploader = ctx.getString(com.vmapps.stream.R.string.offline_badge),
            durationSec = 0L,
            videoUrl = if (!isAudio) uriStr else null,
            audioUrl = if (isAudio) uriStr else null,
            isMerged = false,
            isAudioOnly = isAudio,
            qualityLabel = task.qualityTag.ifBlank { task.option.label },
            sourceHost = "Offline",
            thumbnailUrl = task.thumbnailUrl,
            isOffline = true
        )
        playJob?.cancel()
        PlaybackService.loadAndPlay(ctx, resolved, 0L)
        _uiState.value = _uiState.value.copy(
            showDownloads = false,
            selectedTab = 1,
            isExtracting = false,
            loadingUrl = null,
            resumeToastText = null
        )
    }

    fun switchMode(mode: StreamMode) {
        val stream = currentStream.value ?: run {
            _uiState.value = _uiState.value.copy(activeMode = mode)
            return
        }
        if ((mode == StreamMode.AUDIO) == stream.isAudioOnly) return
        val p = activePlayer.value
        val pos = p?.currentPosition?.coerceAtLeast(0L) ?: 0L
        p?.playWhenReady = false
        p?.stop()
        PlaybackHolder.updateBuffering(false)
        if (mode == StreamMode.AUDIO && !stream.audioUrl.isNullOrBlank()) {
            val ctx = getApplication<Application>()
            playJob?.cancel()
            val updated = stream.copy(isAudioOnly = true, isMerged = false)
            _uiState.value = _uiState.value.copy(
                activeMode = StreamMode.AUDIO,
                isExtracting = false,
                loadingUrl = null,
                errorMessage = null
            )
            PlaybackService.loadAndPlay(ctx, updated, pos)
            return
        }
        playUrl(
            url = stream.sourceUrl,
            forceAudioOnly = mode == StreamMode.AUDIO,
            qualityOverride = _uiState.value.activeQuality,
            resumePositionMs = pos,
            useCache = true
        )
    }

    fun switchAudioTrack(track: com.vmapps.stream.data.AudioTrackOption) {
        val stream = currentStream.value ?: return
        if (stream.selectedAudioTrackId == track.id) return
        val ctx = getApplication<Application>()
        val pos = activePlayer.value?.currentPosition?.coerceAtLeast(0L) ?: 0L
        val updated = stream.copy(
            audioUrl = track.url,
            selectedAudioTrackId = track.id
        )
        PlaybackService.loadAndPlay(ctx, updated, pos)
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
        val p = activePlayer.value
        val resumePos = p?.currentPosition?.coerceAtLeast(0L) ?: 0L
        p?.playWhenReady = false
        p?.stop()
        PlaybackHolder.updatePlaying(false)
        PlaybackHolder.updateBuffering(false)
        StreamExtractor.clearCachedMetadata(stream.sourceUrl)
        playUrl(
            url = stream.sourceUrl,
            forceAudioOnly = stream.isAudioOnly,
            qualityOverride = _uiState.value.activeQuality,
            resumePositionMs = resumePos,
            clientIndex = 0,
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
                isAudioOnly = stream.isAudioOnly,
                thumbnailUrl = stream.thumbnailUrl,
                watchedAtMs = System.currentTimeMillis()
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

    fun openHistory() {
        _uiState.value = _uiState.value.copy(showHistory = true, showDownloads = false)
    }

    fun closeHistory() {
        _uiState.value = _uiState.value.copy(showHistory = false)
    }

    fun removeHistoryItem(url: String) {
        historyStore.removeFromHistory(url)
    }

    fun toggleFavoriteItem(item: SavedStreamItem) {
        historyStore.toggleFavorite(item)
    }

    fun openDownloads() {
        _uiState.value = _uiState.value.copy(showDownloads = true, showHistory = false, downloadToastText = null)
    }

    fun closeDownloads() {
        _uiState.value = _uiState.value.copy(showDownloads = false)
    }

    fun dismissDownloadToast() {
        _uiState.value = _uiState.value.copy(
            downloadToastText = null,
            downloadToastIsDone = false,
            downloadToastUri = null,
            downloadToastMime = null
        )
    }

    fun startDownload(stream: ResolvedStream, option: DownloadOption, preferMp3: Boolean = false) {
        val taskId = UUID.randomUUID().toString()
        val notifId = notifIdSeq.incrementAndGet()
        val tag = if (option.isAudio) {
            "${option.label} · ${if (preferMp3) "MP3" else "M4A"}"
        } else {
            option.label
        }
        val task = DownloadTask(
            id = taskId,
            title = stream.title.ifBlank { UrlHelper.hostLabel(stream.sourceUrl) },
            sourceUrl = stream.sourceUrl,
            thumbnailUrl = stream.thumbnailUrl,
            option = option,
            qualityTag = tag,
            stage = DownloadStage.DOWNLOADING,
            notificationId = notifId,
            preferMp3 = preferMp3
        )
        _uiState.value = _uiState.value.copy(
            downloadTasks = listOf(task) + _uiState.value.downloadTasks,
            downloadToastText = getApplication<Application>().getString(com.vmapps.stream.R.string.download_started_toast),
            downloadToastIsDone = false,
            downloadToastUri = null,
            downloadToastMime = null
        )
        persistDownloads()
        launchDownloadTask(task)
    }

    fun retryDownload(task: DownloadTask) {
        val updated = task.copy(
            stage = DownloadStage.DOWNLOADING,
            progressPct = 0,
            downloadedBytes = 0L,
            totalBytes = -1L,
            speedBytesPerSec = 0L,
            errorMessage = null
        )
        updateTask(updated.id) { updated }
        launchDownloadTask(updated)
    }

    fun cancelDownload(taskId: String) {
        downloadJobs.remove(taskId)?.cancel()
        val ctx = getApplication<Application>()
        _uiState.value.downloadTasks.firstOrNull { it.id == taskId }?.let { t ->
            DownloadNotificationHelper.cancel(ctx, t.notificationId)
        }
        updateTask(taskId) {
            it.copy(stage = DownloadStage.CANCELLED, speedBytesPerSec = 0L)
        }
    }

    fun pauseDownload(taskId: String) {
        downloadJobs.remove(taskId)?.cancel()
        val ctx = getApplication<Application>()
        _uiState.value.downloadTasks.firstOrNull { it.id == taskId }?.let { t ->
            DownloadNotificationHelper.cancel(ctx, t.notificationId)
        }
        updateTask(taskId) {
            it.copy(stage = DownloadStage.PAUSED, speedBytesPerSec = 0L)
        }
    }

    fun resumeDownload(taskId: String) {
        val task = _uiState.value.downloadTasks.firstOrNull { it.id == taskId } ?: return
        val updated = task.copy(
            stage = DownloadStage.DOWNLOADING,
            errorMessage = null
        )
        updateTask(taskId) { updated }
        launchDownloadTask(updated)
    }

    fun removeDownloadTask(taskId: String, deleteLocalFile: Boolean = false) {
        downloadJobs.remove(taskId)?.cancel()
        val ctx = getApplication<Application>()
        val target = _uiState.value.downloadTasks.firstOrNull { it.id == taskId }
        target?.let { t ->
            DownloadNotificationHelper.cancel(ctx, t.notificationId)
            if (deleteLocalFile && !t.savedUri.isNullOrBlank()) {
                deleteLocalDownloadedFile(ctx, t.savedUri)
            }
        }
        _uiState.value = _uiState.value.copy(
            downloadTasks = _uiState.value.downloadTasks.filterNot { it.id == taskId }
        )
        persistDownloads()
    }

    fun removeDownloadTasks(taskIds: Set<String>, deleteLocalFile: Boolean = false) {
        if (taskIds.isEmpty()) return
        val ctx = getApplication<Application>()
        _uiState.value.downloadTasks.filter { it.id in taskIds }.forEach { t ->
            downloadJobs.remove(t.id)?.cancel()
            DownloadNotificationHelper.cancel(ctx, t.notificationId)
            if (deleteLocalFile && !t.savedUri.isNullOrBlank()) {
                deleteLocalDownloadedFile(ctx, t.savedUri)
            }
        }
        _uiState.value = _uiState.value.copy(
            downloadTasks = _uiState.value.downloadTasks.filterNot { it.id in taskIds }
        )
        persistDownloads()
    }

    fun clearCompletedDownloads(deleteLocalFile: Boolean = false) {
        val ctx = getApplication<Application>()
        if (deleteLocalFile) {
            _uiState.value.downloadTasks
                .filter { it.stage == DownloadStage.DONE && !it.savedUri.isNullOrBlank() }
                .forEach { t -> deleteLocalDownloadedFile(ctx, t.savedUri) }
        }
        _uiState.value = _uiState.value.copy(
            downloadTasks = _uiState.value.downloadTasks.filterNot { it.stage == DownloadStage.DONE }
        )
        persistDownloads()
    }

    private fun deleteLocalDownloadedFile(ctx: Application, uriString: String?) {
        if (uriString.isNullOrBlank()) return
        runCatching {
            val uri = android.net.Uri.parse(uriString)
            if (uri.scheme == "content") {
                runCatching { ctx.contentResolver.delete(uri, null, null) }
            } else if (uri.scheme == "file") {
                val p = uri.path
                if (!p.isNullOrBlank()) java.io.File(p).delete()
            }
        }
    }

    private fun persistDownloads() {
        runCatching { historyStore.saveDownloads(_uiState.value.downloadTasks) }
    }

    private fun updateTask(taskId: String, transform: (DownloadTask) -> DownloadTask) {
        val next = _uiState.value.downloadTasks.map { if (it.id == taskId) transform(it) else it }
        _uiState.value = _uiState.value.copy(downloadTasks = next)
        val updated = next.firstOrNull { it.id == taskId }
        if (updated != null && updated.stage != DownloadStage.DOWNLOADING) {
            persistDownloads()
        }
    }

    private fun launchDownloadTask(task: DownloadTask) {
        downloadJobs[task.id]?.cancel()
        val ctx = getApplication<Application>()
        DownloadNotificationHelper.showProgress(
            context = ctx,
            notificationId = task.notificationId,
            title = task.title,
            subText = "0%",
            percent = 0,
            indeterminate = true
        )
        val job = viewModelScope.launch {
            StreamExtractor.downloadSmart(
                context = ctx,
                url = task.sourceUrl,
                titleHint = task.title,
                option = task.option,
                customTreeUri = settings.value.customDownloadTreeUri,
                preferMp3 = task.preferMp3,
                taskId = task.id
            ) { progress ->
                updateTask(task.id) { cur ->
                    cur.copy(
                        stage = progress.stage,
                        progressPct = progress.percent,
                        downloadedBytes = progress.downloadedBytes,
                        totalBytes = progress.totalBytes,
                        speedBytesPerSec = progress.speedBytesPerSec
                    )
                }
                val isMux = progress.stage == DownloadStage.MUXING
                val sub = if (isMux) {
                    ctx.getString(com.vmapps.stream.R.string.download_merging)
                } else {
                    buildString {
                        if (progress.downloadedBytes > 0L) {
                            append(UrlHelper.formatBytes(progress.downloadedBytes))
                            if (progress.totalBytes > 0L) {
                                append(" / ")
                                append(UrlHelper.formatBytes(progress.totalBytes))
                            }
                            append(" · ")
                        }
                        append("${progress.percent}%")
                    }
                }
                DownloadNotificationHelper.showProgress(
                    context = ctx,
                    notificationId = task.notificationId,
                    title = task.title,
                    subText = sub,
                    percent = progress.percent,
                    indeterminate = isMux || (progress.downloadedBytes == 0L && progress.totalBytes <= 0L)
                )
            }.onSuccess { saved ->
                trimCacheInBackground()
                updateTask(task.id) { cur ->
                    cur.copy(
                        stage = DownloadStage.DONE,
                        progressPct = 100,
                        downloadedBytes = saved.sizeBytes,
                        totalBytes = saved.sizeBytes,
                        speedBytesPerSec = 0L,
                        savedUri = saved.uriString,
                        savedFileName = saved.fileName,
                        mimeType = saved.mimeType,
                        qualityTag = saved.qualityTag.ifBlank { cur.qualityTag }
                    )
                }
                DownloadNotificationHelper.showCompleted(
                    context = ctx,
                    notificationId = task.notificationId,
                    title = task.title,
                    uriString = saved.uriString,
                    mimeType = saved.mimeType
                )
                _uiState.value = _uiState.value.copy(
                    downloadToastText = ctx.getString(com.vmapps.stream.R.string.download_saved_folder),
                    downloadToastIsDone = true,
                    downloadToastUri = saved.uriString,
                    downloadToastMime = saved.mimeType
                )
            }.onFailure { err ->
                if (err is CancellationException) {
                    DownloadNotificationHelper.cancel(ctx, task.notificationId)
                    updateTask(task.id) { it.copy(stage = DownloadStage.CANCELLED, speedBytesPerSec = 0L) }
                } else {
                    val msg = err.message ?: err::class.java.simpleName
                    DownloadNotificationHelper.showFailed(ctx, task.notificationId, task.title, msg)
                    updateTask(task.id) {
                        it.copy(
                            stage = DownloadStage.FAILED,
                            speedBytesPerSec = 0L,
                            errorMessage = msg
                        )
                    }
                }
            }
            downloadJobs.remove(task.id)
        }
        downloadJobs[task.id] = job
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
        if (_uiState.value.isLoadingMoreChannel || !ch.hasMoreVideos || ch.videos.size >= 300) return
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
                activePlaylistUrl = playlistUrl,
                activePlaylistName = playlistName,
                activePlaylistVideos = emptyList(),
                hasMorePlaylistVideos = false,
                isLoadingMorePlaylist = false,
                isLoadingPlaylist = true
            )
            NewPipeEngine.loadPlaylistVideos(playlistUrl)
                .onSuccess { (videos, hasMore) ->
                    _uiState.value = _uiState.value.copy(
                        activePlaylistVideos = videos,
                        hasMorePlaylistVideos = hasMore,
                        isLoadingPlaylist = false
                    )
                }
                .onFailure {
                    _uiState.value = _uiState.value.copy(isLoadingPlaylist = false)
                }
        }
    }

    fun loadMorePlaylistVideos() {
        val st = _uiState.value
        val plUrl = st.activePlaylistUrl ?: return
        if (st.isLoadingMorePlaylist || st.isLoadingPlaylist || !st.hasMorePlaylistVideos || st.activePlaylistVideos.size >= 300) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoadingMorePlaylist = true)
            NewPipeEngine.loadMorePlaylistVideos(plUrl)
                .onSuccess { (extra, hasMore) ->
                    val merged = (_uiState.value.activePlaylistVideos + extra).distinctBy { it.url }.take(300)
                    _uiState.value = _uiState.value.copy(
                        activePlaylistVideos = merged,
                        hasMorePlaylistVideos = hasMore && merged.size < 300,
                        isLoadingMorePlaylist = false
                    )
                }
                .onFailure {
                    _uiState.value = _uiState.value.copy(isLoadingMorePlaylist = false)
                }
        }
    }

    fun closePlaylist() {
        _uiState.value = _uiState.value.copy(
            activePlaylistUrl = null,
            activePlaylistName = null,
            activePlaylistVideos = emptyList(),
            hasMorePlaylistVideos = false,
            isLoadingMorePlaylist = false,
            isLoadingPlaylist = false
        )
    }

    fun closeChannel() {
        _uiState.value = _uiState.value.copy(
            activeChannel = null,
            isLoadingChannel = false,
            isLoadingMoreChannel = false,
            channelError = null,
            activePlaylistUrl = null,
            activePlaylistName = null,
            activePlaylistVideos = emptyList(),
            hasMorePlaylistVideos = false,
            isLoadingMorePlaylist = false,
            isLoadingPlaylist = false
        )
    }

    fun saveCurrentProgressNow() {
        val stream = currentStream.value ?: return
        val p = activePlayer.value ?: return
        val pos = p.currentPosition
        if (pos > 0L) {
            historyStore.updateProgress(stream.sourceUrl, pos, stream.durationSec)
        }
    }

    private fun startProgressSaver() {
        progressSaverJob?.cancel()
        progressSaverJob = viewModelScope.launch {
            while (true) {
                delay(3_000L)
                saveCurrentProgressNow()
            }
        }
    }

    fun restartFromBeginning() {
        activePlayer.value?.seekTo(0L)
        currentStream.value?.let { s ->
            historyStore.updateProgress(s.sourceUrl, 0L, s.durationSec)
        }
        _uiState.value = _uiState.value.copy(resumeToastText = null)
    }

    fun dismissResumeToast() {
        _uiState.value = _uiState.value.copy(resumeToastText = null)
    }

    fun onClipboardUrlDetected(rawText: String?, appAlreadyOpen: Boolean = false, clipTimestampMs: Long = 0L) {
        val expiryMin = settings.value.clipboardExpiryMinutes
        if (expiryMin <= 0) {
            _uiState.value = _uiState.value.copy(detectedClipboardUrl = null, detectedClipboardHost = "")
            return
        }
        val now = System.currentTimeMillis()
        val maxAgeMs = expiryMin * 60_000L
        if (_uiState.value.query.isNotBlank() && clipboardDetectedAtMs > 0L && now - clipboardDetectedAtMs > maxAgeMs) {
            if (_uiState.value.query == _uiState.value.detectedClipboardUrl) {
                _uiState.value = _uiState.value.copy(query = "", detectedClipboardUrl = null, detectedClipboardHost = "")
            }
        }
        val extracted = UrlHelper.extractFirstUrl(rawText) ?: return
        // Only detect genuine video/audio platform links or direct media URLs — ignore random web/JSON/APK links
        if (!UrlHelper.isSupportedMediaUrl(extracted)) return
        val isSameHandledClip = extracted == lastHandledClipboardUrl &&
            (clipTimestampMs <= 0L || clipTimestampMs == lastHandledClipboardTimestampMs)
        if (isSameHandledClip) return
        if (_uiState.value.selectedTab != 0) return
        lastHandledClipboardUrl = extracted
        lastHandledClipboardTimestampMs = clipTimestampMs
        clipboardDetectedAtMs = now
        val host = UrlHelper.hostLabel(extracted)
        val detectedPlatform = SearchPlatform.fromUrl(extracted) ?: _uiState.value.searchPlatform
        if (appAlreadyOpen && _uiState.value.query.isNotBlank()) {
            // User is actively typing: show smart chip without overwriting current text
            _uiState.value = _uiState.value.copy(
                detectedClipboardUrl = extracted,
                detectedClipboardHost = host
            )
        } else {
            // Fresh copy (including re-copying the same link): auto-fill search bar, sync platform icon & open keyboard
            _uiState.value = _uiState.value.copy(
                query = extracted,
                searchPlatform = detectedPlatform,
                detectedClipboardUrl = extracted,
                detectedClipboardHost = host,
                focusSearchTick = _uiState.value.focusSearchTick + 1
            )
        }
    }

    fun setCustomDownloadFolder(treeUri: String, label: String) {
        viewModelScope.launch {
            prefs.setCustomDownloadFolder(treeUri, label)
        }
    }

    fun resetDownloadFolder() {
        viewModelScope.launch {
            prefs.setCustomDownloadFolder("", "")
        }
    }

    fun dismissClipboardLink() {
        lastHandledClipboardUrl = _uiState.value.detectedClipboardUrl
        _uiState.value = _uiState.value.copy(detectedClipboardUrl = null, detectedClipboardHost = "")
    }

    fun consumeClipboardLink(forceAudioOnly: Boolean) {
        val url = _uiState.value.detectedClipboardUrl ?: return
        lastHandledClipboardUrl = url
        _uiState.value = _uiState.value.copy(
            detectedClipboardUrl = null,
            detectedClipboardHost = "",
            query = url
        )
        playUrl(url, forceAudioOnly = forceAudioOnly)
    }

    fun setClipboardExpiryMinutes(minutes: Int) {
        viewModelScope.launch { prefs.setClipboardExpiryMinutes(minutes) }
    }

    fun setDoubleTapSeekSeconds(seconds: Int) {
        viewModelScope.launch { prefs.setDoubleTapSeekSeconds(seconds) }
    }

    fun stopPlayback() {
        saveCurrentProgressNow()
        progressSaverJob?.cancel()
        PlaybackService.stopPlayback()
        _uiState.value = _uiState.value.copy(selectedTab = 0, activeChannel = null, resumeToastText = null)
    }


    fun setTheme(key: String) = viewModelScope.launch { prefs.setThemeVariant(key) }
    fun setLanguage(code: String) = viewModelScope.launch { prefs.setLanguageCode(code) }
    fun setDefaultQuality(q: StreamQuality) = viewModelScope.launch {
        prefs.setDefaultQuality(q)
        _uiState.value = _uiState.value.copy(activeQuality = q)
    }
    fun setBackgroundAudio(enabled: Boolean) = viewModelScope.launch { prefs.setBackgroundAudio(enabled) }
    fun setAudioOnlyDefault(enabled: Boolean) = viewModelScope.launch { prefs.setAudioOnlyDefault(enabled) }

    fun trimCacheInBackground() {
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            runCatching { CacheCleaner.trimIfNeeded(ctx) }
        }
    }

    private fun runStartupMaintenance() {
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            runCatching {
                AppUpdateChecker.cleanupObsoleteApks(ctx)
                CacheCleaner.trimIfNeeded(ctx)
            }
        }
        viewModelScope.launch {
            kotlinx.coroutines.delay(1_500L)
            checkForAppUpdate(silent = true)
        }
        viewModelScope.launch {
            var lastHandledEndTs = 0L
            PlaybackHolder.mediaEndedEvent.collect { ts ->
                if (ts <= 0L || ts == lastHandledEndTs) return@collect
                lastHandledEndTs = ts
                val cur = PlaybackHolder.currentStream.value ?: return@collect
                if (cur.isOffline || !settings.value.autoPlayNext) return@collect
                val nextItem = cur.relatedItems.firstOrNull { it.url != cur.sourceUrl } ?: return@collect
                playUrl(
                    url = nextItem.url,
                    forceAudioOnly = cur.isAudioOnly
                )
            }
        }
        viewModelScope.launch {
            AppUpdateChecker.downloadState.collect { dl ->
                val active = dl.activeInfo
                if (active != null) {
                    val isHiddenByUser = dismissedUpdateVersionCode == active.versionCode
                    val nextPending = when {
                        _uiState.value.pendingUpdate != null -> _uiState.value.pendingUpdate
                        isHiddenByUser -> null
                        dl.isDownloading || dl.readyFile != null -> active
                        else -> null
                    }
                    _uiState.value = _uiState.value.copy(
                        pendingUpdate = nextPending,
                        isDownloadingUpdate = dl.isDownloading,
                        updateProgress = if (dl.isDownloading) dl.progress else if (dl.readyFile != null) 100 else null,
                        updateDownloadedBytes = dl.downloadedBytes,
                        updateTotalBytes = dl.totalBytes,
                        updateMessage = if (dl.failedMessage != null) "FAILED" else _uiState.value.updateMessage
                    )
                }
            }
        }
    }

    fun checkForAppUpdate(silent: Boolean = false) {
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            if (!silent) {
                dismissedUpdateVersionCode = null
                _uiState.value = _uiState.value.copy(isCheckingUpdate = true, updateMessage = null)
            }
            AppUpdateChecker.checkForUpdate(ctx)
                .onSuccess { info ->
                    if (silent) {
                        if (info != null && _uiState.value.pendingUpdate == null) {
                            _uiState.value = _uiState.value.copy(pendingUpdate = info)
                        }
                    } else {
                        _uiState.value = _uiState.value.copy(
                            isCheckingUpdate = false,
                            pendingUpdate = info,
                            updateMessage = if (info == null) "LATEST" else null
                        )
                    }
                }
                .onFailure {
                    if (!silent) {
                        _uiState.value = _uiState.value.copy(
                            isCheckingUpdate = false,
                            updateMessage = "FAILED"
                        )
                    }
                }
        }
    }

    fun dismissUpdateDialog() {
        dismissedUpdateVersionCode = _uiState.value.pendingUpdate?.versionCode
            ?: AppUpdateChecker.downloadState.value.activeInfo?.versionCode
        _uiState.value = _uiState.value.copy(
            pendingUpdate = null
        )
    }

    fun downloadOrInstallUpdate() {
        if (_uiState.value.isDownloadingUpdate) return
        val ctx = getApplication<Application>()
        val info = _uiState.value.pendingUpdate ?: return
        val cached = AppUpdateChecker.getCachedApkIfValid(ctx, info)
        if (cached != null) {
            AppUpdateChecker.cancelUpdateNotification(ctx)
            AppUpdateChecker.clearReadyState()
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
        _uiState.value = _uiState.value.copy(updateMessage = null)
        AppUpdateChecker.startBackgroundDownload(ctx, info)
    }


    fun toggleAutoPlayNext() {
        val next = !settings.value.autoPlayNext
        viewModelScope.launch { prefs.setAutoPlayNext(next) }
        val ctx = getApplication<Application>()
        val msg = ctx.getString(
            if (next) com.vmapps.stream.R.string.autoplay_on
            else com.vmapps.stream.R.string.autoplay_off
        )
        android.widget.Toast.makeText(ctx, msg, android.widget.Toast.LENGTH_SHORT).show()
    }

    fun toggleSubtitles() {
        val cur = PlaybackHolder.currentStream.value ?: return
        if (cur.subtitles.isEmpty()) return
        if (cur.selectedSubtitleId != null) {
            selectSubtitle(null)
        } else {
            val lang = settings.value.languageCode.lowercase()
            val preferred = cur.subtitles.firstOrNull { it.languageTag.lowercase().startsWith(lang) && !it.isAutoGenerated }
                ?: cur.subtitles.firstOrNull { it.languageTag.lowercase().startsWith(lang) }
                ?: cur.subtitles.firstOrNull { !it.isAutoGenerated }
                ?: cur.subtitles.first()
            selectSubtitle(preferred.id)
        }
    }

    fun selectSubtitle(subtitleId: String?) {
        val cur = PlaybackHolder.currentStream.value ?: return
        if (cur.selectedSubtitleId == subtitleId) return
        val posMs = PlaybackHolder.activePlayer.value?.currentPosition?.coerceAtLeast(0L) ?: 0L
        val updated = cur.copy(selectedSubtitleId = subtitleId)
        PlaybackService.loadAndPlay(getApplication(), updated, posMs)
    }

    override fun onCleared() {
        controller?.release()
        controller = null
        super.onCleared()
    }
}
