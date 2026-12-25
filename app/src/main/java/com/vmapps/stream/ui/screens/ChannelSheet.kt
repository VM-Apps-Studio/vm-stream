package com.vmapps.stream.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import kotlinx.coroutines.flow.distinctUntilChanged
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.PlaylistPlay
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.vmapps.stream.R
import com.vmapps.stream.data.ChannelProfile
import com.vmapps.stream.data.StreamSearchResult
import com.vmapps.stream.data.UrlHelper
import com.vmapps.stream.ui.components.ThumbnailImage

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChannelOverlay(
    channel: ChannelProfile,
    isLoading: Boolean,
    isLoadingMore: Boolean,
    error: String?,
    activePlaylistName: String?,
    activePlaylistVideos: List<StreamSearchResult>,
    isLoadingPlaylist: Boolean,
    bottomInset: Dp = 16.dp,
    onBack: () -> Unit,
    onLoadMore: () -> Unit,
    hasMorePlaylistVideos: Boolean = false,
    isLoadingMorePlaylist: Boolean = false,
    onLoadMorePlaylist: () -> Unit = {},
    onOpenPlaylist: (String, String) -> Unit,
    onClosePlaylist: () -> Unit,
    onPlayVideo: (String) -> Unit,
    onRefresh: () -> Unit = {}
) {
    var sortTab by remember(channel.url) { mutableIntStateOf(0) } // 0=Latest, 1=Popular, 2=Playlists
    val displayedVideos = remember(channel.videos, sortTab) {
        if (sortTab == 1) channel.videos.sortedByDescending { it.viewCount } else channel.videos
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { if (activePlaylistName != null) onClosePlaylist() else onBack() }) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.action_close),
                        tint = MaterialTheme.colorScheme.onBackground
                    )
                }
                Spacer(modifier = Modifier.width(6.dp))
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    if (activePlaylistName != null) {
                        Icon(
                            imageVector = Icons.Rounded.PlaylistPlay,
                            contentDescription = activePlaylistName,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(26.dp)
                        )
                    } else if (channel.avatarUrl.isNotBlank()) {
                        ThumbnailImage(
                            url = channel.avatarUrl,
                            contentDescription = channel.name,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.AccountCircle,
                            contentDescription = channel.name,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = activePlaylistName ?: channel.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (activePlaylistName == null) {
                        val subs = UrlHelper.formatViews(channel.subscriberCount)
                        if (subs.isNotBlank()) {
                            Text(
                                text = stringResource(R.string.subscribers_label, subs),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else {
                        Text(
                            text = channel.name,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            if (activePlaylistName != null) {
                if (isLoadingPlaylist) {
                    Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                    }
                } else {
                    val plListState = rememberLazyListState()
                    LaunchedEffect(plListState, activePlaylistVideos.size, hasMorePlaylistVideos, isLoadingMorePlaylist) {
                        snapshotFlow {
                            val last = plListState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
                            val total = plListState.layoutInfo.totalItemsCount
                            total > 0 && last >= total - 3
                        }
                            .distinctUntilChanged()
                            .collect { nearEnd ->
                                if (nearEnd && hasMorePlaylistVideos && !isLoadingMorePlaylist) {
                                    onLoadMorePlaylist()
                                }
                            }
                    }
                    LazyColumn(
                        state = plListState,
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .padding(horizontal = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        itemsIndexed(activePlaylistVideos, key = { idx, item -> "${item.url}_${idx}" }) { _, item ->
                            ChannelVideoRow(item = item, onClick = { onPlayVideo(item.url) })
                        }
                        if (isLoadingMorePlaylist) {
                            item {
                                Box(
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                                }
                            }
                        }
                        item { Spacer(modifier = Modifier.height(bottomInset + 12.dp)) }
                    }
                }
                return@Column
            }

            // 3-tab switcher: Latest | Popular | Playlists
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(
                    0 to R.string.channel_sort_latest,
                    1 to R.string.channel_sort_popular,
                    2 to R.string.channel_sort_playlists
                ).forEach { (tabIdx, labelRes) ->
                    val selected = sortTab == tabIdx
                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { sortTab = tabIdx },
                        shape = RoundedCornerShape(12.dp),
                        color = if (selected) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.surfaceContainerLow
                    ) {
                        Box(
                            modifier = Modifier.padding(vertical = 9.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = stringResource(labelRes),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = if (selected) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            if (isLoading) {
                Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                }
            } else if (error != null && displayedVideos.isEmpty() && channel.playlists.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxWidth().weight(1f).padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "${stringResource(R.string.channel_load_failed)} · $error",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            } else if (sortTab == 2) {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f).padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (channel.playlists.isEmpty()) {
                        item {
                            Text(
                                text = stringResource(R.string.no_playlists),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(vertical = 16.dp)
                            )
                        }
                    } else {
                        itemsIndexed(channel.playlists, key = { idx, pl -> "${pl.url}_${idx}" }) { _, pl ->
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { onOpenPlaylist(pl.url, pl.name) },
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow
                            ) {
                                Row(
                                    modifier = Modifier.padding(8.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .width(124.dp)
                                            .aspectRatio(16f / 9f)
                                            .background(Color.Black),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (pl.thumbnailUrl.isNotBlank()) {
                                            ThumbnailImage(
                                                url = pl.thumbnailUrl,
                                                contentDescription = pl.name,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                        } else {
                                            Icon(
                                                imageVector = Icons.Rounded.PlaylistPlay,
                                                contentDescription = pl.name,
                                                tint = Color.White,
                                                modifier = Modifier.size(30.dp)
                                            )
                                        }
                                        if (pl.streamCount > 0L) {
                                            Surface(
                                                shape = RoundedCornerShape(6.dp),
                                                color = Color.Black.copy(alpha = 0.78f),
                                                modifier = Modifier
                                                    .align(Alignment.BottomEnd)
                                                    .padding(4.dp)
                                            ) {
                                                Text(
                                                    text = "${pl.streamCount}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = Color.White,
                                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                                )
                                            }
                                        }
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = pl.name,
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (pl.streamCount > 0L) {
                                            Spacer(modifier = Modifier.height(3.dp))
                                            Text(
                                                text = stringResource(R.string.playlist_videos_count, pl.streamCount.toInt()),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    item { Spacer(modifier = Modifier.height(bottomInset + 12.dp)) }
                }
            } else {
                PullToRefreshBox(
                    isRefreshing = isLoading && channel.videos.isNotEmpty(),
                    onRefresh = onRefresh,
                    modifier = Modifier.fillMaxWidth().weight(1f)
                ) {
                val chListState = rememberLazyListState()
                LaunchedEffect(chListState, displayedVideos.size, channel.hasMoreVideos, isLoadingMore) {
                    snapshotFlow {
                        val last = chListState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
                        val total = chListState.layoutInfo.totalItemsCount
                        total > 0 && last >= total - 3
                    }
                        .distinctUntilChanged()
                        .collect { nearEnd ->
                            if (nearEnd && channel.hasMoreVideos && !isLoadingMore) {
                                onLoadMore()
                            }
                        }
                }
                LazyColumn(
                    state = chListState,
                    modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (displayedVideos.isEmpty()) {
                        item {
                            Text(
                                text = stringResource(R.string.no_channel_videos),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(vertical = 12.dp)
                            )
                        }
                    } else {
                        itemsIndexed(displayedVideos, key = { idx, item -> "${item.url}_${idx}" }) { _, item ->
                            ChannelVideoRow(item = item, onClick = { onPlayVideo(item.url) })
                        }
                        if (channel.hasMoreVideos) {
                            item {
                                FilledTonalButton(
                                    onClick = onLoadMore,
                                    enabled = !isLoadingMore,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    if (isLoadingMore) {
                                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(stringResource(R.string.loading_more))
                                    } else {
                                        Text(stringResource(R.string.load_more))
                                    }
                                }
                            }
                        }
                    }
                    item { Spacer(modifier = Modifier.height(bottomInset + 12.dp)) }
                }
                }
            }
        }
    }
}

@Composable
private fun ChannelVideoRow(
    item: StreamSearchResult,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Row(
            modifier = Modifier.padding(8.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .width(124.dp)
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
                val v = UrlHelper.formatViews(item.viewCount)
                if (v.isNotBlank()) {
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        text = stringResource(R.string.views_label, v),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}
