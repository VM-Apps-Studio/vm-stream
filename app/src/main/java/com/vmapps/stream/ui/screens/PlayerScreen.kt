package com.vmapps.stream.ui.screens

import android.os.Build
import android.text.Html
import android.view.LayoutInflater
import android.view.View
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import android.view.ScaleGestureDetector
import kotlin.math.abs
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.FastForward
import android.view.MotionEvent
import android.view.GestureDetector
import androidx.compose.material.icons.rounded.FitScreen
import androidx.compose.material.icons.rounded.ZoomOutMap
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import androidx.compose.runtime.snapshotFlow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import android.widget.Toast
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Shadow
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import com.vmapps.stream.data.AudioTrackOption
import com.vmapps.stream.data.StreamSearchResult
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import android.content.Intent
import android.net.Uri
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.TextButton
import androidx.compose.material3.Icon
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenu
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.common.VideoSize
import androidx.media3.common.Player
import com.vmapps.stream.R
import com.vmapps.stream.data.DownloadOption
import com.vmapps.stream.data.ResolvedStream
import com.vmapps.stream.data.SearchPlatform
import com.vmapps.stream.data.StreamMode
import com.vmapps.stream.data.StreamQuality
import com.vmapps.stream.data.UrlHelper
import com.vmapps.stream.ui.components.ThumbnailImage
import com.vmapps.stream.service.PlaybackHolder
import com.vmapps.stream.ui.StreamUiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerScreen(
    state: StreamUiState,
    stream: ResolvedStream?,
    player: ExoPlayer?,
    isPlaying: Boolean,
    isBuffering: Boolean,
    playbackError: String?,
    inFullscreen: Boolean,
    onVideoOrientationDetected: (Boolean) -> Unit = {},
    onEnterPip: () -> Unit = {},
    onFullscreenChanged: (Boolean) -> Unit,
    onTogglePlay: () -> Unit,
    onSeekBy: (Long) -> Unit,
    doubleTapSeekSeconds: Int = 10,
    onRetry: () -> Unit,
    onSwitchMode: (StreamMode) -> Unit,
    onSwitchQuality: (StreamQuality) -> Unit,
    onSwitchAudioTrack: (AudioTrackOption) -> Unit = {},
    isFavorite: Boolean,
    onToggleFavorite: () -> Unit,
    onSetSpeed: (Float) -> Unit,
    onSetSleepTimer: (Int) -> Unit,
    onStartDownload: (DownloadOption, Boolean) -> Unit,
    onPlayRelated: (String) -> Unit,
    onPlayRelatedAudio: (String) -> Unit = {},
    onSaveRelated: (StreamSearchResult) -> Unit = {},
    onLoadMoreRelated: () -> Unit = {},
    onOpenSearch: () -> Unit,
    onOpenDownloads: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    onMinimize: () -> Unit = {},
    activeDownloadCount: Int = 0,
    onOpenChannel: (String, String) -> Unit,
    contentPadding: PaddingValues
) {
    val urlLooksShort = remember(stream?.sourceUrl) {
        val u = stream?.sourceUrl?.lowercase().orEmpty()
        u.contains("/shorts/") || u.contains("/reel/") || u.contains("/reels/") || u.contains("tiktok.com")
    }
    var isVerticalVideo by remember(stream?.sourceUrl) { mutableStateOf(urlLooksShort) }
    var videoAspectRatio by remember(stream?.sourceUrl) { mutableStateOf(0f) }
    var hasFirstFrame by remember(stream?.sourceUrl, player) {
        mutableStateOf(stream != null && PlaybackHolder.lastRenderedSourceUrl == stream.sourceUrl)
    }
    var controlsVisible by remember(stream?.sourceUrl, inFullscreen) { mutableStateOf(true) }
    LaunchedEffect(controlsVisible, isPlaying, inFullscreen) {
        if (controlsVisible && isPlaying) {
            delay(2800L)
            controlsVisible = false
        }
    }
    var showSlowBufferRetry by remember { mutableStateOf(false) }
    LaunchedEffect(isBuffering, state.isExtracting, stream?.sourceUrl, state.loadingUrl) {
        if (isBuffering || state.isExtracting) {
            delay(3500L)
            showSlowBufferRetry = true
        } else {
            showSlowBufferRetry = false
        }
    }
    LaunchedEffect(isVerticalVideo) {
        onVideoOrientationDetected(isVerticalVideo)
    }
    DisposableEffect(player, stream?.sourceUrl) {
        if (player != null) {
            val currentSize = player.videoSize
            if (currentSize.width > 0 && currentSize.height > 0) {
                isVerticalVideo = currentSize.height > currentSize.width
                videoAspectRatio = currentSize.width.toFloat() / currentSize.height.toFloat()
            }
            val listener = object : Player.Listener {
                override fun onVideoSizeChanged(videoSize: VideoSize) {
                    if (videoSize.width > 0 && videoSize.height > 0) {
                        isVerticalVideo = videoSize.height > videoSize.width
                        videoAspectRatio = videoSize.width.toFloat() / videoSize.height.toFloat()
                    }
                }
                override fun onRenderedFirstFrame() {
                    hasFirstFrame = true
                }
            }
            player.addListener(listener)
            onDispose { player.removeListener(listener) }
        } else {
            onDispose { }
        }
    }
    var showDownloadDialog by remember { mutableStateOf(false) }
    var showQualityDialog by remember { mutableStateOf(false) }
    var showSpeedDialog by remember { mutableStateOf(false) }
    var showSleepDialog by remember { mutableStateOf(false) }
    var showAudioTrackDialog by remember { mutableStateOf(false) }
    var showPlayerSettingsSheet by remember { mutableStateOf(false) }
    var isScreenLocked by remember(stream?.sourceUrl) { mutableStateOf(false) }
    var descriptionExpanded by remember(stream?.sourceUrl) { mutableStateOf(false) }
    var zoomToFill by remember(stream?.sourceUrl) { mutableStateOf(false) }
    var zoomToastText by remember { mutableStateOf<String?>(null) }
    val zoomFillLabel = stringResource(R.string.zoom_to_fill)
    val zoomOrigLabel = stringResource(R.string.zoom_original)
    LaunchedEffect(zoomToastText) {
        if (zoomToastText != null) {
            delay(1400L)
            zoomToastText = null
        }
    }
    var seekOverlayIsForward by remember { mutableStateOf<Boolean?>(null) }
    var seekOverlayAccumulatedSec by remember { mutableStateOf(0) }
    var seekOverlayTick by remember { mutableStateOf(0) }
    LaunchedEffect(seekOverlayTick) {
        if (seekOverlayTick > 0) {
            delay(1000L)
            seekOverlayIsForward = null
            seekOverlayAccumulatedSec = 0
        }
    }
    val latestOnSeekBy by rememberUpdatedState(onSeekBy)
    val latestSeekSeconds by rememberUpdatedState(doubleTapSeekSeconds)
    val latestOnFullscreenChanged by rememberUpdatedState(onFullscreenChanged)
    val latestIsVerticalVideo by rememberUpdatedState(isVerticalVideo)
    val triggerDoubleTapSeek: (Boolean) -> Unit = { forward ->
        val step = latestSeekSeconds.coerceAtLeast(1)
        val sameDir = (seekOverlayIsForward == forward)
        seekOverlayIsForward = forward
        seekOverlayAccumulatedSec = if (sameDir) seekOverlayAccumulatedSec + step else step
        seekOverlayTick += 1
        latestOnSeekBy(if (forward) step * 1000L else -step * 1000L)
    }
    val latestTriggerDoubleTapSeek by rememberUpdatedState(triggerDoubleTapSeek)
    val latestSeekOverlayIsForward by rememberUpdatedState(seekOverlayIsForward)
    val latestInFullscreen by rememberUpdatedState(inFullscreen)
    val latestZoomToFill by rememberUpdatedState(zoomToFill)
    val latestZoomFillLabel by rememberUpdatedState(zoomFillLabel)
    val latestZoomOrigLabel by rememberUpdatedState(zoomOrigLabel)

    if (inFullscreen && stream != null && !stream.isAudioOnly && player != null) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
        ) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    (LayoutInflater.from(ctx).inflate(R.layout.vm_player_view, null, false) as PlayerView).apply {
                        useController = true
                        controllerAutoShow = true
                        controllerShowTimeoutMs = 2800
                        setControllerVisibilityListener(
                            PlayerView.ControllerVisibilityListener { visibility ->
                                controlsVisible = (visibility == View.VISIBLE)
                            }
                        )
                        resizeMode = if (latestIsVerticalVideo || latestZoomToFill) {
                            AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                        } else {
                            AspectRatioFrameLayout.RESIZE_MODE_FIT
                        }
                        val scaleDetector = ScaleGestureDetector(
                            ctx,
                            object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
                                override fun onScale(detector: ScaleGestureDetector): Boolean {
                                    if (!latestIsVerticalVideo) {
                                        if (detector.scaleFactor > 1.08f && !latestZoomToFill) {
                                            zoomToFill = true
                                            zoomToastText = latestZoomFillLabel
                                        } else if (detector.scaleFactor < 0.92f && latestZoomToFill) {
                                            zoomToFill = false
                                            zoomToastText = latestZoomOrigLabel
                                        }
                                    }
                                    return true
                                }
                            }
                        )
                        val gestureDetector = GestureDetector(
                            ctx,
                            object : GestureDetector.SimpleOnGestureListener() {
                                override fun onSingleTapUp(e: MotionEvent): Boolean {
                                    val activeDir = latestSeekOverlayIsForward ?: return false
                                    val forward = e.x >= (width.coerceAtLeast(1) / 2f)
                                    if (forward == activeDir) {
                                        latestTriggerDoubleTapSeek(forward)
                                        return true
                                    }
                                    return false
                                }

                                override fun onDoubleTap(e: MotionEvent): Boolean {
                                    val forward = e.x >= (width.coerceAtLeast(1) / 2f)
                                    latestTriggerDoubleTapSeek(forward)
                                    return true
                                }

                                override fun onFling(
                                    e1: MotionEvent?,
                                    e2: MotionEvent,
                                    velocityX: Float,
                                    velocityY: Float
                                ): Boolean {
                                    val startY = e1?.y ?: return false
                                    val diffY = e2.y - startY
                                    val diffX = e2.x - e1.x
                                    if (diffY > 100f && abs(diffY) > abs(diffX) * 1.3f && velocityY > 650f && abs(velocityY) > abs(velocityX)) {
                                        latestOnFullscreenChanged(false)
                                        return true
                                    }
                                    return false
                                }
                            }
                        )
                        setOnTouchListener { _, event ->
                            scaleDetector.onTouchEvent(event)
                            val gestureHandled = gestureDetector.onTouchEvent(event)
                            event.pointerCount > 1 || gestureHandled
                        }
                        PlaybackHolder.attachPlayerView(this, player)
                        findViewById<View>(androidx.media3.ui.R.id.exo_settings)?.visibility = View.GONE
                    }
                },
                update = { view ->
                    PlaybackHolder.attachPlayerView(view, player)
                    val targetMode = if (isVerticalVideo || zoomToFill) {
                        AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                    } else {
                        AspectRatioFrameLayout.RESIZE_MODE_FIT
                    }
                    if (view.resizeMode != targetMode) {
                        view.resizeMode = targetMode
                    }
                },
                onRelease = { view ->
                    PlaybackHolder.detachPlayerViewIfOwner(view)
                }
            )
            DoubleTapSeekOverlay(
                isForward = seekOverlayIsForward,
                accumulatedSeconds = seekOverlayAccumulatedSec,
                modifier = Modifier.fillMaxSize()
            )
            if (isBuffering) {
                CircularProgressIndicator(
                    modifier = Modifier.align(Alignment.Center),
                    color = MaterialTheme.colorScheme.primary
                )
            }
            androidx.compose.animation.AnimatedVisibility(
                visible = zoomToastText != null,
                enter = fadeIn(tween(140)),
                exit = fadeOut(tween(240)),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 20.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = Color.Black.copy(alpha = 0.72f)
                ) {
                    Text(
                        text = zoomToastText.orEmpty(),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                    )
                }
            }
            val cfg = LocalConfiguration.current
            val screenAspect = cfg.screenWidthDp.toFloat() / cfg.screenHeightDp.toFloat().coerceAtLeast(1f)
            val hasBlackBars = !isVerticalVideo && videoAspectRatio > 0f && abs(screenAspect - videoAspectRatio) > 0.12f
            val showZoomInCapsule = !isVerticalVideo && (hasBlackBars || zoomToFill)
            if (isScreenLocked) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clickable(
                            interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                            indication = null
                        ) { controlsVisible = !controlsVisible }
                ) {
                    androidx.compose.animation.AnimatedVisibility(
                        visible = controlsVisible,
                        enter = fadeIn(tween(160)),
                        exit = fadeOut(tween(200)),
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 28.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(22.dp),
                            color = Color.Black.copy(alpha = 0.72f),
                            border = BorderStroke(0.5.dp, Color.White.copy(alpha = 0.25f)),
                            modifier = Modifier.clickable { isScreenLocked = false }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.LockOpen,
                                    contentDescription = stringResource(R.string.action_unlock),
                                    tint = Color.White,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = stringResource(R.string.action_unlock),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White
                                )
                            }
                        }
                    }
                }
            }
            androidx.compose.animation.AnimatedVisibility(
                visible = controlsVisible && !isScreenLocked,
                enter = fadeIn(tween(180)),
                exit = fadeOut(tween(220)),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 12.dp, end = 14.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                Surface(
                    shape = CircleShape,
                    color = Color.Black.copy(alpha = 0.56f),
                    border = BorderStroke(0.5.dp, Color.White.copy(alpha = 0.16f)),
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .clickable { showPlayerSettingsSheet = true }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Settings,
                            contentDescription = stringResource(R.string.player_options_title),
                            tint = Color.White,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                Surface(
                    shape = RoundedCornerShape(17.dp),
                    color = Color.Black.copy(alpha = 0.56f),
                    border = BorderStroke(0.5.dp, Color.White.copy(alpha = 0.16f))
                ) {
                    Row(
                        modifier = Modifier.height(34.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (showZoomInCapsule) {
                            Box(
                                modifier = Modifier
                                    .size(width = 38.dp, height = 34.dp)
                                    .clickable {
                                        zoomToFill = !zoomToFill
                                        zoomToastText = if (zoomToFill) zoomFillLabel else zoomOrigLabel
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = if (zoomToFill) Icons.Rounded.FitScreen else Icons.Rounded.ZoomOutMap,
                                    contentDescription = stringResource(R.string.action_toggle_zoom),
                                    tint = Color.White,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .width(1.dp)
                                    .height(16.dp)
                                    .background(Color.White.copy(alpha = 0.22f))
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(width = if (showZoomInCapsule) 38.dp else 36.dp, height = 34.dp)
                                .clickable { onFullscreenChanged(false) },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.FullscreenExit,
                                contentDescription = stringResource(R.string.action_fullscreen),
                                tint = Color.White,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
                }
            }
        }
        if (showPlayerSettingsSheet && stream != null) {
            PlayerSettingsSheet(
                state = state,
                stream = stream,
                isScreenLocked = isScreenLocked,
                onDismiss = { showPlayerSettingsSheet = false },
                onOpenQuality = { showQualityDialog = true },
                onOpenSpeed = { showSpeedDialog = true },
                onOpenAudioTrack = { showAudioTrackDialog = true },
                onOpenSleep = { showSleepDialog = true },
                onToggleLock = { isScreenLocked = !isScreenLocked },
                onEnterPip = onEnterPip,
                onReload = onRetry
            )
        }
        if (showQualityDialog && stream != null) {
            PlayerQualityDialog(
                state = state,
                onDismiss = { showQualityDialog = false },
                onSelectQuality = onSwitchQuality
            )
        }
        if (showSpeedDialog && stream != null) {
            PlayerSpeedDialog(
                state = state,
                onDismiss = { showSpeedDialog = false },
                onSelectSpeed = onSetSpeed
            )
        }
        if (showAudioTrackDialog && stream != null) {
            PlayerAudioTrackDialog(
                stream = stream,
                onDismiss = { showAudioTrackDialog = false },
                onSelectTrack = onSwitchAudioTrack
            )
        }
        if (showSleepDialog && stream != null) {
            PlayerSleepDialog(
                state = state,
                onDismiss = { showSleepDialog = false },
                onSelectSleepTimer = onSetSleepTimer
            )
        }
        return
    }

    val detailsScrollState = rememberScrollState()
    var relatedChannelOnly by remember(stream?.sourceUrl) { mutableStateOf(false) }
    LaunchedEffect(stream?.sourceUrl) {
        detailsScrollState.scrollTo(0)
    }
    LaunchedEffect(detailsScrollState, stream?.sourceUrl, stream?.relatedItems?.size, state.hasMoreRelated, state.isLoadingMoreRelated) {
        if (stream != null && !stream.isOffline && stream.relatedItems.isNotEmpty()) {
            snapshotFlow {
                detailsScrollState.maxValue > 0 && detailsScrollState.value >= detailsScrollState.maxValue - 360
            }
                .distinctUntilChanged()
                .collect { nearEnd ->
                    if (nearEnd && state.hasMoreRelated && !state.isLoadingMoreRelated) {
                        onLoadMoreRelated()
                    }
                }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(top = contentPadding.calculateTopPadding() + 8.dp)
    ) {
        // Top navigation bar: Back to Home + Search + Downloads + Settings (always visible)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            IconButton(
                onClick = onOpenSearch,
                modifier = Modifier.size(38.dp)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = stringResource(R.string.action_close),
                    tint = MaterialTheme.colorScheme.onSurface
                )
            }
            Surface(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(16.dp))
                    .clickable(onClick = onOpenSearch),
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = stringResource(R.string.tab_search),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = stringResource(R.string.search_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Box {
                IconButton(
                    onClick = onOpenDownloads,
                    modifier = Modifier.size(38.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Download,
                        contentDescription = stringResource(R.string.downloads_title),
                        tint = if (activeDownloadCount > 0) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (activeDownloadCount > 0) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = 6.dp, end = 6.dp)
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary)
                    )
                }
            }
            IconButton(
                onClick = onOpenSettings,
                modifier = Modifier.size(38.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Settings,
                    contentDescription = stringResource(R.string.tab_settings),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Spacer(modifier = Modifier.height(10.dp))

        if (stream == null && !state.isExtracting) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(360.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = Icons.Rounded.PlayCircle,
                        contentDescription = stringResource(R.string.nothing_playing),
                        tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f),
                        modifier = Modifier.size(64.dp)
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = stringResource(R.string.nothing_playing),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.nothing_playing_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }
            }
            return@Column
        }

        // Video / Audio Stage (swipe down on video to shrink into floating mini-player)
        Surface(
            modifier = (if (isVerticalVideo && stream != null && !stream.isAudioOnly) {
                Modifier
                    .fillMaxWidth()
                    .height(420.dp)
            } else {
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
            }).then(
                if (stream != null && !stream.isAudioOnly) {
                    Modifier.pointerInput(stream.sourceUrl) {
                        var totalDownDrag = 0f
                        detectVerticalDragGestures(
                            onDragStart = { totalDownDrag = 0f },
                            onDragEnd = {
                                if (totalDownDrag > 140f) {
                                    onMinimize()
                                }
                                totalDownDrag = 0f
                            },
                            onDragCancel = { totalDownDrag = 0f },
                            onVerticalDrag = { _, dragAmount ->
                                if (dragAmount > 0f) {
                                    totalDownDrag += dragAmount
                                }
                            }
                        )
                    }
                } else Modifier
            ),
            shape = RectangleShape,
            color = Color.Black
        ) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                if (state.isExtracting) {
                    CircularProgressIndicator(
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(36.dp)
                    )
                } else if (stream != null && stream.isAudioOnly) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        if (stream.thumbnailUrl.isNotBlank()) {
                            ThumbnailImage(
                                url = stream.thumbnailUrl,
                                contentDescription = stream.title,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black.copy(alpha = 0.58f))
                        )
                        // Subtle Audio badge at top-left
                        Surface(
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(10.dp),
                            shape = RoundedCornerShape(8.dp),
                            color = Color.Black.copy(alpha = 0.55f)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.GraphicEq,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = stringResource(R.string.audio_stream_badge),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White
                                )
                            }
                        }
                        // Controls inside the 16:9 card (matches video player ergonomics)
                        Row(
                            modifier = Modifier.align(Alignment.Center),
                            horizontalArrangement = Arrangement.spacedBy(20.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .clickable { onSeekBy(-10_000L) },
                                shape = CircleShape,
                                color = Color.Black.copy(alpha = 0.5f)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.Replay10,
                                        contentDescription = stringResource(R.string.action_replay_10),
                                        tint = Color.White,
                                        modifier = Modifier.size(24.dp)
                                    )
                                }
                            }
                            Surface(
                                modifier = Modifier
                                    .size(60.dp)
                                    .clip(CircleShape)
                                    .clickable(onClick = onTogglePlay),
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primary
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                        contentDescription = stringResource(R.string.action_play_pause),
                                        tint = MaterialTheme.colorScheme.onPrimary,
                                        modifier = Modifier.size(32.dp)
                                    )
                                }
                            }
                            Surface(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .clickable { onSeekBy(10_000L) },
                                shape = CircleShape,
                                color = Color.Black.copy(alpha = 0.5f)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.Forward10,
                                        contentDescription = stringResource(R.string.action_forward_10),
                                        tint = Color.White,
                                        modifier = Modifier.size(24.dp)
                                    )
                                }
                            }
                        }
                    }
                } else if (player != null) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            (LayoutInflater.from(ctx).inflate(R.layout.vm_player_view, null, false) as PlayerView).apply {
                                useController = true
                                controllerAutoShow = true
                                controllerShowTimeoutMs = 2800
                                setControllerVisibilityListener(
                                    PlayerView.ControllerVisibilityListener { visibility ->
                                        controlsVisible = (visibility == View.VISIBLE)
                                    }
                                )
                                resizeMode = if (latestIsVerticalVideo) {
                                    AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                                } else {
                                    AspectRatioFrameLayout.RESIZE_MODE_FIT
                                }
                                val gestureDetector = GestureDetector(
                                    ctx,
                                    object : GestureDetector.SimpleOnGestureListener() {
                                        override fun onSingleTapUp(e: MotionEvent): Boolean {
                                            val activeDir = latestSeekOverlayIsForward ?: return false
                                            val forward = e.x >= (width.coerceAtLeast(1) / 2f)
                                            if (forward == activeDir) {
                                                latestTriggerDoubleTapSeek(forward)
                                                return true
                                            }
                                            return false
                                        }

                                        override fun onDoubleTap(e: MotionEvent): Boolean {
                                            val forward = e.x >= (width.coerceAtLeast(1) / 2f)
                                            latestTriggerDoubleTapSeek(forward)
                                            return true
                                        }

                                        override fun onFling(
                                            e1: MotionEvent?,
                                            e2: MotionEvent,
                                            velocityX: Float,
                                            velocityY: Float
                                        ): Boolean {
                                            val startY = e1?.y ?: return false
                                            val diffY = e2.y - startY
                                            val diffX = e2.x - e1.x
                                            if (diffY < -100f && abs(diffY) > abs(diffX) * 1.3f && velocityY < -650f && abs(velocityY) > abs(velocityX)) {
                                                latestOnFullscreenChanged(true)
                                                return true
                                            }
                                            return false
                                        }
                                    }
                                )
                                setOnTouchListener { _, event ->
                                    gestureDetector.onTouchEvent(event)
                                }
                                PlaybackHolder.attachPlayerView(this, player)
                                findViewById<View>(androidx.media3.ui.R.id.exo_settings)?.visibility = View.GONE
                            }
                        },
                        update = { view ->
                            PlaybackHolder.attachPlayerView(view, player)
                            val targetMode = if (isVerticalVideo) {
                                AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                            } else {
                                AspectRatioFrameLayout.RESIZE_MODE_FIT
                            }
                            if (view.resizeMode != targetMode) {
                                view.resizeMode = targetMode
                            }
                        },
                        onRelease = { view ->
                            PlaybackHolder.detachPlayerViewIfOwner(view)
                        }
                    )
                    DoubleTapSeekOverlay(
                        isForward = seekOverlayIsForward,
                        accumulatedSeconds = seekOverlayAccumulatedSec,
                        modifier = Modifier.fillMaxSize()
                    )
                    if (!hasFirstFrame && stream != null && stream.thumbnailUrl.isNotBlank()) {
                        Box(modifier = Modifier.fillMaxSize()) {
                            ThumbnailImage(
                                url = stream.thumbnailUrl,
                                contentDescription = stream.title,
                                modifier = Modifier.fillMaxSize()
                            )
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(Color.Black.copy(alpha = 0.35f))
                            )
                        }
                    }
                } else {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                }
                if (isBuffering && !state.isExtracting) {
                    CircularProgressIndicator(
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(36.dp)
                    )
                }
                if (!state.isExtracting && stream != null && !stream.isAudioOnly && player != null) {
                    if (isScreenLocked) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .clickable(
                                    interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                                    indication = null
                                ) { controlsVisible = !controlsVisible }
                        ) {
                            androidx.compose.animation.AnimatedVisibility(
                                visible = controlsVisible,
                                enter = fadeIn(tween(160)),
                                exit = fadeOut(tween(200)),
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .padding(bottom = 14.dp)
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(20.dp),
                                    color = Color.Black.copy(alpha = 0.72f),
                                    border = BorderStroke(0.5.dp, Color.White.copy(alpha = 0.25f)),
                                    modifier = Modifier.clickable { isScreenLocked = false }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.LockOpen,
                                            contentDescription = stringResource(R.string.action_unlock),
                                            tint = Color.White,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Text(
                                            text = stringResource(R.string.action_unlock),
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = Color.White
                                        )
                                    }
                                }
                            }
                        }
                    }
                    androidx.compose.animation.AnimatedVisibility(
                        visible = controlsVisible && !isScreenLocked,
                        enter = fadeIn(tween(180)),
                        exit = fadeOut(tween(220)),
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(8.dp)
                    ) {
                        Surface(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .clickable { onMinimize() },
                            shape = CircleShape,
                            color = Color.Black.copy(alpha = 0.55f)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.KeyboardArrowDown,
                                    contentDescription = stringResource(R.string.action_minimize),
                                    tint = Color.White,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }
                    }
                    androidx.compose.animation.AnimatedVisibility(
                        visible = controlsVisible && !isScreenLocked,
                        enter = fadeIn(tween(180)),
                        exit = fadeOut(tween(220)),
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp)
                    ) {
                        Surface(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .clickable { showPlayerSettingsSheet = true },
                            shape = CircleShape,
                            color = Color.Black.copy(alpha = 0.55f)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.Settings,
                                    contentDescription = stringResource(R.string.player_options_title),
                                    tint = Color.White,
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                        }
                    }
                    androidx.compose.animation.AnimatedVisibility(
                        visible = controlsVisible && !isScreenLocked,
                        enter = fadeIn(tween(180)),
                        exit = fadeOut(tween(220)),
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(8.dp)
                    ) {
                        Surface(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .clickable { onFullscreenChanged(true) },
                            shape = CircleShape,
                            color = Color.Black.copy(alpha = 0.55f)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.OpenInFull,
                                    contentDescription = stringResource(R.string.action_fullscreen),
                                    tint = Color.White,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        // Scrollable content below the pinned video stage
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(detailsScrollState)
                .padding(
                    start = 16.dp,
                    end = 16.dp,
                    bottom = contentPadding.calculateBottomPadding() + 24.dp
                )
        ) {
        playbackError?.let { err ->
            Spacer(modifier = Modifier.height(10.dp))
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.errorContainer
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = onRetry) {
                        Text(
                            text = stringResource(R.string.action_retry),
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                    }
                }
            }
        }

        if (stream != null) {
            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = stream.title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val canOpenChannel = stream.uploaderUrl.isNotBlank()
                Text(
                    text = if (canOpenChannel) "${stream.uploader} ›" else stream.uploader,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = if (canOpenChannel) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (canOpenChannel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .then(
                            if (canOpenChannel) {
                                Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { onOpenChannel(stream.uploaderUrl, stream.uploader) }
                                    .padding(vertical = 2.dp)
                            } else Modifier
                        )
                )
                if (stream.isOffline || stream.isAudioOnly) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.primaryContainer
                    ) {
                        val badgeLabel = when {
                            stream.isOffline -> stringResource(R.string.offline_badge) + " · " + stream.qualityLabel
                            else -> stringResource(R.string.audio_stream_badge)
                        }
                        Text(
                            text = badgeLabel,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }
            }
            val metaParts = buildList {
                val views = UrlHelper.formatViews(stream.viewCount)
                if (views.isNotBlank()) add(stringResource(R.string.views_label, views))
                val cleanDate = UrlHelper.formatUploadDate(stream.uploadDate)
                if (cleanDate.isNotBlank()) add(cleanDate)
            }
            if (metaParts.isNotEmpty()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = metaParts.joinToString(" · "),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Single slim iconic action bar: [Video | Audio] | Download | Save | Share
            val shareCtx = LocalContext.current
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .padding(horizontal = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val isAudioOnlyPlatform = SearchPlatform.isAudioOnlyUrlOrHost(stream.sourceUrl, stream.sourceHost)
                    if (!stream.isOffline && isAudioOnlyPlatform) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f),
                            modifier = Modifier.padding(vertical = 4.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Headphones,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = stringResource(R.string.audio_only_badge),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    } else if (!stream.isOffline) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHighest,
                            modifier = Modifier.padding(vertical = 4.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                val videoActive = !stream.isAudioOnly
                                Box(
                                    modifier = Modifier
                                        .size(width = 42.dp, height = 34.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(
                                            if (videoActive) MaterialTheme.colorScheme.primaryContainer
                                            else Color.Transparent
                                        )
                                        .clickable {
                                            if (!videoActive) onSwitchMode(StreamMode.VIDEO)
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Videocam,
                                        contentDescription = stringResource(R.string.mode_video),
                                        tint = if (videoActive) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .size(width = 42.dp, height = 34.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(
                                            if (!videoActive) MaterialTheme.colorScheme.primaryContainer
                                            else Color.Transparent
                                        )
                                        .clickable {
                                            if (videoActive) onSwitchMode(StreamMode.AUDIO)
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Headphones,
                                        contentDescription = stringResource(R.string.mode_audio),
                                        tint = if (!videoActive) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(19.dp)
                                    )
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.weight(1f))

                    if (!stream.isOffline) {
                        IconButton(onClick = onRetry) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = stringResource(R.string.action_reload),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    if (stream.isOffline) {
                        IconButton(
                            onClick = {
                                val mime = if (stream.isAudioOnly) "audio/*" else "video/*"
                                runCatching {
                                    shareCtx.startActivity(
                                        Intent(Intent.ACTION_VIEW).apply {
                                            setDataAndType(Uri.parse(stream.sourceUrl), mime)
                                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                                        }
                                    )
                                }
                            }
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                contentDescription = stringResource(R.string.action_open_with),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else {
                        IconButton(onClick = { showDownloadDialog = true }) {
                            Icon(
                                imageVector = Icons.Rounded.Download,
                                contentDescription = stringResource(R.string.action_download),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    IconButton(onClick = onToggleFavorite) {
                        Icon(
                            imageVector = if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                            contentDescription = stringResource(if (isFavorite) R.string.action_saved else R.string.action_save),
                            tint = if (isFavorite) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    IconButton(
                        onClick = {
                            val sendIntent = if (stream.isOffline) {
                                Intent(Intent.ACTION_SEND).apply {
                                    type = if (stream.isAudioOnly) "audio/*" else "video/*"
                                    putExtra(Intent.EXTRA_STREAM, Uri.parse(stream.sourceUrl))
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                            } else {
                                Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_SUBJECT, stream.title)
                                    putExtra(Intent.EXTRA_TEXT, "${stream.title}\n${stream.sourceUrl}")
                                }
                            }
                            runCatching {
                                val chooser = Intent.createChooser(sendIntent, null).apply {
                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                }
                                shareCtx.startActivity(chooser)
                            }
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Share,
                            contentDescription = stringResource(R.string.action_share),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            if (stream.description.isNotBlank()) {
                val clipboard = LocalClipboardManager.current
                val ctx = LocalContext.current
                val copiedMsg = stringResource(R.string.description_copied)
                Spacer(modifier = Modifier.height(14.dp))
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp)),
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.description_label),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                            TextButton(
                                onClick = {
                                    clipboard.setText(AnnotatedString(Html.fromHtml(stream.description, Html.FROM_HTML_MODE_COMPACT).toString().trim()))
                                    Toast.makeText(ctx, copiedMsg, Toast.LENGTH_SHORT).show()
                                }
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ContentCopy,
                                    contentDescription = stringResource(R.string.action_copy),
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = stringResource(R.string.action_copy),
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                        }
                        SelectionContainer {
                            Text(
                                text = remember(stream.description) { Html.fromHtml(stream.description, Html.FROM_HTML_MODE_COMPACT).toString().trim() },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = if (descriptionExpanded) 80 else 3,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = stringResource(if (descriptionExpanded) R.string.show_less else R.string.show_more),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable { descriptionExpanded = !descriptionExpanded }
                                .padding(vertical = 2.dp)
                        )
                    }
                }
            }

            if (stream.relatedItems.isNotEmpty()) {
                val channelName = stream.uploader.trim()
                val hasChannelItems = channelName.isNotBlank() &&
                    stream.relatedItems.any { it.uploader.equals(channelName, ignoreCase = true) }
                val displayedRelated = if (relatedChannelOnly && hasChannelItems) {
                    stream.relatedItems.filter { it.uploader.equals(channelName, ignoreCase = true) }
                } else {
                    stream.relatedItems
                }
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = stringResource(R.string.related_videos),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
                if (hasChannelItems) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Surface(
                            modifier = Modifier
                                .height(34.dp)
                                .clip(RoundedCornerShape(18.dp))
                                .clickable { relatedChannelOnly = false },
                            shape = RoundedCornerShape(18.dp),
                            color = if (!relatedChannelOnly) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.surfaceContainerHigh
                        ) {
                            Box(
                                modifier = Modifier.padding(horizontal = 14.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = stringResource(R.string.filter_all),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (!relatedChannelOnly) FontWeight.SemiBold else FontWeight.Medium,
                                    color = if (!relatedChannelOnly) MaterialTheme.colorScheme.onPrimary
                                    else MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                        Surface(
                            modifier = Modifier
                                .height(34.dp)
                                .clip(RoundedCornerShape(18.dp))
                                .clickable { relatedChannelOnly = true },
                            shape = RoundedCornerShape(18.dp),
                            color = if (relatedChannelOnly) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.surfaceContainerHigh
                        ) {
                            Box(
                                modifier = Modifier.padding(horizontal = 14.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = stringResource(R.string.filter_from_channel, channelName),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (relatedChannelOnly) FontWeight.SemiBold else FontWeight.Medium,
                                    color = if (relatedChannelOnly) MaterialTheme.colorScheme.onPrimary
                                    else MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    displayedRelated.forEach { item ->
                        val isItemLoading = state.isExtracting && state.loadingUrl == item.url
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable(enabled = !isItemLoading) { onPlayRelated(item.url) },
                            shape = RoundedCornerShape(14.dp),
                            color = if (isItemLoading) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                            else MaterialTheme.colorScheme.surfaceContainerLow,
                            border = if (isItemLoading) BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.7f)) else null
                        ) {
                            Row(
                                modifier = Modifier.padding(8.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .width(120.dp)
                                        .aspectRatio(16f / 9f)
                                        .background(Color.Black)
                                ) {
                                    ThumbnailImage(
                                        url = item.thumbnailUrl,
                                        contentDescription = item.title,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                    val dur = UrlHelper.formatDuration(item.durationSec)
                                    if (dur.isNotBlank()) {
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = Color.Black.copy(alpha = 0.78f),
                                            modifier = Modifier
                                                .align(Alignment.BottomEnd)
                                                .padding(4.dp)
                                        ) {
                                            Text(
                                                text = dur,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = Color.White,
                                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                            )
                                        }
                                    }
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.title,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(modifier = Modifier.height(3.dp))
                                    val sub = buildList {
                                        if (item.uploader.isNotBlank()) add(item.uploader)
                                        val v = UrlHelper.formatViews(item.viewCount)
                                        if (v.isNotBlank()) add(stringResource(R.string.views_label, v))
                                    }.joinToString(" · ")
                                    Text(
                                        text = sub,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (isItemLoading) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                } else {
                                    var relMenuExpanded by remember(item.url) { mutableStateOf(false) }
                                    val relShareCtx = LocalContext.current
                                    Box {
                                        IconButton(
                                            onClick = { relMenuExpanded = true },
                                            modifier = Modifier.size(30.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.MoreHoriz,
                                                contentDescription = stringResource(R.string.action_more_options),
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(19.dp)
                                            )
                                        }
                                        DropdownMenu(
                                            expanded = relMenuExpanded,
                                            onDismissRequest = { relMenuExpanded = false }
                                        ) {
                                            DropdownMenuItem(
                                                text = { Text(stringResource(R.string.action_play_audio)) },
                                                leadingIcon = {
                                                    Icon(
                                                        imageVector = Icons.Rounded.Headphones,
                                                        contentDescription = null,
                                                        modifier = Modifier.size(19.dp)
                                                    )
                                                },
                                                onClick = {
                                                    relMenuExpanded = false
                                                    onPlayRelatedAudio(item.url)
                                                }
                                            )
                                            DropdownMenuItem(
                                                text = { Text(stringResource(R.string.action_save)) },
                                                leadingIcon = {
                                                    Icon(
                                                        imageVector = Icons.Rounded.FavoriteBorder,
                                                        contentDescription = null,
                                                        modifier = Modifier.size(19.dp)
                                                    )
                                                },
                                                onClick = {
                                                    relMenuExpanded = false
                                                    onSaveRelated(item)
                                                }
                                            )
                                            DropdownMenuItem(
                                                text = { Text(stringResource(R.string.action_share)) },
                                                leadingIcon = {
                                                    Icon(
                                                        imageVector = Icons.Rounded.Share,
                                                        contentDescription = null,
                                                        modifier = Modifier.size(19.dp)
                                                    )
                                                },
                                                onClick = {
                                                    relMenuExpanded = false
                                                    runCatching {
                                                        val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                                            type = "text/plain"
                                                            putExtra(Intent.EXTRA_SUBJECT, item.title)
                                                            putExtra(Intent.EXTRA_TEXT, "${item.title}\n${item.url}")
                                                        }
                                                        val chooser = Intent.createChooser(sendIntent, null).apply {
                                                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                                        }
                                                        relShareCtx.startActivity(chooser)
                                                    }
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (state.isLoadingMoreRelated) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
        }
        }
    }

    if (showQualityDialog && stream != null) {
        PlayerQualityDialog(
            state = state,
            onDismiss = { showQualityDialog = false },
            onSelectQuality = onSwitchQuality
        )
    }

    if (showSpeedDialog && stream != null) {
        PlayerSpeedDialog(
            state = state,
            onDismiss = { showSpeedDialog = false },
            onSelectSpeed = onSetSpeed
        )
    }

    if (showSleepDialog && stream != null) {
        PlayerSleepDialog(
            state = state,
            onDismiss = { showSleepDialog = false },
            onSelectSleepTimer = onSetSleepTimer
        )
    }

    if (showPlayerSettingsSheet && stream != null) {
        PlayerSettingsSheet(
            state = state,
            stream = stream,
            isScreenLocked = isScreenLocked,
            onDismiss = { showPlayerSettingsSheet = false },
            onOpenQuality = { showQualityDialog = true },
            onOpenSpeed = { showSpeedDialog = true },
            onOpenAudioTrack = { showAudioTrackDialog = true },
            onOpenSleep = { showSleepDialog = true },
            onToggleLock = { isScreenLocked = !isScreenLocked },
            onEnterPip = onEnterPip,
            onReload = onRetry
        )
    }

    if (showAudioTrackDialog && stream != null) {
        PlayerAudioTrackDialog(
            stream = stream,
            onDismiss = { showAudioTrackDialog = false },
            onSelectTrack = onSwitchAudioTrack
        )
    }

    if (showDownloadDialog && stream != null) {
        PlayerDownloadDialog(
            stream = stream,
            onDismiss = { showDownloadDialog = false },
            onStartDownload = onStartDownload
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlayerSettingsSheet(
    state: StreamUiState,
    stream: ResolvedStream,
    isScreenLocked: Boolean,
    onDismiss: () -> Unit,
    onOpenQuality: () -> Unit,
    onOpenSpeed: () -> Unit,
    onOpenAudioTrack: () -> Unit,
    onOpenSleep: () -> Unit,
    onToggleLock: () -> Unit,
    onEnterPip: () -> Unit,
    onReload: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 24.dp)
        ) {
            if (!stream.isOffline && !stream.isAudioOnly) {
                val qLabel = when (state.activeQuality) {
                    StreamQuality.AUTO -> "${stringResource(R.string.quality_auto)} (${stream.qualityLabel})"
                    StreamQuality.Q1080 -> stringResource(R.string.quality_1080)
                    StreamQuality.Q720 -> stringResource(R.string.quality_720)
                    StreamQuality.Q480 -> stringResource(R.string.quality_480)
                    StreamQuality.Q360 -> stringResource(R.string.quality_360)
                }
                PlayerSheetRow(
                    icon = Icons.Rounded.Tune,
                    title = stringResource(R.string.action_quality),
                    value = qLabel,
                    onClick = { onDismiss(); onOpenQuality() }
                )
            }
            PlayerSheetRow(
                icon = Icons.Rounded.Speed,
                title = stringResource(R.string.action_speed),
                value = "${state.playbackSpeed.toString().removeSuffix(".0")}×",
                onClick = { onDismiss(); onOpenSpeed() }
            )
            if (!stream.isOffline && stream.audioTracks.size >= 2) {
                val curTrack = stream.audioTracks.firstOrNull { it.id == stream.selectedAudioTrackId }
                    ?: stream.audioTracks.first()
                PlayerSheetRow(
                    icon = Icons.Rounded.GraphicEq,
                    title = stringResource(R.string.settings_audio_track),
                    value = curTrack.label,
                    onClick = { onDismiss(); onOpenAudioTrack() }
                )
            }
            PlayerSheetRow(
                icon = Icons.Rounded.Timer,
                title = stringResource(R.string.action_sleep_timer),
                value = if (state.sleepMinutes > 0) "${state.sleepMinutes}m" else stringResource(R.string.sleep_off),
                onClick = { onDismiss(); onOpenSleep() }
            )
            if (!stream.isAudioOnly) {
                PlayerSheetRow(
                    icon = if (isScreenLocked) Icons.Rounded.Lock else Icons.Rounded.LockOpen,
                    title = stringResource(R.string.action_lock_screen),
                    value = stringResource(if (isScreenLocked) R.string.screen_locked_hint else R.string.action_unlock),
                    onClick = { onDismiss(); onToggleLock() }
                )
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    PlayerSheetRow(
                        icon = Icons.Rounded.PictureInPictureAlt,
                        title = stringResource(R.string.action_pip),
                        value = null,
                        onClick = { onDismiss(); onEnterPip() }
                    )
                }
            }
            if (!stream.isOffline) {
                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 4.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                )
                PlayerSheetRow(
                    icon = Icons.Rounded.Refresh,
                    title = stringResource(R.string.action_reload),
                    value = null,
                    onClick = { onDismiss(); onReload() }
                )
            }
        }
    }
}

@Composable
private fun PlayerSheetRow(
    icon: ImageVector,
    title: String,
    value: String?,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = title,
            tint = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(22.dp)
        )
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f)
        )
        if (!value.isNullOrBlank()) {
            Text(
                text = value,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun PlayerAudioTrackDialog(
    stream: ResolvedStream,
    onDismiss: () -> Unit,
    onSelectTrack: (AudioTrackOption) -> Unit
) {
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(text = stringResource(R.string.settings_audio_track))
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                stream.audioTracks.forEach { track ->
                    val selected = track.id == stream.selectedAudioTrackId
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable {
                                onSelectTrack(track)
                                onDismiss()
                            }
                            .padding(horizontal = 8.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = track.label,
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (selected) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        if (selected) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(text = stringResource(android.R.string.cancel))
            }
        }
    )
}

@Composable
private fun ActionChipPill(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(20.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer
        else MaterialTheme.colorScheme.surfaceContainerHigh
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(40.dp)
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (selected) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(5.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = if (selected) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun PlaybackSegmentButton(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(10.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f)
        else Color.Transparent
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(38.dp)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (selected) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(15.dp)
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = if (selected) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}


@Composable
private fun DoubleTapSeekOverlay(
    isForward: Boolean?,
    accumulatedSeconds: Int,
    modifier: Modifier = Modifier
) {
    val labelShadow = Shadow(
        color = Color.Black.copy(alpha = 0.72f),
        offset = Offset(0f, 1.5f),
        blurRadius = 6f
    )
    Box(modifier = modifier) {
        androidx.compose.animation.AnimatedVisibility(
            visible = isForward == false && accumulatedSeconds > 0,
            enter = fadeIn(tween(90)),
            exit = fadeOut(tween(200)),
            modifier = Modifier
                .align(Alignment.CenterStart)
                .padding(start = 34.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.ChevronLeft,
                        contentDescription = null,
                        tint = Color.Black.copy(alpha = 0.55f),
                        modifier = Modifier.size(30.dp)
                    )
                    Icon(
                        imageVector = Icons.Rounded.ChevronLeft,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(28.dp)
                    )
                }
                Text(
                    text = "-$accumulatedSeconds",
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        shadow = labelShadow
                    ),
                    color = Color.White
                )
            }
        }
        androidx.compose.animation.AnimatedVisibility(
            visible = isForward == true && accumulatedSeconds > 0,
            enter = fadeIn(tween(90)),
            exit = fadeOut(tween(200)),
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 34.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "+$accumulatedSeconds",
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        shadow = labelShadow
                    ),
                    color = Color.White
                )
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = null,
                        tint = Color.Black.copy(alpha = 0.55f),
                        modifier = Modifier.size(30.dp)
                    )
                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(28.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun SmartReloadPill(onClick: () -> Unit) {
    Surface(
        modifier = Modifier
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(18.dp),
        color = Color.Black.copy(alpha = 0.72f),
        border = BorderStroke(0.5.dp, Color.White.copy(alpha = 0.24f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Refresh,
                contentDescription = stringResource(R.string.action_reload),
                tint = Color.White,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = stringResource(R.string.action_reload),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = Color.White
            )
        }
    }
}
