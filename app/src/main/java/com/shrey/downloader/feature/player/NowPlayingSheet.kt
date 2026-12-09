package com.shrey.downloader.feature.player

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.DraggableState
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.shrey.downloader.core.design.LocalReducedMotion
import com.shrey.downloader.core.design.rememberShreyHaptics
import com.shrey.downloader.core.design.rememberSizedImageRequest
import com.shrey.downloader.core.player.AudioPlaybackState
import com.shrey.downloader.core.player.AudioRepeatMode
import com.shrey.downloader.core.player.AudioTrack
import com.shrey.downloader.core.player.LyricsUiState
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.util.Locale

private enum class NowPlayingMode {
    PLAYER,
    LYRICS,
    QUEUE
}

/**
 * Structural playback state slice excluding `positionMs` so the full-screen player, artwork,
 * moving blurred backdrop, transport controls, and lyrics list incur ZERO recompositions on
 * periodic playback ticks.
 */
@Immutable
private data class PlayerStructureSnapshot(
    val queue: List<AudioTrack>,
    val currentIndex: Int,
    val currentTrack: AudioTrack?,
    val isPlaying: Boolean,
    val isBuffering: Boolean,
    val repeatMode: AudioRepeatMode,
    val shuffleEnabled: Boolean,
    val hasNext: Boolean,
    val hasPrevious: Boolean,
    val lyricsState: LyricsUiState,
    val errorMessage: String?
)

private fun AudioPlaybackState.toStructureSnapshot(): PlayerStructureSnapshot =
    PlayerStructureSnapshot(
        queue = queue,
        currentIndex = currentIndex,
        currentTrack = currentTrack,
        isPlaying = isPlaying,
        isBuffering = isBuffering,
        repeatMode = repeatMode,
        shuffleEnabled = shuffleEnabled,
        hasNext = hasNext,
        hasPrevious = hasPrevious,
        lyricsState = lyricsState,
        errorMessage = errorMessage
    )

/**
 * Full-screen Apple Music-inspired Now Playing, Synchronized Lyrics, and Queue presentation.
 *
 * Key structural guarantees:
 * - Portrait Now Playing, Lyrics, and Queue share ONE single fixed bottom playback-controls block
 *   ([SharedBottomPlaybackControls]) outside [AnimatedContent], so scrubber position, timestamps,
 *   transport controls, and bottom action buttons remain pixel-identical with zero vertical jump
 *   when switching modes.
 * - Vertical minimize drag forwards directly into the host's single unified expand/minimize
 *   transition controller (`onMinimizeDragStart` / `onMinimizeDragDelta` / `onMinimizeDragStopped`)
 *   so there are zero competing animations or snap-back jumps on release.
 */
