package com.shrey.downloader.feature.video

import android.content.Context
import android.content.res.Configuration
import android.graphics.SurfaceTexture
import android.os.Build
import android.view.SurfaceView
import android.view.TextureView
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shrey.downloader.core.design.LocalReducedMotion
import com.shrey.downloader.core.design.LocalShreyGlassBackdrop
import com.shrey.downloader.core.design.LocalShreyGlassOverlayHost
import com.shrey.downloader.core.design.ShreyBackdropCaptureMode
import com.shrey.downloader.core.design.ShreyGlassOverlayHost
import com.shrey.downloader.core.design.ShreySansFamily
import com.shrey.downloader.core.design.rememberShreyGlassBackdropState
import com.shrey.downloader.core.design.rememberShreyGlassOverlayHostState
import com.shrey.downloader.core.design.rememberShreyHaptics
import com.shrey.downloader.core.design.shreyGlassBackdropSource
import com.shrey.downloader.core.video.VideoAspectMode
import com.shrey.downloader.core.video.VideoDetailsInfo
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private const val CONTROLS_AUTO_HIDE_MS = 3_200L
private const val LOCK_HINT_AUTO_HIDE_MS = 2_600L
private const val DOUBLE_TAP_SEEK_MS = 10_000L
private const val DOUBLE_TAP_FEEDBACK_HOLD_MS = 750L
private const val HUD_BADGE_HOLD_MS = 1_100L
private const val MIN_ZOOM_SCALE = 1.0f
private const val MAX_ZOOM_SCALE = 3.0f

