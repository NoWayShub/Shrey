package com.shrey.downloader.feature.home

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.PlaylistPlay
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Subscriptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.shrey.downloader.core.design.LocalReducedMotion
import com.shrey.downloader.core.design.ShreyActionButton
import com.shrey.downloader.core.design.ShreyCardTone
import com.shrey.downloader.core.design.ShreyElevation
import com.shrey.downloader.core.design.ShreyErrorCard
import com.shrey.downloader.core.design.ShreyIconButton
import com.shrey.downloader.core.design.ShreyMotion
import com.shrey.downloader.core.design.ShreyProgressBar
import com.shrey.downloader.core.design.ShreyRadii
import com.shrey.downloader.core.design.ShreySecondaryButton
import com.shrey.downloader.core.design.ShreySectionHeader
import com.shrey.downloader.core.design.ShreyStatusPill
import com.shrey.downloader.core.design.ShreySurfaceCard
import com.shrey.downloader.core.design.ShreyThemeTokens
import com.shrey.downloader.core.design.ShreyUrlInput
import com.shrey.downloader.core.design.rememberSizedImageRequest
import com.shrey.downloader.core.update.UpdateSnapshot
import com.shrey.downloader.core.utilities.Formatters
import com.shrey.downloader.domain.model.AudioOutputFormat
import com.shrey.downloader.domain.model.BulkQualityPreset
import com.shrey.downloader.domain.model.ChannelContentTab
import com.shrey.downloader.domain.model.ChannelScopePreset
import com.shrey.downloader.domain.model.DownloadItem
import com.shrey.downloader.domain.model.DownloadMode
import com.shrey.downloader.domain.model.DownloadStage
import com.shrey.downloader.domain.model.EngineState
import com.shrey.downloader.domain.model.FormatOption
import com.shrey.downloader.domain.model.MediaSourceType
import com.shrey.downloader.domain.model.SubtitleMode
import com.shrey.downloader.domain.model.ThumbnailOutputFormat
import com.shrey.downloader.navigation.LocalShreyBottomBarPadding
import com.shrey.downloader.navigation.rememberShreyBottomScrollClearance
import kotlin.math.roundToInt