@Composable
fun NowPlayingSheet(
    playbackStateFlow: StateFlow<AudioPlaybackState>,
    onCollapse: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onToggleRepeat: () -> Unit,
    onToggleShuffle: () -> Unit,
    onPlayQueueIndex: (Int) -> Unit,
    onRemoveFromQueue: (Int) -> Unit,
    onClearQueue: () -> Unit,
    onDismissError: () -> Unit,
    modifier: Modifier = Modifier,
    isBackEnabled: Boolean = true,
    onMinimizeDragStart: (() -> Unit)? = null,
    onMinimizeDragDelta: ((deltaPx: Float, sheetHeightPx: Float) -> Unit)? = null,
    onMinimizeDragStopped: ((velocityPxPerSec: Float, sheetHeightPx: Float) -> Unit)? = null
) {
    val structure by remember(playbackStateFlow) {
        playbackStateFlow
            .map { it.toStructureSnapshot() }
            .distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = playbackStateFlow.value.toStructureSnapshot())

    val track = structure.currentTrack ?: return
    val haptics = rememberShreyHaptics()
    val reducedMotion = LocalReducedMotion.current
    val density = LocalDensity.current
    val coroutineScope = rememberCoroutineScope()

    var activeMode by rememberSaveable { mutableStateOf(NowPlayingMode.PLAYER) }
    val ambientColors = rememberPlayerAmbientColors(artworkUri = track.artworkUri)
    var measuredSheetHeightPx by remember { mutableFloatStateOf(1f) }

    // Fallback local drag tracking only when hosted standalone without a unified transition controller
    val isExternallyDriven = onMinimizeDragDelta != null && onMinimizeDragStopped != null
    val fallbackDragOffsetPx = remember { Animatable(0f) }
    val fallbackDismissThresholdPx = remember(density) { with(density) { 128.dp.toPx() } }
    val fallbackVelocityThresholdPx = remember(density) { with(density) { 780.dp.toPx() } }

    val sheetVerticalDragState = rememberDraggableState { delta ->
        if (isExternallyDriven) {
            onMinimizeDragDelta?.invoke(delta, measuredSheetHeightPx)
        } else {
            coroutineScope.launch {
                val next = (fallbackDragOffsetPx.value + delta).coerceAtLeast(0f)
                fallbackDragOffsetPx.snapTo(next)
            }
        }
    }

    val handleDragStarted: () -> Unit = {
        onMinimizeDragStart?.invoke()
    }

    val handleDragStopped: (Float) -> Unit = { velocity ->
        if (isExternallyDriven) {
            onMinimizeDragStopped?.invoke(velocity, measuredSheetHeightPx)
        } else {
            coroutineScope.launch {
                if (fallbackDragOffsetPx.value > fallbackDismissThresholdPx || velocity > fallbackVelocityThresholdPx) {
                    haptics.tap()
                    onCollapse()
                } else if (reducedMotion) {
                    fallbackDragOffsetPx.snapTo(0f)
                } else {
                    fallbackDragOffsetPx.animateTo(
                        targetValue = 0f,
                        animationSpec = spring(
                            dampingRatio = 0.86f,
                            stiffness = Spring.StiffnessMediumLow
                        )
                    )
                }
            }
        }
    }

    BackHandler(enabled = isBackEnabled) {
        if (activeMode != NowPlayingMode.PLAYER) {
            activeMode = NowPlayingMode.PLAYER
        } else {
            onCollapse()
        }
    }

    val toggleLyrics: () -> Unit = {
        haptics.tap()
        activeMode = if (activeMode == NowPlayingMode.LYRICS) {
            NowPlayingMode.PLAYER
        } else {
            NowPlayingMode.LYRICS
        }
    }

    val toggleQueue: () -> Unit = {
        haptics.tap()
        activeMode = if (activeMode == NowPlayingMode.QUEUE) {
            NowPlayingMode.PLAYER
        } else {
            NowPlayingMode.QUEUE
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { size ->
                if (size.height > 0) {
                    measuredSheetHeightPx = size.height.toFloat()
                }
            }
            .then(
                if (isExternallyDriven) {
                    Modifier
                } else {
                    Modifier.graphicsLayer {
                        val offsetY = fallbackDragOffsetPx.value
                        val dragFrac = (offsetY / (fallbackDismissThresholdPx * 2.2f)).coerceIn(0f, 1f)
                        translationY = offsetY
                        val sc = 1f - (dragFrac * 0.045f)
                        scaleX = sc
                        scaleY = sc
                    }
                }
            )
            .testTag("now_playing_sheet")
    ) {
        // Shared full-bleed seam-free moving blurred-artwork ambient backdrop
        PlayerAmbientBackdrop(
            artworkUri = track.artworkUri,
            ambientColors = ambientColors,
            isPlaying = structure.isPlaying,
            dimIntensity = when (activeMode) {
                NowPlayingMode.PLAYER -> 0f
                NowPlayingMode.LYRICS -> 0.10f
                NowPlayingMode.QUEUE -> 0.34f
            }
        )

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            val isWideLandscape = maxWidth >= 600.dp && maxWidth > maxHeight
            val isCompactHeight = maxHeight < 640.dp
            val horizontalEdgePad = if (maxWidth < 360.dp) 20.dp else 26.dp

            if (isWideLandscape) {
                LandscapeNowPlayingLayout(
                    structure = structure,
                    track = track,
                    activeMode = activeMode,
                    playbackStateFlow = playbackStateFlow,
                    ambientColors = ambientColors,
                    reducedMotion = reducedMotion,
                    verticalDragState = sheetVerticalDragState,
                    onVerticalDragStarted = handleDragStarted,
                    onVerticalDragStopped = handleDragStopped,
                    onReturnToPlayer = {
                        haptics.tap()
                        activeMode = NowPlayingMode.PLAYER
                    },
                    onTogglePlayPause = onTogglePlayPause,
                    onSkipNext = onSkipNext,
                    onSkipPrevious = onSkipPrevious,
                    onSeekTo = onSeekTo,
                    onToggleRepeat = onToggleRepeat,
                    onToggleShuffle = onToggleShuffle,
                    onPlayQueueIndex = onPlayQueueIndex,
                    onRemoveFromQueue = onRemoveFromQueue,
                    onClearQueue = onClearQueue,
                    onDismissError = onDismissError,
                    onToggleLyrics = toggleLyrics,
                    onToggleQueue = toggleQueue
                )
            } else {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    // 1. Top region: grabber in Player mode; grabber + compact song bar in Lyrics/Queue
                    NowPlayingTopRegion(
                        track = track,
                        activeMode = activeMode,
                        onReturnToPlayer = {
                            haptics.tap()
                            activeMode = NowPlayingMode.PLAYER
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 680.dp)
                            .draggable(
                                state = sheetVerticalDragState,
                                orientation = Orientation.Vertical,
                                onDragStarted = { handleDragStarted() },
                                onDragStopped = { velocity -> handleDragStopped(velocity) }
                            )
                    )

                    PlayerErrorBanner(
                        errorMessage = structure.errorMessage,
                        onDismissError = onDismissError
                    )

                    // 2. Flexible upper stage taking ALL remaining space above the shared bottom controls
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                    ) {
                        AnimatedContent(
                            targetState = activeMode,
                            transitionSpec = {
                                if (reducedMotion) {
                                    fadeIn(snap()) togetherWith fadeOut(snap())
                                } else {
                                    (fadeIn(tween(240, easing = FastOutSlowInEasing)) +
                                        scaleIn(initialScale = 0.985f, animationSpec = tween(240))) togetherWith
                                        (fadeOut(tween(170, easing = FastOutSlowInEasing)) +
                                            scaleOut(targetScale = 0.99f, animationSpec = tween(170)))
                                }
                            },
                            label = "now_playing_mode_transition"
                        ) { mode ->
                            when (mode) {
                                NowPlayingMode.PLAYER -> {
                                    PlayerPortraitHeroStage(
                                        track = track,
                                        isPlaying = structure.isPlaying,
                                        hasNext = structure.hasNext,
                                        hasPrevious = structure.hasPrevious,
                                        ambientColors = ambientColors,
                                        reducedMotion = reducedMotion,
                                        horizontalEdgePad = horizontalEdgePad,
                                        isCompactHeight = isCompactHeight,
                                        verticalDragState = sheetVerticalDragState,
                                        onVerticalDragStarted = handleDragStarted,
                                        onVerticalDragStopped = handleDragStopped,
                                        onSkipNext = onSkipNext,
                                        onSkipPrevious = onSkipPrevious
                                    )
                                }

                                NowPlayingMode.LYRICS -> {
                                    Box(
                                        modifier = Modifier.fillMaxSize(),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        SyncedLyricsView(
                                            playbackStateFlow = playbackStateFlow,
                                            lyricsState = structure.lyricsState,
                                            trackId = track.id,
                                            ambientColors = ambientColors,
                                            onSeekTo = onSeekTo,
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .widthIn(max = 760.dp)
                                        )
                                    }
                                }

                                NowPlayingMode.QUEUE -> {
                                    Box(
                                        modifier = Modifier.fillMaxSize(),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        PlaybackQueueView(
                                            queue = structure.queue,
                                            currentIndex = structure.currentIndex,
                                            isPlaying = structure.isPlaying,
                                            shuffleEnabled = structure.shuffleEnabled,
                                            repeatMode = structure.repeatMode,
                                            ambientColors = ambientColors,
                                            onToggleShuffle = onToggleShuffle,
                                            onToggleRepeat = onToggleRepeat,
                                            onPlayIndex = onPlayQueueIndex,
                                            onRemoveIndex = onRemoveFromQueue,
                                            onClearQueue = onClearQueue,
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .widthIn(max = 680.dp)
                                                .padding(horizontal = horizontalEdgePad, vertical = 4.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // 3. ONE shared bottom playback-controls block across PLAYER, LYRICS, and QUEUE.
                    // Guaranteed pixel-identical scrubber, timestamps, transport controls, and bottom buttons.
                    SharedBottomPlaybackControls(
                        playbackStateFlow = playbackStateFlow,
                        isPlaying = structure.isPlaying,
                        isBuffering = structure.isBuffering,
                        hasPrevious = structure.hasPrevious,
                        hasNext = structure.hasNext,
                        activeMode = activeMode,
                        hasLyrics = structure.lyricsState is LyricsUiState.Available || track.hasOfflineLyrics,
                        queueCount = structure.queue.size,
                        hasActiveQueueMode = structure.shuffleEnabled || structure.repeatMode != AudioRepeatMode.OFF,
                        reducedMotion = reducedMotion,
                        horizontalEdgePad = horizontalEdgePad,
                        isCompactHeight = isCompactHeight,
                        onTogglePlayPause = onTogglePlayPause,
                        onSkipPrevious = onSkipPrevious,
                        onSkipNext = onSkipNext,
                        onSeekTo = onSeekTo,
                        onToggleLyrics = toggleLyrics,
                        onToggleQueue = toggleQueue,
                        modifier = Modifier
                            .fillMaxWidth()
                            .draggable(
                                state = sheetVerticalDragState,
                                orientation = Orientation.Vertical,
                                onDragStarted = { handleDragStarted() },
                                onDragStopped = { velocity -> handleDragStopped(velocity) }
                            )
                    )
                }
            }
        }
    }
}

@Composable
private fun PlayerErrorBanner(
    errorMessage: String?,
    onDismissError: () -> Unit
) {
    AnimatedVisibility(visible = !errorMessage.isNullOrBlank()) {
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = Color(0xCC2C1316),
            border = BorderStroke(1.dp, Color(0x66F07379)),
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 640.dp)
                .padding(horizontal = 24.dp, vertical = 6.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = errorMessage.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFFFFB4B8),
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = onDismissError) {
                    Text("Dismiss", color = Color.White)
                }
            }
        }
    }
}

/**
 * Unified bottom playback-controls section shared identically by Now Playing, Lyrics, and Queue
 * in portrait orientation. Never resizes or shifts vertically on mode switch.
 */
@Composable
private fun SharedBottomPlaybackControls(
    playbackStateFlow: StateFlow<AudioPlaybackState>,
    isPlaying: Boolean,
    isBuffering: Boolean,
    hasPrevious: Boolean,
    hasNext: Boolean,
    activeMode: NowPlayingMode,
    hasLyrics: Boolean,
    queueCount: Int,
    hasActiveQueueMode: Boolean,
    reducedMotion: Boolean,
    horizontalEdgePad: Dp,
    isCompactHeight: Boolean,
    onTogglePlayPause: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onToggleLyrics: () -> Unit,
    onToggleQueue: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 520.dp)
                .padding(horizontal = horizontalEdgePad),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(if (isCompactHeight) 6.dp else 10.dp))

            ShreyInteractiveScrubber(
                playbackStateFlow = playbackStateFlow,
                onSeekTo = onSeekTo
            )

            Spacer(Modifier.height(if (isCompactHeight) 14.dp else 22.dp))

            PrimaryTransportControls(
                isPlaying = isPlaying,
                isBuffering = isBuffering,
                hasPrevious = hasPrevious,
                hasNext = hasNext,
                reducedMotion = reducedMotion,
                onTogglePlayPause = onTogglePlayPause,
                onSkipPrevious = onSkipPrevious,
                onSkipNext = onSkipNext
            )

            Spacer(Modifier.height(if (isCompactHeight) 10.dp else 18.dp))

            NowPlayingBottomActionDock(
                activeMode = activeMode,
                hasLyrics = hasLyrics,
                queueCount = queueCount,
                hasActiveQueueMode = hasActiveQueueMode,
                onToggleLyrics = onToggleLyrics,
                onToggleQueue = onToggleQueue,
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 440.dp)
                    .padding(horizontal = 6.dp)
                    .padding(top = 2.dp, bottom = 8.dp)
            )
        }
    }
}