@Composable
fun ShreyVideoPlayerScreen(
    viewModel: VideoPlayerViewModel,
    onBack: () -> Unit,
    onToggleOrientation: () -> Unit,
    onOpenExternal: () -> Unit,
    onControlsVisibilityChanged: (Boolean) -> Unit,
    onKeepScreenOnChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val haptics = rememberShreyHaptics()
    val reducedMotion = LocalReducedMotion.current
    val configuration = LocalConfiguration.current
    val density = LocalDensity.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    var controlsVisible by remember { mutableStateOf(true) }
    var isScrubbing by remember { mutableStateOf(false) }
    var isMoreMenuOpen by remember { mutableStateOf(false) }
    var activePanel by remember { mutableStateOf<VideoPlayerPanel?>(null) }
    var lastNonNullPanel by remember { mutableStateOf<VideoPlayerPanel?>(null) }
    LaunchedEffect(activePanel) {
        if (activePanel != null) {
            lastNonNullPanel = activePanel
        }
    }
    var showUnlockPill by remember { mutableStateOf(false) }
    var interactionTick by remember { mutableIntStateOf(0) }

    // Pinch-zoom & pan state (stable holders reset cleanly when switching videos)
    var zoomScale by remember { mutableFloatStateOf(1f) }
    var panOffsetX by remember { mutableFloatStateOf(0f) }
    var panOffsetY by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(state.currentIndex) {
        zoomScale = 1f
        panOffsetX = 0f
        panOffsetY = 0f
    }

    // Double-tap seek feedback state
    var doubleTapSeekDeltaSec by remember { mutableIntStateOf(0) }
    var doubleTapSeekNonce by remember { mutableIntStateOf(0) }

    // Transient HUD badge (Fit / Fill / Zoom / Speed)
    var hudMessage by remember { mutableStateOf<String?>(null) }
    var hudNonce by remember { mutableIntStateOf(0) }

    fun bumpInteraction() {
        interactionTick++
    }

    fun showHud(text: String) {
        hudMessage = text
        hudNonce++
    }

    // Keep screen awake whenever video is playing or buffering
    LaunchedEffect(state.isPlaying, state.isBuffering) {
        onKeepScreenOnChanged(state.isPlaying || state.isBuffering)
    }

    // Synchronize system bars with player overlay visibility
    LaunchedEffect(controlsVisible, state.isLocked, activePanel) {
        val showSystemBars = (!state.isLocked && controlsVisible) || activePanel != null
        onControlsVisibilityChanged(showSystemBars)
    }

    // Auto-hide controls cleanly during active playback
    LaunchedEffect(
        controlsVisible,
        state.isPlaying,
        state.isEnded,
        state.isLocked,
        state.errorMessage,
        isScrubbing,
        isMoreMenuOpen,
        activePanel,
        interactionTick
    ) {
        if (controlsVisible &&
            state.isPlaying &&
            !state.isEnded &&
            !state.isLocked &&
            state.errorMessage == null &&
            !isScrubbing &&
            !isMoreMenuOpen &&
            activePanel == null
        ) {
            delay(CONTROLS_AUTO_HIDE_MS)
            controlsVisible = false
        }
    }

    // Auto-hide unlock pill when screen is locked
    LaunchedEffect(state.isLocked, showUnlockPill, interactionTick) {
        if (state.isLocked && showUnlockPill) {
            delay(LOCK_HINT_AUTO_HIDE_MS)
            showUnlockPill = false
        }
    }

    // Auto-clear double-tap seek indicator
    LaunchedEffect(doubleTapSeekNonce) {
        if (doubleTapSeekDeltaSec != 0) {
            delay(DOUBLE_TAP_FEEDBACK_HOLD_MS)
            doubleTapSeekDeltaSec = 0
        }
    }

    // Auto-clear transient HUD badge
    LaunchedEffect(hudNonce) {
        if (hudMessage != null) {
            delay(HUD_BADGE_HOLD_MS)
            hudMessage = null
        }
    }

    // Reveal controls automatically when playback completes
    LaunchedEffect(state.isEnded) {
        if (state.isEnded && !state.isLocked) {
            controlsVisible = true
        }
    }

    // Graceful Back handling: close modal panel -> warn if locked -> exit player
    BackHandler {
        when {
            activePanel != null -> {
                activePanel = null
                bumpInteraction()
            }
            state.isLocked -> {
                showUnlockPill = true
                bumpInteraction()
            }
            else -> onBack()
        }
    }

    val view = LocalView.current
    val useLiveVideoBackdrop = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
        view.isHardwareAccelerated &&
        !state.isHdrVideo
    val videoBackdropState = rememberShreyGlassBackdropState(
        enabled = useLiveVideoBackdrop,
        initialContentReady = state.hasRenderedFirstFrame
    )
    val videoOverlayHostState = rememberShreyGlassOverlayHostState()

    val showMainControls = controlsVisible && !state.isLocked && state.errorMessage == null
    val captureVideoBackdrop = useLiveVideoBackdrop && (
        showMainControls ||
            activePanel != null ||
            isMoreMenuOpen ||
            videoOverlayHostState.isBackdropNeeded ||
            (state.isLocked && showUnlockPill) ||
            doubleTapSeekDeltaSec != 0 ||
            !hudMessage.isNullOrBlank() ||
            !state.errorMessage.isNullOrBlank()
        )
    val currentCaptureVideoBackdrop by rememberUpdatedState(captureVideoBackdrop)

    // Reset pre-first-frame frost cleanly only when switching to a different video item
    LaunchedEffect(state.currentIndex, videoBackdropState) {
        if (!state.hasRenderedFirstFrame) {
            videoBackdropState?.setContentFrameReady(false)
        }
    }

    // As soon as ExoPlayer renders frame 1 (or layout/rotation/zoom settles), mark the backdrop
    // ready and perform a frame-synced recapture so live GPU blur appears immediately (~16ms).
    LaunchedEffect(
        captureVideoBackdrop,
        state.hasRenderedFirstFrame,
        state.videoWidth,
        state.videoHeight,
        isLandscape,
        videoBackdropState
    ) {
        if (state.hasRenderedFirstFrame) {
            videoBackdropState?.setContentFrameReady(true)
        }
        if (captureVideoBackdrop && videoBackdropState != null) {
            videoBackdropState.requestRecapture(force = true)
            withFrameNanos { }
            videoBackdropState.requestRecapture(force = true)
        }
    }

    // Dismiss anchored overflow menu if controls hide or a modal panel opens
    LaunchedEffect(showMainControls, activePanel) {
        if ((!showMainControls || activePanel != null) && videoOverlayHostState.isOverlayVisible) {
            videoOverlayHostState.dismissActive()
        }
    }

    // Ensure paused, seeked, zoomed, or aspect-changed frames immediately refresh blurred overlays
    LaunchedEffect(
        captureVideoBackdrop,
        state.isPlaying,
        state.positionMs,
        state.currentIndex,
        state.aspectMode,
        zoomScale,
        panOffsetX,
        panOffsetY
    ) {
        if (captureVideoBackdrop) {
            videoBackdropState?.requestRecapture(force = true)
        }
    }

    val currentIsLocked by rememberUpdatedState(state.isLocked)
    val currentZoomScale by rememberUpdatedState(zoomScale)
    val currentError by rememberUpdatedState(state.errorMessage)

    CompositionLocalProvider(
        LocalShreyGlassBackdrop provides videoBackdropState,
        LocalShreyGlassOverlayHost provides videoOverlayHostState
    ) {
    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
            .clipToBounds()
            .testTag("video_player_root")
    ) {
        val viewportWidthPx = constraints.maxWidth.toFloat().coerceAtLeast(1f)
        val viewportHeightPx = constraints.maxHeight.toFloat().coerceAtLeast(1f)
        val videoAspect = state.videoAspectRatio
        val viewportAspect = viewportWidthPx / viewportHeightPx

        // Compute base video surface geometry for FIT vs FILL (native hardware scaling)
        val (baseWidthPx, baseHeightPx) = when (state.aspectMode) {
            VideoAspectMode.FIT -> {
                if (viewportAspect > videoAspect) {
                    (viewportHeightPx * videoAspect) to viewportHeightPx
                } else {
                    viewportWidthPx to (viewportWidthPx / videoAspect)
                }
            }
            VideoAspectMode.FILL -> {
                if (viewportAspect > videoAspect) {
                    viewportWidthPx to (viewportWidthPx / videoAspect)
                } else {
                    (viewportHeightPx * videoAspect) to viewportHeightPx
                }
            }
        }

        val targetWidthPx = (baseWidthPx * zoomScale).coerceAtLeast(1f)
        val targetHeightPx = (baseHeightPx * zoomScale).coerceAtLeast(1f)
        val maxPanX = ((targetWidthPx - viewportWidthPx) * 0.5f).coerceAtLeast(0f)
        val maxPanY = ((targetHeightPx - viewportHeightPx) * 0.5f).coerceAtLeast(0f)
        val clampedPanX = panOffsetX.coerceIn(-maxPanX, maxPanX)
        val clampedPanY = panOffsetY.coerceIn(-maxPanY, maxPanY)

        val targetWidthDp = with(density) { targetWidthPx.toDp() }
        val targetHeightDp = with(density) { targetHeightPx.toDp() }

        val currentBaseWidthPx by rememberUpdatedState(baseWidthPx)
        val currentBaseHeightPx by rememberUpdatedState(baseHeightPx)
        val currentViewportWidthPx by rememberUpdatedState(viewportWidthPx)
        val currentViewportHeightPx by rememberUpdatedState(viewportHeightPx)
        val currentMaxPanX by rememberUpdatedState(maxPanX)
        val currentMaxPanY by rememberUpdatedState(maxPanY)
        val currentAspectMode by rememberUpdatedState(state.aspectMode)

        // Layer 1: Adaptive hardware video surface.
        // Uses TextureView for SDR on API 31+ so Shrey's GPU RenderEffect pipeline can genuinely
        // blur and refract live video pixels behind overlays (zero overhead while hidden).
        // Automatically falls back to SurfaceView for HDR10/HLG streams or API < 31 / non-HW.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .clipToBounds()
                .shreyGlassBackdropSource(
                    state = videoBackdropState,
                    active = captureVideoBackdrop,
                    captureMode = ShreyBackdropCaptureMode.FULL_VIEWPORT
                ),
            contentAlignment = Alignment.Center
        ) {
            VideoSurfaceStage(
                viewModel = viewModel,
                useTextureView = useLiveVideoBackdrop,
                onVideoFrameUpdated = { isVideoFrame ->
                    val wasReady = videoBackdropState?.hasContentFrame == true
                    if (isVideoFrame) {
                        videoBackdropState?.setContentFrameReady(true)
                    }
                    if (currentCaptureVideoBackdrop) {
                        videoBackdropState?.requestRecapture(force = isVideoFrame && !wasReady)
                    }
                },
                modifier = Modifier
                    .requiredSize(width = targetWidthDp, height = targetHeightDp)
                    .offset { IntOffset(clampedPanX.roundToInt(), clampedPanY.roundToInt()) }
            )
        }

        // Layer 2: Gesture surface (single-tap, double-tap ±10s, two-finger pinch-zoom & zoomed pan)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectTapGestures(
                        onTap = {
                            if (currentError != null) return@detectTapGestures
                            if (currentIsLocked) {
                                showUnlockPill = !showUnlockPill
                                bumpInteraction()
                            } else {
                                controlsVisible = !controlsVisible
                                if (controlsVisible) bumpInteraction()
                            }
                        },
                        onDoubleTap = { offset ->
                            if (currentIsLocked || currentError != null) return@detectTapGestures
                            val width = size.width.toFloat().coerceAtLeast(1f)
                            val frac = offset.x / width
                            when {
                                frac < 0.42f -> {
                                    haptics.tap()
                                    viewModel.seekBy(-DOUBLE_TAP_SEEK_MS)
                                    doubleTapSeekDeltaSec = if (doubleTapSeekDeltaSec < 0) {
                                        doubleTapSeekDeltaSec - 10
                                    } else {
                                        -10
                                    }
                                    doubleTapSeekNonce++
                                    bumpInteraction()
                                }
                                frac > 0.58f -> {
                                    haptics.tap()
                                    viewModel.seekBy(DOUBLE_TAP_SEEK_MS)
                                    doubleTapSeekDeltaSec = if (doubleTapSeekDeltaSec > 0) {
                                        doubleTapSeekDeltaSec + 10
                                    } else {
                                        10
                                    }
                                    doubleTapSeekNonce++
                                    bumpInteraction()
                                }
                                else -> {
                                    haptics.confirm()
                                    viewModel.togglePlayPause()
                                    bumpInteraction()
                                }
                            }
                        }
                    )
                }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        var didTransform = false
                        do {
                            val event = awaitPointerEvent()
                            val pressedCount = event.changes.count { it.pressed }
                            if (currentIsLocked || currentError != null) continue

                            if (pressedCount >= 2) {
                                val zoomChange = event.calculateZoom()
                                val panChange = event.calculatePan()
                                if (abs(zoomChange - 1f) > 0.005f || panChange != androidx.compose.ui.geometry.Offset.Zero) {
                                    didTransform = true
                                    val nextScale = (currentZoomScale * zoomChange)
                                        .coerceIn(MIN_ZOOM_SCALE, MAX_ZOOM_SCALE)
                                    zoomScale = nextScale
                                    if (nextScale <= 1.02f) {
                                        panOffsetX = 0f
                                        panOffsetY = 0f
                                    } else {
                                        val liveMaxX = ((currentBaseWidthPx * nextScale - currentViewportWidthPx) * 0.5f).coerceAtLeast(0f)
                                        val liveMaxY = ((currentBaseHeightPx * nextScale - currentViewportHeightPx) * 0.5f).coerceAtLeast(0f)
                                        panOffsetX = (panOffsetX + panChange.x).coerceIn(-liveMaxX, liveMaxX)
                                        panOffsetY = (panOffsetY + panChange.y).coerceIn(-liveMaxY, liveMaxY)
                                    }
                                    showHud(
                                        if (nextScale <= 1.03f) {
                                            currentAspectMode.label
                                        } else {
                                            String.format(Locale.US, "Zoom %.1f×", nextScale)
                                        }
                                    )
                                    event.changes.forEach { it.consume() }
                                }
                            } else if (pressedCount == 1 && currentZoomScale > 1.04f) {
                                val panChange = event.calculatePan()
                                if (abs(panChange.x) > 1.5f || abs(panChange.y) > 1.5f) {
                                    didTransform = true
                                    panOffsetX = (panOffsetX + panChange.x).coerceIn(-currentMaxPanX, currentMaxPanX)
                                    panOffsetY = (panOffsetY + panChange.y).coerceIn(-currentMaxPanY, currentMaxPanY)
                                    event.changes.forEach { it.consume() }
                                }
                            }
                        } while (event.changes.any { it.pressed })

                        if (didTransform && zoomScale < 1.06f) {
                            zoomScale = 1f
                            panOffsetX = 0f
                            panOffsetY = 0f
                        }
                    }
                }
        )

        // Layer 3: Decoded Subtitle Cues (smoothly clears lower control bar when visible)
        if (state.activeCues.isNotEmpty() && state.errorMessage == null) {
            val subtitleBottomPadding by animateDpAsState(
                targetValue = if (controlsVisible && !state.isLocked) 104.dp else 24.dp,
                animationSpec = if (reducedMotion) snap() else tween(200, easing = FastOutSlowInEasing),
                label = "video_subtitle_clearance"
            )
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .displayCutoutPadding()
                    .padding(start = 24.dp, end = 24.dp, bottom = subtitleBottomPadding)
                    .widthIn(max = 640.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xB808090D))
                        .padding(horizontal = 14.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = state.activeCues.joinToString("\n"),
                        style = MaterialTheme.typography.bodyLarge.copy(
                            fontFamily = ShreySansFamily,
                            fontWeight = FontWeight.Medium,
                            fontSize = if (isLandscape) 16.sp else 14.5.sp,
                            lineHeight = if (isLandscape) 22.sp else 20.sp
                        ),
                        color = Color.White,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.testTag("video_player_subtitles")
                    )
                }
            }
        }

        // Layer 4: Passive Buffering Spinner when controls are hidden
        if (state.isBuffering && (!controlsVisible || state.isLocked) && state.errorMessage == null) {
            CircularProgressIndicator(
                color = Color.White,
                strokeWidth = 3.dp,
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(40.dp)
            )
        }

        // Layer 5: Double-Tap Seek Animated Feedback Overlay
        DoubleTapSeekFeedbackOverlay(
            seekDeltaSeconds = doubleTapSeekDeltaSec,
            modifier = Modifier.fillMaxSize()
        )

        // Layer 6: Transient Liquid Glass HUD Badge (Fit / Fill / Zoom / Speed)
        VideoTransientHudBadge(
            message = hudMessage,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = if (controlsVisible && !state.isLocked) 88.dp else 28.dp)
        )

        // Layer 7: Main Samsung-Inspired Liquid Glass Controls Overlay
        AnimatedVisibility(
            visible = showMainControls,
            enter = if (reducedMotion) fadeIn(snap()) else fadeIn(tween(180, easing = FastOutSlowInEasing)),
            exit = if (reducedMotion) fadeOut(snap()) else fadeOut(tween(220, easing = FastOutSlowInEasing)),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                val currentItem = state.currentItem
                val headerSubtitle = remember(
                    state.currentIndex,
                    state.queue.size,
                    state.videoWidth,
                    state.videoHeight,
                    currentItem?.container
                ) {
                    buildList {
                        if (state.queue.size > 1) {
                            add("${state.currentIndex + 1} of ${state.queue.size}")
                        }
                        if (state.videoWidth > 0 && state.videoHeight > 0) {
                            val tier = minOf(state.videoWidth, state.videoHeight)
                            when {
                                tier >= 2160 -> add("4K UHD")
                                tier >= 1440 -> add("1440p")
                                tier >= 1080 -> add("1080p")
                                tier >= 720 -> add("720p")
                                else -> add("${tier}p")
                            }
                        }
                        currentItem?.container?.takeIf { it.isNotBlank() }?.let {
                            add(it.uppercase(Locale.US))
                        }
                    }.joinToString(" · ").takeIf { it.isNotBlank() }
                }

                // Top-only gradual frosted glass header
                VideoPlayerTopHeader(
                    title = currentItem?.title ?: "Shrey Video",
                    subtitle = headerSubtitle,
                    playbackSpeed = state.playbackSpeed,
                    aspectMode = state.aspectMode,
                    onBack = onBack,
                    onLockScreen = {
                        viewModel.setLocked(true)
                        controlsVisible = false
                        showUnlockPill = true
                        bumpInteraction()
                    },
                    onOpenSpeed = {
                        activePanel = VideoPlayerPanel.SPEED
                        bumpInteraction()
                    },
                    onOpenTracks = {
                        activePanel = VideoPlayerPanel.TRACKS
                        bumpInteraction()
                    },
                    onToggleAspectMode = {
                        zoomScale = 1f
                        panOffsetX = 0f
                        panOffsetY = 0f
                        val next = viewModel.toggleAspectMode()
                        showHud(next.label)
                        bumpInteraction()
                    },
                    onOpenDetails = {
                        activePanel = VideoPlayerPanel.DETAILS
                        bumpInteraction()
                    },
                    onOpenExternal = onOpenExternal,
                    onMenuVisibilityChanged = { open ->
                        isMoreMenuOpen = open
                        if (!open) bumpInteraction()
                    },
                    modifier = Modifier.align(Alignment.TopCenter)
                )

                // Centered 3 rounded Liquid Glass transport buttons (Previous · Play/Pause · Next)
                VideoPlayerCenterTransport(
                    isPlaying = state.isPlaying,
                    isBuffering = state.isBuffering,
                    isEnded = state.isEnded,
                    canSkipPrevious = state.hasPrevious || state.positionMs > 3_000L,
                    canSkipNext = state.hasNext,
                    isLandscape = isLandscape,
                    onPrevious = {
                        viewModel.playPrevious()
                        bumpInteraction()
                    },
                    onTogglePlayPause = {
                        viewModel.togglePlayPause()
                        bumpInteraction()
                    },
                    onNext = {
                        viewModel.playNext()
                        bumpInteraction()
                    },
                    modifier = Modifier.align(Alignment.Center)
                )

                // Bottom progress scrubber + elapsed/remaining time + fullscreen utility pills
                VideoPlayerBottomBar(
                    positionMs = state.positionMs,
                    durationMs = state.durationMs,
                    bufferedPositionMs = state.bufferedPositionMs,
                    showRemainingTime = state.showRemainingTime,
                    playbackSpeed = state.playbackSpeed,
                    aspectMode = state.aspectMode,
                    zoomScale = zoomScale,
                    subtitlesActive = !state.subtitlesDisabled && state.subtitleTracks.isNotEmpty(),
                    onSeekTo = { pos ->
                        viewModel.seekTo(pos)
                        bumpInteraction()
                    },
                    onScrubbingChanged = { scrubbing ->
                        isScrubbing = scrubbing
                        if (!scrubbing) bumpInteraction()
                    },
                    onToggleRemainingTime = {
                        viewModel.toggleRemainingTimeDisplay()
                        bumpInteraction()
                    },
                    onOpenSpeed = {
                        activePanel = VideoPlayerPanel.SPEED
                        bumpInteraction()
                    },
                    onOpenTracks = {
                        activePanel = VideoPlayerPanel.TRACKS
                        bumpInteraction()
                    },
                    onAspectOrResetZoom = {
                        if (zoomScale > 1.04f) {
                            zoomScale = 1f
                            panOffsetX = 0f
                            panOffsetY = 0f
                            showHud("Zoom Reset")
                        } else {
                            val next = viewModel.toggleAspectMode()
                            showHud(next.label)
                        }
                        bumpInteraction()
                    },
                    onToggleOrientation = {
                        onToggleOrientation()
                        bumpInteraction()
                    },
                    modifier = Modifier.align(Alignment.BottomCenter)
                )
            }
        }

        // Layer 8: Screen-Lock Unlock Pill
        AnimatedVisibility(
            visible = state.isLocked && showUnlockPill && state.errorMessage == null,
            enter = fadeIn(tween(150)),
            exit = fadeOut(tween(220)),
            modifier = Modifier.align(Alignment.TopStart)
        ) {
            ScreenLockUnlockPill(
                onUnlock = {
                    viewModel.setLocked(false)
                    showUnlockPill = false
                    controlsVisible = true
                    bumpInteraction()
                }
            )
        }

        // Layer 9: Modal Shrey Liquid Glass Panels (Speed, Audio & Subtitles, Video Details)
        AnimatedVisibility(
            visible = activePanel != null,
            enter = if (reducedMotion) {
                fadeIn(snap())
            } else {
                fadeIn(tween(160, easing = FastOutSlowInEasing)) +
                    scaleIn(initialScale = 0.94f, animationSpec = tween(180, easing = FastOutSlowInEasing))
            },
            exit = if (reducedMotion) {
                fadeOut(snap())
            } else {
                fadeOut(tween(130, easing = FastOutSlowInEasing)) +
                    scaleOut(targetScale = 0.96f, animationSpec = tween(130, easing = FastOutSlowInEasing))
            },
            modifier = Modifier.fillMaxSize()
        ) {
            when (activePanel ?: lastNonNullPanel) {
                VideoPlayerPanel.SPEED -> {
                    VideoSpeedPanel(
                        currentSpeed = state.playbackSpeed,
                        onSelectSpeed = { speed ->
                            viewModel.setPlaybackSpeed(speed)
                            showHud("Speed ${formatSpeedLabel(speed)}")
                        },
                        onDismiss = {
                            activePanel = null
                            bumpInteraction()
                        }
                    )
                }
                VideoPlayerPanel.TRACKS -> {
                    VideoTracksPanel(
                        audioTracks = state.audioTracks,
                        subtitleTracks = state.subtitleTracks,
                        subtitlesDisabled = state.subtitlesDisabled,
                        onSelectAudio = { track ->
                            viewModel.selectAudioTrack(track)
                        },
                        onSelectSubtitle = { track ->
                            viewModel.selectSubtitleTrack(track)
                        },
                        onDismiss = {
                            activePanel = null
                            bumpInteraction()
                        }
                    )
                }
                VideoPlayerPanel.DETAILS -> {
                    val info = state.details ?: VideoDetailsInfo(
                        title = state.currentItem?.title ?: "Video",
                        durationMs = state.durationMs,
                        fileSizeBytes = state.currentItem?.fileSizeBytes,
                        containerFormat = state.currentItem?.container?.uppercase(Locale.US),
                        savedAtMillis = state.currentItem?.savedAtMillis
                    )
                    VideoDetailsPanel(
                        details = info,
                        onDismiss = {
                            activePanel = null
                            bumpInteraction()
                        }
                    )
                }
                null -> Unit
            }
        }

        // Layer 10: Graceful Error Recovery Card
        val errorMsg = state.errorMessage
        if (!errorMsg.isNullOrBlank()) {
            VideoErrorOverlay(
                message = errorMsg,
                detail = state.errorDetail,
                onRetry = viewModel::retryCurrentVideo,
                onOpenExternal = onOpenExternal,
                onClose = onBack
            )
        }
        // Layer 11: Same-window Liquid Glass Dropdown Overlay Host (real live video blur for 3-dot menu)
        ShreyGlassOverlayHost(
            state = videoOverlayHostState,
            modifier = Modifier.fillMaxSize()
        )
    }
    }
}

