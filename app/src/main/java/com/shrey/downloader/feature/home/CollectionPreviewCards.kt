package com.shrey.downloader.feature.home

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.automirrored.outlined.PlaylistPlay
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.HighQuality
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.PeopleOutline
import androidx.compose.material.icons.outlined.PlayCircleOutline
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.Subscriptions
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Precision
import com.shrey.downloader.core.design.MediaAmbientBackdrop
import com.shrey.downloader.core.design.MediaDetailSheetBackdrop
import com.shrey.downloader.core.design.ShreyActionButton
import com.shrey.downloader.core.design.ShreyCardTone
import com.shrey.downloader.core.design.ShreyElevation
import com.shrey.downloader.core.design.ShreyExpandableContent
import com.shrey.downloader.core.design.ShreyFloatingHeroIconButton
import com.shrey.downloader.core.design.ShreyIconButton
import com.shrey.downloader.core.design.ShreyRadii
import com.shrey.downloader.core.design.ShreySecondaryButton
import com.shrey.downloader.core.design.ShreySelectableChip
import com.shrey.downloader.core.design.ShreySurfaceCard
import com.shrey.downloader.core.design.ShreyThemeTokens
import com.shrey.downloader.core.design.rememberShreyHaptics
import com.shrey.downloader.core.design.rememberSizedImageRequest
import com.shrey.downloader.core.utilities.Formatters
import com.shrey.downloader.domain.model.AudioOutputFormat
import com.shrey.downloader.domain.model.BulkQualityPreset
import com.shrey.downloader.domain.model.ChannelContentTab
import com.shrey.downloader.domain.model.ChannelScopePreset
import com.shrey.downloader.domain.model.CollectionEntry
import com.shrey.downloader.navigation.LocalShreyBottomBarPadding
import com.shrey.downloader.navigation.rememberShreyBottomScrollClearance

private val CollectionCardShape = RoundedCornerShape(18.dp)
private val CollectionSheetShape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
private val CollectionPillShape = RoundedCornerShape(ShreyRadii.pill)
private val CollectionBadgeShape = RoundedCornerShape(6.dp)

@Composable
fun AmbiguousUrlChoiceCard(
    state: HomeUiState.AmbiguousUrl,
    onChooseSingleVideo: () -> Unit,
    onChoosePlaylist: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = ShreyThemeTokens.palette
    ShreySurfaceCard(
        tone = ShreyCardTone.Elevated,
        elevation = ShreyElevation.raised,
        contentPadding = PaddingValues(20.dp),
        modifier = modifier
            .fillMaxWidth()
            .testTag("ambiguous_url_card")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.PlaylistPlay,
                contentDescription = null,
                tint = palette.textPrimary,
                modifier = Modifier.size(22.dp)
            )
            Text(
                text = "Video inside a playlist",
                style = MaterialTheme.typography.titleMedium,
                color = palette.textPrimary
            )
        }

        Spacer(Modifier.height(8.dp))
        Text(
            text = "This link points to both a single video and a playlist. Choose what you'd like to inspect.",
            style = MaterialTheme.typography.bodyMedium,
            color = palette.textSecondary
        )

        Spacer(Modifier.height(18.dp))
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            ShreyActionButton(
                text = "Inspect This Video",
                leadingIcon = Icons.Outlined.PlayCircleOutline,
                useAccentFill = false,
                onClick = onChooseSingleVideo,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("ambiguous_choose_video_button")
            )
            ShreySecondaryButton(
                text = "Inspect Entire Playlist",
                leadingIcon = Icons.AutoMirrored.Outlined.PlaylistPlay,
                onClick = onChoosePlaylist,
                height = 50.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("ambiguous_choose_playlist_button")
            )
        }
    }
}