@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    onOpenDownloads: () -> Unit,
    onOpenSettings: () -> Unit,
    contentBottomPadding: PaddingValues? = null,
    modifier: Modifier = Modifier
) {
    val urlInput by viewModel.urlInput.collectAsStateWithLifecycle()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val engineState by viewModel.engineState.collectAsStateWithLifecycle()
    val recentActivity by viewModel.recentActivity.collectAsStateWithLifecycle()
    val updateSnapshot = viewModel.updateSnapshot?.collectAsStateWithLifecycle()?.value
    val clipboard = LocalClipboardManager.current
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val effectiveBottomPadding = contentBottomPadding ?: LocalShreyBottomBarPadding.current

    HomeScreenContent(
        urlInput = urlInput,
        uiState = uiState,
        engineState = engineState,
        recentActivity = recentActivity,
        updateSnapshot = updateSnapshot,
        onUrlChanged = viewModel::onUrlChanged,
        onPasteClick = {
            val text = clipboard.getText()?.text
            viewModel.onPasteClipboardText(text)
        },
        onClearClick = viewModel::onClearUrl,
        onAnalyzeClick = {
            focusManager.clearFocus(force = true)
            keyboard?.hide()
            viewModel.analyzeCurrentUrl()
        },
        onDismissDetail = viewModel::dismissDetail,
        onRetryEngine = viewModel::retryEngineInit,
        onCheckEngineUpdates = viewModel::checkEngineUpdatesFromError,
        onModeSelected = viewModel::onModeSelected,
        onOptionSelected = viewModel::onOptionSelected,
        onAudioFormatSelected = viewModel::onAudioFormatSelected,
        onThumbnailFormatSelected = viewModel::onThumbnailFormatSelected,
        onToggleTechnicalDetails = viewModel::onToggleTechnicalDetails,
        onStartDownload = viewModel::startSelectedDownload,
        onOpenDownloads = {
            focusManager.clearFocus(force = true)
            keyboard?.hide()
            onOpenDownloads()
        },
        onOpenSettings = {
            focusManager.clearFocus(force = true)
            keyboard?.hide()
            onOpenSettings()
        },
        contentBottomPadding = effectiveBottomPadding,
        onChooseAmbiguousVideo = viewModel::resolveAmbiguousAsSingleVideo,
        onChooseAmbiguousPlaylist = viewModel::resolveAmbiguousAsPlaylist,
        onTogglePlaylistEntry = viewModel::togglePlaylistEntry,
        onSelectAllPlaylist = viewModel::selectAllPlaylistEntries,
        onDeselectAllPlaylist = viewModel::deselectAllPlaylistEntries,
        onLoadMorePlaylist = viewModel::loadMorePlaylistEntries,
        onStartPlaylistBatch = viewModel::startPlaylistBatch,
        onBulkQualitySelected = viewModel::setBulkQuality,
        onBulkAudioFormatSelected = viewModel::setBulkAudioFormat,
        onBulkWifiOnlyChanged = viewModel::setBulkWifiOnly,
        onToggleChannelTab = viewModel::toggleChannelTab,
        onChannelScopeSelected = viewModel::setChannelScope,
        onChannelCustomLimitChanged = viewModel::setChannelCustomLimit,
        onLoadMoreChannel = viewModel::loadMoreChannelEntries,
        onRequestChannelConfirm = viewModel::requestChannelConfirmation,
        onRequestChannelDownloadAll = viewModel::requestChannelDownloadAll,
        onDismissChannelConfirm = viewModel::dismissChannelConfirmation,
        onConfirmChannelBatch = viewModel::confirmAndStartChannelBatch,
        onToggleChannelEntry = viewModel::toggleChannelEntry,
        onSelectAllChannel = viewModel::selectAllChannelEntries,
        onDeselectAllChannel = viewModel::deselectAllChannelEntries,
        onStartSelectedChannel = viewModel::startSelectedChannelEntries,
        onSubtitleModeSelected = viewModel::onSubtitleModeSelected,
        onToggleSubtitleLanguage = viewModel::onToggleSubtitleLanguage,
        onClearAllSubtitles = viewModel::onClearAllSubtitles,
        modifier = modifier
    )
}

