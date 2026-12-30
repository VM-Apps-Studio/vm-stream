package com.vmapps.stream

import android.Manifest
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.content.pm.ActivityInfo
import android.os.Bundle
import android.util.Rational
import android.app.PictureInPictureParams
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.vmapps.stream.data.StreamMode
import com.vmapps.stream.data.UrlHelper
import com.vmapps.stream.ui.MainViewModel
import com.vmapps.stream.ui.components.FloatingVideoMiniPlayer
import com.vmapps.stream.ui.components.MiniPlayerBar
import com.vmapps.stream.ui.screens.ChannelOverlay
import com.vmapps.stream.ui.screens.DownloadsOverlay
import com.vmapps.stream.ui.screens.HistoryOverlay
import com.vmapps.stream.ui.screens.HomeSearchScreen
import com.vmapps.stream.ui.screens.PlayerScreen
import com.vmapps.stream.ui.screens.SettingsScreen
import com.vmapps.stream.ui.screens.UpdateAvailableDialog
import com.vmapps.stream.ui.theme.VmStreamTheme
import com.vmapps.stream.update.AppUpdateChecker
import kotlinx.coroutines.delay
import java.util.Locale

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()
    private val inPipModeState = mutableStateOf(false)
    private var isVerticalVideoFlag = false

    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    private val folderPickerLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
            if (uri != null) {
                runCatching {
                    val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                    contentResolver.takePersistableUriPermission(uri, flags)
                }
                val label = uri.lastPathSegment
                    ?.substringAfterLast(':')
                    ?.takeIf { it.isNotBlank() }
                    ?: uri.toString()
                viewModel.setCustomDownloadFolder(uri.toString(), label)
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        requestNotificationPermissionIfNeeded()
        handleIncomingIntent(intent)

        setContent {
            val settings by viewModel.settings.collectAsState()
            val uiState by viewModel.uiState.collectAsState()
            val currentStream by viewModel.currentStream.collectAsState()
            val isPlaying by viewModel.isPlaying.collectAsState()
            val isBuffering by viewModel.isBuffering.collectAsState()
            var isManualFullscreen by remember { mutableStateOf(false) }
            var forceExitLandscape by remember { mutableStateOf(false) }
            var isVerticalVideo by remember { mutableStateOf(false) }
            val activePlayer by viewModel.activePlayer.collectAsState()
            val playbackError by viewModel.playbackError.collectAsState()
            val history by viewModel.history.collectAsState()
            val favorites by viewModel.favorites.collectAsState()

            val baseContext = LocalContext.current
            val localizedContext = remember(settings.languageCode, baseContext) {
                val locale = Locale(settings.languageCode)
                Locale.setDefault(locale)
                val config = Configuration(baseContext.resources.configuration)
                config.setLocale(locale)
                baseContext.createConfigurationContext(config)
            }

            CompositionLocalProvider(LocalContext provides localizedContext) {
                VmStreamTheme(themeVariantKey = settings.themeVariant) {
                    Surface(
                        modifier = Modifier.fillMaxSize(),
                        color = MaterialTheme.colorScheme.background
                    ) {
                        val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
                        LaunchedEffect(isLandscape) {
                            if (!isLandscape && forceExitLandscape) {
                                forceExitLandscape = false
                                requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                            }
                        }
                        val curStreamForVideo = currentStream
                        val isVideoActive = uiState.selectedTab == 1 && curStreamForVideo != null && !curStreamForVideo.isAudioOnly
                        val isInPipMode by inPipModeState
                        val inFullscreen = (isInPipMode && curStreamForVideo != null && !curStreamForVideo.isAudioOnly) ||
                            (((isLandscape && !forceExitLandscape && !isVerticalVideo) || isManualFullscreen) && isVideoActive)

                        val shouldAutoPip = isPlaying && curStreamForVideo != null && !curStreamForVideo.isAudioOnly
                        LaunchedEffect(shouldAutoPip, isVerticalVideo) {
                            isVerticalVideoFlag = isVerticalVideo
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                runCatching { setPictureInPictureParams(buildPipParams(autoEnter = shouldAutoPip)) }
                            }
                        }

                        LaunchedEffect(inFullscreen) {
                            val controller = WindowCompat.getInsetsController(window, window.decorView)
                            controller.systemBarsBehavior =
                                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                            if (inFullscreen) {
                                controller.hide(WindowInsetsCompat.Type.systemBars())
                            } else {
                                controller.show(WindowInsetsCompat.Type.systemBars())
                            }
                        }

                        val curStreamForWake = currentStream
                        val isVideoFetching = uiState.isExtracting && uiState.activeMode == StreamMode.VIDEO
                        val isVideoPlayingOrBuffering = curStreamForWake != null && !curStreamForWake.isAudioOnly && (isPlaying || isBuffering)
                        val keepScreenOn = isVideoFetching || isVideoPlayingOrBuffering
                        LaunchedEffect(keepScreenOn) {
                            if (keepScreenOn) {
                                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                            } else {
                                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                            }
                        }

                        val showMini = !inFullscreen && !isInPipMode && currentStream != null && (uiState.selectedTab != 1 || uiState.activeChannel != null || uiState.showDownloads || uiState.showHistory)
                        var miniProgress by remember { mutableFloatStateOf(0f) }
                        LaunchedEffect(showMini, activePlayer, isPlaying) {
                            while (showMini && activePlayer != null) {
                                val p = activePlayer
                                val dur = p?.duration ?: 0L
                                val pos = p?.currentPosition ?: 0L
                                miniProgress = if (dur > 0L) (pos.toFloat() / dur.toFloat()).coerceIn(0f, 1f) else 0f
                                delay(500L)
                            }
                        }
                        BackHandler(
                            enabled = uiState.showDownloads ||
                                uiState.showHistory ||
                                uiState.activeChannel != null ||
                                inFullscreen ||
                                uiState.selectedTab != 0
                        ) {
                            when {
                                uiState.showDownloads -> viewModel.closeDownloads()
                                uiState.showHistory -> viewModel.closeHistory()
                                uiState.activeChannel != null -> {
                                    if (uiState.activePlaylistName != null) viewModel.closePlaylist()
                                    else viewModel.closeChannel()
                                }
                                inFullscreen -> {
                                    isManualFullscreen = false
                                    forceExitLandscape = !isVerticalVideo
                                    requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                                }
                                uiState.selectedTab != 0 -> viewModel.selectTab(0)
                            }
                        }
                        val showAudioBar = showMini && (currentStream?.isAudioOnly == true || activePlayer == null)
                        val bottomInset = if (showAudioBar) 92.dp else 20.dp
                        val contentPadding = PaddingValues(top = 8.dp, bottom = bottomInset)

                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .then(if (inFullscreen) Modifier else Modifier.statusBarsPadding())
                        ) {
                            when (uiState.selectedTab) {
                                0 -> HomeSearchScreen(
                                    state = uiState,
                                    onQueryChange = viewModel::updateQuery,
                                    onSubmit = viewModel::submitQueryOrLink,
                                    onPlayVideo = { url -> viewModel.playUrl(url, forceAudioOnly = false) },
                                    onPlayAudio = { url -> viewModel.playUrl(url, forceAudioOnly = true) },
                                    history = history,
                                    favorites = favorites,
                                    onSelectPlatform = viewModel::selectSearchPlatform,
                                    onOpenHistory = viewModel::openHistory,
                                    onRemoveHistory = viewModel::removeHistoryItem,
                                    onToggleFavorite = { item ->
                                        viewModel.toggleFavorite(
                                            com.vmapps.stream.data.ResolvedStream(
                                                sourceUrl = item.url,
                                                title = item.title,
                                                uploader = item.uploader,
                                                durationSec = item.durationSec,
                                                videoUrl = null,
                                                audioUrl = null,
                                                isMerged = false,
                                                isAudioOnly = item.isAudioOnly,
                                                qualityLabel = "",
                                                sourceHost = item.sourceHost,
                                                thumbnailUrl = item.thumbnailUrl
                                            )
                                        )
                                    },
                                    onOpenDownloads = viewModel::openDownloads,
                                    onOpenSettings = { viewModel.selectTab(2) },
                                    onClearHistory = viewModel::clearHistory,
                                    onPlayClipboardVideo = { viewModel.consumeClipboardLink(forceAudioOnly = false) },
                                    onDismissClipboard = viewModel::dismissClipboardLink,
                                    onClipboardError = {
                                        Toast.makeText(
                                            localizedContext,
                                            localizedContext.getString(R.string.error_no_url),
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    },
                                    onLoadMore = viewModel::loadMoreSearchResults,
                                    contentPadding = contentPadding
                                )
                                1 -> PlayerScreen(
                                    state = uiState,
                                    stream = currentStream,
                                    player = activePlayer,
                                    isPlaying = isPlaying,
                                    isBuffering = isBuffering,
                                    playbackError = playbackError,
                                    inFullscreen = inFullscreen,
                                    onVideoOrientationDetected = { vertical ->
                                        isVerticalVideo = vertical
                                        isVerticalVideoFlag = vertical
                                    },
                                    onEnterPip = {
                                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                            runCatching { enterPictureInPictureMode(buildPipParams(autoEnter = false)) }
                                        }
                                    },
                                    onFullscreenChanged = { fs ->
                                        isManualFullscreen = fs
                                        if (fs) {
                                            forceExitLandscape = false
                                            requestedOrientation = if (isVerticalVideo) {
                                                ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                                            } else {
                                                ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                                            }
                                        } else {
                                            forceExitLandscape = !isVerticalVideo
                                            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                                        }
                                    },
                                    onTogglePlay = viewModel::togglePlayPause,
                                    onSeekBy = viewModel::seekBy,
                                    doubleTapSeekSeconds = settings.doubleTapSeekSeconds,
                                    onRetry = viewModel::retryCurrentStream,
                                    onSwitchMode = viewModel::switchMode,
                                    onSwitchQuality = viewModel::switchQuality,
                                    onSwitchAudioTrack = viewModel::switchAudioTrack,
                                    autoPlayNext = settings.autoPlayNext,
                                    onToggleAutoPlayNext = viewModel::toggleAutoPlayNext,
                                    onToggleSubtitles = viewModel::toggleSubtitles,
                                    onSelectSubtitle = viewModel::selectSubtitle,
                                    isFavorite = currentStream?.let { s -> favorites.any { it.url == s.sourceUrl } } ?: false,
                                    onToggleFavorite = { currentStream?.let(viewModel::toggleFavorite) },
                                    onSetSpeed = viewModel::setPlaybackSpeed,
                                    onSetSleepTimer = viewModel::setSleepTimer,
                                    onStartDownload = { opt, mp3 -> currentStream?.let { s -> viewModel.startDownload(s, opt, mp3) } },
                                    onPlayRelated = { url -> viewModel.playUrl(url, forceAudioOnly = false) },
                                    onPlayRelatedAudio = { url -> viewModel.playUrl(url, forceAudioOnly = true) },
                                    onSaveRelated = { item ->
                                        viewModel.toggleFavorite(
                                            com.vmapps.stream.data.ResolvedStream(
                                                sourceUrl = item.url,
                                                title = item.title,
                                                uploader = item.uploader,
                                                durationSec = item.durationSec,
                                                videoUrl = null,
                                                audioUrl = null,
                                                isMerged = false,
                                                isAudioOnly = false,
                                                qualityLabel = "",
                                                sourceHost = item.sourceHost,
                                                thumbnailUrl = item.thumbnailUrl
                                            )
                                        )
                                    },
                                    onLoadMoreRelated = viewModel::loadMoreRelatedVideos,
                                    onOpenSearch = { viewModel.selectTab(0) },
                                    onOpenDownloads = viewModel::openDownloads,
                                    onOpenSettings = { viewModel.selectTab(2) },
                                    onMinimize = { viewModel.selectTab(0) },
                                    activeDownloadCount = uiState.downloadTasks.count {
                                        it.stage == com.vmapps.stream.data.DownloadStage.QUEUED ||
                                            it.stage == com.vmapps.stream.data.DownloadStage.DOWNLOADING ||
                                            it.stage == com.vmapps.stream.data.DownloadStage.MUXING
                                    },
                                    onOpenChannel = { url, name -> viewModel.openChannel(url, name) },
                                    contentPadding = contentPadding
                                )
                                else -> SettingsScreen(
                                    settings = settings,
                                    state = uiState,
                                    onSelectTheme = viewModel::setTheme,
                                    onSelectLanguage = viewModel::setLanguage,
                                    onSelectQuality = viewModel::setDefaultQuality,
                                    onToggleBackgroundAudio = viewModel::setBackgroundAudio,
                                    onToggleAudioOnlyDefault = viewModel::setAudioOnlyDefault,
                                    onSelectClipboardExpiry = viewModel::setClipboardExpiryMinutes,
                                    onSelectDoubleTapSeek = viewModel::setDoubleTapSeekSeconds,
                                    onPickDownloadFolder = {
                                        runCatching { folderPickerLauncher.launch(null) }
                                    },
                                    onResetDownloadFolder = viewModel::resetDownloadFolder,
                                    onCheckAppUpdate = { viewModel.checkForAppUpdate() },
                                    onBack = { viewModel.selectTab(0) },
                                    contentPadding = contentPadding
                                )
                            }

                            uiState.activeChannel?.let { channel ->
                                ChannelOverlay(
                                    channel = channel,
                                    isLoading = uiState.isLoadingChannel,
                                    isLoadingMore = uiState.isLoadingMoreChannel,
                                    error = uiState.channelError,
                                    activePlaylistName = uiState.activePlaylistName,
                                    activePlaylistVideos = uiState.activePlaylistVideos,
                                    isLoadingPlaylist = uiState.isLoadingPlaylist,
                                    bottomInset = if (showMini) 84.dp else 16.dp,
                                    onBack = viewModel::closeChannel,
                                    onLoadMore = viewModel::loadMoreChannelVideos,
                                    hasMorePlaylistVideos = uiState.hasMorePlaylistVideos,
                                    isLoadingMorePlaylist = uiState.isLoadingMorePlaylist,
                                    onLoadMorePlaylist = viewModel::loadMorePlaylistVideos,
                                    onOpenPlaylist = viewModel::openPlaylist,
                                    onClosePlaylist = viewModel::closePlaylist,
                                    onPlayVideo = { url ->
                                        viewModel.closeChannel()
                                        viewModel.playUrl(url, forceAudioOnly = false)
                                    },
                                    onRefresh = { viewModel.openChannel(channel.url, channel.name) }
                                )
                            }

                            if (uiState.showHistory) {
                                HistoryOverlay(
                                    history = history,
                                    favorites = favorites,
                                    bottomInset = if (showMini) 84.dp else 16.dp,
                                    onClose = viewModel::closeHistory,
                                    onPlayVideo = { url -> viewModel.playUrl(url, forceAudioOnly = false) },
                                    onPlayAudio = { url -> viewModel.playUrl(url, forceAudioOnly = true) },
                                    onRemoveHistory = viewModel::removeHistoryItem,
                                    onToggleFavorite = viewModel::toggleFavoriteItem,
                                    onClearHistory = viewModel::clearHistory
                                )
                            }

                            if (uiState.showDownloads) {
                                DownloadsOverlay(
                                    tasks = uiState.downloadTasks,
                                    bottomInset = if (showMini) 84.dp else 16.dp,
                                    onClose = viewModel::closeDownloads,
                                    onPauseTask = viewModel::pauseDownload,
                                    onResumeTask = viewModel::resumeDownload,
                                    onCancelTask = viewModel::cancelDownload,
                                    onRetryTask = viewModel::retryDownload,
                                    onRemoveTask = viewModel::removeDownloadTask,
                                    onRemoveTasks = viewModel::removeDownloadTasks,
                                    onClearCompleted = viewModel::clearCompletedDownloads,
                                    onPlayLocal = viewModel::playLocalDownload
                                )
                            }

                            uiState.resumeToastText?.let { rMsg ->
                                LaunchedEffect(rMsg) {
                                    delay(4500L)
                                    viewModel.dismissResumeToast()
                                }
                                Surface(
                                    modifier = Modifier
                                        .align(Alignment.BottomCenter)
                                        .navigationBarsPadding()
                                        .padding(
                                            start = 16.dp,
                                            end = 16.dp,
                                            bottom = if (showMini) 82.dp else 16.dp
                                        )
                                        .fillMaxWidth(),
                                    shape = RoundedCornerShape(14.dp),
                                    color = MaterialTheme.colorScheme.inverseSurface,
                                    shadowElevation = 6.dp
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 14.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = rMsg,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.inverseOnSurface,
                                            modifier = Modifier.weight(1f)
                                        )
                                        TextButton(onClick = viewModel::restartFromBeginning) {
                                            Text(
                                                text = stringResource(R.string.action_start_over),
                                                color = MaterialTheme.colorScheme.inversePrimary
                                            )
                                        }
                                    }
                                }
                            }

                            uiState.downloadToastText?.let { toastMsg ->
                                LaunchedEffect(toastMsg, uiState.downloadToastIsDone) {
                                    delay(4500L)
                                    viewModel.dismissDownloadToast()
                                }
                                Surface(
                                    modifier = Modifier
                                        .align(Alignment.BottomCenter)
                                        .navigationBarsPadding()
                                        .padding(
                                            start = 16.dp,
                                            end = 16.dp,
                                            bottom = if (showMini) 82.dp else 16.dp
                                        )
                                        .fillMaxWidth(),
                                    shape = RoundedCornerShape(14.dp),
                                    color = MaterialTheme.colorScheme.inverseSurface,
                                    shadowElevation = 6.dp
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 14.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = toastMsg,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.inverseOnSurface,
                                            modifier = Modifier.weight(1f)
                                        )
                                        if (uiState.downloadToastIsDone && !uiState.downloadToastUri.isNullOrBlank()) {
                                            TextButton(onClick = {
                                                val u = uiState.downloadToastUri ?: return@TextButton
                                                val m = uiState.downloadToastMime ?: "video/mp4"
                                                viewModel.dismissDownloadToast()
                                                runCatching {
                                                    startActivity(
                                                        Intent(Intent.ACTION_VIEW).apply {
                                                            setDataAndType(Uri.parse(u), m)
                                                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                                        }
                                                    )
                                                }
                                            }) {
                                                Text(
                                                    text = stringResource(R.string.action_open),
                                                    color = MaterialTheme.colorScheme.inversePrimary
                                                )
                                            }
                                        } else {
                                            TextButton(onClick = {
                                                viewModel.openDownloads()
                                            }) {
                                                Text(
                                                    text = stringResource(R.string.action_view),
                                                    color = MaterialTheme.colorScheme.inversePrimary
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            val miniStream = currentStream
                            val miniPlayer = activePlayer
                            if (showMini && miniStream != null) {
                                if (!miniStream.isAudioOnly && miniPlayer != null) {
                                    FloatingVideoMiniPlayer(
                                        player = miniPlayer,
                                        isVerticalVideo = isVerticalVideo,
                                        isPlaying = isPlaying,
                                        progressFraction = miniProgress,
                                        onTogglePlay = viewModel::togglePlayPause,
                                        onOpen = {
                                            viewModel.closeChannel()
                                            viewModel.selectTab(1)
                                        },
                                        onStop = viewModel::stopPlayback,
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .navigationBarsPadding()
                                    )
                                } else {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.BottomCenter)
                                            .navigationBarsPadding()
                                            .padding(bottom = 10.dp)
                                    ) {
                                        MiniPlayerBar(
                                            stream = miniStream,
                                            isPlaying = isPlaying,
                                            progressFraction = miniProgress,
                                            onTogglePlay = viewModel::togglePlayPause,
                                            onOpen = {
                                                viewModel.closeChannel()
                                                viewModel.selectTab(1)
                                            },
                                            onStop = viewModel::stopPlayback
                                        )
                                    }
                                }
                            }

                            UpdateAvailableDialog(
                                state = uiState,
                                onDismissUpdate = viewModel::dismissUpdateDialog,
                                onDownloadInstallUpdate = viewModel::downloadOrInstallUpdate
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (AppUpdateChecker.handleInstallIntent(this, intent)) {
            viewModel.dismissUpdateDialog()
            return
        }
        handleIncomingIntent(intent)
    }

    private val clipListener = ClipboardManager.OnPrimaryClipChangedListener {
        runCatching {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            val clipText = cm?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString()
            val clipTs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                cm?.primaryClipDescription?.timestamp ?: 0L
            } else 0L
            viewModel.onClipboardUrlDetected(clipText, appAlreadyOpen = true, clipTimestampMs = clipTs)
        }
    }

    override fun onPause() {
        super.onPause()
        runCatching {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            cm?.removePrimaryClipChangedListener(clipListener)
        }
        viewModel.saveCurrentProgressNow()
    }

    @androidx.annotation.RequiresApi(Build.VERSION_CODES.O)
    private fun buildPipParams(autoEnter: Boolean): PictureInPictureParams {
        val ratio = if (isVerticalVideoFlag) Rational(9, 16) else Rational(16, 9)
        val builder = PictureInPictureParams.Builder().setAspectRatio(ratio)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setAutoEnterEnabled(autoEnter)
        }
        return builder.build()
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Build.VERSION.SDK_INT in Build.VERSION_CODES.O until Build.VERSION_CODES.S) {
            val stream = viewModel.currentStream.value
            val isPlaying = viewModel.isPlaying.value
            if (isPlaying && stream != null && !stream.isAudioOnly) {
                runCatching { enterPictureInPictureMode(buildPipParams(autoEnter = false)) }
            }
        }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        inPipModeState.value = isInPictureInPictureMode
    }

    override fun onStop() {
        super.onStop()
        val isPip = inPipModeState.value || (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && isInPictureInPictureMode)
        if (!isChangingConfigurations && !isPip) {
            val stream = viewModel.currentStream.value
            if (stream != null && !stream.isAudioOnly) {
                viewModel.activePlayer.value?.pause()
            }
        }
        viewModel.trimCacheInBackground()
    }

    override fun onResume() {
        super.onResume()
        runCatching {
            if (AppUpdateChecker.handleInstallIntent(this, intent)) {
                viewModel.dismissUpdateDialog()
            } else {
                AppUpdateChecker.resumePendingInstallIfReady(this)
            }
        }
        runCatching {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            cm?.addPrimaryClipChangedListener(clipListener)
        }
        window.decorView.post {
            runCatching {
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                val clipText = cm?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString()
                val clipTs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    cm?.primaryClipDescription?.timestamp ?: 0L
                } else 0L
                viewModel.onClipboardUrlDetected(clipText, appAlreadyOpen = false, clipTimestampMs = clipTs)
            }
        }
    }

    private fun handleIncomingIntent(intent: Intent?) {
        val rawUrl = when (intent?.action) {
            Intent.ACTION_SEND -> intent.getStringExtra(Intent.EXTRA_TEXT)
            Intent.ACTION_VIEW -> intent.dataString
            else -> null
        } ?: return
        val url = UrlHelper.extractFirstUrl(rawUrl) ?: return
        viewModel.updateQuery(url)
        viewModel.playUrl(
            url = url,
            forceAudioOnly = viewModel.uiState.value.activeMode == StreamMode.AUDIO
        )
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
}