/**
 * Full-screen immersive Playlist Detail experience backed by a lazy 2-column grid.
 *
 * Rendering & performance architecture:
 * - Single strictly-clipped thumbnail-derived ambient wash inside the overlapping sheet — zero
 *   horizontal color stripes or dual-layer seams during scroll.
 * - LazyVerticalGrid with stable keys & contentTypes so only visible video cards compose/decode.
 * - Pre-sized RGB_565 thumbnail requests avoid decoding full-HD bitmaps for small grid tiles.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlaylistPreviewCard(
    state: HomeUiState.PlaylistReady,
    onToggleEntry: (String) -> Unit,
    onSelectAll: () -> Unit,
    onDeselectAll: () -> Unit,
    onLoadMore: () -> Unit,
    onQualitySelected: (BulkQualityPreset) -> Unit,
    onAudioFormatSelected: (AudioOutputFormat) -> Unit,
    onWifiOnlyChanged: (Boolean) -> Unit,
    onStartPlaylistDownload: () -> Unit,
    onOpenDownloads: () -> Unit,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    contentBottomPadding: PaddingValues? = null
) {
    val palette = ShreyThemeTokens.palette
    val haptics = rememberShreyHaptics()
    val context = LocalContext.current
    val density = LocalDensity.current
    val statusBarTop = with(density) { WindowInsets.statusBars.getTop(this).toDp() }
    val effectiveBottomPadding = contentBottomPadding ?: LocalShreyBottomBarPadding.current
    val bottomScrollClearance = rememberShreyBottomScrollClearance(effectiveBottomPadding)
    val gridState = rememberLazyGridState()

    val preview = state.preview
    val selectedCount = remember(preview.entries, state.selectedMediaIds) {
        state.selectedDownloadableEntries.size
    }
    val totalDownloadable = preview.downloadableCount
    val isFullSelection = totalDownloadable > 0 && selectedCount == totalDownloadable

    var visibleLimit by remember(preview.canonicalId) { mutableIntStateOf(24) }
    var showOptionsDrawer by remember(preview.canonicalId) { mutableStateOf(false) }
    var descriptionExpanded by remember(preview.canonicalId) { mutableStateOf(false) }
    var overflowExpanded by remember { mutableStateOf(false) }

    val openSource = remember(preview.sourceUrl, context) {
        {
            runCatching {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(preview.sourceUrl)))
            }.onFailure {
                Toast.makeText(context, "Unable to open link", Toast.LENGTH_SHORT).show()
            }
            Unit
        }
    }
    val shareSource = remember(preview.sourceUrl, preview.title, context) {
        {
            runCatching {
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, preview.title)
                    putExtra(Intent.EXTRA_TEXT, preview.sourceUrl)
                }
                context.startActivity(Intent.createChooser(intent, "Share playlist"))
            }.onFailure {
                Toast.makeText(context, "Unable to share link", Toast.LENGTH_SHORT).show()
            }
            Unit
        }
    }

    val heroUrl = remember(preview.thumbnailUrl, preview.entries) {
        preview.thumbnailUrl
            ?: preview.entries.firstOrNull { !it.thumbnailUrl.isNullOrBlank() }?.thumbnailUrl
    }
    val heroHeight = statusBarTop + 264.dp
    val heroImageRequest = remember(context, heroUrl) {
        heroUrl?.takeIf { it.isNotBlank() }?.let { url ->
            ImageRequest.Builder(context)
                .data(url)
                .size(1080, 720)
                .precision(Precision.INEXACT)
                .allowRgb565(true)
                .crossfade(180)
                .build()
        }
    }
    val heroTopScrim = remember {
        Brush.verticalGradient(listOf(Color(0x9E000000), Color(0x33000000), Color.Transparent))
    }
    val heroBottomDissolve = remember(palette.isDark, palette.backgroundPrimary) {
        Brush.verticalGradient(
            colorStops = arrayOf(
                0.00f to Color.Transparent,
                0.42f to palette.backgroundPrimary.copy(alpha = if (palette.isDark) 0.24f else 0.18f),
                0.76f to palette.backgroundPrimary.copy(alpha = if (palette.isDark) 0.68f else 0.56f),
                1.00f to palette.backgroundPrimary
            )
        )
    }

    val displayed = remember(preview.entries, visibleLimit) {
        preview.entries.take(visibleLimit)
    }
    val cleanDescription = remember(preview.description) {
        preview.description
            ?.lineSequence()
            ?.map { it.trim() }
            ?.filter { it.isNotBlank() }
            ?.joinToString(" ")
            ?.takeIf { it.isNotBlank() }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(palette.backgroundPrimary)
            .testTag("playlist_preview_section"),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            state = gridState,
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 680.dp),
            contentPadding = PaddingValues(bottom = bottomScrollClearance),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 1. Unified Hero Cover + Overlapping Ambient Info Sheet
            item(
                key = "playlist_hero_sheet",
                contentType = "hero_sheet",
                span = { GridItemSpan(maxLineSpan) }
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(heroHeight)
                            .clipToBounds()
                            .background(palette.surfaceRecessed)
                    ) {
                        CollectionHeroFallback(Icons.AutoMirrored.Outlined.PlaylistPlay)
                        if (heroImageRequest != null) {
                            AsyncImage(
                                model = heroImageRequest,
                                contentDescription = "Playlist cover for ${preview.title}",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        }

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(statusBarTop + 74.dp)
                                .align(Alignment.TopCenter)
                                .background(heroTopScrim)
                        )

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(116.dp)
                                .align(Alignment.BottomCenter)
                                .background(heroBottomDissolve)
                        )

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 16.dp, end = 16.dp, top = statusBarTop + 10.dp)
                                .align(Alignment.TopCenter),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (onBack != null) {
                                ShreyFloatingHeroIconButton(
                                    icon = Icons.AutoMirrored.Outlined.ArrowBack,
                                    contentDescription = "Back to Home",
                                    onClick = onBack,
                                    modifier = Modifier.testTag("detail_back_button")
                                )
                            } else {
                                Spacer(Modifier.size(42.dp))
                            }

                            Box {
                                ShreyFloatingHeroIconButton(
                                    icon = Icons.Outlined.MoreVert,
                                    contentDescription = "More options",
                                    onClick = { overflowExpanded = true }
                                )
                                DropdownMenu(
                                    expanded = overflowExpanded,
                                    onDismissRequest = { overflowExpanded = false },
                                    containerColor = palette.surfaceElevated
                                ) {
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = "Share playlist",
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = palette.textPrimary
                                            )
                                        },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = Icons.Outlined.Share,
                                                contentDescription = null,
                                                tint = palette.textPrimary
                                            )
                                        },
                                        onClick = {
                                            overflowExpanded = false
                                            shareSource()
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = "Open in browser",
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = palette.textPrimary
                                            )
                                        },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                                                contentDescription = null,
                                                tint = palette.textPrimary
                                            )
                                        },
                                        onClick = {
                                            overflowExpanded = false
                                            openSource()
                                        }
                                    )
                                }
                            }
                        }
                    }

                    // Overlapping Borderless Detail Sheet with Single Strictly-Clipped Ambient Wash
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .offset(y = (-24).dp)
                            .then(
                                if (!palette.isDark) {
                                    Modifier.shadow(
                                        elevation = ShreyElevation.raised,
                                        shape = CollectionSheetShape,
                                        ambientColor = palette.cardShadow,
                                        spotColor = palette.cardShadow
                                    )
                                } else {
                                    Modifier
                                }
                            )
                            .clip(CollectionSheetShape)
                            .background(palette.backgroundPrimary)
                    ) {
                        MediaDetailSheetBackdrop(
                            thumbnailUrl = heroUrl,
                            height = 248.dp
                        )

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.CenterHorizontally)
                                    .width(36.dp)
                                    .height(4.dp)
                                    .clip(CircleShape)
                                    .background(palette.textTertiary.copy(alpha = 0.36f))
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.Top
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = preview.title,
                                        style = MaterialTheme.typography.headlineSmall.copy(
                                            fontWeight = FontWeight.SemiBold
                                        ),
                                        color = palette.textPrimary,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.testTag("playlist_preview_title")
                                    )
                                    if (!preview.creator.isNullOrBlank()) {
                                        Text(
                                            text = preview.creator,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = palette.textSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                Spacer(Modifier.width(12.dp))
                                Box(
                                    modifier = Modifier
                                        .clip(CollectionPillShape)
                                        .background(palette.surfaceTinted.copy(alpha = 0.85f))
                                        .border(0.75.dp, palette.outlineSubtle, CollectionPillShape)
                                        .padding(horizontal = 12.dp, vertical = 6.dp)
                                ) {
                                    Text(
                                        text = "Playlist",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = palette.textPrimary
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                val totalText = preview.declaredTotalCount?.takeIf { it > 0 }?.toString()
                                    ?: "${preview.entries.size}${if (preview.hasMoreEntries) "+" else ""}"
                                DetailMetricColumn(
                                    icon = Icons.Outlined.VideoLibrary,
                                    value = totalText,
                                    label = "Videos",
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("playlist_count_label")
                                )
                                DetailMetricColumn(
                                    icon = Icons.Outlined.CheckCircle,
                                    value = "$selectedCount",
                                    label = "Selected",
                                    modifier = Modifier.weight(1f)
                                )
                                DetailMetricColumn(
                                    icon = Icons.Outlined.HighQuality,
                                    value = state.qualityPreset.label.removeSuffix(" available"),
                                    label = "Quality",
                                    modifier = Modifier.weight(1f)
                                )
                            }

                            if (cleanDescription != null) {
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        text = cleanDescription,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = palette.textSecondary,
                                        maxLines = if (descriptionExpanded) 10 else 3,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (cleanDescription.length > 130) {
                                        Text(
                                            text = if (descriptionExpanded) "Show less" else "Show more",
                                            style = MaterialTheme.typography.labelMedium.copy(
                                                fontWeight = FontWeight.SemiBold
                                            ),
                                            color = palette.textPrimary,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(8.dp))
                                                .clickable { descriptionExpanded = !descriptionExpanded }
                                                .padding(vertical = 2.dp)
                                        )
                                    }
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                val ctaLabel = when {
                                    selectedCount <= 0 -> "Select Videos"
                                    isFullSelection -> "Download Playlist"
                                    else -> "Download Selected ($selectedCount)"
                                }
                                ShreyActionButton(
                                    text = ctaLabel,
                                    leadingIcon = Icons.Outlined.Download,
                                    enabled = selectedCount > 0,
                                    useAccentFill = false,
                                    onClick = onStartPlaylistDownload,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("start_playlist_download_button")
                                )

                                ShreyIconButton(
                                    icon = Icons.Outlined.Tune,
                                    contentDescription = "Quality & download options",
                                    onClick = { showOptionsDrawer = !showOptionsDrawer },
                                    containerColor = if (showOptionsDrawer) palette.accent else palette.surfaceTinted,
                                    contentColor = if (showOptionsDrawer) palette.accentOnSolid else palette.textPrimary,
                                    size = 52.dp,
                                    modifier = Modifier.testTag("playlist_options_toggle")
                                )

                                ShreyIconButton(
                                    icon = Icons.Outlined.Share,
                                    contentDescription = "Share playlist",
                                    onClick = shareSource,
                                    containerColor = palette.surfaceTinted,
                                    contentColor = palette.textPrimary,
                                    size = 52.dp
                                )
                            }

                            ShreyExpandableContent(visible = showOptionsDrawer) {
                                BulkQualityAndSafeguardsCard(
                                    qualityPreset = state.qualityPreset,
                                    audioOutputFormat = state.audioOutputFormat,
                                    wifiOnly = state.wifiOnly,
                                    availableStorageBytes = state.availableStorageBytes,
                                    onQualitySelected = onQualitySelected,
                                    onAudioFormatSelected = onAudioFormatSelected,
                                    onWifiOnlyChanged = onWifiOnlyChanged
                                )
                            }

                            if (preview.warnings.isNotEmpty()) {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    preview.warnings.forEach { warning ->
                                        WarningStrip(text = warning)
                                    }
                                }
                            }

                            state.actionError?.let { msg ->
                                WarningStrip(text = msg)
                            }

                            if (state.lastQueuedBatchId != null) {
                                BatchQueuedBanner(
                                    text = "Playlist added to Downloads",
                                    onOpenDownloads = onOpenDownloads
                                )
                            }

                            HorizontalDivider(color = palette.divider)

                            // Section Header for More Videos Grid
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column {
                                    Text(
                                        text = "More videos",
                                        style = MaterialTheme.typography.titleLarge,
                                        color = palette.textPrimary
                                    )
                                    Text(
                                        text = buildString {
                                            append("Tap videos to choose what to save")
                                            if (preview.unavailableCount > 0) {
                                                append(" · ${preview.unavailableCount} unavailable")
                                            }
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = palette.textTertiary
                                    )
                                }

                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    CompactSelectionToggle(
                                        label = "All",
                                        selected = isFullSelection,
                                        onClick = {
                                            haptics.tap()
                                            onSelectAll()
                                        },
                                        testTag = "playlist_select_all_button"
                                    )
                                    CompactSelectionToggle(
                                        label = "None",
                                        selected = selectedCount == 0,
                                        onClick = {
                                            haptics.tap()
                                            onDeselectAll()
                                        },
                                        testTag = "playlist_deselect_all_button"
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 2. Lazy Recycled 2-Column Video Cards
            itemsIndexed(
                items = displayed,
                key = { _, entry -> "playlist_${entry.mediaId}" },
                contentType = { _, _ -> "video_card" }
            ) { index, entry ->
                val isLeftCol = index % 2 == 0
                VisualCollectionVideoCard(
                    entry = entry,
                    selected = entry.mediaId in state.selectedMediaIds,
                    onToggle = {
                        haptics.tap()
                        onToggleEntry(entry.mediaId)
                    },
                    testTag = "playlist_entry_${entry.mediaId}",
                    modifier = Modifier.padding(
                        start = if (isLeftCol) 20.dp else 6.dp,
                        end = if (isLeftCol) 6.dp else 20.dp
                    )
                )
            }

            // 3. Pagination Footer Controls
            if (preview.entries.size > visibleLimit || preview.hasMoreEntries) {
                item(
                    key = "playlist_pagination_footer",
                    contentType = "footer",
                    span = { GridItemSpan(maxLineSpan) }
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (preview.entries.size > visibleLimit) {
                            ShreySecondaryButton(
                                text = "Show more (${preview.entries.size - visibleLimit} remaining)",
                                onClick = { visibleLimit += 24 },
                                height = 46.dp,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("playlist_expand_loaded_button")
                            )
                        }
                        if (preview.hasMoreEntries) {
                            ShreySecondaryButton(
                                text = if (state.isLoadingMore) "Loading next 50 videos…" else "Load Next 50 Videos",
                                onClick = onLoadMore,
                                enabled = !state.isLoadingMore,
                                height = 46.dp,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("playlist_load_more_button")
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Full-screen immersive Channel Profile & Media Collection experience backed by a lazy 2-column grid.
 *
 * Rendering & performance architecture:
 * - Single strictly-clipped ambient backdrop behind the channel banner & upper identity that
 *   dissolves completely to canvas background above the Download All Videos / category controls,
 *   eliminating horizontal colored bands during rest and scroll.
 * - LazyVerticalGrid recycles video cards with stable keys & pre-sized RGB_565 thumbnails.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChannelPreviewCard(
    state: HomeUiState.ChannelReady,
    onToggleTab: (ChannelContentTab) -> Unit,
    onScopeSelected: (ChannelScopePreset) -> Unit,
    onCustomLimitChanged: (Int) -> Unit,
    onLoadMore: () -> Unit,
    onQualitySelected: (BulkQualityPreset) -> Unit,
    onAudioFormatSelected: (AudioOutputFormat) -> Unit,
    onWifiOnlyChanged: (Boolean) -> Unit,
    onRequestConfirm: () -> Unit,
    onDismissConfirm: () -> Unit,
    onConfirmStart: () -> Unit,
    onOpenDownloads: () -> Unit,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    onToggleChannelEntry: (String) -> Unit = {},
    onSelectAllChannel: () -> Unit = {},
    onDeselectAllChannel: () -> Unit = {},
    onStartSelectedChannel: () -> Unit = {},
    onRequestDownloadAll: () -> Unit = onRequestConfirm,
    contentBottomPadding: PaddingValues? = null
) {
    val palette = ShreyThemeTokens.palette
    val haptics = rememberShreyHaptics()
    val context = LocalContext.current
    val density = LocalDensity.current
    val statusBarTop = with(density) { WindowInsets.statusBars.getTop(this).toDp() }
    val effectiveBottomPadding = contentBottomPadding ?: LocalShreyBottomBarPadding.current
    val bottomScrollClearance = rememberShreyBottomScrollClearance(effectiveBottomPadding)
    val gridState = rememberLazyGridState()

    val preview = state.preview
    val scopedCount = remember(preview.entries, state.scopePreset, state.customLimit) {
        state.scopedEntries.size
    }
    val selectedCount = remember(preview.entries, state.selectedMediaIds) {
        state.selectedDownloadableEntries.size
    }
    val totalDownloadable = preview.downloadableCount

    var visibleLimit by remember(preview.canonicalId, state.selectedTabs) { mutableIntStateOf(24) }
    var showOptionsDrawer by remember(preview.canonicalId) { mutableStateOf(false) }
    var descriptionExpanded by remember(preview.canonicalId) { mutableStateOf(false) }
    var overflowExpanded by remember { mutableStateOf(false) }

    val openSource = remember(preview.sourceUrl, context) {
        {
            runCatching {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(preview.sourceUrl)))
            }.onFailure {
                Toast.makeText(context, "Unable to open channel", Toast.LENGTH_SHORT).show()
            }
            Unit
        }
    }
    val shareSource = remember(preview.sourceUrl, preview.title, context) {
        {
            runCatching {
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, preview.title)
                    putExtra(Intent.EXTRA_TEXT, preview.sourceUrl)
                }
                context.startActivity(Intent.createChooser(intent, "Share channel"))
            }.onFailure {
                Toast.makeText(context, "Unable to share link", Toast.LENGTH_SHORT).show()
            }
            Unit
        }
    }

    val bannerUrl = remember(preview.bannerUrl, preview.entries, preview.thumbnailUrl) {
        preview.bannerUrl
            ?: preview.entries.firstOrNull { !it.thumbnailUrl.isNullOrBlank() }?.thumbnailUrl
            ?: preview.thumbnailUrl
    }
    val channelHeroHeight = statusBarTop + 212.dp
    val bannerRequest = remember(context, bannerUrl) {
        bannerUrl?.takeIf { it.isNotBlank() }?.let { url ->
            ImageRequest.Builder(context)
                .data(url)
                .size(1080, 540)
                .precision(Precision.INEXACT)
                .allowRgb565(true)
                .crossfade(180)
                .build()
        }
    }
    val avatarRequest = rememberSizedImageRequest(
        url = preview.thumbnailUrl,
        widthDp = 76.dp,
        heightDp = 76.dp,
        crossfadeMs = 150
    )
    val heroTopScrim = remember {
        Brush.verticalGradient(listOf(Color(0x9E000000), Color(0x33000000), Color.Transparent))
    }
    val heroBottomDissolve = remember(palette.isDark, palette.backgroundPrimary) {
        Brush.verticalGradient(
            colorStops = arrayOf(
                0.00f to Color.Transparent,
                0.38f to palette.backgroundPrimary.copy(alpha = if (palette.isDark) 0.28f else 0.22f),
                0.76f to palette.backgroundPrimary.copy(alpha = if (palette.isDark) 0.78f else 0.70f),
                1.00f to palette.backgroundPrimary
            )
        )
    }

    val cleanDescription = remember(preview.description) {
        preview.description
            ?.lineSequence()
            ?.map { it.trim() }
            ?.filter { it.isNotBlank() }
            ?.joinToString(" ")
            ?.takeIf { it.isNotBlank() }
    }
    val displayed = remember(preview.entries, visibleLimit) {
        preview.entries.take(visibleLimit)
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(palette.backgroundPrimary)
            .testTag("channel_preview_section"),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            state = gridState,
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 680.dp),
            contentPadding = PaddingValues(bottom = bottomScrollClearance),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 1. Unified Channel Banner + Ambient Header + Identity + CTAs + Category Tabs
            item(
                key = "channel_hero_profile",
                contentType = "channel_header",
                span = { GridItemSpan(maxLineSpan) }
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clipToBounds()
                ) {
                    // Single strictly-bounded ambient wash behind banner + identity, fading cleanly
                    // into palette.backgroundPrimary above the Download All Videos CTA & categories.
                    MediaAmbientBackdrop(
                        thumbnailUrl = bannerUrl,
                        height = channelHeroHeight + 132.dp,
                        topTintStrength = 0.85f
                    )

                    Column(modifier = Modifier.fillMaxWidth()) {
                        // Full-Bleed Channel Banner
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(channelHeroHeight)
                                .clipToBounds()
                                .background(palette.surfaceRecessed)
                        ) {
                            CollectionHeroFallback(Icons.Outlined.Subscriptions)
                            if (bannerRequest != null) {
                                AsyncImage(
                                    model = bannerRequest,
                                    contentDescription = "Banner for ${preview.title}",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }

                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(statusBarTop + 72.dp)
                                    .align(Alignment.TopCenter)
                                    .background(heroTopScrim)
                            )

                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(128.dp)
                                    .align(Alignment.BottomCenter)
                                    .background(heroBottomDissolve)
                            )

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 16.dp, end = 16.dp, top = statusBarTop + 10.dp)
                                    .align(Alignment.TopCenter),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (onBack != null) {
                                    ShreyFloatingHeroIconButton(
                                        icon = Icons.AutoMirrored.Outlined.ArrowBack,
                                        contentDescription = "Back to Home",
                                        onClick = onBack,
                                        modifier = Modifier.testTag("detail_back_button")
                                    )
                                } else {
                                    Spacer(Modifier.size(42.dp))
                                }

                                Box {
                                    ShreyFloatingHeroIconButton(
                                        icon = Icons.Outlined.MoreVert,
                                        contentDescription = "Channel options",
                                        onClick = { overflowExpanded = true }
                                    )
                                    DropdownMenu(
                                        expanded = overflowExpanded,
                                        onDismissRequest = { overflowExpanded = false },
                                        containerColor = palette.surfaceElevated
                                    ) {
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    text = "Share channel",
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    color = palette.textPrimary
                                                )
                                            },
                                            leadingIcon = {
                                                Icon(
                                                    imageVector = Icons.Outlined.Share,
                                                    contentDescription = null,
                                                    tint = palette.textPrimary
                                                )
                                            },
                                            onClick = {
                                                overflowExpanded = false
                                                shareSource()
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    text = "Open in browser",
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    color = palette.textPrimary
                                                )
                                            },
                                            leadingIcon = {
                                                Icon(
                                                    imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                                                    contentDescription = null,
                                                    tint = palette.textPrimary
                                                )
                                            },
                                            onClick = {
                                                overflowExpanded = false
                                                openSource()
                                            }
                                        )
                                    }
                                }
                            }
                        }

                        // Profile Identity + Controls
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .offset(y = (-34).dp)
                                .padding(horizontal = 20.dp),
                            verticalArrangement = Arrangement.spacedBy(15.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.Bottom
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(76.dp)
                                        .clip(CircleShape)
                                        .background(palette.surfaceElevated)
                                        .border(3.dp, palette.backgroundPrimary, CircleShape)
                                        .border(1.dp, palette.outlineSubtle, CircleShape),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = preview.title.firstOrNull()?.uppercaseChar()?.toString() ?: "C",
                                        style = MaterialTheme.typography.headlineSmall,
                                        color = palette.textPrimary
                                    )
                                    if (avatarRequest != null) {
                                        AsyncImage(
                                            model = avatarRequest,
                                            contentDescription = "Channel avatar for ${preview.title}",
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    }
                                }

                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.padding(bottom = 4.dp)
                                ) {
                                    ShreyIconButton(
                                        icon = Icons.Outlined.Tune,
                                        contentDescription = "Quality & scope options",
                                        onClick = { showOptionsDrawer = !showOptionsDrawer },
                                        containerColor = if (showOptionsDrawer) palette.accent else palette.surfaceTinted,
                                        contentColor = if (showOptionsDrawer) palette.accentOnSolid else palette.textPrimary,
                                        size = 42.dp,
                                        modifier = Modifier.testTag("channel_options_toggle")
                                    )
                                    ShreyIconButton(
                                        icon = Icons.Outlined.Share,
                                        contentDescription = "Share channel",
                                        onClick = shareSource,
                                        containerColor = palette.surfaceTinted,
                                        contentColor = palette.textPrimary,
                                        size = 42.dp
                                    )
                                }
                            }

                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = preview.title,
                                    style = MaterialTheme.typography.headlineMedium.copy(
                                        fontWeight = FontWeight.SemiBold
                                    ),
                                    color = palette.textPrimary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.testTag("channel_preview_title")
                                )

                                val handleSubtitle = preview.channelHandle?.takeIf {
                                    !it.equals(preview.title, ignoreCase = true)
                                } ?: preview.creator?.takeIf {
                                    !it.equals(preview.title, ignoreCase = true)
                                }
                                if (!handleSubtitle.isNullOrBlank()) {
                                    Text(
                                        text = handleSubtitle,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = palette.textSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                if (cleanDescription != null) {
                                    Text(
                                        text = cleanDescription,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = palette.textSecondary,
                                        maxLines = if (descriptionExpanded) 8 else 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (cleanDescription.length > 100) {
                                        Text(
                                            text = if (descriptionExpanded) "Show less" else "Show more",
                                            style = MaterialTheme.typography.labelMedium.copy(
                                                fontWeight = FontWeight.SemiBold
                                            ),
                                            color = palette.textPrimary,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(8.dp))
                                                .clickable { descriptionExpanded = !descriptionExpanded }
                                                .padding(vertical = 2.dp)
                                        )
                                    }
                                }
                            }

                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                preview.followerCount?.takeIf { it > 0L }?.let { count ->
                                    ChannelStatPill(
                                        icon = Icons.Outlined.PeopleOutline,
                                        label = "${formatCompactCount(count)} subscribers"
                                    )
                                }
                                val videosLabel = when {
                                    preview.declaredTotalCount != null && preview.declaredTotalCount > 0 ->
                                        "${preview.declaredTotalCount} videos"
                                    else ->
                                        "${preview.downloadableCount}${if (preview.hasMoreEntries) "+" else ""} videos"
                                }
                                ChannelStatPill(
                                    icon = Icons.Outlined.VideoLibrary,
                                    label = videosLabel
                                )
                                ChannelStatPill(
                                    icon = Icons.Outlined.HighQuality,
                                    label = state.qualityPreset.label.removeSuffix(" available"),
                                    onClick = { showOptionsDrawer = !showOptionsDrawer }
                                )
                            }

                            if (selectedCount > 0) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    ShreySecondaryButton(
                                        text = "Download All",
                                        onClick = onRequestDownloadAll,
                                        enabled = !state.isReloadingTabs,
                                        height = 54.dp,
                                        containerColor = palette.surfaceElevated,
                                        contentColor = palette.textPrimary,
                                        modifier = Modifier
                                            .weight(0.9f)
                                            .testTag("channel_review_download_button")
                                    )
                                    ShreyActionButton(
                                        text = "Save $selectedCount Selected",
                                        leadingIcon = Icons.Outlined.Download,
                                        enabled = !state.isReloadingTabs,
                                        useAccentFill = false,
                                        onClick = onStartSelectedChannel,
                                        modifier = Modifier
                                            .weight(1.1f)
                                            .testTag("channel_download_selected_button")
                                    )
                                }
                            } else {
                                val primaryCtaText = when {
                                    state.scopePreset == ChannelScopePreset.ALL -> "Download All Videos"
                                    state.usesAutoDiscovery && state.effectiveLimit != null ->
                                        "Download Up to ${state.effectiveLimit} Videos"
                                    scopedCount > 0 -> "Download All Videos"
                                    else -> "No Downloadable Videos"
                                }
                                ShreyActionButton(
                                    text = primaryCtaText,
                                    leadingIcon = Icons.Outlined.Download,
                                    enabled = (scopedCount > 0 || state.usesAutoDiscovery) && !state.isReloadingTabs,
                                    useAccentFill = false,
                                    onClick = {
                                        if (state.scopePreset == ChannelScopePreset.ALL) {
                                            onRequestConfirm()
                                        } else {
                                            onRequestDownloadAll()
                                        }
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("channel_review_download_button")
                                )
                            }

                            ShreyExpandableContent(visible = showOptionsDrawer) {
                                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                    ShreySurfaceCard(
                                        tone = ShreyCardTone.Elevated,
                                        contentPadding = PaddingValues(16.dp)
                                    ) {
                                        Text(
                                            text = "Bulk Download Scope",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = palette.textSecondary
                                        )
                                        Spacer(Modifier.height(8.dp))
                                        FlowRow(
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            ChannelScopePreset.entries.forEach { scope ->
                                                ShreySelectableChip(
                                                    label = if (scope == ChannelScopePreset.CUSTOM) {
                                                        "Custom (${state.customLimit})"
                                                    } else {
                                                        scope.label
                                                    },
                                                    selected = state.scopePreset == scope,
                                                    onClick = { onScopeSelected(scope) },
                                                    testTag = "channel_scope_${scope.name.lowercase()}"
                                                )
                                            }
                                        }

                                        if (state.scopePreset == ChannelScopePreset.CUSTOM) {
                                            Spacer(Modifier.height(10.dp))
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Text(
                                                    text = "Limit:",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = palette.textSecondary
                                                )
                                                listOf(5, 25, 75, 150).forEach { count ->
                                                    ShreySelectableChip(
                                                        label = "$count",
                                                        selected = state.customLimit == count,
                                                        onClick = { onCustomLimitChanged(count) },
                                                        testTag = "channel_custom_$count"
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    BulkQualityAndSafeguardsCard(
                                        qualityPreset = state.qualityPreset,
                                        audioOutputFormat = state.audioOutputFormat,
                                        wifiOnly = state.wifiOnly,
                                        availableStorageBytes = state.availableStorageBytes,
                                        onQualitySelected = onQualitySelected,
                                        onAudioFormatSelected = onAudioFormatSelected,
                                        onWifiOnlyChanged = onWifiOnlyChanged
                                    )
                                }
                            }

                            // Category Tabs (Videos / Shorts / Completed Streams)
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    ChannelContentTab.entries.forEach { tab ->
                                        val isSelected = tab in state.selectedTabs
                                        ShreySelectableChip(
                                            label = tab.label,
                                            selected = isSelected,
                                            onClick = { onToggleTab(tab) },
                                            testTag = "channel_tab_${tab.name.lowercase()}"
                                        )
                                    }
                                }
                                if (state.isReloadingTabs) {
                                    Text(
                                        text = "Loading selected categories…",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = palette.textSecondary
                                    )
                                }
                            }

                            if (preview.unavailableTabNotes.isNotEmpty()) {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    preview.unavailableTabNotes.values.forEach { note ->
                                        WarningStrip(text = note)
                                    }
                                }
                            }

                            state.actionError?.let { msg ->
                                WarningStrip(text = msg)
                            }

                            if (state.lastQueuedBatchId != null) {
                                BatchQueuedBanner(
                                    text = "Channel downloads queued",
                                    onOpenDownloads = onOpenDownloads
                                )
                            }

                            HorizontalDivider(color = palette.divider)

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column {
                                    Text(
                                        text = if (selectedCount > 0) "Videos · $selectedCount selected" else "Videos",
                                        style = MaterialTheme.typography.titleLarge,
                                        color = palette.textPrimary
                                    )
                                    Text(
                                        text = "Tap any video to select for download",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = palette.textTertiary
                                    )
                                }

                                if (totalDownloadable > 0) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        CompactSelectionToggle(
                                            label = "All",
                                            selected = selectedCount == totalDownloadable && totalDownloadable > 0,
                                            onClick = {
                                                haptics.tap()
                                                onSelectAllChannel()
                                            },
                                            testTag = "channel_select_all_button"
                                        )
                                        if (selectedCount > 0) {
                                            CompactSelectionToggle(
                                                label = "Clear",
                                                selected = false,
                                                onClick = {
                                                    haptics.tap()
                                                    onDeselectAllChannel()
                                                },
                                                testTag = "channel_deselect_all_button"
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 2. Lazy Recycled 2-Column Channel Video Cards
            if (displayed.isEmpty()) {
                item(
                    key = "channel_empty_videos",
                    contentType = "empty_card",
                    span = { GridItemSpan(maxLineSpan) }
                ) {
                    Box(modifier = Modifier.padding(horizontal = 20.dp)) {
                        ShreySurfaceCard(
                            tone = ShreyCardTone.Tonal,
                            contentPadding = PaddingValues(20.dp)
                        ) {
                            Text(
                                text = "No videos found in the selected categories.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = palette.textSecondary
                            )
                        }
                    }
                }
            } else {
                itemsIndexed(
                    items = displayed,
                    key = { _, entry -> "channel_${entry.mediaId}" },
                    contentType = { _, _ -> "video_card" }
                ) { index, entry ->
                    val isLeftCol = index % 2 == 0
                    VisualCollectionVideoCard(
                        entry = entry,
                        selected = entry.mediaId in state.selectedMediaIds,
                        onToggle = {
                            haptics.tap()
                            onToggleChannelEntry(entry.mediaId)
                        },
                        testTag = "channel_entry_${entry.mediaId}",
                        modifier = Modifier.padding(
                            start = if (isLeftCol) 20.dp else 6.dp,
                            end = if (isLeftCol) 6.dp else 20.dp
                        )
                    )
                }
            }

            // 3. Pagination Footer Controls
            if (preview.entries.size > visibleLimit || preview.hasMoreEntries) {
                item(
                    key = "channel_pagination_footer",
                    contentType = "footer",
                    span = { GridItemSpan(maxLineSpan) }
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (preview.entries.size > visibleLimit) {
                            ShreySecondaryButton(
                                text = "Show more (${preview.entries.size - visibleLimit} remaining)",
                                onClick = { visibleLimit += 24 },
                                height = 46.dp,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("channel_expand_loaded_button")
                            )
                        }
                        if (preview.hasMoreEntries) {
                            ShreySecondaryButton(
                                text = if (state.isLoadingMore) "Discovering more videos…" else "Load More Channel Videos",
                                onClick = onLoadMore,
                                enabled = !state.isLoadingMore,
                                height = 46.dp,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("channel_load_more_button")
                            )
                        }
                    }
                }
            }
        }
    }

    if (state.showConfirmDialog) {
        val storageLabel = if (state.availableStorageBytes > 0L) {
            Formatters.formatBytes(state.availableStorageBytes)
        } else {
            "Unknown"
        }
        AlertDialog(
            onDismissRequest = onDismissConfirm,
            containerColor = palette.surfaceElevated,
            titleContentColor = palette.textPrimary,
            textContentColor = palette.textSecondary,
            title = { Text("Confirm Channel Download") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = when {
                            state.scopePreset == ChannelScopePreset.ALL ->
                                "Automatically discover and download all available videos from \"${preview.title}\" across the selected categories?"
                            state.usesAutoDiscovery && state.effectiveLimit != null ->
                                "Automatically discover and download up to ${state.effectiveLimit} videos from \"${preview.title}\"?"
                            else ->
                                "Queue $scopedCount video${if (scopedCount == 1) "" else "s"} from \"${preview.title}\"?"
                        },
                        color = palette.textPrimary
                    )
                    Text(
                        text = "• Categories: ${state.selectedTabs.joinToString { it.label }}\n" +
                            "• Quality: ${state.qualityPreset.label}" +
                            (if (state.qualityPreset.isAudioOnly) " (${state.audioOutputFormat.label})" else "") + "\n" +
                            "• Network: ${if (state.wifiOnly) "Wi-Fi only" else "Wi-Fi or Mobile Data"}\n" +
                            "• Free storage: $storageLabel\n" +
                            "• You can pause or stop discovery and downloads anytime in Downloads.",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textSecondary
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = onConfirmStart,
                    modifier = Modifier.testTag("channel_confirm_start_button")
                ) {
                    Text("Start Download", color = palette.textPrimary, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = onDismissConfirm,
                    modifier = Modifier.testTag("channel_confirm_cancel_button")
                ) {
                    Text("Cancel", color = palette.textSecondary)
                }
            }
        )
    }
}

private val CardBottomVignette = Brush.verticalGradient(
    listOf(Color.Transparent, Color(0xB80A0B0D))
)

@Composable
private fun VisualCollectionVideoCard(
    entry: CollectionEntry,
    selected: Boolean,
    onToggle: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier
) {
    val palette = ShreyThemeTokens.palette
    val enabled = entry.availability.isDownloadable
    val isSelected = selected && enabled

    val borderColor = if (isSelected) palette.accent else palette.outlineSubtle
    val cardBg = if (isSelected) palette.surfaceElevated else palette.surfacePrimary
    val thumbRequest = rememberSizedImageRequest(
        url = entry.thumbnailUrl,
        widthDp = 200.dp,
        heightDp = 125.dp,
        crossfadeMs = 120
    )

    Column(
        modifier = modifier
            .clip(CollectionCardShape)
            .background(cardBg)
            .border(
                width = if (isSelected) 1.5.dp else 0.75.dp,
                color = borderColor,
                shape = CollectionCardShape
            )
            .clickable(enabled = enabled, role = Role.Checkbox, onClick = onToggle)
            .semantics { this.selected = isSelected }
            .testTag(testTag)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 10f)
                .background(palette.surfaceTinted)
        ) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Outlined.Movie,
                    contentDescription = null,
                    tint = palette.textTertiary,
                    modifier = Modifier.size(24.dp)
                )
            }
            if (thumbRequest != null) {
                AsyncImage(
                    model = thumbRequest,
                    contentDescription = entry.title,
                    contentScale = ContentScale.Crop,
                    alpha = if (enabled) 1f else 0.45f,
                    modifier = Modifier.fillMaxSize()
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(42.dp)
                    .align(Alignment.BottomCenter)
                    .background(CardBottomVignette)
            )

            if (enabled) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp)
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(if (isSelected) palette.accent else Color(0x88101216))
                        .border(
                            width = 1.25.dp,
                            color = if (isSelected) palette.accent else Color(0x88FFFFFF),
                            shape = CircleShape
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    if (isSelected) {
                        Icon(
                            imageVector = Icons.Outlined.Check,
                            contentDescription = "Selected",
                            tint = palette.accentOnSolid,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                entry.durationSeconds?.takeIf { it > 0L }?.let { seconds ->
                    Box(
                        modifier = Modifier
                            .clip(CollectionBadgeShape)
                            .background(Color(0xB80A0B0D))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = Formatters.formatDuration(seconds),
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFFFAFAFB),
                            maxLines = 1
                        )
                    }
                } ?: Spacer(Modifier.width(1.dp))

                if (!enabled) {
                    Box(
                        modifier = Modifier
                            .clip(CollectionBadgeShape)
                            .background(Color(0xCC2A1E10))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = entry.availability.label,
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.statusWarning,
                            maxLines = 1
                        )
                    }
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(
                text = entry.title,
                style = MaterialTheme.typography.titleSmall.copy(
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium
                ),
                color = if (enabled) palette.textPrimary else palette.textTertiary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            val sub = remember(entry.position, entry.tab) {
                buildList {
                    add("#${entry.position}")
                    entry.tab?.let { add(it.label) }
                }.joinToString(" · ")
            }
            Text(
                text = sub,
                style = MaterialTheme.typography.labelSmall,
                color = palette.textTertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun CompactSelectionToggle(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    testTag: String
) {
    val palette = ShreyThemeTokens.palette
    Box(
        modifier = Modifier
            .defaultMinSize(minHeight = 34.dp)
            .clip(CollectionPillShape)
            .background(if (selected) palette.accent else palette.surfaceTinted)
            .border(
                width = 0.6.dp,
                color = if (selected) Color.Transparent else palette.outlineSubtle,
                shape = CollectionPillShape
            )
            .clickable(role = Role.Button, onClick = onClick)
            .testTag(testTag)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
            ),
            color = if (selected) palette.accentOnSolid else palette.textSecondary,
            maxLines = 1
        )
    }
}

@Composable
private fun ChannelStatPill(
    icon: ImageVector,
    label: String,
    onClick: (() -> Unit)? = null
) {
    val palette = ShreyThemeTokens.palette
    Row(
        modifier = Modifier
            .clip(CollectionPillShape)
            .background(palette.surfacePrimary)
            .border(0.75.dp, palette.outlineSubtle, CollectionPillShape)
            .then(
                if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier
            )
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = palette.textSecondary,
            modifier = Modifier.size(14.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = palette.textPrimary,
            maxLines = 1
        )
    }
}

@Composable
private fun CollectionHeroFallback(icon: ImageVector) {
    val palette = ShreyThemeTokens.palette
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.surfaceTinted),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = palette.textTertiary,
            modifier = Modifier.size(44.dp)
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BulkQualityAndSafeguardsCard(
    qualityPreset: BulkQualityPreset,
    audioOutputFormat: AudioOutputFormat,
    wifiOnly: Boolean,
    availableStorageBytes: Long,
    onQualitySelected: (BulkQualityPreset) -> Unit,
    onAudioFormatSelected: (AudioOutputFormat) -> Unit,
    onWifiOnlyChanged: (Boolean) -> Unit
) {
    val palette = ShreyThemeTokens.palette

    ShreySurfaceCard(
        tone = ShreyCardTone.Elevated,
        contentPadding = PaddingValues(16.dp)
    ) {
        Text(
            text = "Quality",
            style = MaterialTheme.typography.labelMedium,
            color = palette.textSecondary
        )
        Spacer(Modifier.height(8.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            BulkQualityPreset.entries.forEach { preset ->
                ShreySelectableChip(
                    label = preset.label,
                    selected = qualityPreset == preset,
                    onClick = { onQualitySelected(preset) },
                    testTag = "bulk_quality_${preset.name.lowercase()}"
                )
            }
        }

        if (qualityPreset.isAudioOnly) {
            Spacer(Modifier.height(12.dp))
            Text(
                text = "Audio Format",
                style = MaterialTheme.typography.labelMedium,
                color = palette.textSecondary
            )
            Spacer(Modifier.height(8.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AudioOutputFormat.entries.forEach { fmt ->
                    ShreySelectableChip(
                        label = fmt.label,
                        selected = audioOutputFormat == fmt,
                        onClick = { onAudioFormatSelected(fmt) },
                        testTag = "bulk_audio_${fmt.name.lowercase()}"
                    )
                }
            }
        }

        Spacer(Modifier.height(14.dp))
        HorizontalDivider(color = palette.divider)
        Spacer(Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Wifi,
                    contentDescription = null,
                    tint = palette.textSecondary,
                    modifier = Modifier.size(18.dp)
                )
                Column {
                    Text(
                        text = "Wi-Fi only",
                        style = MaterialTheme.typography.titleSmall,
                        color = palette.textPrimary
                    )
                    Text(
                        text = "Pauses batch on mobile data",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textTertiary
                    )
                }
            }
            Switch(
                checked = wifiOnly,
                onCheckedChange = onWifiOnlyChanged,
                modifier = Modifier.testTag("bulk_wifi_only_switch"),
                colors = SwitchDefaults.colors(
                    checkedThumbColor = palette.accentOnSolid,
                    checkedTrackColor = palette.accent,
                    uncheckedThumbColor = palette.surfaceElevated,
                    uncheckedTrackColor = palette.surfaceRecessed,
                    uncheckedBorderColor = palette.outlineSubtle
                )
            )
        }

        if (availableStorageBytes > 0L) {
            Spacer(Modifier.height(8.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Storage,
                    contentDescription = null,
                    tint = palette.textTertiary,
                    modifier = Modifier.size(15.dp)
                )
                Text(
                    text = "Available storage: ${Formatters.formatBytes(availableStorageBytes)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.textSecondary
                )
            }
        }
    }
}

@Composable
private fun WarningStrip(text: String) {
    val palette = ShreyThemeTokens.palette
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(palette.statusWarningSoft)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = Icons.Outlined.WarningAmber,
            contentDescription = null,
            tint = palette.statusWarning,
            modifier = Modifier
                .padding(top = 1.dp)
                .size(16.dp)
        )
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = palette.textSecondary
        )
    }
}

@Composable
private fun BatchQueuedBanner(
    text: String,
    onOpenDownloads: () -> Unit
) {
    val palette = ShreyThemeTokens.palette
    ShreySurfaceCard(
        tone = ShreyCardTone.SuccessSubtle,
        shape = RoundedCornerShape(ShreyRadii.md),
        contentPadding = PaddingValues(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("batch_queued_banner")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.CheckCircle,
                    contentDescription = null,
                    tint = palette.statusSuccess,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = text,
                    style = MaterialTheme.typography.titleSmall,
                    color = palette.textPrimary
                )
            }
            Spacer(Modifier.width(8.dp))
            ShreySecondaryButton(
                text = "Downloads",
                onClick = onOpenDownloads,
                containerColor = palette.surfacePrimary,
                contentColor = palette.textPrimary,
                height = 38.dp,
                modifier = Modifier.testTag("view_queued_batch_button")
            )
        }
    }
}