@Composable
fun HomeScreenContent(
    urlInput: String,
    uiState: HomeUiState,
    engineState: EngineState,
    onUrlChanged: (String) -> Unit,
    onPasteClick: () -> Unit,
    onClearClick: () -> Unit,
    onAnalyzeClick: () -> Unit,
    onRetryEngine: () -> Unit,
    onModeSelected: (DownloadMode) -> Unit,
    onOptionSelected: (FormatOption) -> Unit,
    onAudioFormatSelected: (AudioOutputFormat) -> Unit,
    onThumbnailFormatSelected: (ThumbnailOutputFormat) -> Unit,
    onToggleTechnicalDetails: () -> Unit,
    onStartDownload: () -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenSettings: () -> Unit,
    contentBottomPadding: PaddingValues,
    modifier: Modifier = Modifier,
    recentActivity: List<DownloadItem> = emptyList(),
    @Suppress("UNUSED_PARAMETER") updateSnapshot: UpdateSnapshot? = null,
    @Suppress("UNUSED_PARAMETER") onCheckEngineUpdates: (() -> Unit)? = null,
    onDismissDetail: () -> Unit = onClearClick,
    onChooseAmbiguousVideo: () -> Unit = {},
    onChooseAmbiguousPlaylist: () -> Unit = {},
    onTogglePlaylistEntry: (String) -> Unit = {},
    onSelectAllPlaylist: () -> Unit = {},
    onDeselectAllPlaylist: () -> Unit = {},
    onLoadMorePlaylist: () -> Unit = {},
    onStartPlaylistBatch: () -> Unit = {},
    onBulkQualitySelected: (BulkQualityPreset) -> Unit = {},
    onBulkAudioFormatSelected: (AudioOutputFormat) -> Unit = {},
    onBulkWifiOnlyChanged: (Boolean) -> Unit = {},
    onToggleChannelTab: (ChannelContentTab) -> Unit = {},
    onChannelScopeSelected: (ChannelScopePreset) -> Unit = {},
    onChannelCustomLimitChanged: (Int) -> Unit = {},
    onLoadMoreChannel: () -> Unit = {},
    onRequestChannelConfirm: () -> Unit = {},
    onRequestChannelDownloadAll: () -> Unit = onRequestChannelConfirm,
    onDismissChannelConfirm: () -> Unit = {},
    onConfirmChannelBatch: () -> Unit = {},
    onToggleChannelEntry: (String) -> Unit = {},
    onSelectAllChannel: () -> Unit = {},
    onDeselectAllChannel: () -> Unit = {},
    onStartSelectedChannel: () -> Unit = {},
    onSubtitleModeSelected: (SubtitleMode) -> Unit = {},
    onToggleSubtitleLanguage: (String) -> Unit = {},
    onClearAllSubtitles: () -> Unit = {}
) {
    // Full-screen immersive detail view when a Video, Playlist, or Channel has been analyzed
    val isDetailMode = uiState is HomeUiState.Ready ||
        uiState is HomeUiState.PlaylistReady ||
        uiState is HomeUiState.ChannelReady
    val reducedMotion = LocalReducedMotion.current

    AnimatedContent(
        targetState = isDetailMode,
        transitionSpec = {
            if (reducedMotion) {
                EnterTransition.None togetherWith ExitTransition.None
            } else if (targetState) {
                (fadeIn(ShreyMotion.standardTween(190)) +
                    slideInVertically(ShreyMotion.standardTween(210)) { it / 28 }) togetherWith
                    fadeOut(ShreyMotion.standardTween(120))
            } else {
                fadeIn(ShreyMotion.standardTween(170)) togetherWith
                    (fadeOut(ShreyMotion.standardTween(130)) +
                        slideOutVertically(ShreyMotion.standardTween(150)) { it / 32 })
            }
        },
        modifier = modifier.fillMaxSize(),
        label = "home_to_detail_transition"
    ) { inDetail ->
        if (inDetail) {
            when (uiState) {
                is HomeUiState.Ready -> {
                    MediaPreviewCard(
                        state = uiState,
                        onModeSelected = onModeSelected,
                        onOptionSelected = onOptionSelected,
                        onAudioFormatSelected = onAudioFormatSelected,
                        onThumbnailFormatSelected = onThumbnailFormatSelected,
                        onToggleTechnicalDetails = onToggleTechnicalDetails,
                        onStartDownload = onStartDownload,
                        onOpenDownloads = onOpenDownloads,
                        onBack = onDismissDetail,
                        onSubtitleModeSelected = onSubtitleModeSelected,
                        onToggleSubtitleLanguage = onToggleSubtitleLanguage,
                        onClearAllSubtitles = onClearAllSubtitles,
                        contentBottomPadding = contentBottomPadding
                    )
                }

                is HomeUiState.PlaylistReady -> {
                    PlaylistPreviewCard(
                        state = uiState,
                        onToggleEntry = onTogglePlaylistEntry,
                        onSelectAll = onSelectAllPlaylist,
                        onDeselectAll = onDeselectAllPlaylist,
                        onLoadMore = onLoadMorePlaylist,
                        onQualitySelected = onBulkQualitySelected,
                        onAudioFormatSelected = onBulkAudioFormatSelected,
                        onWifiOnlyChanged = onBulkWifiOnlyChanged,
                        onStartPlaylistDownload = onStartPlaylistBatch,
                        onOpenDownloads = onOpenDownloads,
                        onBack = onDismissDetail,
                        contentBottomPadding = contentBottomPadding
                    )
                }

                is HomeUiState.ChannelReady -> {
                    ChannelPreviewCard(
                        state = uiState,
                        onToggleTab = onToggleChannelTab,
                        onScopeSelected = onChannelScopeSelected,
                        onCustomLimitChanged = onChannelCustomLimitChanged,
                        onLoadMore = onLoadMoreChannel,
                        onQualitySelected = onBulkQualitySelected,
                        onAudioFormatSelected = onBulkAudioFormatSelected,
                        onWifiOnlyChanged = onBulkWifiOnlyChanged,
                        onRequestConfirm = onRequestChannelConfirm,
                        onDismissConfirm = onDismissChannelConfirm,
                        onConfirmStart = onConfirmChannelBatch,
                        onOpenDownloads = onOpenDownloads,
                        onBack = onDismissDetail,
                        onToggleChannelEntry = onToggleChannelEntry,
                        onSelectAllChannel = onSelectAllChannel,
                        onDeselectAllChannel = onDeselectAllChannel,
                        onStartSelectedChannel = onStartSelectedChannel,
                        onRequestDownloadAll = onRequestChannelDownloadAll,
                        contentBottomPadding = contentBottomPadding
                    )
                }

                else -> Unit
            }
        } else {
            HomeLandingContent(
                urlInput = urlInput,
                uiState = uiState,
                engineState = engineState,
                recentActivity = recentActivity,
                onUrlChanged = onUrlChanged,
                onPasteClick = onPasteClick,
                onClearClick = onClearClick,
                onAnalyzeClick = onAnalyzeClick,
                onRetryEngine = onRetryEngine,
                onOpenDownloads = onOpenDownloads,
                onOpenSettings = onOpenSettings,
                onChooseAmbiguousVideo = onChooseAmbiguousVideo,
                onChooseAmbiguousPlaylist = onChooseAmbiguousPlaylist,
                contentBottomPadding = contentBottomPadding
            )
        }
    }
}

