package com.vmapps.stream.ui.components

import android.view.LayoutInflater
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateIntOffsetAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.vmapps.stream.R
import kotlin.math.roundToInt

private enum class MiniCorner {
    TOP_START, TOP_END, BOTTOM_START, BOTTOM_END
}

@Composable
fun FloatingVideoMiniPlayer(
    player: ExoPlayer,
    isVerticalVideo: Boolean,
    isPlaying: Boolean,
    progressFraction: Float,
    onTogglePlay: () -> Unit,
    onOpen: () -> Unit,
    onStop: () -> Unit,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val marginPx = with(density) { 12.dp.roundToPx() }
    val widthDp = if (isVerticalVideo) 114.dp else 198.dp
    val heightDp = if (isVerticalVideo) 202.dp else 112.dp
    val cardWidthPx = with(density) { widthDp.roundToPx() }
    val cardHeightPx = with(density) { heightDp.roundToPx() }

    var corner by remember { mutableStateOf(MiniCorner.BOTTOM_END) }
    var isDragging by remember { mutableStateOf(false) }
    var dragX by remember { mutableFloatStateOf(0f) }
    var dragY by remember { mutableFloatStateOf(0f) }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val maxX = (constraints.maxWidth - cardWidthPx - marginPx).coerceAtLeast(marginPx)
        val maxY = (constraints.maxHeight - cardHeightPx - marginPx).coerceAtLeast(marginPx)

        val anchorOffset = when (corner) {
            MiniCorner.TOP_START -> IntOffset(marginPx, marginPx)
            MiniCorner.TOP_END -> IntOffset(maxX, marginPx)
            MiniCorner.BOTTOM_START -> IntOffset(marginPx, maxY)
            MiniCorner.BOTTOM_END -> IntOffset(maxX, maxY)
        }

        val animatedOffset by animateIntOffsetAsState(
            targetValue = if (isDragging) {
                IntOffset(
                    x = (anchorOffset.x + dragX).roundToInt().coerceIn(marginPx, maxX),
                    y = (anchorOffset.y + dragY).roundToInt().coerceIn(marginPx, maxY)
                )
            } else {
                anchorOffset
            },
            animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
            label = "floatingMiniOffset"
        )

        Surface(
            modifier = Modifier
                .offset { animatedOffset }
                .width(widthDp)
                .height(heightDp)
                .pointerInput(maxX, maxY, corner) {
                    detectDragGestures(
                        onDragStart = {
                            isDragging = true
                            dragX = 0f
                            dragY = 0f
                        },
                        onDragEnd = {
                            val currentX = anchorOffset.x + dragX
                            val currentY = anchorOffset.y + dragY
                            val dismissThreshold = with(density) { 105.dp.toPx() }
                            if (currentX < -dismissThreshold || currentX > maxX + dismissThreshold) {
                                isDragging = false
                                dragX = 0f
                                dragY = 0f
                                onStop()
                                return@detectDragGestures
                            }
                            val midX = (marginPx + maxX) / 2f
                            val midY = (marginPx + maxY) / 2f
                            corner = when {
                                currentX < midX && currentY < midY -> MiniCorner.TOP_START
                                currentX >= midX && currentY < midY -> MiniCorner.TOP_END
                                currentX < midX && currentY >= midY -> MiniCorner.BOTTOM_START
                                else -> MiniCorner.BOTTOM_END
                            }
                            isDragging = false
                            dragX = 0f
                            dragY = 0f
                        },
                        onDragCancel = {
                            isDragging = false
                            dragX = 0f
                            dragY = 0f
                        },
                        onDrag = { change, dragAmount ->
                            change.consume()
                            dragX += dragAmount.x
                            dragY += dragAmount.y
                        }
                    )
                }
                .clickable(onClick = onOpen),
            shape = RectangleShape,
            color = Color.Black,
            tonalElevation = 6.dp,
            shadowElevation = 10.dp,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black)
                    .then(
                        if (isVerticalVideo) Modifier.aspectRatio(9f / 16f)
                        else Modifier.aspectRatio(16f / 9f)
                    )
            ) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        (LayoutInflater.from(ctx).inflate(R.layout.vm_player_view, null, false) as PlayerView).apply {
                            useController = false
                            resizeMode = if (isVerticalVideo) {
                                AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                            } else {
                                AspectRatioFrameLayout.RESIZE_MODE_FIT
                            }
                            this.player = player
                        }
                    },
                    update = { view ->
                        if (view.player != player) {
                            view.player = player
                        }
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
                        if (view.player == player) {
                            view.player = null
                        }
                    }
                )

                // Top-right close button
                Surface(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .size(26.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onStop),
                    shape = CircleShape,
                    color = Color.Black.copy(alpha = 0.6f)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.action_stop),
                            tint = Color.White,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }

                // Bottom-right Play/Pause button
                Surface(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(horizontal = 6.dp, vertical = 8.dp)
                        .size(32.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onTogglePlay),
                    shape = CircleShape,
                    color = Color.Black.copy(alpha = 0.6f)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = stringResource(R.string.action_play_pause),
                            tint = Color.White,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                // Hairline progress bar at bottom edge
                if (progressFraction > 0f) {
                    LinearProgressIndicator(
                        progress = { progressFraction.coerceIn(0f, 1f) },
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .height(2.5.dp),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = Color.White.copy(alpha = 0.25f)
                    )
                }
            }
        }
    }
}
