package com.shrey.downloader.feature.library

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
import androidx.compose.material.icons.automirrored.outlined.PlaylistAdd
import androidx.compose.material.icons.automirrored.outlined.PlaylistPlay
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.BrokenImage
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material.icons.outlined.Visibility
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.shrey.downloader.core.design.ShreyCardTone
import com.shrey.downloader.core.design.ShreyEmptyState
import com.shrey.downloader.core.design.ShreyFrostedHeaderLayout
import com.shrey.downloader.core.design.ShreyGlassDropdownMenu
import com.shrey.downloader.core.design.ShreyGlassFilterBar
import com.shrey.downloader.core.design.ShreyIconButton
import com.shrey.downloader.core.design.ShreySecondaryButton
import com.shrey.downloader.core.design.ShreySectionHeader
import com.shrey.downloader.core.design.ShreySurfaceCard
import com.shrey.downloader.core.design.ShreyThemeTokens
import com.shrey.downloader.core.design.rememberSizedImageRequest
import com.shrey.downloader.core.storage.PendingSystemDeleteRequest
import com.shrey.downloader.core.utilities.Formatters
import com.shrey.downloader.core.video.toVideoQueueItem
import com.shrey.downloader.domain.model.DownloadItem
import com.shrey.downloader.domain.model.DownloadMode
import com.shrey.downloader.domain.model.LibraryFilter
import com.shrey.downloader.feature.player.AudioPlayerViewModel
import com.shrey.downloader.feature.video.ShreyVideoPlayerActivity
import com.shrey.downloader.navigation.LocalShreyBottomBarPadding
import com.shrey.downloader.navigation.rememberShreyBottomScrollClearance