@Composable
private fun HomeLandingContent(
    urlInput: String,
    uiState: HomeUiState,
    engineState: EngineState,
    recentActivity: List<DownloadItem>,
    onUrlChanged: (String) -> Unit,
    onPasteClick: () -> Unit,
    onClearClick: () -> Unit,
    onAnalyzeClick: () -> Unit,
    onRetryEngine: () -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenSettings: () -> Unit,
    onChooseAmbiguousVideo: () -> Unit,
    onChooseAmbiguousPlaylist: () -> Unit,
    contentBottomPadding: PaddingValues
) {
    val palette = ShreyThemeTokens.palette
    val reducedMotion = LocalReducedMotion.current
    val density = LocalDensity.current
    val statusBarTop = with(density) { WindowInsets.statusBars.getTop(this).toDp() }
    val bottomScrollClearance = rememberShreyBottomScrollClearance(contentBottomPadding)
    val listState = rememberLazyListState()

    val isIdleLanding = uiState !is HomeUiState.Analyzing &&
        uiState !is HomeUiState.AmbiguousUrl &&
        uiState !is HomeUiState.Error

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 640.dp)
                .testTag("home_scroll_container"),
            contentPadding = PaddingValues(
                start = 20.dp,
                end = 20.dp,
                top = statusBarTop + 12.dp,
                bottom = bottomScrollClearance
            ),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // 1. Compact Monochrome Brand Header
            item(key = "home_header", contentType = "header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Shrey",
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = palette.textPrimary,
                        modifier = Modifier.testTag("shrey_wordmark")
                    )

                    ShreyIconButton(
                        icon = Icons.Outlined.Settings,
                        contentDescription = "Open Settings",
                        onClick = onOpenSettings,
                        containerColor = palette.surfacePrimary,
                        modifier = Modifier.testTag("home_settings_shortcut")
                    )
                }
            }

            // 2. Concise Editorial Headline
            item(key = "home_hero", contentType = "hero") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "Download media.",
                        style = MaterialTheme.typography.headlineMedium,
                        color = palette.textPrimary,
                        modifier = Modifier.testTag("home_hero_title")
                    )
                    Text(
                        text = "Videos, playlists, and channels.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.textSecondary
                    )
                }
            }

            // 3. Calm recovery banner ONLY if local startup genuinely failed
            if (engineState is EngineState.Failed) {
                item(key = "home_engine_recovery", contentType = "recovery") {
                    ShreySurfaceCard(
                        tone = ShreyCardTone.WarningSubtle,
                        shape = RoundedCornerShape(ShreyRadii.md),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Media tools need a quick restart",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = palette.textPrimary
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = "Tap retry to prepare Shrey on this device.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = palette.textSecondary
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            ShreySecondaryButton(
                                text = "Retry",
                                leadingIcon = Icons.Outlined.Refresh,
                                onClick = onRetryEngine,
                                containerColor = palette.surfacePrimary,
                                height = 40.dp,
                                horizontalPadding = 12.dp
                            )
                        }
                    }
                }
            }

            // 4. Sculpted Task-First Link Composer
            item(key = "home_composer", contentType = "composer") {
                ShreySurfaceCard(
                    tone = ShreyCardTone.Elevated,
                    elevation = ShreyElevation.raised,
                    shape = RoundedCornerShape(ShreyRadii.lg),
                    contentPadding = PaddingValues(14.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        ShreyUrlInput(
                            value = urlInput,
                            onValueChange = onUrlChanged,
                            placeholder = "Paste video, playlist, or channel link",
                            onPasteClick = onPasteClick,
                            onClearClick = onClearClick,
                            onSubmit = onAnalyzeClick,
                            enabled = uiState !is HomeUiState.Analyzing,
                            isError = uiState is HomeUiState.Error
                        )

                        val isAnalyzing = uiState is HomeUiState.Analyzing
                        ShreyActionButton(
                            text = if (isAnalyzing) "Analyzing…" else "Analyze Link",
                            onClick = onAnalyzeClick,
                            enabled = urlInput.isNotBlank() && !isAnalyzing,
                            loading = isAnalyzing,
                            useAccentFill = false,
                            leadingIcon = Icons.Outlined.Search,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("analyze_link_button")
                        )
                    }
                }
            }

            // 5. Dynamic State Area (Analyzing / Ambiguous / Error / Compact Capability Strip)
            item(key = "home_state_area", contentType = "state") {
                AnimatedContent(
                    targetState = uiState,
                    transitionSpec = {
                        if (reducedMotion) {
                            EnterTransition.None togetherWith ExitTransition.None
                        } else {
                            fadeIn(ShreyMotion.standardTween(180)) togetherWith
                                fadeOut(ShreyMotion.standardTween(120))
                        }
                    },
                    label = "home_landing_state_transition"
                ) { state ->
                    when (state) {
                        is HomeUiState.Analyzing -> {
                            val (title, subtitle) = when (state.detectedType) {
                                MediaSourceType.PLAYLIST ->
                                    "Inspecting playlist" to "Loading playlist cover and video catalog…"
                                MediaSourceType.CHANNEL ->
                                    "Inspecting channel" to "Loading channel profile, videos, Shorts, and streams…"
                                else ->
                                    "Inspecting video" to "Reading available resolutions, audio tracks, and subtitles…"
                            }
                            ShreySurfaceCard(
                                tone = ShreyCardTone.Elevated,
                                contentPadding = PaddingValues(20.dp),
                                modifier = Modifier.testTag("home_analyzing_card")
                            ) {
                                Text(
                                    text = title,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = palette.textPrimary
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = subtitle,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = palette.textSecondary
                                )
                                Spacer(Modifier.height(14.dp))
                                ShreyProgressBar(
                                    progressFraction = 0.35f,
                                    indeterminate = true
                                )
                            }
                        }

                        is HomeUiState.AmbiguousUrl -> {
                            AmbiguousUrlChoiceCard(
                                state = state,
                                onChooseSingleVideo = onChooseAmbiguousVideo,
                                onChoosePlaylist = onChooseAmbiguousPlaylist
                            )
                        }

                        is HomeUiState.Error -> {
                            ShreyErrorCard(
                                title = state.error.title,
                                message = state.error.userMessage,
                                actionHint = state.error.actionHint,
                                onRetry = onAnalyzeClick,
                                modifier = Modifier.testTag("home_error_card")
                            )
                        }

                        else -> {
                            HomeCapabilityStrip()
                        }
                    }
                }
            }

            // 6. Real Recent Activity (when idle and user has recent transfers)
            if (isIdleLanding && recentActivity.isNotEmpty()) {
                item(key = "home_recent_activity", contentType = "recent_activity") {
                    HomeRecentActivitySection(
                        items = recentActivity,
                        onOpenDownloads = onOpenDownloads
                    )
                }
            }
        }
    }
}

