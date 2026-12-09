package com.shrey.downloader.feature.home

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.animateColorAsState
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ClosedCaption
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.HighQuality
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import com.shrey.downloader.core.design.MediaDetailSheetBackdrop
import com.shrey.downloader.core.design.ShreyActionButton
import com.shrey.downloader.core.design.ShreyCardTone
import com.shrey.downloader.core.design.ShreyElevation
import com.shrey.downloader.core.design.ShreyExpandableContent
import com.shrey.downloader.core.design.ShreyFloatingHeroIconButton
import com.shrey.downloader.core.design.ShreyIconButton
import com.shrey.downloader.core.design.ShreyMotion
import com.shrey.downloader.core.design.ShreyRadii
import com.shrey.downloader.core.design.ShreySecondaryButton
import com.shrey.downloader.core.design.ShreySegmentedControl
import com.shrey.downloader.core.design.ShreySelectableChip
import com.shrey.downloader.core.design.ShreySurfaceCard
import com.shrey.downloader.core.design.ShreyThemeTokens
import com.shrey.downloader.core.design.rememberShreyHaptics
import com.shrey.downloader.core.utilities.Formatters
import com.shrey.downloader.domain.model.AudioOutputFormat
import com.shrey.downloader.domain.model.DownloadMode
import com.shrey.downloader.domain.model.FormatOption
import com.shrey.downloader.domain.model.MediaInfo
import com.shrey.downloader.domain.model.SubtitleMode
import com.shrey.downloader.domain.model.ThumbnailOutputFormat
import com.shrey.downloader.navigation.LocalShreyBottomBarPadding
import com.shrey.downloader.navigation.rememberShreyBottomScrollClearance
import java.util.Locale