@Composable
fun LibraryScreen(
    viewModel: LibraryViewModel,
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

    LaunchedEffect(Unit) {
        viewModel.refreshAccessibility()
    }

    LaunchedEffect(feedbackMessage) {
        val msg = feedbackMessage ?: return@LaunchedEffect
        Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
        viewModel.consumeFeedbackMessage()
    }

    val openExternally: (DownloadItem) -> Unit = { item ->
        val uri = item.destinationUri
        if (uri.isNullOrBlank()) {
            Toast.makeText(context, "File is no longer accessible", Toast.LENGTH_SHORT).show()
        } else {
            runCatching {
                context.startActivity(viewModel.storagePublisher.buildOpenIntent(uri, item.mimeType))
            }.onFailure {
                Toast.makeText(context, "No app installed to open this file", Toast.LENGTH_SHORT).show()
            }
        }
    }

    LibraryScreenContent(
        state = state,
        onFilterSelected = viewModel::onFilterSelected,
        onOpen = { item ->
            if (item.isAudioMedia && audioPlayerViewModel != null) {
                val accessibleAudioQueue = state.entries
                    .filter { it.isAccessible && it.item.isAudioMedia }
                    .map { it.item }
                if (!audioPlayerViewModel.playAudioDownload(item, accessibleAudioQueue)) {
                    openExternally(item)
                }
            } else if (item.isVideoMedia) {
                val targetVideo = item.toVideoQueueItem()
                if (targetVideo != null) {
                    val accessibleVideos = state.entries
                        .filter { it.isAccessible && it.item.isVideoMedia }
                        .mapNotNull { it.item.toVideoQueueItem() }
                        .ifEmpty { listOf(targetVideo) }
                    val startIndex = accessibleVideos.indexOfFirst { it.id == targetVideo.id }
                        .coerceAtLeast(0)
                    if (!ShreyVideoPlayerActivity.launch(context, accessibleVideos, startIndex)) {
                        openExternally(item)
                    }
                } else {
                    openExternally(item)
                }
            } else {
                // Image and non-AV items preserve Android system/external viewer behavior
                openExternally(item)
            }
        },
        onOpenExternally = openExternally,
        onPlayNext = if (audioPlayerViewModel != null) {
            { item ->
                if (audioPlayerViewModel.playNextDownload(item)) {
                    Toast.makeText(context, "Playing next: ${item.title}", Toast.LENGTH_SHORT).show()
                }
            }
        } else {
            null
        },
        onAddToQueue = if (audioPlayerViewModel != null) {
            { item ->
                if (audioPlayerViewModel.addToQueueDownload(item)) {
                    Toast.makeText(context, "Added to queue: ${item.title}", Toast.LENGTH_SHORT).show()
                }
            }
        } else {
            null
        },
        onShare = { item ->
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
        onRemoveRecord = { id ->
            audioPlayerViewModel?.onDownloadDeleted(id)
            viewModel.removeFromHistory(id)
        },
        onDeleteFile = { id ->
            audioPlayerViewModel?.onDownloadDeleted(id)
            viewModel.deleteFileAndRecord(id)
        },
        onGoHome = onGoHome,
        contentBottomPadding = effectiveBottomPadding,
        onHideItem = viewModel::hideFromLibrary,
        onUnhideItem = viewModel::unhideFromLibrary,
        onUnhideAll = viewModel::unhideAllFromLibrary,
        onToggleShowHidden = viewModel::toggleShowHiddenItems,
        modifier = modifier
    )
}

@Composable
fun LibraryScreenContent(
    state: LibraryUiState,
    onFilterSelected: (LibraryFilter) -> Unit,
    onOpen: (DownloadItem) -> Unit,
    onShare: (DownloadItem) -> Unit,
    onRemoveRecord: (String) -> Unit,
    onDeleteFile: (String) -> Unit,
    contentBottomPadding: PaddingValues,
    modifier: Modifier = Modifier,
    onGoHome: () -> Unit = {},
    onHideItem: (String) -> Unit = {},
    onUnhideItem: (String) -> Unit = {},
    onUnhideAll: () -> Unit = {},
    onToggleShowHidden: () -> Unit = {},
    onOpenExternally: ((DownloadItem) -> Unit)? = null,
    onPlayNext: ((DownloadItem) -> Unit)? = null,
    onAddToQueue: ((DownloadItem) -> Unit)? = null
) {
    val palette = ShreyThemeTokens.palette
    val listState = rememberLazyListState()
    var confirmDelete by remember { mutableStateOf<DownloadItem?>(null) }

    ShreyFrostedHeaderLayout(
        listState = listState,
        estimatedHeaderHeight = 136.dp,
        modifier = modifier,
        headerContent = {
            Text(
                text = "Library",
                style = MaterialTheme.typography.headlineMedium,
                color = palette.textPrimary
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = buildLibrarySubtitle(state),
                style = MaterialTheme.typography.bodyMedium,
                color = palette.textSecondary
            )
            Spacer(Modifier.height(12.dp))
            ShreyGlassFilterBar(
                items = LibraryFilter.entries,
                selectedItem = state.selectedFilter,
                labelFor = { it.label },
                onSelect = onFilterSelected,
                testTagPrefix = "library_filter"
            )
        }
    ) { topContentPadding ->
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 640.dp)
                .testTag("library_list"),
            contentPadding = PaddingValues(
                start = 20.dp,
                end = 20.dp,
                top = topContentPadding,
                bottom = rememberShreyBottomScrollClearance(contentBottomPadding)
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {

            if (state.hiddenCount > 0) {
                item(key = "library_hidden_bar", contentType = "hidden_bar") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ShreySecondaryButton(
                            text = if (state.showHiddenItems) {
                                "Hide Hidden (${state.hiddenCount})"
                            } else {
                                "Hidden (${state.hiddenCount})"
                            },
                            leadingIcon = if (state.showHiddenItems) {
                                Icons.Outlined.VisibilityOff
                            } else {
                                Icons.Outlined.Visibility
                            },
                            onClick = onToggleShowHidden,
                            containerColor = palette.surfacePrimary,
                            contentColor = palette.textSecondary,
                            height = 40.dp,
                            horizontalPadding = 12.dp,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("library_toggle_hidden_button")
                        )
                        if (state.showHiddenItems) {
                            ShreySecondaryButton(
                                text = "Unhide All",
                                onClick = onUnhideAll,
                                containerColor = palette.accentSoft,
                                contentColor = palette.accent,
                                height = 40.dp,
                                horizontalPadding = 14.dp,
                                modifier = Modifier.testTag("library_unhide_all_button")
                            )
                        }
                    }
                }
            }

            if (state.entries.isEmpty()) {
                item(key = "library_empty", contentType = "empty") {
                    val isFilteredEmpty = state.selectedFilter != LibraryFilter.ALL && state.totalVisibleCount > 0
                    val isAllHidden = state.hiddenCount > 0 && state.totalVisibleCount == 0
                    val emptyTitle = when {
                        isAllHidden -> "All saved media is hidden"
                        isFilteredEmpty -> "No ${state.selectedFilter.label.lowercase()} saved"
                        else -> "Your library is empty"
                    }
                    val emptyBody = when {
                        isAllHidden ->
                            "Hidden items stay on your device. Tap Hidden (${state.hiddenCount}) above to review or unhide them."
                        isFilteredEmpty ->
                            "Switch categories above to browse your other saved media."
                        else ->
                            "Videos, audio tracks, and images you save on this device appear here, organized by type."
                    }
                    ShreyEmptyState(
                        icon = Icons.Outlined.VideoLibrary,
                        title = emptyTitle,
                        body = emptyBody,
                        actionLabel = when {
                            isFilteredEmpty -> "Show All Media"
                            !isAllHidden -> "Go to Home"
                            else -> null
                        },
                        actionIcon = if (!isFilteredEmpty && !isAllHidden) Icons.Outlined.Home else null,
                        onAction = when {
                            isFilteredEmpty -> ({ onFilterSelected(LibraryFilter.ALL) })
                            !isAllHidden -> onGoHome
                            else -> null
                        },
                        modifier = Modifier
                            .padding(top = 16.dp)
                            .testTag("library_empty_state")
                    )
                }
            } else {
                items(
                    items = state.entries,
                    key = { it.item.id },
                    contentType = { "library_card" }
                ) { entry ->
                    LibraryItemCard(
                        entry = entry,
                        isHiddenSection = false,
                        onOpen = { onOpen(entry.item) },
                        onOpenExternally = onOpenExternally?.let { cb -> { cb(entry.item) } },
                        onPlayNext = if (entry.item.isAudioMedia) onPlayNext?.let { cb -> { cb(entry.item) } } else null,
                        onAddToQueue = if (entry.item.isAudioMedia) onAddToQueue?.let { cb -> { cb(entry.item) } } else null,
                        onShare = { onShare(entry.item) },
                        onHide = { onHideItem(entry.item.id) },
                        onUnhide = { onUnhideItem(entry.item.id) },
                        onRemoveRecord = { onRemoveRecord(entry.item.id) },
                        onRequestDelete = { confirmDelete = entry.item }
                    )
                }
            }

            if (state.showHiddenItems && state.hiddenEntries.isNotEmpty()) {
                item(key = "library_hidden_header", contentType = "section_header") {
                    ShreySectionHeader(
                        title = "Hidden from Library",
                        modifier = Modifier
                            .padding(top = 8.dp)
                            .testTag("library_hidden_section_header")
                    )
                }
                items(
                    items = state.hiddenEntries,
                    key = { "hidden_${it.item.id}" },
                    contentType = { "library_hidden_card" }
                ) { entry ->
                    LibraryItemCard(
                        entry = entry,
                        isHiddenSection = true,
                        onOpen = { onOpen(entry.item) },
                        onShare = { onShare(entry.item) },
                        onHide = { onHideItem(entry.item.id) },
                        onUnhide = { onUnhideItem(entry.item.id) },
                        onRemoveRecord = { onRemoveRecord(entry.item.id) },
                        onRequestDelete = { confirmDelete = entry.item }
                    )
                }
            }
        }
    }

    confirmDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            containerColor = palette.surfaceElevated,
            titleContentColor = palette.textPrimary,
            textContentColor = palette.textSecondary,
            title = { Text("Delete file from device?") },
            text = {
                Text(
                    "This permanently deletes \"${target.outputDisplayName ?: target.title}\" from device storage and removes it from Shrey. Use Hide instead if you want to keep the file."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteFile(target.id)
                        confirmDelete = null
                    },
                    modifier = Modifier.testTag("library_confirm_delete_file_button")
                ) {
                    Text("Delete File", color = palette.statusError)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = null }) {
                    Text("Cancel", color = palette.textSecondary)
                }
            }
        )
    }
}

