package com.meloder.app.ui.downloads

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.meloder.app.domain.model.DownloadFilter
import com.meloder.app.domain.model.DownloadStatus
import com.meloder.app.domain.model.DownloadTask
import com.meloder.app.ui.components.MeloderAsyncThumbnail
import com.meloder.app.ui.components.MeloderFilterChipRow
import com.meloder.app.ui.components.MeloderSecondaryPill
import com.meloder.app.ui.components.MetaTag
import com.meloder.app.ui.components.formatBytes
import com.meloder.app.ui.components.formatEta
import com.meloder.app.ui.components.mediaTypeIcon
import com.meloder.app.ui.components.meloderThreadLine
import com.meloder.app.ui.theme.MeloderColors
import com.meloder.app.ui.theme.MeloderText

private val TaskThumbShape = RoundedCornerShape(8.dp)

@Composable
fun DownloadsScreen(
    viewModel: DownloadsViewModel,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var pendingDeleteTask by remember { mutableStateOf<DownloadTask?>(null) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MeloderColors.Canvas),
    ) {
        Spacer(modifier = Modifier.height(8.dp))
        MeloderFilterChipRow(
            items = DownloadFilter.entries,
            selected = uiState.selectedFilter,
            label = { it.label },
            onSelect = viewModel::selectFilter,
        )

        if (uiState.hasFailedTasks || uiState.hasCompletedTasks) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (uiState.hasFailedTasks) {
                    MeloderSecondaryPill(
                        text = "Retry failed",
                        onClick = viewModel::retryAllFailed,
                    )
                }
                if (uiState.hasCompletedTasks) {
                    MeloderSecondaryPill(
                        text = "Clear completed",
                        onClick = viewModel::clearCompletedHistory,
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))
        HorizontalDivider(thickness = 1.dp, color = MeloderColors.Divider)

        if (uiState.entries.isEmpty()) {
            EmptyDownloadsState(filter = uiState.selectedFilter)
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 24.dp),
            ) {
                items(
                    items = uiState.entries,
                    key = { it.key },
                    contentType = { entry ->
                        when (entry) {
                            is DownloadListEntry.BatchGroup -> "batch_group"
                            is DownloadListEntry.Single -> "single_task"
                        }
                    },
                ) { entry ->
                    when (entry) {
                        is DownloadListEntry.Single -> {
                            DownloadTaskRow(
                                task = entry.task,
                                showThreadLine = false,
                                isNestedInBatch = false,
                                onOpen = { openMedia(context, entry.task) },
                                onShare = { shareMedia(context, entry.task) },
                                onPause = { viewModel.pause(entry.task.id) },
                                onCancel = { viewModel.cancel(entry.task.id) },
                                onRetry = { viewModel.retry(entry.task.id) },
                                onRemoveHistory = { viewModel.deleteFromHistory(entry.task.id, false) },
                                onRequestDeleteFile = { pendingDeleteTask = entry.task },
                            )
                            HorizontalDivider(thickness = 1.dp, color = MeloderColors.Divider)
                        }
                        is DownloadListEntry.BatchGroup -> {
                            BatchGroupSection(
                                group = entry,
                                onOpen = { task -> openMedia(context, task) },
                                onShare = { task -> shareMedia(context, task) },
                                onPause = { task -> viewModel.pause(task.id) },
                                onCancel = { task -> viewModel.cancel(task.id) },
                                onRetry = { task -> viewModel.retry(task.id) },
                                onRemoveHistory = { task -> viewModel.deleteFromHistory(task.id, false) },
                                onRequestDeleteFile = { task -> pendingDeleteTask = task },
                            )
                            HorizontalDivider(thickness = 1.dp, color = MeloderColors.Divider)
                        }
                    }
                }
            }
        }
    }

    pendingDeleteTask?.let { task ->
        AlertDialog(
            onDismissRequest = { pendingDeleteTask = null },
            containerColor = MeloderColors.Surface2,
            titleContentColor = MeloderColors.TextPrimary,
            textContentColor = MeloderColors.TextSecondary,
            title = { Text("Delete file and history?", style = MeloderText.DisplayName) },
            text = {
                Text(
                    text = "This permanently removes \"${task.fileName ?: task.title}\" from device storage.",
                    style = MeloderText.QuotedBody,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteFromHistory(task.id, deleteMediaFile = true)
                        pendingDeleteTask = null
                    },
                ) {
                    Text("Delete", color = MeloderColors.ErrorRed, style = MeloderText.SecondaryBtn)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteTask = null }) {
                    Text("Cancel", color = MeloderColors.TextPrimary, style = MeloderText.SecondaryBtn)
                }
            },
        )
    }
}