@Composable
private fun VideoSurfaceStage(
    viewModel: VideoPlayerViewModel,
    useTextureView: Boolean,
    onVideoFrameUpdated: (isVideoFrame: Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val latestOnFrameUpdated by rememberUpdatedState(onVideoFrameUpdated)

    if (useTextureView) {
        var createdTextureView by remember { mutableStateOf<ShreyBackdropTextureView?>(null) }

        DisposableEffect(viewModel, createdTextureView) {
            val tv = createdTextureView
            if (tv != null) {
                tv.onFrameUpdated = { isVideoFrame -> latestOnFrameUpdated(isVideoFrame) }
                viewModel.attachTextureView(tv)
            }
            onDispose {
                if (tv != null) {
                    tv.onFrameUpdated = null
                    viewModel.detachTextureView(tv)
                }
            }
        }

        AndroidView(
            factory = { context ->
                ShreyBackdropTextureView(context).apply {
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                    onFrameUpdated = { isVideoFrame -> latestOnFrameUpdated(isVideoFrame) }
                    createdTextureView = this
                    viewModel.attachTextureView(this)
                }
            },
            update = { textureView ->
                textureView.onFrameUpdated = { isVideoFrame -> latestOnFrameUpdated(isVideoFrame) }
                if (createdTextureView !== textureView) {
                    createdTextureView = textureView
                }
                viewModel.attachTextureView(textureView)
            },
            modifier = modifier
        )
    } else {
        var createdSurfaceView by remember { mutableStateOf<SurfaceView?>(null) }

        DisposableEffect(viewModel, createdSurfaceView) {
            val sv = createdSurfaceView
            if (sv != null) {
                viewModel.attachSurfaceView(sv)
            }
            onDispose {
                if (sv != null) {
                    viewModel.detachSurfaceView(sv)
                }
            }
        }

        AndroidView(
            factory = { context ->
                SurfaceView(context).apply {
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                    createdSurfaceView = this
                    viewModel.attachSurfaceView(this)
                }
            },
            update = { surfaceView ->
                if (createdSurfaceView !== surfaceView) {
                    createdSurfaceView = surfaceView
                }
                viewModel.attachSurfaceView(surfaceView)
            },
            modifier = modifier
        )
    }
}

/**
 * Hardware-accelerated [TextureView] subclass that forwards 100% of [SurfaceTextureListener]
 * callbacks to Media3's [androidx.media3.exoplayer.ExoPlayer] while scheduling coalesced
 * [postOnAnimation] notifications whenever a decoded video frame updates the GPU texture.
 *
 * Deferring recapture via [postOnAnimation] is critical because Android invokes
 * [SurfaceTextureListener.onSurfaceTextureUpdated] synchronously inside `TextureView.draw()`,
 * where calling Compose `invalidateDraw()` directly would be swallowed by the active draw pass.
 *
 * Overrides [getSurfaceTextureListener] to return [delegateListener] so Media3's internal
 * `clearVideoTextureView` identity check remains intact without surface leaks.
 */
private class ShreyBackdropTextureView(context: Context) : TextureView(context) {
    var onFrameUpdated: ((isVideoFrame: Boolean) -> Unit)? = null
    private var delegateListener: SurfaceTextureListener? = null
    private var frameNotifyPosted: Boolean = false
    private var pendingHasVideoFrame: Boolean = false

    private val frameNotifyRunnable = Runnable {
        val hasVideoFrame = pendingHasVideoFrame
        frameNotifyPosted = false
        pendingHasVideoFrame = false
        onFrameUpdated?.invoke(hasVideoFrame)
    }

    private fun scheduleFrameNotify(isVideoFrame: Boolean) {
        if (isVideoFrame) {
            pendingHasVideoFrame = true
        }
        if (frameNotifyPosted) return
        frameNotifyPosted = true
        postOnAnimation(frameNotifyRunnable)
    }

    private val proxyListener = object : SurfaceTextureListener {
        override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
            delegateListener?.onSurfaceTextureAvailable(surface, width, height)
            scheduleFrameNotify(isVideoFrame = false)
        }

        override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {
            delegateListener?.onSurfaceTextureSizeChanged(surface, width, height)
            scheduleFrameNotify(isVideoFrame = false)
        }

        override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
            removeCallbacks(frameNotifyRunnable)
            frameNotifyPosted = false
            pendingHasVideoFrame = false
            return delegateListener?.onSurfaceTextureDestroyed(surface) ?: true
        }

        override fun onSurfaceTextureUpdated(surface: SurfaceTexture) {
            delegateListener?.onSurfaceTextureUpdated(surface)
            scheduleFrameNotify(isVideoFrame = true)
        }
    }

    override fun setSurfaceTextureListener(listener: SurfaceTextureListener?) {
        delegateListener = listener
        super.setSurfaceTextureListener(if (listener != null) proxyListener else null)
    }

    override fun getSurfaceTextureListener(): SurfaceTextureListener? = delegateListener
}
