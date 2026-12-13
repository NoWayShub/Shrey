package com.shrey.downloader.feature.downloads

import android.app.Activity
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.shrey.downloader.core.design.ShreyCardTone
import com.shrey.downloader.core.design.ShreyElevation
import com.shrey.downloader.core.design.ShreyEmptyState
import com.shrey.downloader.core.design.ShreyFrostedHeaderLayout
import com.shrey.downloader.core.design.ShreyGlassDropdownMenu
import com.shrey.downloader.core.design.ShreyIconButton
import com.shrey.downloader.core.design.ShreyProgressBar
import com.shrey.downloader.core.design.ShreySecondaryButton
import com.shrey.downloader.core.design.ShreySectionHeader
import com.shrey.downloader.core.design.ShreyStatusPill
import com.shrey.downloader.core.design.ShreySurfaceCard
import com.shrey.downloader.core.design.ShreyThemeTokens
import com.shrey.downloader.core.design.rememberSizedImageRequest
import com.shrey.downloader.core.storage.PendingSystemDeleteRequest
import com.shrey.downloader.core.utilities.Formatters
import com.shrey.downloader.core.video.isVideoBatchItem
import com.shrey.downloader.core.video.toVideoQueueItem
import com.shrey.downloader.domain.model.BatchItem
import com.shrey.downloader.domain.model.BatchItemStatus
import com.shrey.downloader.domain.model.DownloadItem
import com.shrey.downloader.domain.model.DownloadStage
import com.shrey.downloader.feature.player.AudioPlayerViewModel
import com.shrey.downloader.feature.video.ShreyVideoPlayerActivity
import com.shrey.downloader.navigation.LocalShreyBottomBarPadding
import com.shrey.downloader.navigation.rememberShreyBottomScrollClearance
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

