package com.vmapps.stream.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.vmapps.stream.R
import com.vmapps.stream.data.DownloadStage
import com.vmapps.stream.data.DownloadTask
import com.vmapps.stream.data.UrlHelper
import com.vmapps.stream.ui.components.ThumbnailImage

@Composable
fun DownloadsOverlay(
    tasks: List<DownloadTask>,
    bottomInset: Dp,
    onClose: () -> Unit,
    onPauseTask: (String) -> Unit,
    onResumeTask: (String) -> Unit,
    onCancelTask: (String) -> Unit,
    onRetryTask: (DownloadTask) -> Unit,
    onRemoveTask: (String, Boolean) -> Unit,
    onRemoveTasks: (Set<String>, Boolean) -> Unit,
    onClearCompleted: (Boolean) -> Unit,
    onPlayLocal: (DownloadTask) -> Unit = {}
) {
    val active = tasks.filter {
        it.stage == DownloadStage.QUEUED ||
            it.stage == DownloadStage.DOWNLOADING ||
            it.stage == DownloadStage.PAUSED ||
            it.stage == DownloadStage.MUXING ||
            it.stage == DownloadStage.FAILED ||
            it.stage == DownloadStage.CANCELLED
    }
    val completed = tasks.filter { it.stage == DownloadStage.DONE }
    var selectedTab by remember { mutableIntStateOf(if (active.isNotEmpty() || completed.isEmpty()) 0 else 1) }
    var mediaFilter by remember { mutableIntStateOf(0) } // 0=All, 1=Video, 2=Audio
    var selectMode by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf(setOf<String>()) }

    var pendingDeleteTask by remember { mutableStateOf<DownloadTask?>(null) }
    var pendingCancelTask by remember { mutableStateOf<DownloadTask?>(null) }
    var showBulkDeleteDialog by remember { mutableStateOf(false) }
    var showClearAllDialog by remember { mutableStateOf(false) }
    var deleteLocalFile by remember { mutableStateOf(false) }

    val filteredCompleted = when (mediaFilter) {
        1 -> completed.filter { !it.option.isAudio }
        2 -> completed.filter { it.option.isAudio }
        else -> completed
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .navigationBarsPadding()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = {
                    if (selectMode) {
                        selectMode = false
                        selectedIds = emptySet()
                    } else {
                        onClose()
                    }
                }) {
                    Icon(
                        imageVector = if (selectMode) Icons.Rounded.Close else Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.action_close)
                    )
                }
                Text(
                    text = if (selectMode) "${selectedIds.size} selected" else stringResource(R.string.downloads_title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                if (selectedTab == 1 && completed.isNotEmpty()) {
                    if (selectMode) {
                        val allFilteredIds = filteredCompleted.map { it.id }.toSet()
                        val allSelected = allFilteredIds.isNotEmpty() && selectedIds.containsAll(allFilteredIds)
                        TextButton(onClick = {
                            selectedIds = if (allSelected) emptySet() else allFilteredIds
                        }) {
                            Text(
                                text = stringResource(if (allSelected) R.string.action_clear_selection else R.string.action_select_all),
                                maxLines = 1
                            )
                        }
                        IconButton(
                            onClick = {
                                if (selectedIds.isNotEmpty()) {
                                    deleteLocalFile = false
                                    showBulkDeleteDialog = true
                                }
                            },
                            enabled = selectedIds.isNotEmpty()
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = stringResource(R.string.action_delete),
                                tint = if (selectedIds.isNotEmpty()) MaterialTheme.colorScheme.error
                                else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else {
                        TextButton(onClick = {
                            selectMode = true
                            selectedIds = emptySet()
                        }) {
                            Text(stringResource(R.string.action_select))
                        }
                        TextButton(onClick = {
                            deleteLocalFile = false
                            showClearAllDialog = true
                        }) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteSweep,
                                contentDescription = stringResource(R.string.action_clear),
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(stringResource(R.string.action_clear))
                        }
                    }
                }
            }

            TabRow(selectedTabIndex = selectedTab) {
                Tab(
                    selected = selectedTab == 0,
                    onClick = {
                        selectedTab = 0
                        selectMode = false
                        selectedIds = emptySet()
                    },
                    text = {
                        val label = stringResource(R.string.downloads_tab_active)
                        Text(if (active.isNotEmpty()) "$label (${active.size})" else label)
                    }
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    text = {
                        val label = stringResource(R.string.downloads_tab_completed)
                        Text(if (completed.isNotEmpty()) "$label (${completed.size})" else label)
                    }
                )
            }

            if (selectedTab == 1 && completed.isNotEmpty()) {
                val totalBytes = filteredCompleted.sumOf { it.totalBytes.coerceAtLeast(0L) }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(
                            0 to stringResource(R.string.filter_all),
                            1 to stringResource(R.string.mode_video),
                            2 to stringResource(R.string.mode_audio)
                        ).forEach { (idx, lbl) ->
                            val activeChip = mediaFilter == idx
                            Surface(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable {
                                        mediaFilter = idx
                                        selectedIds = emptySet()
                                    },
                                shape = RoundedCornerShape(10.dp),
                                color = if (activeChip) MaterialTheme.colorScheme.primaryContainer
                                else MaterialTheme.colorScheme.surfaceContainerHigh
                            ) {
                                Text(
                                    text = lbl,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = if (activeChip) FontWeight.Bold else FontWeight.Medium,
                                    color = if (activeChip) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                )
                            }
                        }
                    }
                    if (totalBytes > 0L) {
                        Text(
                            text = "${filteredCompleted.size} · ${UrlHelper.formatBytes(totalBytes)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            val shown = if (selectedTab == 0) active else filteredCompleted
            if (shown.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(bottom = bottomInset),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            imageVector = Icons.Rounded.Download,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                            modifier = Modifier.size(48.dp)
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = if (selectedTab == 0) {
                                stringResource(R.string.downloads_empty_active)
                            } else {
                                stringResource(R.string.downloads_empty_completed)
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = 14.dp,
                        end = 14.dp,
                        top = 12.dp,
                        bottom = bottomInset + 20.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(shown, key = { it.id }) { task ->
                        if (task.stage == DownloadStage.DONE) {
                            val checked = task.id in selectedIds
                            CompletedDownloadCard(
                                task = task,
                                selectMode = selectMode,
                                selected = checked,
                                onToggleSelect = {
                                    selectedIds = if (checked) selectedIds - task.id else selectedIds + task.id
                                },
                                onLongPress = {
                                    if (!selectMode) {
                                        selectMode = true
                                        selectedIds = setOf(task.id)
                                    }
                                },
                                onPlayLocal = { onPlayLocal(task) },
                                onRequestDelete = {
                                    deleteLocalFile = false
                                    pendingDeleteTask = task
                                }
                            )
                        } else {
                            ActiveDownloadCard(
                                task = task,
                                onPause = { onPauseTask(task.id) },
                                onResume = { onResumeTask(task.id) },
                                onCancel = { pendingCancelTask = task },
                                onRetry = { onRetryTask(task) },
                                onRemove = {
                                    deleteLocalFile = false
                                    pendingDeleteTask = task
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    pendingDeleteTask?.let { task ->
        val sizeStr = if (task.totalBytes > 0L) " (${UrlHelper.formatBytes(task.totalBytes)})" else ""
        DeleteConfirmDialog(
            title = stringResource(R.string.delete_download_title),
            message = task.title,
            deleteFileChecked = deleteLocalFile,
            checkboxLabel = stringResource(R.string.delete_file_from_device) + sizeStr,
            onToggleDeleteFile = { deleteLocalFile = it },
            onDismiss = { pendingDeleteTask = null },
            onConfirm = {
                val id = task.id
                val delFile = deleteLocalFile
                pendingDeleteTask = null
                onRemoveTask(id, delFile)
            }
        )
    }

    pendingCancelTask?.let { task ->
        AlertDialog(
            onDismissRequest = { pendingCancelTask = null },
            title = { Text(stringResource(R.string.cancel_download_title)) },
            text = {
                Text("${task.title}\n\n${stringResource(R.string.cancel_download_msg)}")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val id = task.id
                        pendingCancelTask = null
                        onCancelTask(id)
                    }
                ) {
                    Text(
                        text = stringResource(R.string.action_cancel_download),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingCancelTask = null }) {
                    Text(stringResource(R.string.action_keep))
                }
            }
        )
    }

    if (showBulkDeleteDialog) {
        val totalBytes = completed.filter { it.id in selectedIds }.sumOf { it.totalBytes.coerceAtLeast(0L) }
        val sizeStr = if (totalBytes > 0L) " (${UrlHelper.formatBytes(totalBytes)})" else ""
        DeleteConfirmDialog(
            title = stringResource(R.string.delete_selected_title, selectedIds.size),
            message = stringResource(R.string.delete_selected_desc),
            deleteFileChecked = deleteLocalFile,
            checkboxLabel = stringResource(R.string.delete_file_from_device) + sizeStr,
            onToggleDeleteFile = { deleteLocalFile = it },
            onDismiss = { showBulkDeleteDialog = false },
            onConfirm = {
                val ids = selectedIds
                val delFile = deleteLocalFile
                showBulkDeleteDialog = false
                selectMode = false
                selectedIds = emptySet()
                onRemoveTasks(ids, delFile)
            }
        )
    }

    if (showClearAllDialog) {
        val totalBytes = completed.sumOf { it.totalBytes.coerceAtLeast(0L) }
        val sizeStr = if (totalBytes > 0L) " (${UrlHelper.formatBytes(totalBytes)})" else ""
        DeleteConfirmDialog(
            title = stringResource(R.string.clear_downloads_title),
            message = stringResource(R.string.clear_downloads_desc, completed.size),
            deleteFileChecked = deleteLocalFile,
            checkboxLabel = stringResource(R.string.delete_file_from_device) + sizeStr,
            onToggleDeleteFile = { deleteLocalFile = it },
            onDismiss = { showClearAllDialog = false },
            onConfirm = {
                val delFile = deleteLocalFile
                showClearAllDialog = false
                selectMode = false
                selectedIds = emptySet()
                onClearCompleted(delFile)
            }
        )
    }
}

@Composable
private fun DeleteConfirmDialog(
    title: String,
    message: String,
    deleteFileChecked: Boolean,
    checkboxLabel: String,
    onToggleDeleteFile: (Boolean) -> Unit,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onToggleDeleteFile(!deleteFileChecked) }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = deleteFileChecked,
                        onCheckedChange = onToggleDeleteFile
                    )
                    Text(
                        text = checkboxLabel,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (deleteFileChecked) MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                colors = ButtonDefaults.textButtonColors(
                    contentColor = if (deleteFileChecked) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.primary
                )
            ) {
                Text(stringResource(R.string.action_delete))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.update_cancel))
            }
        }
    )
}

@Composable
private fun ActiveDownloadCard(
    task: DownloadTask,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onRemove: () -> Unit
) {
    val isFailed = task.stage == DownloadStage.FAILED || task.stage == DownloadStage.CANCELLED
    val isPaused = task.stage == DownloadStage.PAUSED
    val isMuxing = task.stage == DownloadStage.MUXING

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = if (isFailed) MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f)
        else MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ThumbnailImage(
                    url = task.thumbnailUrl,
                    contentDescription = task.title,
                    modifier = Modifier
                        .width(76.dp)
                        .height(48.dp)
                        .clip(RoundedCornerShape(8.dp))
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = task.title,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.primaryContainer
                        ) {
                            Text(
                                text = task.qualityTag,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                    when {
                        isFailed -> {
                            Spacer(modifier = Modifier.height(3.dp))
                            Text(
                                text = stringResource(R.string.download_failed),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.error,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        isPaused -> {
                            Spacer(modifier = Modifier.height(3.dp))
                            Text(
                                text = stringResource(R.string.download_paused),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1
                            )
                        }
                        isMuxing -> {
                            Spacer(modifier = Modifier.height(3.dp))
                            Text(
                                text = stringResource(R.string.download_merging),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1
                            )
                        }
                    }
                }
                when {
                    isFailed -> {
                        IconButton(onClick = onRetry, modifier = Modifier.size(36.dp)) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = stringResource(R.string.action_retry),
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                        IconButton(onClick = onRemove, modifier = Modifier.size(36.dp)) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = stringResource(R.string.action_close)
                            )
                        }
                    }
                    isPaused -> {
                        IconButton(onClick = onResume, modifier = Modifier.size(36.dp)) {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = stringResource(R.string.action_resume),
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                        IconButton(onClick = onRemove, modifier = Modifier.size(36.dp)) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = stringResource(R.string.action_close)
                            )
                        }
                    }
                    else -> {
                        if (!isMuxing) {
                            IconButton(onClick = onPause, modifier = Modifier.size(36.dp)) {
                                Icon(
                                    imageVector = Icons.Rounded.Pause,
                                    contentDescription = stringResource(R.string.action_pause),
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                        IconButton(onClick = onCancel, modifier = Modifier.size(36.dp)) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = stringResource(R.string.update_cancel)
                            )
                        }
                    }
                }
            }

            if (!isFailed) {
                Spacer(modifier = Modifier.height(8.dp))
                if (isMuxing || (!isPaused && task.downloadedBytes == 0L && task.totalBytes <= 0L)) {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(CircleShape)
                    )
                } else {
                    LinearProgressIndicator(
                        progress = { (task.progressPct / 100f).coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(CircleShape)
                    )
                }
                Spacer(modifier = Modifier.height(5.dp))
                val meta = buildList {
                    if (task.downloadedBytes > 0L) {
                        val dl = UrlHelper.formatBytes(task.downloadedBytes)
                        if (task.totalBytes > 0L) {
                            add("$dl / ${UrlHelper.formatBytes(task.totalBytes)}")
                        } else {
                            add(dl)
                        }
                    }
                    if (!isPaused && task.speedBytesPerSec > 0L && !isMuxing) {
                        add("${UrlHelper.formatBytes(task.speedBytesPerSec)}/s")
                    }
                    if (!isMuxing) add("${task.progressPct}%")
                }.joinToString(" · ")
                if (meta.isNotBlank()) {
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else if (!task.errorMessage.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = task.errorMessage,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CompletedDownloadCard(
    task: DownloadTask,
    selectMode: Boolean,
    selected: Boolean,
    onToggleSelect: () -> Unit,
    onLongPress: () -> Unit,
    onPlayLocal: () -> Unit,
    onRequestDelete: () -> Unit
) {
    val context = LocalContext.current
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .combinedClickable(
                onClick = {
                    if (selectMode) {
                        onToggleSelect()
                    } else {
                        onPlayLocal()
                        return@combinedClickable
                        val uriStr = task.savedUri ?: return@combinedClickable
                        runCatching {
                            val intent = Intent(Intent.ACTION_VIEW).apply {
                                setDataAndType(Uri.parse(uriStr), task.mimeType)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            context.startActivity(intent)
                        }
                    }
                },
                onLongClick = onLongPress
            ),
        shape = RoundedCornerShape(14.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
        else MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (selectMode) {
                Icon(
                    imageVector = if (selected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                    contentDescription = null,
                    tint = if (selected) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .padding(end = 8.dp)
                        .size(22.dp)
                )
            }
            ThumbnailImage(
                url = task.thumbnailUrl,
                contentDescription = task.title,
                modifier = Modifier
                    .width(76.dp)
                    .height(48.dp)
                    .clip(RoundedCornerShape(8.dp))
            )
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = task.title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(3.dp))
                val info = buildList {
                    add(task.qualityTag)
                    if (task.totalBytes > 0L) add(UrlHelper.formatBytes(task.totalBytes))
                }.joinToString(" · ")
                Text(
                    text = info,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (!selectMode) {
                IconButton(
                    onClick = {
                        val uriStr = task.savedUri ?: return@IconButton
                        runCatching {
                            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                type = task.mimeType
                                putExtra(Intent.EXTRA_STREAM, Uri.parse(uriStr))
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            context.startActivity(Intent.createChooser(shareIntent, task.title))
                        }
                    },
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Share,
                        contentDescription = stringResource(R.string.action_share),
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
                IconButton(onClick = onRequestDelete, modifier = Modifier.size(36.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = stringResource(R.string.action_delete)
                    )
                }
            }
        }
    }
}