/**
 * Quiet, single-row monochrome capability strip replacing the oversized 3-row tutorial card.
 */
@Composable
private fun HomeCapabilityStrip() {
    val palette = ShreyThemeTokens.palette
    val shape = RoundedCornerShape(ShreyRadii.md)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(palette.surfacePrimary)
            .border(0.6.dp, palette.outlineSubtle, shape)
            .padding(horizontal = 12.dp, vertical = 11.dp)
            .testTag("home_empty_state"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceEvenly
    ) {
        HomeCapabilityItem(
            icon = Icons.Outlined.Movie,
            label = "Video"
        )
        Box(
            modifier = Modifier
                .width(0.75.dp)
                .height(14.dp)
                .background(palette.divider)
        )
        HomeCapabilityItem(
            icon = Icons.AutoMirrored.Outlined.PlaylistPlay,
            label = "Playlist"
        )
        Box(
            modifier = Modifier
                .width(0.75.dp)
                .height(14.dp)
                .background(palette.divider)
        )
        HomeCapabilityItem(
            icon = Icons.Outlined.Subscriptions,
            label = "Channel"
        )
    }
}

@Composable
private fun HomeCapabilityItem(
    icon: ImageVector,
    label: String
) {
    val palette = ShreyThemeTokens.palette
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = palette.textSecondary,
            modifier = Modifier.size(15.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = palette.textSecondary,
            maxLines = 1
        )
    }
}