@Composable
private fun BatchGroupSection(
    group: DownloadListEntry.BatchGroup,
    onOpen: (DownloadTask) -> Unit,
    onShare: (DownloadTask) -> Unit,
    onPause: (DownloadTask) -> Unit,
    onCancel: (DownloadTask) -> Unit,
    onRetry: (DownloadTask) -> Unit,
    onRemoveHistory: (DownloadTask) -> Unit,
    onRequestDeleteFile: (DownloadTask) -> Unit,
) {
    val completedCount = group.tasks.count { it.status == DownloadStatus.COMPLETED }

    Column(modifier = Modifier.fillMaxWidth()) {
        // Batch header chained into child rows via thread line
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .meloderThreadLine(
                    horizontalCenterOffset = 38.dp,
                    topOffset = 64.dp,
                    bottomInset = 0.dp,
                )
                .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MeloderAsyncThumbnail(
                url = group.batch.thumbnailUrl,
                headers = group.tasks.firstOrNull()?.requestHeaders.orEmpty(),
                contentDescription = group.batch.title,
                targetWidthPx = 256,
                targetHeightPx = 256,
                modifier = Modifier
                    .size(44.dp)
                    .clip(TaskThumbShape)
                    .border(1.dp, MeloderColors.Divider, TaskThumbShape),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    MetaTag(text = group.batch.platform.displayName)
                    Text(
                        text = "$completedCount of ${group.tasks.size} completed",
                        style = MeloderText.Caption,
                        color = MeloderColors.TextSecondary,
                    )
                }
                Text(
                    text = group.batch.title.ifBlank { "Carousel batch" },
                    style = MeloderText.DisplayName,
                    color = MeloderColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        group.tasks.forEachIndexed { index, task ->
            DownloadTaskRow(
                task = task,
                showThreadLine = index < group.tasks.lastIndex,
                isNestedInBatch = true,
                onOpen = { onOpen(task) },
                onShare = { onShare(task) },
                onPause = { onPause(task) },
                onCancel = { onCancel(task) },
                onRetry = { onRetry(task) },
                onRemoveHistory = { onRemoveHistory(task) },
                onRequestDeleteFile = { onRequestDeleteFile(task) },
            )
        }
    }
}

@Composable
private fun DownloadTaskRow(
    task: DownloadTask,
    showThreadLine: Boolean,
    isNestedInBatch: Boolean,
    onOpen: () -> Unit,
    onShare: () -> Unit,
    onPause: () -> Unit,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onRemoveHistory: () -> Unit,
    onRequestDeleteFile: () -> Unit,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val canOpen = task.status == DownloadStatus.COMPLETED && !task.mediaStoreUri.isNullOrBlank()

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (showThreadLine) {
                    Modifier.meloderThreadLine(
                        horizontalCenterOffset = 38.dp,
                        topOffset = 0.dp,
                        bottomInset = 0.dp,
                    )
                } else {
                    Modifier
                },
            )
            .then(
                if (canOpen) {
                    Modifier.clickable(role = Role.Button, onClick = onOpen)
                } else {
                    Modifier
                },
            )
            .padding(
                start = 16.dp,
                end = 8.dp,
                top = if (isNestedInBatch) 8.dp else 14.dp,
                bottom = if (isNestedInBatch) 10.dp else 14.dp,
            ),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        if (isNestedInBatch) {
            Box(
                modifier = Modifier
                    .size(width = 44.dp, height = 36.dp),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(statusDotColor(task.status)),
                )
            }
        } else {
            MeloderAsyncThumbnail(
                url = task.thumbnailUrl,
                headers = task.requestHeaders,
                contentDescription = task.title,
                fallbackIcon = mediaTypeIcon(task.mediaType),
                targetWidthPx = 256,
                targetHeightPx = 256,
                modifier = Modifier
                    .size(48.dp)
                    .clip(TaskThumbShape)
                    .border(1.dp, MeloderColors.Divider, TaskThumbShape),
            )
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (!isNestedInBatch) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    MetaTag(text = task.platform.displayName)
                    MetaTag(text = task.preset.label, muted = true)
                }
            }

            Text(
                text = task.title.ifBlank { task.fileName ?: "Untitled download" },
                style = MeloderText.DisplayName,
                color = MeloderColors.TextPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )

            when (task.status) {
                DownloadStatus.QUEUED, DownloadStatus.RUNNING -> {
                    Spacer(modifier = Modifier.height(2.dp))
                    if (task.status == DownloadStatus.RUNNING && task.progressPercent in 0..100) {
                        LinearProgressIndicator(
                            progress = { task.progressPercent / 100f },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(2.dp),
                            color = MeloderColors.TextPrimary,
                            trackColor = MeloderColors.Divider,
                        )
                    } else {
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(2.dp),
                            color = MeloderColors.TextPrimary,
                            trackColor = MeloderColors.Divider,
                        )
                    }
                    Text(
                        text = buildProgressSummary(task),
                        style = MeloderText.Caption,
                        color = MeloderColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                DownloadStatus.COMPLETED -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(MeloderColors.SuccessGreen),
                        )
                        Text(
                            text = buildCompletedSummary(task),
                            style = MeloderText.Caption,
                            color = MeloderColors.TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                DownloadStatus.PAUSED -> {
                    Text(
                        text = "Paused · ${task.preset.label}",
                        style = MeloderText.Caption,
                        color = MeloderColors.TextSecondary,
                    )
                    MeloderSecondaryPill(text = "Resume", onClick = onRetry)
                }
                DownloadStatus.FAILED, DownloadStatus.CANCELED -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(MeloderColors.ErrorRed),
                        )
                        Text(
                            text = task.errorMessage?.takeIf { it.isNotBlank() }
                                ?: if (task.status == DownloadStatus.CANCELED) "Canceled" else "Download failed",
                            style = MeloderText.Caption,
                            color = MeloderColors.TextPrimary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    MeloderSecondaryPill(text = "Retry", onClick = onRetry)
                }
            }
        }

        // Trailing 48dp action controls
        Row(verticalAlignment = Alignment.CenterVertically) {
            when (task.status) {
                DownloadStatus.QUEUED, DownloadStatus.RUNNING -> {
                    IconButton(onClick = onPause, modifier = Modifier.size(48.dp)) {
                        Icon(
                            imageVector = Icons.Outlined.Pause,
                            contentDescription = "Pause download",
                            tint = MeloderColors.TextSecondary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    IconButton(onClick = onCancel, modifier = Modifier.size(48.dp)) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = "Cancel download",
                            tint = MeloderColors.TextSecondary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                DownloadStatus.PAUSED -> {
                    IconButton(onClick = onCancel, modifier = Modifier.size(48.dp)) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = "Cancel download",
                            tint = MeloderColors.TextSecondary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                DownloadStatus.COMPLETED -> {
                    if (!task.mediaStoreUri.isNullOrBlank()) {
                        IconButton(onClick = onShare, modifier = Modifier.size(48.dp)) {
                            Icon(
                                imageVector = Icons.Outlined.Share,
                                contentDescription = "Share downloaded media",
                                tint = MeloderColors.TextSecondary,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                    Box {
                        IconButton(
                            onClick = { menuExpanded = true },
                            modifier = Modifier.size(48.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.MoreVert,
                                contentDescription = "More options",
                                tint = MeloderColors.TextSecondary,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        DropdownMenu(
                            expanded = menuExpanded,
                            onDismissRequest = { menuExpanded = false },
                            containerColor = MeloderColors.Surface2,
                        ) {
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        "Remove from history",
                                        style = MeloderText.QuotedBody,
                                        color = MeloderColors.TextPrimary,
                                    )
                                },
                                onClick = {
                                    menuExpanded = false
                                    onRemoveHistory()
                                },
                            )
                            if (!task.mediaStoreUri.isNullOrBlank()) {
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            "Delete file & history",
                                            style = MeloderText.QuotedBody,
                                            color = MeloderColors.ErrorRed,
                                        )
                                    },
                                    onClick = {
                                        menuExpanded = false
                                        onRequestDeleteFile()
                                    },
                                )
                            }
                        }
                    }
                }
                DownloadStatus.FAILED, DownloadStatus.CANCELED -> {
                    Box {
                        IconButton(
                            onClick = { menuExpanded = true },
                            modifier = Modifier.size(48.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.MoreVert,
                                contentDescription = "More options",
                                tint = MeloderColors.TextSecondary,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        DropdownMenu(
                            expanded = menuExpanded,
                            onDismissRequest = { menuExpanded = false },
                            containerColor = MeloderColors.Surface2,
                        ) {
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        "Remove from history",
                                        style = MeloderText.QuotedBody,
                                        color = MeloderColors.TextPrimary,
                                    )
                                },
                                onClick = {
                                    menuExpanded = false
                                    onRemoveHistory()
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyDownloadsState(filter: DownloadFilter) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(MeloderColors.Surface1)
                .border(1.dp, MeloderColors.Divider, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Outlined.Download,
                contentDescription = null,
                tint = MeloderColors.TextPrimary,
                modifier = Modifier.size(18.dp),
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = "No ${filter.label.lowercase()} downloads",
                style = MeloderText.DisplayName,
                color = MeloderColors.TextPrimary,
            )
            Text(
                text = "Queued, active, and completed media will appear here.",
                style = MeloderText.PostBody,
                color = MeloderColors.TextSecondaryOnCanvas,
            )
        }
    }
}

private fun statusDotColor(status: DownloadStatus) = when (status) {
    DownloadStatus.COMPLETED -> MeloderColors.SuccessGreen
    DownloadStatus.FAILED, DownloadStatus.CANCELED -> MeloderColors.ErrorRed
    DownloadStatus.RUNNING -> MeloderColors.TextPrimary
    DownloadStatus.QUEUED, DownloadStatus.PAUSED -> MeloderColors.TextSecondary
}

private fun buildProgressSummary(task: DownloadTask): String {
    if (task.status == DownloadStatus.QUEUED) return "Queued"
    val parts = mutableListOf<String>()
    if (task.progressPercent in 0..100) {
        parts += "${task.progressPercent}%"
    } else {
        parts += "Downloading"
    }
    task.speedBytesPerSec?.takeIf { it > 0L }?.let { speed ->
        parts += "${formatBytes(speed)}/s"
    }
    task.etaSeconds?.takeIf { it > 0L }?.let { eta ->
        parts += formatEta(eta)
    }
    return parts.joinToString(" · ")
}

private fun buildCompletedSummary(task: DownloadTask): String {
    val path = task.relativePath?.trimEnd('/').takeUnless { it.isNullOrBlank() }
    val size = task.totalBytes?.takeIf { it > 0L }?.let { formatBytes(it) }
    return when {
        path != null && size != null -> "Saved · $path · $size"
        path != null -> "Saved · $path"
        size != null -> "Saved · $size"
        else -> "Saved"
    }
}

private fun openMedia(context: Context, task: DownloadTask) {
    val uriString = task.mediaStoreUri ?: return
    val intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(Uri.parse(uriString), task.mimeType ?: "*/*")
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    try {
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, "No app available to open this file.", Toast.LENGTH_SHORT).show()
    }
}

private fun shareMedia(context: Context, task: DownloadTask) {
    val uriString = task.mediaStoreUri ?: return
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = task.mimeType ?: "*/*"
        putExtra(Intent.EXTRA_STREAM, Uri.parse(uriString))
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    try {
        context.startActivity(Intent.createChooser(intent, "Share media"))
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, "No app available to share this file.", Toast.LENGTH_SHORT).show()
    }
}