/**
 * Full-screen immersive Single Video Detail experience.
 *
 * Visual structure:
 * - Full-bleed edge-to-edge hero thumbnail with floating translucent Back & Overflow controls
 * - Layered dark blurred atmospheric info sheet rising over the lower hero seam
 * - Compact 3-column real metadata strip, expandable description snippet, and crisp white Download CTA
 * - Clean, sectioned format, quality, and multi-select subtitle picker below
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MediaPreviewCard(
    state: HomeUiState.Ready,
    onModeSelected: (DownloadMode) -> Unit,
    onOptionSelected: (FormatOption) -> Unit,
    onAudioFormatSelected: (AudioOutputFormat) -> Unit,
    onThumbnailFormatSelected: (ThumbnailOutputFormat) -> Unit,
    onToggleTechnicalDetails: () -> Unit,
    onStartDownload: () -> Unit,
    onOpenDownloads: () -> Unit,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    onSubtitleModeSelected: (SubtitleMode) -> Unit = {},
    onToggleSubtitleLanguage: (String) -> Unit = {},
    onClearAllSubtitles: () -> Unit = {},
    contentBottomPadding: PaddingValues? = null
) {
    val palette = ShreyThemeTokens.palette
    val haptics = rememberShreyHaptics()
    val context = LocalContext.current
    val density = LocalDensity.current
    val statusBarTop = with(density) { WindowInsets.statusBars.getTop(this).toDp() }
    val effectiveBottomPadding = contentBottomPadding ?: LocalShreyBottomBarPadding.current
    val bottomScrollClearance = rememberShreyBottomScrollClearance(effectiveBottomPadding)
    val scrollState = rememberScrollState()
    val media = state.media

    val shareUrl = media.canonicalUrl ?: media.originalUrl
    var overflowExpanded by remember { mutableStateOf(false) }
    var descriptionExpanded by remember(media.id) { mutableStateOf(false) }

    val openSourceInBrowser = remember(shareUrl, context) {
        {
            runCatching {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(shareUrl)))
            }.onFailure {
                Toast.makeText(context, "Unable to open link", Toast.LENGTH_SHORT).show()
            }
            Unit
        }
    }
    val shareSourceLink = remember(shareUrl, media.title, context) {
        {
            runCatching {
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, media.title)
                    putExtra(Intent.EXTRA_TEXT, shareUrl)
                }
                context.startActivity(Intent.createChooser(intent, "Share link"))
            }.onFailure {
                Toast.makeText(context, "Unable to share link", Toast.LENGTH_SHORT).show()
            }
            Unit
        }
    }

    val maxQualityLabel = remember(media.formats) {
        media.formats
            .filter { it.hasVideo && (it.qualityTierHeight ?: 0) > 0 }
            .maxByOrNull { it.qualityTierHeight ?: 0 }
            ?.compactResolutionLabel
    }
    val isPortraitVideo = remember(media.formats) {
        media.formats.firstOrNull { it.hasVideo && (it.width ?: 0) > 0 && (it.height ?: 0) > 0 }?.isPortrait == true
    }
    val heroHeight = statusBarTop + if (isPortraitVideo) 308.dp else 280.dp
    val heroTopScrim = remember {
        Brush.verticalGradient(
            listOf(Color(0x9E000000), Color(0x33000000), Color.Transparent)
        )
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
    val heroImageRequest = remember(context, media.thumbnailUrl) {
        media.thumbnailUrl?.takeIf { it.isNotBlank() }?.let { url ->
            ImageRequest.Builder(context)
                .data(url)
                .size(1080, 720)
                .precision(Precision.INEXACT)
                .allowRgb565(true)
                .crossfade(180)
                .build()
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(palette.backgroundPrimary)
            .testTag("media_preview_section"),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 680.dp)
                .verticalScroll(scrollState)
                .testTag("home_scroll_container")
        ) {
            // 1. Full-Bleed Upper Hero Thumbnail (clipped cleanly, zero SubcomposeLayout overhead)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(heroHeight)
                    .clipToBounds()
                    .background(palette.surfaceRecessed)
            ) {
                ThumbnailFallback()
                if (heroImageRequest != null) {
                    AsyncImage(
                        model = heroImageRequest,
                        contentDescription = "Thumbnail for ${media.title}",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }

                // Top status-bar scrim for clean icon contrast over bright or dark artwork
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(statusBarTop + 76.dp)
                        .align(Alignment.TopCenter)
                        .background(heroTopScrim)
                )

                // Soft theme-aware bottom dissolve into overlapping detail sheet
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(116.dp)
                        .align(Alignment.BottomCenter)
                        .background(heroBottomDissolve)
                )

                // Floating Top Action Bar (Back + Overflow)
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
                            onClick = { overflowExpanded = true },
                            modifier = Modifier.testTag("detail_overflow_button")
                        )
                        DropdownMenu(
                            expanded = overflowExpanded,
                            onDismissRequest = { overflowExpanded = false },
                            containerColor = palette.surfaceElevated
                        ) {
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = "Share link",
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
                                    shareSourceLink()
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
                                    openSourceInBrowser()
                                }
                            )
                        }
                    }
                }
            }

            // 2. Overlapping Borderless Layered Detail Sheet with Single Coherent Ambient Wash
            val sheetShape = remember { RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp) }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .offset(y = (-24).dp)
                    .then(
                        if (!palette.isDark) {
                            Modifier.shadow(
                                elevation = ShreyElevation.raised,
                                shape = sheetShape,
                                ambientColor = palette.cardShadow,
                                spotColor = palette.cardShadow
                            )
                        } else {
                            Modifier
                        }
                    )
                    .clip(sheetShape)
                    .background(palette.backgroundPrimary)
            ) {
                MediaDetailSheetBackdrop(
                    thumbnailUrl = media.thumbnailUrl,
                    height = 256.dp
                )

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp)
                ) {
                    // Subtle Sheet Handle Pill
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterHorizontally)
                            .width(36.dp)
                            .height(4.dp)
                            .clip(CircleShape)
                            .background(palette.textTertiary.copy(alpha = 0.36f))
                    )

                    // Title + Creator + Subtle Platform Outline Badge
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
                                text = media.title,
                                style = MaterialTheme.typography.headlineSmall.copy(
                                    fontWeight = FontWeight.SemiBold
                                ),
                                color = palette.textPrimary,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.testTag("preview_media_title")
                            )
                            if (!media.creator.isNullOrBlank()) {
                                Text(
                                    text = media.creator,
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
                                .clip(RoundedCornerShape(ShreyRadii.pill))
                                .background(palette.surfaceTinted.copy(alpha = 0.85f))
                                .border(0.75.dp, palette.outlineSubtle, RoundedCornerShape(ShreyRadii.pill))
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = when {
                                    media.isPostLive -> "Post-Live"
                                    media.wasLive -> "Archive"
                                    else -> media.platform
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = palette.textPrimary,
                                maxLines = 1
                            )
                        }
                    }

                    // Compact Real Metadata Strip (up to 3 columns — never faked!)
                    val metrics = remember(
                        media.durationSeconds,
                        media.viewCount,
                        maxQualityLabel,
                        state.selectedOption
                    ) {
                        buildVideoMetrics(
                            media = media,
                            maxQualityLabel = maxQualityLabel,
                            selectedOption = state.selectedOption
                        )
                    }
                    if (metrics.isNotEmpty()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            metrics.forEach { metric ->
                                DetailMetricColumn(
                                    icon = metric.icon,
                                    value = metric.value,
                                    label = metric.label,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }

                    // Optional Real Description Snippet with inline Show more / Show less
                    val cleanDescription = remember(media.description) {
                        media.description
                            ?.lineSequence()
                            ?.map { it.trim() }
                            ?.filter { it.isNotBlank() }
                            ?.joinToString(" ")
                            ?.takeIf { it.isNotBlank() }
                    }
                    if (cleanDescription != null) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = cleanDescription,
                                style = MaterialTheme.typography.bodyMedium,
                                color = palette.textSecondary,
                                maxLines = if (descriptionExpanded) 12 else 3,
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

                    // Primary CTA Block: Unobstructed "Download" Pill + Secondary Selected Summary + Share/Open
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            ShreyActionButton(
                                text = if (state.selectedOption != null) "Download" else "Select Format",
                                onClick = onStartDownload,
                                enabled = state.selectedOption != null,
                                useAccentFill = false,
                                leadingIcon = Icons.Outlined.Download,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("start_download_button")
                            )

                            ShreyIconButton(
                                icon = Icons.Outlined.Share,
                                contentDescription = "Share link",
                                onClick = shareSourceLink,
                                containerColor = palette.surfaceTinted,
                                contentColor = palette.textPrimary,
                                size = 50.dp
                            )

                            ShreyIconButton(
                                icon = Icons.AutoMirrored.Outlined.OpenInNew,
                                contentDescription = "Open source link",
                                onClick = openSourceInBrowser,
                                containerColor = palette.surfaceTinted,
                                contentColor = palette.textPrimary,
                                size = 50.dp
                            )
                        }

                        state.selectedOption?.let { selected ->
                            val selectionSummary = buildList {
                                add(selected.label)
                                add(selected.outputExtension.uppercase())
                                Formatters.formatSizeWithEstimate(
                                    selected.estimatedSizeBytes,
                                    selected.isSizeEstimated
                                )?.let { add(it) }
                            }.joinToString(" · ")
                            Text(
                                text = selectionSummary,
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .padding(horizontal = 4.dp)
                                    .testTag("selected_download_summary")
                            )
                        }
                    }

                    // Queued Confirmation Banner
                    if (state.lastQueuedDownloadId != null) {
                        ShreySurfaceCard(
                            tone = ShreyCardTone.SuccessSubtle,
                            shape = RoundedCornerShape(ShreyRadii.md),
                            contentPadding = PaddingValues(14.dp)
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
                                        text = "Added to Downloads",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = palette.textPrimary
                                    )
                                }
                                ShreySecondaryButton(
                                    text = "View",
                                    onClick = onOpenDownloads,
                                    containerColor = palette.surfacePrimary,
                                    contentColor = palette.textPrimary,
                                    height = 38.dp,
                                    modifier = Modifier.testTag("view_queued_download_button")
                                )
                            }
                        }
                    }

                    // Subtle Host Warnings (if any)
                    if (media.warnings.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            media.warnings.forEach { warning ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(palette.statusWarningSoft)
                                        .padding(horizontal = 14.dp, vertical = 10.dp),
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
                                        text = warning,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = palette.textSecondary
                                    )
                                }
                            }
                        }
                    }

                    HorizontalDivider(color = palette.divider)

                    // 3. Sectioned Format & Quality Controls (Clean & Content-First)
                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        Text(
                            text = "Format & Quality",
                            style = MaterialTheme.typography.titleMedium,
                            color = palette.textPrimary
                        )

                        ShreySegmentedControl(
                            items = DownloadMode.entries,
                            selectedItem = state.selectedMode,
                            labelFor = { it.label },
                            onSelect = onModeSelected,
                            testTagPrefix = "mode"
                        )

                        // Audio output format selector
                        if (state.selectedMode == DownloadMode.AUDIO_ONLY) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = "Output Format",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = palette.textSecondary
                                )
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    AudioOutputFormat.entries.forEach { fmt ->
                                        ShreySelectableChip(
                                            label = fmt.label,
                                            selected = state.selectedAudioFormat == fmt,
                                            onClick = { onAudioFormatSelected(fmt) },
                                            testTag = "audio_format_${fmt.name.lowercase()}"
                                        )
                                    }
                                }
                                Text(
                                    text = state.selectedAudioFormat.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = palette.textTertiary
                                )
                            }
                        }

                        // Thumbnail image format selector
                        if (state.selectedMode == DownloadMode.THUMBNAIL_ONLY) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = "Image Format",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = palette.textSecondary
                                )
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    ThumbnailOutputFormat.entries.forEach { fmt ->
                                        ShreySelectableChip(
                                            label = fmt.label,
                                            selected = state.selectedThumbnailFormat == fmt,
                                            onClick = { onThumbnailFormatSelected(fmt) },
                                            testTag = "thumb_format_${fmt.name.lowercase()}"
                                        )
                                    }
                                }
                            }
                        }

                        // Quality Options List
                        if (state.options.isEmpty()) {
                            ShreySurfaceCard(
                                tone = ShreyCardTone.Tonal,
                                contentPadding = PaddingValues(16.dp)
                            ) {
                                Text(
                                    text = when (state.selectedMode) {
                                        DownloadMode.VIDEO_ONLY -> "This link doesn't provide separate video-only tracks."
                                        DownloadMode.AUDIO_ONLY -> "No audio tracks were found for this link."
                                        DownloadMode.THUMBNAIL_ONLY -> "No thumbnail image is available for this link."
                                        DownloadMode.VIDEO_AUDIO -> "No downloadable video formats are available for this link."
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = palette.textSecondary
                                )
                            }
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                state.options.forEach { option ->
                                    FormatOptionRow(
                                        option = option,
                                        selected = state.selectedOption?.id == option.id,
                                        onClick = {
                                            haptics.tap()
                                            onOptionSelected(option)
                                        }
                                    )
                                }
                            }
                        }
                    }

                    // 4. Subtitles Multi-Selector (when video mode + subtitles available)
                    val showSubtitlesSection = (state.selectedMode == DownloadMode.VIDEO_AUDIO ||
                        state.selectedMode == DownloadMode.VIDEO_ONLY) && media.hasAnySubtitles
                    if (showSubtitlesSection) {
                        var showAllLanguages by remember(media.id, state.subtitleMode) { mutableStateOf(false) }
                        val activeTracks = when (state.subtitleMode) {
                            SubtitleMode.MANUAL -> media.manualSubtitles
                            SubtitleMode.AUTO -> media.automaticSubtitles
                            SubtitleMode.OFF -> emptyList()
                        }
                        val selectedCount = state.selectedSubtitleLangs.size

                        HorizontalDivider(color = palette.divider)

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("subtitle_selector_section"),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.ClosedCaption,
                                        contentDescription = null,
                                        tint = palette.textPrimary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = if (selectedCount > 0) {
                                            "Subtitles · $selectedCount selected"
                                        } else {
                                            "Subtitles"
                                        },
                                        style = MaterialTheme.typography.titleMedium,
                                        color = palette.textPrimary
                                    )
                                }

                                if (selectedCount > 0) {
                                    Text(
                                        text = "Clear All",
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontWeight = FontWeight.SemiBold
                                        ),
                                        color = palette.textSecondary,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(ShreyRadii.pill))
                                            .clickable(role = Role.Button) {
                                                haptics.tap()
                                                onClearAllSubtitles()
                                            }
                                            .testTag("subtitle_clear_all")
                                            .padding(horizontal = 10.dp, vertical = 6.dp)
                                    )
                                }
                            }

                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                ShreySelectableChip(
                                    label = "Off",
                                    selected = state.subtitleMode == SubtitleMode.OFF,
                                    onClick = { onSubtitleModeSelected(SubtitleMode.OFF) },
                                    testTag = "subtitle_mode_off"
                                )
                                if (media.manualSubtitles.isNotEmpty()) {
                                    ShreySelectableChip(
                                        label = "Manual (${media.manualSubtitles.size})",
                                        selected = state.subtitleMode == SubtitleMode.MANUAL,
                                        onClick = { onSubtitleModeSelected(SubtitleMode.MANUAL) },
                                        testTag = "subtitle_mode_manual"
                                    )
                                }
                                if (media.automaticSubtitles.isNotEmpty()) {
                                    ShreySelectableChip(
                                        label = "Auto (${media.automaticSubtitles.size})",
                                        selected = state.subtitleMode == SubtitleMode.AUTO,
                                        onClick = { onSubtitleModeSelected(SubtitleMode.AUTO) },
                                        testTag = "subtitle_mode_auto"
                                    )
                                }
                            }

                            if (state.subtitleMode != SubtitleMode.OFF && activeTracks.isNotEmpty()) {
                                val maxCollapsed = 8
                                val visibleTracks = if (showAllLanguages || activeTracks.size <= maxCollapsed) {
                                    activeTracks
                                } else {
                                    val base = activeTracks.take(maxCollapsed)
                                    val baseCodes = base.map { it.languageCode }.toSet()
                                    val extraSelected = activeTracks.filter {
                                        it.languageCode in state.selectedSubtitleLangs && it.languageCode !in baseCodes
                                    }
                                    base + extraSelected
                                }
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    visibleTracks.forEach { track ->
                                        val isSelected = track.languageCode in state.selectedSubtitleLangs
                                        ShreySelectableChip(
                                            label = "${track.languageName} (${track.languageCode})",
                                            selected = isSelected,
                                            leadingIcon = if (isSelected) Icons.Outlined.Check else null,
                                            role = Role.Checkbox,
                                            onClick = { onToggleSubtitleLanguage(track.languageCode) },
                                            testTag = "subtitle_lang_${track.languageCode.lowercase()}"
                                        )
                                    }
                                    if (activeTracks.size > maxCollapsed) {
                                        ShreySelectableChip(
                                            label = if (showAllLanguages) "Show fewer" else "All ${activeTracks.size} languages",
                                            selected = false,
                                            onClick = { showAllLanguages = !showAllLanguages },
                                            testTag = "subtitle_lang_toggle_all"
                                        )
                                    }
                                }
                                Text(
                                    text = if (selectedCount == 0) {
                                        "Select languages to include subtitle files, or leave unselected to skip."
                                    } else {
                                        "Selected ${if (selectedCount == 1) "language" else "$selectedCount languages"} will save alongside your download."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = palette.textTertiary
                                )
                            }
                        }
                    }

                    // 5. Discreet Expandable Stream Details
                    if (state.selectedOption?.primaryFormat != null) {
                        HorizontalDivider(color = palette.divider)
                        Column {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 44.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable {
                                        haptics.tap()
                                        onToggleTechnicalDetails()
                                    }
                                    .testTag("technical_details_toggle")
                                    .padding(vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Info,
                                        contentDescription = null,
                                        tint = palette.textSecondary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = "Stream details",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = palette.textSecondary
                                    )
                                }
                                Icon(
                                    imageVector = if (state.showTechnicalDetails) {
                                        Icons.Outlined.ExpandLess
                                    } else {
                                        Icons.Outlined.ExpandMore
                                    },
                                    contentDescription = if (state.showTechnicalDetails) "Collapse details" else "Expand details",
                                    tint = palette.textTertiary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }

                            ShreyExpandableContent(visible = state.showTechnicalDetails) {
                                StreamDetailsGrid(option = state.selectedOption)
                            }
                        }
                    }

                    Spacer(Modifier.height(bottomScrollClearance))
                }
            }
        }
    }
}

private data class DetailMetric(
    val icon: ImageVector,
    val value: String,
    val label: String
)

private fun buildVideoMetrics(
    media: MediaInfo,
    maxQualityLabel: String?,
    selectedOption: FormatOption?
): List<DetailMetric> {
    val result = mutableListOf<DetailMetric>()
    media.durationSeconds?.takeIf { it > 0L }?.let { seconds ->
        result += DetailMetric(
            icon = Icons.Outlined.Schedule,
            value = Formatters.formatDuration(seconds),
            label = "Duration"
        )
    }
    val qualityValue = maxQualityLabel ?: selectedOption?.label?.take(12)
    if (!qualityValue.isNullOrBlank()) {
        result += DetailMetric(
            icon = Icons.Outlined.HighQuality,
            value = qualityValue,
            label = "Max quality"
        )
    }
    val sizeText = Formatters.formatSizeWithEstimate(
        selectedOption?.estimatedSizeBytes,
        selectedOption?.isSizeEstimated ?: true
    )
    if (!sizeText.isNullOrBlank()) {
        result += DetailMetric(
            icon = Icons.Outlined.Storage,
            value = sizeText,
            label = "Est. size"
        )
    } else if (media.viewCount != null && media.viewCount > 0L) {
        result += DetailMetric(
            icon = Icons.Outlined.Visibility,
            value = formatCompactCount(media.viewCount),
            label = "Views"
        )
    }
    return result.take(3)
}

internal fun formatCompactCount(value: Long): String = when {
    value >= 1_000_000_000L -> String.format(Locale.US, "%.1fB", value / 1_000_000_000.0).removeSuffix(".0B").let {
        if (it.endsWith("B")) it else "${it}B"
    }
    value >= 1_000_000L -> String.format(Locale.US, "%.1fM", value / 1_000_000.0).replace(".0M", "M")
    value >= 1_000L -> String.format(Locale.US, "%.1fK", value / 1_000.0).replace(".0K", "K")
    else -> value.toString()
}

@Composable
internal fun DetailMetricColumn(
    icon: ImageVector,
    value: String,
    label: String,
    modifier: Modifier = Modifier
) {
    val palette = ShreyThemeTokens.palette
    Column(
        modifier = modifier.padding(end = 6.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = palette.textSecondary,
                modifier = Modifier.size(15.dp)
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = palette.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = palette.textTertiary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun ThumbnailFallback() {
    val palette = ShreyThemeTokens.palette
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.surfaceTinted),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Outlined.Movie,
            contentDescription = null,
            tint = palette.textTertiary,
            modifier = Modifier.size(40.dp)
        )
    }
}

@Composable
private fun FormatOptionRow(
    option: FormatOption,
    selected: Boolean,
    onClick: () -> Unit
) {
    val palette = ShreyThemeTokens.palette
    val bg by animateColorAsState(
        targetValue = if (selected) palette.surfaceElevated else palette.surfacePrimary,
        animationSpec = ShreyMotion.standardTween(ShreyMotion.FastDurationMs),
        label = "opt_bg"
    )
    val border by animateColorAsState(
        targetValue = if (selected) palette.accent else palette.outlineSubtle,
        animationSpec = ShreyMotion.standardTween(ShreyMotion.FastDurationMs),
        label = "opt_border"
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 58.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(bg)
            .border(if (selected) 1.25.dp else 0.75.dp, border, RoundedCornerShape(16.dp))
            .clickable(role = Role.RadioButton, onClick = onClick)
            .semantics { this.selected = selected }
            .testTag("format_option_${option.id}")
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = option.label,
                style = MaterialTheme.typography.titleSmall.copy(
                    fontWeight = FontWeight.SemiBold
                ),
                color = palette.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = option.subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = palette.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.width(12.dp))
        Box(
            modifier = Modifier
                .size(22.dp)
                .clip(CircleShape)
                .background(if (selected) palette.accent else Color.Transparent)
                .border(
                    width = 1.5.dp,
                    color = if (selected) palette.accent else palette.textTertiary,
                    shape = CircleShape
                ),
            contentAlignment = Alignment.Center
        ) {
            if (selected) {
                Icon(
                    imageVector = Icons.Outlined.Check,
                    contentDescription = null,
                    tint = palette.accentOnSolid,
                    modifier = Modifier.size(13.dp)
                )
            }
        }
    }
}

@Composable
private fun StreamDetailsGrid(option: FormatOption) {
    val palette = ShreyThemeTokens.palette
    val fmt = option.primaryFormat ?: return
    val companion = option.companionAudioFormat

    val rows = buildList {
        if (fmt.width != null && fmt.height != null) {
            add("Resolution" to "${fmt.width} × ${fmt.height}")
        }
        Formatters.formatFps(fmt.fps)?.let { add("Frame Rate" to it) }
        add("Container" to option.outputExtension.uppercase())
        fmt.videoCodec?.let { add("Video Codec" to it) }
        (fmt.audioCodec ?: companion?.audioCodec)?.let { add("Audio Codec" to it) }
        Formatters.formatBitrate(fmt.totalBitrateKbps ?: fmt.audioBitrateKbps)?.let {
            add("Bitrate" to it)
        }
        if (fmt.isHdr) {
            add("Dynamic Range" to (fmt.dynamicRange ?: "HDR"))
        }
        Formatters.formatSizeWithEstimate(option.estimatedSizeBytes, option.isSizeEstimated)?.let {
            add("File Size" to it)
        }
        add(
            "Tracks" to if (option.requiresMerge) {
                "Combined video + audio"
            } else {
                "Single stream"
            }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(palette.surfacePrimary)
            .border(0.75.dp, palette.outlineSubtle, RoundedCornerShape(16.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        rows.forEach { (label, value) ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textTertiary
                )
                Spacer(Modifier.width(12.dp))
                Text(
                    text = value,
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