@Composable
fun DownloadsScreen(
    viewModel: DownloadsViewModel,
    audioPlayerViewModel: AudioPlayerViewModel? = null,
    onGoHome: () -> Unit = {},
    contentBottomPadding: PaddingValues? = null,
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val feedbackMessage by viewModel.feedbackMessage.collectAsStateWithLifecycle()
    val pendingSystemDelete by viewModel.pendingSystemDelete.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val effectiveBottomPadding = contentBottomPadding ?: LocalShreyBottomBarPadding.current

    var activeSystemDelete by remember { mutableStateOf<PendingSystemDeleteRequest?>(null) }
    val systemDeleteLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { activityResult ->
        val launched = activeSystemDelete
        activeSystemDelete = null
        if (launched != null) {
            viewModel.onSystemDeleteApprovalResult(
                downloadId = launched.downloadId,
                approved = activityResult.resultCode == Activity.RESULT_OK,
                requiresReDeleteAfterGrant = launched.requiresReDeleteAfterGrant
            )
        }
    }

    LaunchedEffect(pendingSystemDelete) {
        val request = pendingSystemDelete ?: return@LaunchedEffect
        viewModel.consumePendingSystemDelete()
        activeSystemDelete = request
        runCatching {
            systemDeleteLauncher.launch(IntentSenderRequest.Builder(request.intentSender).build())
        }.onFailure {
            activeSystemDelete = null
            viewModel.onSystemDeleteLaunchFailed(
                "Could not open Android deletion confirmation dialog. Delete this file from your Files or Gallery app."
            )
        }
    }

    LaunchedEffect(feedbackMessage) {
        val msg = feedbackMessage ?: return@LaunchedEffect
        Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
        viewModel.consumeFeedbackMessage()
    }

    val coroutineScope = rememberCoroutineScope()

    val openDownloadExternally: (DownloadItem) -> Unit = { item ->
        val uri = item.destinationUri
        if (uri.isNullOrBlank()) {
            Toast.makeText(context, "File is no longer available", Toast.LENGTH_SHORT).show()
        } else {
            runCatching {
                context.startActivity(viewModel.storagePublisher.buildOpenIntent(uri, item.mimeType))
            }.onFailure {
                Toast.makeText(context, "No installed app can open this file", Toast.LENGTH_SHORT).show()
            }
        }
    }

    DownloadsScreenContent(
        state = state,
        onCancel = viewModel::cancelDownload,
        onRetry = viewModel::retryDownload,
        onRemoveHistory = viewModel::removeFromHistory,
        onClearHistory = viewModel::clearHistory,
        onDeleteFile = { id ->
            audioPlayerViewModel?.onDownloadDeleted(id)
            viewModel.deleteFileAndHistory(id)
        },
        onOpenFile = { item ->
            val uri = item.destinationUri
            if (uri.isNullOrBlank()) {
                Toast.makeText(context, "File is no longer available", Toast.LENGTH_SHORT).show()
            } else if (item.isAudioMedia && audioPlayerViewModel != null) {
                val audioContext = state.completed.filter { it.isAudioMedia }
                if (!audioPlayerViewModel.playAudioDownload(item, audioContext)) {
                    openDownloadExternally(item)
                }
            } else if (item.isVideoMedia) {
                val targetVideo = item.toVideoQueueItem()
                if (targetVideo != null) {
                    val candidates = state.completed.filter { it.isVideoMedia }
                    coroutineScope.launch {
                        val accessibleQueue = withContext(Dispatchers.IO) {
                            candidates.filter { candidate ->
                                viewModel.storagePublisher.isUriAccessible(candidate.destinationUri)
                            }.mapNotNull { it.toVideoQueueItem() }
                        }.ifEmpty { listOf(targetVideo) }
                        val finalQueue = if (accessibleQueue.any { it.id == targetVideo.id }) {
                            accessibleQueue
                        } else {
                            listOf(targetVideo) + accessibleQueue
                        }
                        val startIndex = finalQueue.indexOfFirst { it.id == targetVideo.id }
                            .coerceAtLeast(0)
                        if (!ShreyVideoPlayerActivity.launch(context, finalQueue, startIndex)) {
                            openDownloadExternally(item)
                        }
                    }
                } else {
                    openDownloadExternally(item)
                }
            } else {
                openDownloadExternally(item)
            }
        },
        onOpenFileExternally = openDownloadExternally,
        onShareFile = { item ->
            val uri = item.destinationUri
            if (!uri.isNullOrBlank()) {
                runCatching {
                    context.startActivity(
                        viewModel.storagePublisher.buildShareIntent(uri, item.mimeType, item.title)
                    )
                }.onFailure {
                    Toast.makeText(context, "Unable to share this file", Toast.LENGTH_SHORT).show()
                }
            }
        },
        onGoHome = onGoHome,
        contentBottomPadding = effectiveBottomPadding,
        onPauseBatch = viewModel::pauseBatch,
        onResumeBatch = viewModel::resumeBatch,
        onStopBatchDiscovery = viewModel::stopBatchDiscovery,
        onCancelBatch = viewModel::cancelBatch,
        onRetryFailedBatch = viewModel::retryFailedBatchItems,
        onRemoveBatch = viewModel::removeBatch,
        onCancelBatchItem = viewModel::cancelBatchItem,
        onRetryBatchItem = viewModel::retryBatchItem,
        onOpenBatchItem = { item ->
            val uri = item.destinationUri
            if (uri.isNullOrBlank()) {
                Toast.makeText(context, "File is no longer available", Toast.LENGTH_SHORT).show()
            } else if (item.mimeType?.startsWith("audio/", ignoreCase = true) == true &&
                audioPlayerViewModel?.playAudioBatchItem(item) == true
            ) {
                Unit
            } else if (item.isVideoBatchItem()) {
                val targetVideo = item.toVideoQueueItem()
                if (targetVideo != null) {
                    val siblingBatchItems = state.batches
                        .firstOrNull { it.batch.batchId == item.batchId }
                        ?.items
                        ?.filter { it.status == BatchItemStatus.COMPLETED && it.isVideoBatchItem() }
                        .orEmpty()
                    coroutineScope.launch {
                        val accessibleQueue = withContext(Dispatchers.IO) {
                            siblingBatchItems.filter { candidate ->
                                viewModel.storagePublisher.isUriAccessible(candidate.destinationUri)
                            }.mapNotNull { it.toVideoQueueItem() }
                        }.ifEmpty { listOf(targetVideo) }
                        val finalQueue = if (accessibleQueue.any { it.id == targetVideo.id }) {
                            accessibleQueue
                        } else {
                            listOf(targetVideo) + accessibleQueue
                        }
                        val startIndex = finalQueue.indexOfFirst { it.id == targetVideo.id }
                            .coerceAtLeast(0)
                        if (!ShreyVideoPlayerActivity.launch(context, finalQueue, startIndex)) {
                            runCatching {
                                context.startActivity(viewModel.storagePublisher.buildOpenIntent(uri, item.mimeType))
                            }.onFailure {
                                Toast.makeText(context, "No installed app can open this file", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                } else {
                    runCatching {
                        context.startActivity(viewModel.storagePublisher.buildOpenIntent(uri, item.mimeType))
                    }.onFailure {
                        Toast.makeText(context, "No installed app can open this file", Toast.LENGTH_SHORT).show()
                    }
                }
            } else {
                runCatching {
                    context.startActivity(viewModel.storagePublisher.buildOpenIntent(uri, item.mimeType))
                }.onFailure {
                    Toast.makeText(context, "No installed app can open this file", Toast.LENGTH_SHORT).show()
                }
            }
        },
        onShareBatchItem = { item ->
            val uri = item.destinationUri
            if (!uri.isNullOrBlank()) {
                runCatching {
                    context.startActivity(
                        viewModel.storagePublisher.buildShareIntent(uri, item.mimeType, item.title)
                    )
                }.onFailure {
                    Toast.makeText(context, "Unable to share this file", Toast.LENGTH_SHORT).show()
                }
            }
        },
        modifier = modifier
    )
}

@Composable
fun DownloadsScreenContent(
    state: DownloadsUiState,
    onCancel: (String) -> Unit,
    onRetry: (String) -> Unit,
    onRemoveHistory: (String) -> Unit,
    onDeleteFile: (String) -> Unit,
    onOpenFile: (DownloadItem) -> Unit,
    onShareFile: (DownloadItem) -> Unit,
    contentBottomPadding: PaddingValues,
    modifier: Modifier = Modifier,
    onGoHome: () -> Unit = {},
    onPauseBatch: (String) -> Unit = {},
    onResumeBatch: (String) -> Unit = {},
    onStopBatchDiscovery: (String) -> Unit = {},
    onCancelBatch: (String) -> Unit = {},
    onRetryFailedBatch: (String) -> Unit = {},
    onRemoveBatch: (String) -> Unit = {},
    onCancelBatchItem: (String, String) -> Unit = { _, _ -> },
    onRetryBatchItem: (String, String) -> Unit = { _, _ -> },
    onOpenBatchItem: (BatchItem) -> Unit = {},
    onShareBatchItem: (BatchItem) -> Unit = {},
    onClearHistory: () -> Unit = {},
    onOpenFileExternally: ((DownloadItem) -> Unit)? = null
) {
    val palette = ShreyThemeTokens.palette
    val listState = rememberLazyListState()
    var confirmDeleteItem by remember { mutableStateOf<DownloadItem?>(null) }

    ShreyFrostedHeaderLayout(
        listState = listState,
        estimatedHeaderHeight = 76.dp,
        modifier = modifier,
        headerContent = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Downloads",
                        style = MaterialTheme.typography.headlineMedium,
                        color = palette.textPrimary
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = if (state.inProgressCount > 0) {
                            "${state.inProgressCount} transfer${if (state.inProgressCount == 1) "" else "s"} in progress"
                        } else {
                            "Active transfers, queues & recent activity"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.textSecondary
                    )
                }

                if (state.hasClearableHistory) {
                    Spacer(Modifier.width(12.dp))
                    ShreySecondaryButton(
                        text = "Clear History",
                        onClick = onClearHistory,
                        containerColor = palette.surfacePrimary,
                        contentColor = palette.textSecondary,
                        height = 38.dp,
                        horizontalPadding = 12.dp,
                        modifier = Modifier.testTag("downloads_clear_history_button")
                    )
                }
            }
        }
    ) { topContentPadding ->
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 640.dp)
                .testTag("downloads_list"),
            contentPadding = PaddingValues(
                start = 20.dp,
                end = 20.dp,
                top = topContentPadding,
                bottom = rememberShreyBottomScrollClearance(contentBottomPadding)
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {

            if (state.isEmpty) {
                item(key = "downloads_empty", contentType = "empty") {
                    ShreyEmptyState(
                        icon = Icons.Outlined.Download,
                        title = "No downloads yet",
                        body = "Paste a video, playlist, or channel link on Home to start saving media directly to your device.",
                        actionLabel = "Go to Home",
                        actionIcon = Icons.Outlined.Home,
                        onAction = onGoHome,
                        modifier = Modifier
                            .padding(top = 24.dp)
                            .testTag("downloads_empty_state")
                    )
                }
            } else {
                if (state.batches.isNotEmpty()) {
                    item(key = "downloads_batches_header", contentType = "section_header") {
                        ShreySectionHeader(
                            title = "Playlists & Channels",
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                    items(
                        items = state.batches,
                        key = { it.batch.batchId },
                        contentType = { "batch_card" }
                    ) { batchWithItems ->
                        val batchId = batchWithItems.batch.batchId
                        BatchDownloadCard(
                            batchWithItems = batchWithItems,
                            onPauseBatch = { onPauseBatch(batchId) },
                            onResumeBatch = { onResumeBatch(batchId) },
                            onStopDiscovery = { onStopBatchDiscovery(batchId) },
                            onCancelBatch = { onCancelBatch(batchId) },
                            onRetryFailed = { onRetryFailedBatch(batchId) },
                            onRemoveBatch = { onRemoveBatch(batchId) },
                            onCancelItem = { itemId -> onCancelBatchItem(batchId, itemId) },
                            onRetryItem = { itemId -> onRetryBatchItem(batchId, itemId) },
                            onOpenItem = onOpenBatchItem,
                            onShareItem = onShareBatchItem
                        )
                    }
                }

                if (state.active.isNotEmpty()) {
                    item(key = "downloads_active_header", contentType = "section_header") {
                        ShreySectionHeader(
                            title = "In Progress",
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                    items(
                        items = state.active,
                        key = { it.id },
                        contentType = { "active_card" }
                    ) { item ->
                        ActiveOrQueuedDownloadCard(
                            item = item,
                            onCancel = { onCancel(item.id) }
                        )
                    }
                }

                if (state.queued.isNotEmpty()) {
                    item(key = "downloads_queued_header", contentType = "section_header") {
                        ShreySectionHeader(
                            title = "Queued",
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                    items(
                        items = state.queued,
                        key = { it.id },
                        contentType = { "queued_card" }
                    ) { item ->
                        ActiveOrQueuedDownloadCard(
                            item = item,
                            onCancel = { onCancel(item.id) }
                        )
                    }
                }

                if (state.failed.isNotEmpty()) {
                    item(key = "downloads_failed_header", contentType = "section_header") {
                        ShreySectionHeader(
                            title = "Needs Attention",
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                    items(
                        items = state.failed,
                        key = { it.id },
                        contentType = { "failed_card" }
                    ) { item ->
                        FailedDownloadCard(
                            item = item,
                            onRetry = { onRetry(item.id) },
                            onRemoveHistory = { onRemoveHistory(item.id) }
                        )
                    }
                }

                if (state.completed.isNotEmpty()) {
                    item(key = "downloads_completed_header", contentType = "section_header") {
                        ShreySectionHeader(
                            title = "Completed",
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                    items(
                        items = state.completed,
                        key = { it.id },
                        contentType = { "completed_card" }
                    ) { item ->
                        CompletedDownloadCard(
                            item = item,
                            onOpen = { onOpenFile(item) },
                            onOpenExternally = onOpenFileExternally?.let { cb -> { cb(item) } },
                            onShare = { onShareFile(item) },
                            onRemoveHistory = { onRemoveHistory(item.id) },
                            onRequestDeleteFile = { confirmDeleteItem = item }
                        )
                    }
                }
            }
        }
    }

    confirmDeleteItem?.let { target ->
        AlertDialog(
            onDismissRequest = { confirmDeleteItem = null },
            containerColor = palette.surfaceElevated,
            titleContentColor = palette.textPrimary,
            textContentColor = palette.textSecondary,
            title = { Text("Delete file from device?") },
            text = {
                Text(
                    "This permanently deletes \"${target.outputDisplayName ?: target.title}\" from device storage and removes it from both Downloads and Library. Removing from Downloads history alone keeps the file in Library."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteFile(target.id)
                        confirmDeleteItem = null
                    },
                    modifier = Modifier.testTag("confirm_delete_file_button")
                ) {
                    Text("Delete File", color = palette.statusError)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDeleteItem = null }) {
                    Text("Cancel", color = palette.textSecondary)
                }
            }
        )
    }
}

@Composable
private fun ActiveOrQueuedDownloadCard(
    item: DownloadItem,
    onCancel: () -> Unit
) {
    val palette = ShreyThemeTokens.palette
    val isActive = item.stage.isActive
    val (stageLabel, stageFg, stageBg) = when (item.stage) {
        DownloadStage.MERGING, DownloadStage.CONVERTING ->
            Triple(item.stage.label, palette.statusWarning, palette.statusWarningSoft)
        DownloadStage.QUEUED ->
            Triple("Queued", palette.textSecondary, palette.surfaceTinted)
        else ->
            Triple(item.stage.label, palette.accent, palette.accentSoft)
    }

    ShreySurfaceCard(
        tone = ShreyCardTone.Elevated,
        elevation = if (isActive) ShreyElevation.raised else ShreyElevation.card,
        borderColorOverride = if (isActive) palette.accentBorder else null,
        contentPadding = PaddingValues(15.dp),
        modifier = Modifier.testTag("download_card_${item.id}")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            DownloadThumbnail(
                thumbnailUrl = item.thumbnailUrl,
                widthDp = 78,
                heightDp = 54
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = palette.textPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ShreyStatusPill(
                        text = stageLabel,
                        textColor = stageFg,
                        backgroundColor = stageBg
                    )
                    Text(
                        text = "${item.qualityLabel} · ${item.outputContainer.uppercase()}",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                }
            }
        }

        if (isActive) {
            val hasDeterminateProgress = item.stage == DownloadStage.DOWNLOADING &&
                (item.progressPercent > 0f || (item.downloadedBytes ?: 0L) > 0L)
            val isIndeterminate = !hasDeterminateProgress

            Spacer(Modifier.height(14.dp))
            ShreyProgressBar(
                progressFraction = if (hasDeterminateProgress) {
                    (item.progressPercent / 100f).coerceIn(0f, 1f)
                } else {
                    0f
                },
                indeterminate = isIndeterminate
            )
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val primaryStatusText = if (hasDeterminateProgress) {
                    "${item.progressPercent.roundToInt()}%"
                } else {
                    when (item.stage) {
                        DownloadStage.PREPARING -> "Preparing…"
                        DownloadStage.EXTRACTING -> "Extracting streams…"
                        DownloadStage.DOWNLOADING -> "Starting download…"
                        DownloadStage.MERGING -> "Merging video & audio…"
                        DownloadStage.CONVERTING -> "Converting audio…"
                        DownloadStage.SAVING -> "Saving to device…"
                        else -> item.stage.label
                    }
                }
                Text(
                    text = primaryStatusText,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = if (hasDeterminateProgress) FontWeight.SemiBold else FontWeight.Medium
                    ),
                    color = if (hasDeterminateProgress) palette.textPrimary else palette.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )

                if (hasDeterminateProgress) {
                    Spacer(Modifier.width(12.dp))
                    val telemetry = buildList {
                        val total = item.totalBytes
                        val downloaded = item.downloadedBytes ?: 0L
                        if (total != null && total > 0L) {
                            if (downloaded > 0L && downloaded <= total) {
                                add("${Formatters.formatBytes(downloaded)} / ${Formatters.formatBytes(total)}")
                            } else {
                                add(Formatters.formatBytes(total))
                            }
                        } else if (downloaded > 0L) {
                            add(Formatters.formatBytes(downloaded))
                        }
                        item.speedText?.takeIf { it.isNotBlank() }?.let { add(it) }
                        Formatters.formatEta(item.etaSeconds)?.let { add("ETA $it") }
                    }.joinToString(" · ")

                    if (telemetry.isNotBlank()) {
                        Text(
                            text = telemetry,
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End
        ) {
            ShreySecondaryButton(
                text = if (item.stage == DownloadStage.QUEUED) "Remove" else "Cancel",
                leadingIcon = Icons.Outlined.Close,
                contentColor = palette.statusError,
                containerColor = palette.statusErrorSoft,
                onClick = onCancel,
                height = 38.dp,
                horizontalPadding = 14.dp,
                modifier = Modifier.testTag("cancel_download_${item.id}")
            )
        }
    }
}

@Composable
private fun CompletedDownloadCard(
    item: DownloadItem,
    onOpen: () -> Unit,
    onShare: () -> Unit,
    onRemoveHistory: () -> Unit,
    onRequestDeleteFile: () -> Unit,
    onOpenExternally: (() -> Unit)? = null
) {
    val palette = ShreyThemeTokens.palette
    var menuExpanded by remember { mutableStateOf(false) }

    ShreySurfaceCard(
        tone = ShreyCardTone.Elevated,
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
        onClick = onOpen,
        modifier = Modifier.testTag("download_card_${item.id}")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            DownloadThumbnail(
                thumbnailUrl = item.thumbnailUrl,
                widthDp = 76,
                heightDp = 52
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.outputDisplayName ?: item.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = palette.textPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(3.dp))
                val meta = buildList {
                    add(item.outputContainer.uppercase())
                    item.totalBytes?.let { add(Formatters.formatBytes(it)) }
                }.joinToString(" · ")
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ShreyStatusPill(
                        text = "Saved",
                        textColor = palette.statusSuccess,
                        backgroundColor = palette.statusSuccessSoft
                    )
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Spacer(Modifier.width(6.dp))

            ShreyIconButton(
                icon = Icons.Outlined.Share,
                contentDescription = "Share ${item.title}",
                onClick = onShare,
                containerColor = palette.surfaceTinted,
                size = 40.dp,
                modifier = Modifier.testTag("download_share_${item.id}")
            )

            Box {
                ShreyIconButton(
                    icon = Icons.Outlined.MoreVert,
                    contentDescription = "More options for ${item.title}",
                    onClick = { menuExpanded = true },
                    containerColor = palette.surfacePrimary,
                    size = 40.dp,
                    modifier = Modifier.testTag("download_menu_${item.id}")
                )

                ShreyGlassDropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false }
                ) {
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = if (item.isAudioMedia || item.isVideoMedia) "Play" else "Open",
                                color = palette.textPrimary
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = if (item.isAudioMedia || item.isVideoMedia) {
                                    Icons.Outlined.PlayArrow
                                } else {
                                    Icons.AutoMirrored.Outlined.OpenInNew
                                },
                                contentDescription = null,
                                tint = palette.textPrimary,
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        onClick = {
                            menuExpanded = false
                            onOpen()
                        },
                        modifier = Modifier.testTag("download_open_${item.id}")
                    )
                    if ((item.isAudioMedia || item.isVideoMedia) && onOpenExternally != null) {
                        DropdownMenuItem(
                            text = { Text("Open Externally", color = palette.textPrimary) },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                                    contentDescription = null,
                                    tint = palette.textSecondary,
                                    modifier = Modifier.size(18.dp)
                                )
                            },
                            onClick = {
                                menuExpanded = false
                                onOpenExternally()
                            },
                            modifier = Modifier.testTag("download_open_external_${item.id}")
                        )
                    }
                    DropdownMenuItem(
                        text = { Text("Remove from History", color = palette.textPrimary) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Outlined.VisibilityOff,
                                contentDescription = null,
                                tint = palette.textSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        onClick = {
                            menuExpanded = false
                            onRemoveHistory()
                        },
                        modifier = Modifier.testTag("download_hide_${item.id}")
                    )
                    HorizontalDivider(color = palette.divider)
                    DropdownMenuItem(
                        text = { Text("Delete File", color = palette.statusError) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Outlined.DeleteOutline,
                                contentDescription = null,
                                tint = palette.statusError,
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        onClick = {
                            menuExpanded = false
                            onRequestDeleteFile()
                        },
                        modifier = Modifier.testTag("download_delete_${item.id}")
                    )
                }
            }
        }
    }
}

@Composable
private fun FailedDownloadCard(
    item: DownloadItem,
    onRetry: () -> Unit,
    onRemoveHistory: () -> Unit
) {
    val palette = ShreyThemeTokens.palette
    val friendlyError = remember(item.lastError, item.statusMessage, item.stage) {
        humanizeDownloadError(item.lastError ?: item.statusMessage, item.stage)
    }

    ShreySurfaceCard(
        tone = ShreyCardTone.Elevated,
        borderColorOverride = palette.statusError.copy(alpha = 0.25f),
        contentPadding = PaddingValues(15.dp),
        modifier = Modifier.testTag("download_card_${item.id}")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            DownloadThumbnail(
                thumbnailUrl = item.thumbnailUrl,
                widthDp = 72,
                heightDp = 50
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = palette.textPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = friendlyError,
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.statusError,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ShreySecondaryButton(
                text = "Retry",
                leadingIcon = Icons.Outlined.Refresh,
                contentColor = palette.accent,
                containerColor = palette.accentSoft,
                onClick = onRetry,
                height = 40.dp,
                modifier = Modifier
                    .weight(1f)
                    .testTag("download_retry_${item.id}")
            )
            ShreySecondaryButton(
                text = "Remove",
                leadingIcon = Icons.Outlined.Close,
                contentColor = palette.textSecondary,
                onClick = onRemoveHistory,
                height = 40.dp,
                modifier = Modifier
                    .weight(1f)
                    .testTag("download_remove_${item.id}")
            )
        }
    }
}

@Composable
private fun DownloadThumbnail(
    thumbnailUrl: String?,
    widthDp: Int,
    heightDp: Int
) {
    val palette = ShreyThemeTokens.palette
    val thumbRequest = rememberSizedImageRequest(
        url = thumbnailUrl,
        widthDp = widthDp.dp,
        heightDp = heightDp.dp
    )
    Box(
        modifier = Modifier
            .size(width = widthDp.dp, height = heightDp.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(palette.surfaceTinted),
        contentAlignment = Alignment.Center
    ) {
        if (thumbRequest != null) {
            AsyncImage(
                model = thumbRequest,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Icon(
                imageVector = Icons.Outlined.Movie,
                contentDescription = null,
                tint = palette.textTertiary,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

internal fun humanizeDownloadError(rawMessage: String?, stage: DownloadStage): String {
    if (stage == DownloadStage.CANCELLED) return "Download cancelled."
    if (stage == DownloadStage.INTERRUPTED) return "Download was interrupted. Tap Retry to resume."
    val msg = rawMessage?.trim().orEmpty()
    if (msg.isBlank()) return "This download couldn't finish. Check your connection and try again."
    val lower = msg.lowercase()
    return when {
        "yt-dlp" in lower || "ffmpeg" in lower || "quickjs" in lower || "ejs" in lower ||
            "traceback" in lower || "exit code" in lower || "workmanager" in lower ||
            "exception" in lower -> "This download couldn't be completed. Try another quality or tap Retry."
        "network" in lower || "timeout" in lower || "unable to resolve" in lower ->
            "Connection lost during download. Check your internet and tap Retry."
        "storage" in lower || "enospc" in lower || "no space" in lower ->
            "Not enough free storage space on this device."
        else -> msg
    }
}