private fun buildLibrarySubtitle(state: LibraryUiState): String {
    if (state.totalVisibleCount == 0) {
        return "Your saved videos, audio & images"
    }
    val breakdown = buildList {
        if (state.videoCount > 0) add("${state.videoCount} video${if (state.videoCount == 1) "" else "s"}")
        if (state.audioCount > 0) add("${state.audioCount} audio")
        if (state.imageCount > 0) add("${state.imageCount} image${if (state.imageCount == 1) "" else "s"}")
    }
    return if (breakdown.isNotEmpty()) {
        breakdown.joinToString(" · ")
    } else {
        "${state.totalVisibleCount} saved item${if (state.totalVisibleCount == 1) "" else "s"}"
    }
}

/**
 * Media-first library row:
 * - Prioritizes generous 3:2 thumbnail, crisp 2-line title, and clean format/size metadata.
 * - Tap card directly to Open media (when accessible).
 * - Replaces heavy 4-button bars with a quiet trailing `⋯` overflow menu for Open, Share, Hide, Delete.
 */
@Composable
private fun LibraryItemCard(
    entry: LibraryMediaEntry,
    isHiddenSection: Boolean,
    onOpen: () -> Unit,
    onShare: () -> Unit,
    onHide: () -> Unit,
    onUnhide: () -> Unit,
    onRemoveRecord: () -> Unit,
    onRequestDelete: () -> Unit,
    onOpenExternally: (() -> Unit)? = null,
    onPlayNext: (() -> Unit)? = null,
    onAddToQueue: (() -> Unit)? = null
) {
    val palette = ShreyThemeTokens.palette
    val item = entry.item
    var menuExpanded by remember { mutableStateOf(false) }

    val fallbackIcon = when (item.mode) {
        DownloadMode.AUDIO_ONLY -> Icons.Outlined.AudioFile
        DownloadMode.THUMBNAIL_ONLY -> Icons.Outlined.Image
        else -> Icons.Outlined.Movie
    }

    ShreySurfaceCard(
        tone = ShreyCardTone.Elevated,
        contentPadding = PaddingValues(12.dp),
        onClick = if (entry.isAccessible && !isHiddenSection) onOpen else null,
        modifier = Modifier.testTag(
            if (isHiddenSection) "library_hidden_card_${item.id}" else "library_card_${item.id}"
        )
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Generous Media-First Thumbnail with Format Pill
            val thumbRequest = rememberSizedImageRequest(
                url = if (entry.isAccessible) item.thumbnailUrl else null,
                widthDp = 96.dp,
                heightDp = 66.dp
            )
            Box(
                modifier = Modifier
                    .size(width = 96.dp, height = 66.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(palette.surfaceTinted),
                contentAlignment = Alignment.Center
            ) {
                if (!entry.isAccessible) {
                    Icon(
                        imageVector = Icons.Outlined.BrokenImage,
                        contentDescription = null,
                        tint = palette.statusWarning,
                        modifier = Modifier.size(24.dp)
                    )
                } else if (thumbRequest != null) {
                    AsyncImage(
                        model = thumbRequest,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(
                        imageVector = fallbackIcon,
                        contentDescription = null,
                        tint = palette.textSecondary,
                        modifier = Modifier.size(24.dp)
                    )
                }

                // Subtle bottom-end format pill
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(5.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color(0xB8111318))
                        .padding(horizontal = 5.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = item.outputContainer.uppercase(),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = Color(0xFFF7F8FA),
                        maxLines = 1
                    )
                }
            }

            Spacer(Modifier.width(14.dp))

            // Title & Clean Metadata
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.outputDisplayName ?: item.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = palette.textPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                val meta = buildList {
                    add(item.mode.label)
                    item.totalBytes?.let { add(Formatters.formatBytes(it)) }
                    if (item.isAudioMedia && item.hasOfflineLyrics) add("Lyrics")
                }.joinToString(" · ")
                Text(
                    text = meta,
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!entry.isAccessible) {
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = "File removed outside Shrey",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.statusWarning,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Spacer(Modifier.width(6.dp))

            // Trailing Controls: Clean Overflow Menu (or Unhide for Hidden section)
            if (isHiddenSection) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ShreySecondaryButton(
                        text = "Unhide",
                        onClick = onUnhide,
                        containerColor = palette.accentSoft,
                        contentColor = palette.accent,
                        height = 38.dp,
                        horizontalPadding = 12.dp,
                        modifier = Modifier.testTag("library_unhide_${item.id}")
                    )
                    if (entry.isAccessible) {
                        ShreyIconButton(
                            icon = Icons.Outlined.DeleteOutline,
                            contentDescription = "Delete file",
                            contentColor = palette.statusError,
                            containerColor = palette.statusErrorSoft,
                            onClick = onRequestDelete,
                            size = 38.dp,
                            modifier = Modifier.testTag("library_hidden_delete_${item.id}")
                        )
                    } else {
                        ShreyIconButton(
                            icon = Icons.Outlined.DeleteOutline,
                            contentDescription = "Remove record",
                            contentColor = palette.textSecondary,
                            containerColor = palette.surfaceTinted,
                            onClick = onRemoveRecord,
                            size = 38.dp,
                            modifier = Modifier.testTag("library_remove_missing_${item.id}")
                        )
                    }
                }
            } else if (entry.isAccessible) {
                Box {
                    ShreyIconButton(
                        icon = Icons.Outlined.MoreVert,
                        contentDescription = "More actions for ${item.outputDisplayName ?: item.title}",
                        onClick = { menuExpanded = true },
                        containerColor = palette.surfaceTinted,
                        size = 40.dp,
                        modifier = Modifier.testTag("library_menu_${item.id}")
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
                            modifier = Modifier.testTag("library_open_${item.id}")
                        )
                        if (onPlayNext != null) {
                            DropdownMenuItem(
                                text = { Text("Play Next", color = palette.textPrimary) },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Outlined.PlaylistPlay,
                                        contentDescription = null,
                                        tint = palette.textPrimary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                },
                                onClick = {
                                    menuExpanded = false
                                    onPlayNext()
                                },
                                modifier = Modifier.testTag("library_play_next_${item.id}")
                            )
                        }
                        if (onAddToQueue != null) {
                            DropdownMenuItem(
                                text = { Text("Add to Queue", color = palette.textPrimary) },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Outlined.PlaylistAdd,
                                        contentDescription = null,
                                        tint = palette.textPrimary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                },
                                onClick = {
                                    menuExpanded = false
                                    onAddToQueue()
                                },
                                modifier = Modifier.testTag("library_add_queue_${item.id}")
                            )
                        }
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
                                modifier = Modifier.testTag("library_open_external_${item.id}")
                            )
                        }
                        DropdownMenuItem(
                            text = { Text("Share", color = palette.textPrimary) },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Outlined.Share,
                                    contentDescription = null,
                                    tint = palette.textPrimary,
                                    modifier = Modifier.size(18.dp)
                                )
                            },
                            onClick = {
                                menuExpanded = false
                                onShare()
                            },
                            modifier = Modifier.testTag("library_share_${item.id}")
                        )
                        DropdownMenuItem(
                            text = { Text("Hide from Library", color = palette.textPrimary) },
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
                                onHide()
                            },
                            modifier = Modifier.testTag("library_hide_${item.id}")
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
                                onRequestDelete()
                            },
                            modifier = Modifier.testTag("library_delete_${item.id}")
                        )
                    }
                }
            } else {
                ShreySecondaryButton(
                    text = "Remove",
                    onClick = onRemoveRecord,
                    contentColor = palette.textSecondary,
                    height = 38.dp,
                    horizontalPadding = 12.dp,
                    modifier = Modifier.testTag("library_remove_missing_${item.id}")
                )
            }
        }
    }
}