/**
 * Portrait hero artwork + track metadata stage sitting directly above [SharedBottomPlaybackControls].
 * Dynamically sizes the centered square album artwork to fit comfortably inside the remaining
 * upper viewport while keeping the Apple Music visual composition intact.
 */
@Composable
private fun PlayerPortraitHeroStage(
    track: AudioTrack,
    isPlaying: Boolean,
    hasNext: Boolean,
    hasPrevious: Boolean,
    ambientColors: PlayerAmbientColors,
    reducedMotion: Boolean,
    horizontalEdgePad: Dp,
    isCompactHeight: Boolean,
    verticalDragState: DraggableState,
    onVerticalDragStarted: () -> Unit,
    onVerticalDragStopped: (Float) -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit
) {
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .draggable(
                state = verticalDragState,
                orientation = Orientation.Vertical,
                onDragStarted = { onVerticalDragStarted() },
                onDragStopped = { velocity -> onVerticalDragStopped(velocity) }
            ),
        contentAlignment = Alignment.Center
    ) {
        // Reserve clean breathing room for TrackMetadataHeader (~56dp) + top/middle gaps
        val metadataAllowance = if (isCompactHeight) 78.dp else 98.dp
        val maxArtworkSize = minOf(
            maxWidth - (horizontalEdgePad * 2),
            (maxHeight - metadataAllowance).coerceAtLeast(160.dp),
            400.dp
        ).coerceAtLeast(160.dp)

        Column(
            modifier = Modifier
                .widthIn(max = 520.dp)
                .fillMaxSize()
                .padding(horizontal = horizontalEdgePad),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.weight(if (isCompactHeight) 0.30f else 0.45f))

            InteractiveArtworkStage(
                track = track,
                isPlaying = isPlaying,
                hasNext = hasNext,
                hasPrevious = hasPrevious,
                ambientColors = ambientColors,
                reducedMotion = reducedMotion,
                onSkipNext = onSkipNext,
                onSkipPrevious = onSkipPrevious,
                modifier = Modifier.size(maxArtworkSize)
            )

            Spacer(Modifier.weight(if (isCompactHeight) 0.40f else 0.65f))

            TrackMetadataHeader(track = track)

            Spacer(Modifier.height(if (isCompactHeight) 6.dp else 10.dp))
        }
    }
}