@Composable
private fun HomeRecentActivitySection(
    items: List<DownloadItem>,
    onOpenDownloads: () -> Unit
) {
    val palette = ShreyThemeTokens.palette
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp)
            .testTag("home_recent_activity"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        ShreySectionHeader(
            title = "Recent Activity",
            trailingAction = {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(ShreyRadii.pill))
                        .clickable(role = Role.Button, onClick = onOpenDownloads)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "See all",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = palette.textPrimary
                    )
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.ArrowForward,
                        contentDescription = null,
                        tint = palette.textPrimary,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
        )

        ShreySurfaceCard(
            tone = ShreyCardTone.Elevated,
            contentPadding = PaddingValues(vertical = 6.dp)
        ) {
            items.forEachIndexed { index, item ->
                key(item.id) {
                    if (index > 0) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp)
                                .height(0.75.dp)
                                .background(palette.divider)
                        )
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onOpenDownloads)
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val thumbRequest = rememberSizedImageRequest(
                            url = item.thumbnailUrl,
                            widthDp = 60.dp,
                            heightDp = 42.dp
                        )
                        Box(
                            modifier = Modifier
                                .size(width = 60.dp, height = 42.dp)
                                .clip(RoundedCornerShape(10.dp))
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
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }

                    Spacer(Modifier.width(12.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = item.outputDisplayName ?: item.title,
                            style = MaterialTheme.typography.titleSmall,
                            color = palette.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(2.dp))
                        val meta = when {
                            item.stage.isActive -> {
                                if (item.stage == DownloadStage.DOWNLOADING && item.progressPercent > 0f) {
                                    "${item.progressPercent.roundToInt()}% · ${item.stage.label}"
                                } else {
                                    item.stage.label
                                }
                            }
                            item.stage == DownloadStage.COMPLETED -> {
                                val size = item.totalBytes?.let { " · ${Formatters.formatBytes(it)}" }.orEmpty()
                                "${item.outputContainer.uppercase()}$size"
                            }
                            else -> item.stage.label
                        }
                        Text(
                            text = meta,
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Spacer(Modifier.width(8.dp))

                    val (pillText, pillFg, pillBg) = when {
                        item.stage.isActive -> Triple("Active", palette.textPrimary, palette.surfaceElevated)
                        item.stage == DownloadStage.QUEUED -> Triple("Queued", palette.textSecondary, palette.surfaceTinted)
                        else -> Triple("Saved", palette.statusSuccess, palette.statusSuccessSoft)
                    }
                        ShreyStatusPill(
                            text = pillText,
                            textColor = pillFg,
                            backgroundColor = pillBg
                        )
                    }
                }
            }
        }
    }
}