/**
 * Wide landscape / tablet two-pane layout keeping full-size transport controls consistent
 * across Now Playing, Lyrics, and Queue.
 */
@Composable
private fun LandscapeNowPlayingLayout(
    structure: PlayerStructureSnapshot,
    track: AudioTrack,
    activeMode: NowPlayingMode,
    playbackStateFlow: StateFlow<AudioPlaybackState>,
    ambientColors: PlayerAmbientColors,
    reducedMotion: Boolean,
    verticalDragState: DraggableState,
    onVerticalDragStarted: () -> Unit,
    onVerticalDragStopped: (Float) -> Unit,
    onReturnToPlayer: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onToggleRepeat: () -> Unit,
    onToggleShuffle: () -> Unit,
    onPlayQueueIndex: (Int) -> Unit,
    onRemoveFromQueue: (Int) -> Unit,
    onClearQueue: () -> Unit,
    onDismissError: () -> Unit,
    onToggleLyrics: () -> Unit,
    onToggleQueue: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        NowPlayingTopRegion(
            track = track,
            activeMode = NowPlayingMode.PLAYER,
            onReturnToPlayer = onReturnToPlayer,
            modifier = Modifier
                .fillMaxWidth()
                .draggable(
                    state = verticalDragState,
                    orientation = Orientation.Vertical,
                    onDragStarted = { onVerticalDragStarted() },
                    onDragStopped = { velocity -> onVerticalDragStopped(velocity) }
                )
        )

        PlayerErrorBanner(
            errorMessage = structure.errorMessage,
            onDismissError = onDismissError
        )

        Row(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 32.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(32.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (activeMode == NowPlayingMode.PLAYER) {
                Box(
                    modifier = Modifier
                        .weight(0.46f)
                        .fillMaxHeight()
                        .draggable(
                            state = verticalDragState,
                            orientation = Orientation.Vertical,
                            onDragStarted = { onVerticalDragStarted() },
                            onDragStopped = { velocity -> onVerticalDragStopped(velocity) }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    InteractiveArtworkStage(
                        track = track,
                        isPlaying = structure.isPlaying,
                        hasNext = structure.hasNext,
                        hasPrevious = structure.hasPrevious,
                        ambientColors = ambientColors,
                        reducedMotion = reducedMotion,
                        onSkipNext = onSkipNext,
                        onSkipPrevious = onSkipPrevious,
                        modifier = Modifier
                            .fillMaxWidth(0.90f)
                            .widthIn(max = 320.dp)
                    )
                }

                Column(
                    modifier = Modifier
                        .weight(0.54f)
                        .widthIn(max = 420.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    TrackMetadataHeader(track = track)
                    ShreyInteractiveScrubber(
                        playbackStateFlow = playbackStateFlow,
                        onSeekTo = onSeekTo
                    )
                    PrimaryTransportControls(
                        isPlaying = structure.isPlaying,
                        isBuffering = structure.isBuffering,
                        hasPrevious = structure.hasPrevious,
                        hasNext = structure.hasNext,
                        reducedMotion = reducedMotion,
                        onTogglePlayPause = onTogglePlayPause,
                        onSkipPrevious = onSkipPrevious,
                        onSkipNext = onSkipNext
                    )
                    NowPlayingBottomActionDock(
                        activeMode = activeMode,
                        hasLyrics = structure.lyricsState is LyricsUiState.Available || track.hasOfflineLyrics,
                        queueCount = structure.queue.size,
                        hasActiveQueueMode = structure.shuffleEnabled || structure.repeatMode != AudioRepeatMode.OFF,
                        onToggleLyrics = onToggleLyrics,
                        onToggleQueue = onToggleQueue,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            } else {
                // Left pane: consistent full-size metadata + scrubber + transport + dock
                Column(
                    modifier = Modifier
                        .weight(0.42f)
                        .widthIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    TrackMetadataHeader(track = track)
                    ShreyInteractiveScrubber(
                        playbackStateFlow = playbackStateFlow,
                        onSeekTo = onSeekTo
                    )
                    PrimaryTransportControls(
                        isPlaying = structure.isPlaying,
                        isBuffering = structure.isBuffering,
                        hasPrevious = structure.hasPrevious,
                        hasNext = structure.hasNext,
                        reducedMotion = reducedMotion,
                        onTogglePlayPause = onTogglePlayPause,
                        onSkipPrevious = onSkipPrevious,
                        onSkipNext = onSkipNext
                    )
                    NowPlayingBottomActionDock(
                        activeMode = activeMode,
                        hasLyrics = structure.lyricsState is LyricsUiState.Available || track.hasOfflineLyrics,
                        queueCount = structure.queue.size,
                        hasActiveQueueMode = structure.shuffleEnabled || structure.repeatMode != AudioRepeatMode.OFF,
                        onToggleLyrics = onToggleLyrics,
                        onToggleQueue = onToggleQueue,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                // Right pane: Lyrics or Queue in full height
                Box(
                    modifier = Modifier
                        .weight(0.58f)
                        .fillMaxHeight()
                ) {
                    when (activeMode) {
                        NowPlayingMode.LYRICS -> {
                            SyncedLyricsView(
                                playbackStateFlow = playbackStateFlow,
                                lyricsState = structure.lyricsState,
                                trackId = track.id,
                                ambientColors = ambientColors,
                                onSeekTo = onSeekTo,
                                modifier = Modifier.fillMaxSize()
                            )
                        }

                        NowPlayingMode.QUEUE -> {
                            PlaybackQueueView(
                                queue = structure.queue,
                                currentIndex = structure.currentIndex,
                                isPlaying = structure.isPlaying,
                                shuffleEnabled = structure.shuffleEnabled,
                                repeatMode = structure.repeatMode,
                                ambientColors = ambientColors,
                                onToggleShuffle = onToggleShuffle,
                                onToggleRepeat = onToggleRepeat,
                                onPlayIndex = onPlayQueueIndex,
                                onRemoveIndex = onRemoveFromQueue,
                                onClearQueue = onClearQueue,
                                modifier = Modifier.fillMaxSize()
                            )
                        }

                        NowPlayingMode.PLAYER -> Unit
                    }
                }
            }
        }
    }
}

@Composable
private fun NowPlayingTopRegion(
    track: AudioTrack,
    activeMode: NowPlayingMode,
    onReturnToPlayer: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.padding(top = 10.dp, bottom = if (activeMode == NowPlayingMode.PLAYER) 4.dp else 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Subtle Apple Music-style top swipe grabber
        Box(
            modifier = Modifier
                .width(38.dp)
                .height(4.5.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.34f))
        )

        if (activeMode != NowPlayingMode.PLAYER) {
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 22.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(role = Role.Button, onClick = onReturnToPlayer)
                    .padding(horizontal = 6.dp, vertical = 5.dp)
                    .testTag("now_playing_compact_track_header"),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val miniArtwork = rememberSizedImageRequest(
                    url = track.artworkUri,
                    widthDp = 46.dp,
                    heightDp = 46.dp
                )
                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.White.copy(alpha = 0.12f)),
                    contentAlignment = Alignment.Center
                ) {
                    if (miniArtwork != null) {
                        AsyncImage(
                            model = miniArtwork,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.MusicNote,
                            contentDescription = null,
                            tint = Color.White.copy(alpha = 0.72f),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(1.dp)
                ) {
                    Text(
                        text = track.title,
                        style = TextStyle(
                            fontFamily = FontFamily.SansSerif,
                            fontSize = 16.sp,
                            lineHeight = 20.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = (-0.2).sp
                        ),
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = track.artist?.takeIf { it.isNotBlank() } ?: "Shrey Audio",
                        style = TextStyle(
                            fontFamily = FontFamily.SansSerif,
                            fontSize = 14.sp,
                            lineHeight = 18.sp,
                            fontWeight = FontWeight.Normal
                        ),
                        color = Color.White.copy(alpha = 0.66f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/**
 * Large centered square album artwork with Apple Music-proportioned `12.dp` corners, deep
 * ambient elevation shadow, breathing play/pause scale, and horizontal swipe track switching.
 */
@Composable
private fun InteractiveArtworkStage(
    track: AudioTrack,
    isPlaying: Boolean,
    hasNext: Boolean,
    hasPrevious: Boolean,
    ambientColors: PlayerAmbientColors,
    reducedMotion: Boolean,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = rememberShreyHaptics()
    val density = LocalDensity.current
    val coroutineScope = rememberCoroutineScope()

    val swipeOffsetX = remember { Animatable(0f) }
    val skipThresholdPx = remember(density) { with(density) { 82.dp.toPx() } }

    // Signature Apple Music artwork breathe: full size while playing, gently recedes when paused
    val playScaleState = animateFloatAsState(
        targetValue = if (isPlaying) 1.0f else 0.82f,
        animationSpec = if (reducedMotion) {
            snap()
        } else {
            spring(dampingRatio = 0.74f, stiffness = 240f)
        },
        label = "artwork_play_scale"
    )

    val artworkElevation by animateDpAsState(
        targetValue = if (isPlaying) 24.dp else 8.dp,
        animationSpec = if (reducedMotion) snap() else tween(320, easing = FastOutSlowInEasing),
        label = "artwork_elevation"
    )

    val artworkShape = RoundedCornerShape(12.dp)

    Box(
        modifier = modifier
            .aspectRatio(1f)
            .pointerInput(track.id, hasNext, hasPrevious) {
                detectHorizontalDragGestures(
                    onHorizontalDrag = { _, dragAmount ->
                        coroutineScope.launch {
                            val current = swipeOffsetX.value
                            val draggingToNext = (current + dragAmount) < 0f
                            val canMove = if (draggingToNext) hasNext else hasPrevious
                            val resistance = if (canMove) 0.84f else 0.20f
                            val bounded = (current + dragAmount * resistance)
                                .coerceIn(-skipThresholdPx * 1.6f, skipThresholdPx * 1.6f)
                            swipeOffsetX.snapTo(bounded)
                        }
                    },
                    onDragEnd = {
                        coroutineScope.launch {
                            val offset = swipeOffsetX.value
                            when {
                                offset <= -skipThresholdPx && hasNext -> {
                                    haptics.confirm()
                                    onSkipNext()
                                }
                                offset >= skipThresholdPx && hasPrevious -> {
                                    haptics.confirm()
                                    onSkipPrevious()
                                }
                            }
                            if (reducedMotion) {
                                swipeOffsetX.snapTo(0f)
                            } else {
                                swipeOffsetX.animateTo(
                                    0f,
                                    animationSpec = spring(
                                        dampingRatio = 0.78f,
                                        stiffness = Spring.StiffnessMedium
                                    )
                                )
                            }
                        }
                    },
                    onDragCancel = {
                        coroutineScope.launch { swipeOffsetX.animateTo(0f) }
                    }
                )
            }
            .graphicsLayer {
                val sc = playScaleState.value
                scaleX = sc
                scaleY = sc
                translationX = swipeOffsetX.value
                rotationZ = (swipeOffsetX.value / (skipThresholdPx * 7.0f)).coerceIn(-3.0f, 3.0f)
            }
            .shadow(
                elevation = artworkElevation,
                shape = artworkShape,
                ambientColor = ambientColors.artworkShadow,
                spotColor = Color.Black.copy(alpha = 0.56f)
            )
            .clip(artworkShape)
            .background(Color.White.copy(alpha = 0.10f))
            .testTag("player_artwork_stage"),
        contentAlignment = Alignment.Center
    ) {
        AnimatedContent(
            targetState = track.artworkUri,
            transitionSpec = {
                if (reducedMotion) {
                    fadeIn(snap()) togetherWith fadeOut(snap())
                } else {
                    (fadeIn(tween(340, easing = FastOutSlowInEasing)) +
                        scaleIn(initialScale = 0.97f, animationSpec = tween(340))) togetherWith
                        fadeOut(tween(220, easing = FastOutSlowInEasing))
                }
            },
            label = "artwork_crossfade"
        ) { artworkUri ->
            val artworkRequest = rememberSizedImageRequest(
                url = artworkUri,
                widthDp = 400.dp,
                heightDp = 400.dp,
                crossfadeMs = 160
            )
            if (artworkRequest != null) {
                AsyncImage(
                    model = artworkRequest,
                    contentDescription = track.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.White.copy(alpha = 0.12f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MusicNote,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = 0.48f),
                        modifier = Modifier.size(80.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun TrackMetadataHeader(track: AudioTrack) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = track.title,
            style = TextStyle(
                fontFamily = FontFamily.SansSerif,
                fontSize = 21.sp,
                lineHeight = 26.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.3).sp
            ),
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("player_track_title")
        )
        Text(
            text = track.artist?.takeIf { it.isNotBlank() } ?: "Shrey Audio",
            style = TextStyle(
                fontFamily = FontFamily.SansSerif,
                fontSize = 18.sp,
                lineHeight = 23.sp,
                fontWeight = FontWeight.Normal,
                letterSpacing = (-0.1).sp
            ),
            color = Color.White.copy(alpha = 0.68f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("player_track_artist")
        )
    }
}

/**
 * Isolated thin Apple Music capsule scrubber shared identically by Now Playing, Lyrics, and Queue.
 * Collects `(positionMs, durationMs)` locally so playback updates never recompose the parent stage.
 */
@Composable
private fun ShreyInteractiveScrubber(
    playbackStateFlow: StateFlow<AudioPlaybackState>,
    onSeekTo: (Long) -> Unit
) {
    val timePair by remember(playbackStateFlow) {
        playbackStateFlow
            .map { it.positionMs to it.durationMs }
            .distinctUntilChanged()
    }.collectAsStateWithLifecycle(
        initialValue = playbackStateFlow.value.let { it.positionMs to it.durationMs }
    )

    val positionMs = timePair.first
    val durationMs = timePair.second
    val haptics = rememberShreyHaptics()
    val reducedMotion = LocalReducedMotion.current

    var isScrubbing by remember { mutableStateOf(false) }
    var scrubFraction by remember { mutableFloatStateOf(0f) }
    var trackWidthPx by remember { mutableFloatStateOf(1f) }
    var showRemaining by rememberSaveable { mutableStateOf(true) }

    val safeDuration = durationMs.coerceAtLeast(0L)
    val liveFraction = if (safeDuration > 0L) {
        (positionMs.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    val activeFraction = if (isScrubbing) scrubFraction else liveFraction
    val displayedPositionMs = if (isScrubbing) {
        (scrubFraction * safeDuration).toLong()
    } else {
        positionMs
    }

    val barHeight by animateDpAsState(
        targetValue = if (isScrubbing) 9.5.dp else 5.5.dp,
        animationSpec = if (reducedMotion) snap() else spring(stiffness = Spring.StiffnessMedium),
        label = "scrubber_height"
    )

    val fillColor by animateColorAsState(
        targetValue = if (isScrubbing) Color.White else Color.White.copy(alpha = 0.84f),
        animationSpec = if (reducedMotion) snap() else tween(140),
        label = "scrubber_fill"
    )

    val timeStyle = remember {
        TextStyle(
            fontFamily = FontFamily.SansSerif,
            fontSize = 12.sp,
            lineHeight = 15.sp,
            fontWeight = FontWeight.Medium,
            fontFeatureSettings = "tnum"
        )
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(28.dp)
                .onSizeChanged { size -> trackWidthPx = size.width.toFloat().coerceAtLeast(1f) }
                .pointerInput(safeDuration) {
                    if (safeDuration <= 0L) return@pointerInput
                    detectTapGestures { offset ->
                        val frac = (offset.x / trackWidthPx).coerceIn(0f, 1f)
                        haptics.tap()
                        onSeekTo((frac * safeDuration).toLong())
                    }
                }
                .pointerInput(safeDuration) {
                    if (safeDuration <= 0L) return@pointerInput
                    detectHorizontalDragGestures(
                        onDragStart = { startOffset ->
                            isScrubbing = true
                            scrubFraction = (startOffset.x / trackWidthPx).coerceIn(0f, 1f)
                            haptics.tap()
                        },
                        onHorizontalDrag = { change, _ ->
                            scrubFraction = (change.position.x / trackWidthPx).coerceIn(0f, 1f)
                        },
                        onDragEnd = {
                            onSeekTo((scrubFraction * safeDuration).toLong())
                            isScrubbing = false
                        },
                        onDragCancel = {
                            isScrubbing = false
                        }
                    )
                }
                .semantics {
                    contentDescription = "Playback timeline"
                    stateDescription = "${formatPlaybackTime(displayedPositionMs)} of ${formatPlaybackTime(safeDuration)}"
                }
                .testTag("player_scrubber"),
            contentAlignment = Alignment.CenterStart
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(barHeight)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.24f))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(activeFraction.coerceIn(0f, 1f))
                        .fillMaxHeight()
                        .clip(CircleShape)
                        .background(fillColor)
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = formatPlaybackTime(displayedPositionMs),
                style = timeStyle,
                color = if (isScrubbing) Color.White else Color.White.copy(alpha = 0.56f)
            )

            val trailingTime = when {
                safeDuration <= 0L -> "--:--"
                showRemaining -> "-${formatPlaybackTime((safeDuration - displayedPositionMs).coerceAtLeast(0L))}"
                else -> formatPlaybackTime(safeDuration)
            }
            Text(
                text = trailingTime,
                style = timeStyle,
                color = Color.White.copy(alpha = 0.56f),
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable(role = Role.Button) { showRemaining = !showRemaining }
                    .semantics {
                        contentDescription = if (showRemaining) {
                            "Time remaining $trailingTime. Tap to show total duration."
                        } else {
                            "Total duration $trailingTime. Tap to show remaining time."
                        }
                    }
                    .padding(horizontal = 2.dp, vertical = 1.dp)
            )
        }
    }
}

/**
 * Apple Music-proportioned large pure-white borderless transport controls shared identically
 * by Now Playing, Lyrics, and Queue.
 */
@Composable
private fun PrimaryTransportControls(
    isPlaying: Boolean,
    isBuffering: Boolean,
    hasPrevious: Boolean,
    hasNext: Boolean,
    reducedMotion: Boolean,
    onTogglePlayPause: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit
) {
    val haptics = rememberShreyHaptics()

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically
    ) {
        AppleTransportPressTarget(
            enabled = hasPrevious,
            reducedMotion = reducedMotion,
            hitSize = 68.dp,
            contentDescription = "Previous track",
            onClick = {
                haptics.tap()
                onSkipPrevious()
            },
            modifier = Modifier.testTag("player_previous_button")
        ) {
            PlayerDoubleArrowGlyph(
                isForward = false,
                color = if (hasPrevious) Color.White else Color.White.copy(alpha = 0.30f),
                modifier = Modifier.size(40.dp)
            )
        }

        AppleTransportPressTarget(
            enabled = true,
            reducedMotion = reducedMotion,
            hitSize = 78.dp,
            contentDescription = if (isPlaying) "Pause" else "Play",
            onClick = {
                haptics.confirm()
                onTogglePlayPause()
            },
            modifier = Modifier.testTag("player_play_pause_button")
        ) {
            if (isBuffering) {
                CircularProgressIndicator(
                    strokeWidth = 3.dp,
                    color = Color.White,
                    modifier = Modifier.size(34.dp)
                )
            } else {
                PlayerPlayPauseGlyph(
                    isPlaying = isPlaying,
                    color = Color.White,
                    modifier = Modifier.size(46.dp)
                )
            }
        }

        AppleTransportPressTarget(
            enabled = hasNext,
            reducedMotion = reducedMotion,
            hitSize = 68.dp,
            contentDescription = "Next track",
            onClick = {
                haptics.tap()
                onSkipNext()
            },
            modifier = Modifier.testTag("player_next_button")
        ) {
            PlayerDoubleArrowGlyph(
                isForward = true,
                color = if (hasNext) Color.White else Color.White.copy(alpha = 0.30f),
                modifier = Modifier.size(40.dp)
            )
        }
    }
}

@Composable
private fun AppleTransportPressTarget(
    enabled: Boolean,
    reducedMotion: Boolean,
    hitSize: Dp,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scaleState = animateFloatAsState(
        targetValue = if (isPressed && enabled) 0.84f else 1f,
        animationSpec = if (reducedMotion) snap() else spring(dampingRatio = 0.68f, stiffness = 520f),
        label = "apple_transport_scale"
    )
    val haloAlphaState = animateFloatAsState(
        targetValue = if (isPressed && enabled) 0.16f else 0f,
        animationSpec = if (reducedMotion) snap() else tween(120),
        label = "apple_transport_halo"
    )

    Box(
        modifier = modifier
            .size(hitSize)
            .clip(CircleShape)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick
            )
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = haloAlphaState.value }
                .background(Color.White, CircleShape)
        )
        Box(
            modifier = Modifier.graphicsLayer {
                val sc = scaleState.value
                scaleX = sc
                scaleY = sc
            },
            contentAlignment = Alignment.Center
        ) {
            content()
        }
    }
}

@Composable
private fun NowPlayingBottomActionDock(
    activeMode: NowPlayingMode,
    hasLyrics: Boolean,
    queueCount: Int,
    hasActiveQueueMode: Boolean,
    onToggleLyrics: () -> Unit,
    onToggleQueue: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.SpaceAround,
        verticalAlignment = Alignment.CenterVertically
    ) {
        BottomUtilityGlyphButton(
            active = activeMode == NowPlayingMode.LYRICS,
            showSubtleDot = hasLyrics && activeMode != NowPlayingMode.LYRICS,
            contentDescription = if (activeMode == NowPlayingMode.LYRICS) "Hide lyrics" else "Show lyrics",
            onClick = onToggleLyrics,
            modifier = Modifier.testTag("now_playing_tab_lyrics")
        ) { tint ->
            AppleLyricsQuoteBubbleGlyph(
                color = tint,
                modifier = Modifier.size(22.dp)
            )
        }

        BottomUtilityGlyphButton(
            active = activeMode == NowPlayingMode.QUEUE,
            showSubtleDot = (hasActiveQueueMode || queueCount > 1) && activeMode != NowPlayingMode.QUEUE,
            contentDescription = if (activeMode == NowPlayingMode.QUEUE) {
                "Hide playback queue"
            } else {
                "Show playback queue ($queueCount tracks)"
            },
            onClick = onToggleQueue,
            modifier = Modifier.testTag("now_playing_tab_queue")
        ) { tint ->
            AppleQueueListGlyph(
                color = tint,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}

@Composable
private fun BottomUtilityGlyphButton(
    active: Boolean,
    showSubtleDot: Boolean,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    glyph: @Composable (Color) -> Unit
) {
    val bgColor = if (active) Color.White.copy(alpha = 0.22f) else Color.Transparent
    val tint = if (active) Color.White else Color.White.copy(alpha = 0.64f)

    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(10.dp))
            .background(bgColor)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { this.contentDescription = contentDescription }
            .padding(horizontal = 16.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            glyph(tint)
            // Keep identical button height whether the subtle indicator dot is shown or hidden
            Box(
                modifier = Modifier
                    .size(3.5.dp)
                    .clip(CircleShape)
                    .background(
                        if (showSubtleDot) Color.White.copy(alpha = 0.52f) else Color.Transparent
                    )
            )
        }
    }
}

/**
 * Custom rounded-geometry Play / Pause glyph with cached [Path] geometry (zero per-frame Path
 * allocations). Shared by both [NowPlayingSheet] and [ShreyMiniPlayerBar].
 */
@Composable
internal fun PlayerPlayPauseGlyph(
    isPlaying: Boolean,
    color: Color,
    modifier: Modifier = Modifier
) {
    Spacer(
        modifier = modifier.drawWithCache {
            val w = size.width
            val h = size.height
            if (isPlaying) {
                val barW = w * 0.26f
                val barH = h * 0.80f
                val gap = w * 0.17f
                val top = (h - barH) * 0.5f
                val left1 = (w - (barW * 2f + gap)) * 0.5f
                val left2 = left1 + barW + gap
                val r = CornerRadius(barW * 0.24f, barW * 0.24f)
                val barSize = Size(barW, barH)
                val tl1 = Offset(left1, top)
                val tl2 = Offset(left2, top)
                onDrawBehind {
                    drawRoundRect(color = color, topLeft = tl1, size = barSize, cornerRadius = r)
                    drawRoundRect(color = color, topLeft = tl2, size = barSize, cornerRadius = r)
                }
            } else {
                val triPath = buildRoundedTrianglePath(
                    ax = w * 0.22f,
                    ay = h * 0.13f,
                    bx = w * 0.87f,
                    by = h * 0.50f,
                    cx = w * 0.22f,
                    cy = h * 0.87f,
                    cornerFrac = 0.11f
                )
                onDrawBehind {
                    drawPath(path = triPath, color = color)
                }
            }
        }
    )
}

/**
 * Custom rounded double-triangle Rewind (`<<`) / Fast-Forward (`>>`) glyph with cached [Path]
 * geometry. Shared by [NowPlayingSheet] and [ShreyMiniPlayerBar].
 */
@Composable
internal fun PlayerDoubleArrowGlyph(
    isForward: Boolean,
    color: Color,
    modifier: Modifier = Modifier
) {
    Spacer(
        modifier = modifier.drawWithCache {
            val w = size.width
            val h = size.height
            val topY = h * 0.22f
            val midY = h * 0.50f
            val botY = h * 0.78f
            val pathA: Path
            val pathB: Path
            if (isForward) {
                pathA = buildRoundedTrianglePath(
                    ax = w * 0.06f, ay = topY,
                    bx = w * 0.51f, by = midY,
                    cx = w * 0.06f, cy = botY,
                    cornerFrac = 0.12f
                )
                pathB = buildRoundedTrianglePath(
                    ax = w * 0.49f, ay = topY,
                    bx = w * 0.94f, by = midY,
                    cx = w * 0.49f, cy = botY,
                    cornerFrac = 0.12f
                )
            } else {
                pathA = buildRoundedTrianglePath(
                    ax = w * 0.94f, ay = topY,
                    bx = w * 0.49f, by = midY,
                    cx = w * 0.94f, cy = botY,
                    cornerFrac = 0.12f
                )
                pathB = buildRoundedTrianglePath(
                    ax = w * 0.51f, ay = topY,
                    bx = w * 0.06f, by = midY,
                    cx = w * 0.51f, cy = botY,
                    cornerFrac = 0.12f
                )
            }
            onDrawBehind {
                drawPath(path = pathA, color = color)
                drawPath(path = pathB, color = color)
            }
        }
    )
}

private fun buildRoundedTrianglePath(
    ax: Float,
    ay: Float,
    bx: Float,
    by: Float,
    cx: Float,
    cy: Float,
    cornerFrac: Float
): Path {
    fun lerp(v1: Float, v2: Float, t: Float) = v1 + (v2 - v1) * t
    return Path().apply {
        moveTo(lerp(ax, bx, cornerFrac), lerp(ay, by, cornerFrac))
        lineTo(lerp(bx, ax, cornerFrac), lerp(by, ay, cornerFrac))
        quadraticTo(bx, by, lerp(bx, cx, cornerFrac), lerp(by, cy, cornerFrac))
        lineTo(lerp(cx, bx, cornerFrac), lerp(cy, by, cornerFrac))
        quadraticTo(cx, cy, lerp(cx, ax, cornerFrac), lerp(cy, ay, cornerFrac))
        lineTo(lerp(ax, cx, cornerFrac), lerp(ay, cy, cornerFrac))
        quadraticTo(ax, ay, lerp(ax, bx, cornerFrac), lerp(ay, by, cornerFrac))
        close()
    }
}

@Composable
private fun AppleLyricsQuoteBubbleGlyph(
    color: Color,
    modifier: Modifier = Modifier
) {
    Spacer(
        modifier = modifier.drawWithCache {
            val w = size.width
            val h = size.height
            val stroke = Stroke(width = w * 0.085f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            val bodyH = h * 0.72f
            val r = w * 0.18f
            val bubble = Path().apply {
                moveTo(w * 0.12f + r, h * 0.10f)
                lineTo(w * 0.88f - r, h * 0.10f)
                quadraticTo(w * 0.88f, h * 0.10f, w * 0.88f, h * 0.10f + r)
                lineTo(w * 0.88f, bodyH - r)
                quadraticTo(w * 0.88f, bodyH, w * 0.88f - r, bodyH)
                lineTo(w * 0.44f, bodyH)
                lineTo(w * 0.25f, h * 0.90f)
                lineTo(w * 0.27f, bodyH)
                lineTo(w * 0.12f + r, bodyH)
                quadraticTo(w * 0.12f, bodyH, w * 0.12f, bodyH - r)
                lineTo(w * 0.12f, h * 0.10f + r)
                quadraticTo(w * 0.12f, h * 0.10f, w * 0.12f + r, h * 0.10f)
                close()
            }
            val dotR = w * 0.072f
            val qY = h * 0.37f
            val q1X = w * 0.39f
            val q2X = w * 0.61f
            val tailStroke = w * 0.07f
            val q1Center = Offset(q1X, qY)
            val q1Start = Offset(q1X + dotR * 0.45f, qY + dotR * 0.2f)
            val q1End = Offset(q1X - dotR * 0.35f, qY + dotR * 1.9f)
            val q2Center = Offset(q2X, qY)
            val q2Start = Offset(q2X + dotR * 0.45f, qY + dotR * 0.2f)
            val q2End = Offset(q2X - dotR * 0.35f, qY + dotR * 1.9f)

            onDrawBehind {
                drawPath(path = bubble, color = color, style = stroke)
                drawCircle(color = color, radius = dotR, center = q1Center)
                drawLine(
                    color = color,
                    start = q1Start,
                    end = q1End,
                    strokeWidth = tailStroke,
                    cap = StrokeCap.Round
                )
                drawCircle(color = color, radius = dotR, center = q2Center)
                drawLine(
                    color = color,
                    start = q2Start,
                    end = q2End,
                    strokeWidth = tailStroke,
                    cap = StrokeCap.Round
                )
            }
        }
    )
}

@Composable
private fun AppleQueueListGlyph(
    color: Color,
    modifier: Modifier = Modifier
) {
    Spacer(
        modifier = modifier.drawWithCache {
            val w = size.width
            val h = size.height
            val strokeW = h * 0.095f
            val dotR = h * 0.068f
            val ys = floatArrayOf(h * 0.24f, h * 0.50f, h * 0.76f)
            val dotX = w * 0.17f
            val startX = w * 0.35f
            val endX = w * 0.88f

            onDrawBehind {
                for (y in ys) {
                    drawCircle(color = color, radius = dotR, center = Offset(dotX, y))
                    drawLine(
                        color = color,
                        start = Offset(startX, y),
                        end = Offset(endX, y),
                        strokeWidth = strokeW,
                        cap = StrokeCap.Round
                    )
                }
            }
        }
    )
}

internal fun formatPlaybackTime(millis: Long): String {
    val totalSeconds = (millis.coerceAtLeast(0L) / 1000L)
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        String.format(Locale.ROOT, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.ROOT, "%d:%02d", minutes, seconds)
    }
}
