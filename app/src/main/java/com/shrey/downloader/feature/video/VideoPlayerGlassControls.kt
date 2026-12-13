package com.shrey.downloader.feature.video

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.FitScreen
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shrey.downloader.core.design.LocalReducedMotion
import com.shrey.downloader.core.design.ShreyDisplayFamily
import com.shrey.downloader.core.design.ShreyFrostFadeDirection
import com.shrey.downloader.core.design.ShreyFrostedEdgeStrip
import com.shrey.downloader.core.design.ShreyGlassCircleButton
import com.shrey.downloader.core.design.ShreyGlassDropdownMenu
import com.shrey.downloader.core.design.ShreyGlassPillButton
import com.shrey.downloader.core.design.ShreyGlassSurfaceRole
import com.shrey.downloader.core.design.ShreyMonoFamily
import com.shrey.downloader.core.design.ShreyRefractiveGlassSurface
import com.shrey.downloader.core.design.ShreySansFamily
import com.shrey.downloader.core.design.rememberShreyHaptics
import com.shrey.downloader.core.video.VideoAspectMode
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

private val VideoTextShadow = Shadow(
    color = Color(0x99000000),
    offset = Offset(0f, 1.5f),
    blurRadius = 6f
)

/**
 * Top-only localized Gaussian-blurred frosted header hugging the status bar and title controls,
 * feathering smoothly to `0.0` alpha immediately beneath the title row so the center video stays
 * 100% clear at original brightness.
 */
@Composable
fun VideoPlayerTopHeader(
    title: String,
    subtitle: String?,
    playbackSpeed: Float,
    aspectMode: VideoAspectMode,
    onBack: () -> Unit,
    onLockScreen: () -> Unit,
    onOpenSpeed: () -> Unit,
    onOpenTracks: () -> Unit,
    onToggleAspectMode: () -> Unit,
    onOpenDetails: () -> Unit,
    onOpenExternal: () -> Unit,
    onMenuVisibilityChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = rememberShreyHaptics()
    var menuExpanded by remember { mutableStateOf(false) }

    fun setMenuOpen(open: Boolean) {
        menuExpanded = open
        onMenuVisibilityChanged(open)
    }

    Box(
        modifier = modifier.fillMaxWidth()
    ) {
        // Real localized GPU Gaussian blur feathering smoothly downward into the clear video
        ShreyFrostedEdgeStrip(
            direction = ShreyFrostFadeDirection.TOP_TO_BOTTOM,
            blurRadius = 8.dp,
            fadeZoneFraction = 0.56f,
            tintAlpha = 0.24f,
            modifier = Modifier.matchParentSize()
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .displayCutoutPadding()
                .padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 22.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            ShreyGlassCircleButton(
                onClick = onBack,
                contentDescription = "Back",
                size = 40.dp,
                elevation = 4.dp,
                modifier = Modifier.testTag("video_player_back_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(19.dp)
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(1.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontFamily = ShreyDisplayFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 16.sp,
                        shadow = VideoTextShadow
                    ),
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("video_player_title")
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = ShreySansFamily,
                            fontSize = 11.5.sp,
                            shadow = VideoTextShadow
                        ),
                        color = Color.White.copy(alpha = 0.78f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            ShreyGlassCircleButton(
                onClick = onLockScreen,
                contentDescription = "Lock screen controls",
                size = 40.dp,
                elevation = 4.dp,
                modifier = Modifier.testTag("video_player_lock_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.LockOpen,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(18.dp)
                )
            }

            Box {
                ShreyGlassCircleButton(
                    onClick = { setMenuOpen(true) },
                    contentDescription = "More options",
                    size = 40.dp,
                    elevation = 4.dp,
                    modifier = Modifier.testTag("video_player_more_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MoreVert,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(19.dp)
                    )
                }

                ShreyGlassDropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { setMenuOpen(false) }
                ) {
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = "Playback Speed (${formatSpeedLabel(playbackSpeed)})",
                                color = Color.White,
                                style = MaterialTheme.typography.bodyMedium.copy(fontFamily = ShreySansFamily)
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Speed,
                                contentDescription = null,
                                tint = Color.White.copy(alpha = 0.88f),
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        onClick = {
                            haptics.tap()
                            setMenuOpen(false)
                            onOpenSpeed()
                        },
                        modifier = Modifier.testTag("video_menu_speed")
                    )

                    DropdownMenuItem(
                        text = {
                            Text(
                                text = "Audio & Subtitles",
                                color = Color.White,
                                style = MaterialTheme.typography.bodyMedium.copy(fontFamily = ShreySansFamily)
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Subtitles,
                                contentDescription = null,
                                tint = Color.White.copy(alpha = 0.88f),
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        onClick = {
                            haptics.tap()
                            setMenuOpen(false)
                            onOpenTracks()
                        },
                        modifier = Modifier.testTag("video_menu_tracks")
                    )

                    DropdownMenuItem(
                        text = {
                            Text(
                                text = "Aspect Ratio: ${aspectMode.label}",
                                color = Color.White,
                                style = MaterialTheme.typography.bodyMedium.copy(fontFamily = ShreySansFamily)
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.AspectRatio,
                                contentDescription = null,
                                tint = Color.White.copy(alpha = 0.88f),
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        onClick = {
                            haptics.tap()
                            setMenuOpen(false)
                            onToggleAspectMode()
                        },
                        modifier = Modifier.testTag("video_menu_aspect")
                    )

                    DropdownMenuItem(
                        text = {
                            Text(
                                text = "Video Details",
                                color = Color.White,
                                style = MaterialTheme.typography.bodyMedium.copy(fontFamily = ShreySansFamily)
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Info,
                                contentDescription = null,
                                tint = Color.White.copy(alpha = 0.88f),
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        onClick = {
                            haptics.tap()
                            setMenuOpen(false)
                            onOpenDetails()
                        },
                        modifier = Modifier.testTag("video_menu_details")
                    )

                    HorizontalDivider(
                        color = Color.White.copy(alpha = 0.10f),
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                    )

                    DropdownMenuItem(
                        text = {
                            Text(
                                text = "Open in External Player",
                                color = Color.White.copy(alpha = 0.90f),
                                style = MaterialTheme.typography.bodyMedium.copy(fontFamily = ShreySansFamily)
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                contentDescription = null,
                                tint = Color.White.copy(alpha = 0.72f),
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        onClick = {
                            haptics.tap()
                            setMenuOpen(false)
                            onOpenExternal()
                        },
                        modifier = Modifier.testTag("video_menu_external")
                    )
                }
            }
        }
    }
}

/**
 * Centered 3-button transport controls rendered with canonical [ShreyGlassCircleButton]
 * ([ShreyGlassSurfaceRole.CONTROL]) — matching Shrey's navigation dock optical glass with
 * restrained smoked translucency, crisp refractive bevels, and refined compact proportions.
 */
@Composable
fun VideoPlayerCenterTransport(
    isPlaying: Boolean,
    isBuffering: Boolean,
    isEnded: Boolean,
    canSkipPrevious: Boolean,
    canSkipNext: Boolean,
    isLandscape: Boolean,
    onPrevious: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier
) {
    val reducedMotion = LocalReducedMotion.current
    val buttonSpacing = if (isLandscape) 28.dp else 20.dp
    val sideButtonSize = if (isLandscape) 48.dp else 46.dp
    val primaryButtonSize = if (isLandscape) 64.dp else 60.dp

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(buttonSpacing)
    ) {
        ShreyGlassCircleButton(
            onClick = onPrevious,
            contentDescription = "Previous video",
            size = sideButtonSize,
            enabled = canSkipPrevious,
            elevation = 6.dp,
            modifier = Modifier.testTag("video_player_previous_button")
        ) {
            Icon(
                imageVector = Icons.Rounded.SkipPrevious,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(24.dp)
            )
        }

        ShreyGlassCircleButton(
            onClick = onTogglePlayPause,
            contentDescription = when {
                isEnded -> "Replay video"
                isPlaying -> "Pause video"
                else -> "Play video"
            },
            size = primaryButtonSize,
            strongHaptic = true,
            elevation = 10.dp,
            modifier = Modifier.testTag("video_player_play_pause_button")
        ) {
            if (isBuffering) {
                CircularProgressIndicator(
                    color = Color.White,
                    strokeWidth = 2.5.dp,
                    modifier = Modifier.size(26.dp)
                )
            } else {
                val transportState = when {
                    isEnded -> 2
                    isPlaying -> 1
                    else -> 0
                }
                AnimatedContent(
                    targetState = transportState,
                    transitionSpec = {
                        if (reducedMotion) {
                            fadeIn(snap()) togetherWith fadeOut(snap())
                        } else {
                            (fadeIn(tween(140, easing = FastOutSlowInEasing)) +
                                scaleIn(initialScale = 0.82f, animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMedium))) togetherWith
                                (fadeOut(tween(100)) + scaleOut(targetScale = 0.82f))
                        }
                    },
                    label = "video_play_pause_icon"
                ) { stateKey ->
                    val icon = when (stateKey) {
                        2 -> Icons.Rounded.Replay
                        1 -> Icons.Rounded.Pause
                        else -> Icons.Rounded.PlayArrow
                    }
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(32.dp)
                    )
                }
            }
        }

        ShreyGlassCircleButton(
            onClick = onNext,
            contentDescription = "Next video",
            size = sideButtonSize,
            enabled = canSkipNext,
            elevation = 6.dp,
            modifier = Modifier.testTag("video_player_next_button")
        ) {
            Icon(
                imageVector = Icons.Rounded.SkipNext,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(24.dp)
            )
        }
    }
}

/**
 * Low-slung localized bottom control strip with a soft upward-fading optical frost veil,
 * Shrey's music-player-matched interactive capsule scrubber, tightly aligned tabular timestamps,
 * and consistent Liquid Glass utility pills seated cleanly above gesture-navigation insets.
 */
@Composable
fun VideoPlayerBottomBar(
    positionMs: Long,
    durationMs: Long,
    bufferedPositionMs: Long,
    showRemainingTime: Boolean,
    playbackSpeed: Float,
    aspectMode: VideoAspectMode,
    zoomScale: Float,
    subtitlesActive: Boolean,
    onSeekTo: (Long) -> Unit,
    onScrubbingChanged: (Boolean) -> Unit,
    onToggleRemainingTime: () -> Unit,
    onOpenSpeed: () -> Unit,
    onOpenTracks: () -> Unit,
    onAspectOrResetZoom: () -> Unit,
    onToggleOrientation: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = rememberShreyHaptics()
    val reducedMotion = LocalReducedMotion.current
    var isScrubbing by remember { mutableStateOf(false) }
    var scrubFraction by remember { mutableFloatStateOf(0f) }

    val safeDuration = durationMs.coerceAtLeast(0L)
    val liveFraction = if (safeDuration > 0L) {
        (positionMs.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    val bufferedFraction = if (safeDuration > 0L) {
        (bufferedPositionMs.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    val displayFraction = if (isScrubbing) scrubFraction else liveFraction
    val displayPositionMs = if (isScrubbing && safeDuration > 0L) {
        (scrubFraction * safeDuration).roundToLong()
    } else {
        positionMs
    }
    val remainingMs = (safeDuration - displayPositionMs).coerceAtLeast(0L)
    val isZoomed = zoomScale > 1.04f

    val timeStyle = remember {
        TextStyle(
            fontFamily = ShreySansFamily,
            fontSize = 11.5.sp,
            lineHeight = 14.sp,
            fontWeight = FontWeight.Medium,
            fontFeatureSettings = "tnum",
            shadow = VideoTextShadow
        )
    }

    Box(
        modifier = modifier.fillMaxWidth()
    ) {
        // Real localized GPU Gaussian blur feathering smoothly upward into the clear video
        ShreyFrostedEdgeStrip(
            direction = ShreyFrostFadeDirection.BOTTOM_TO_TOP,
            blurRadius = 8.5.dp,
            fadeZoneFraction = 0.46f,
            tintAlpha = 0.26f,
            modifier = Modifier.matchParentSize()
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .displayCutoutPadding()
                .padding(start = 16.dp, end = 16.dp, top = 18.dp, bottom = 4.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
        // Floating live scrub preview pill in canonical Shrey control glass
        AnimatedVisibility(
            visible = isScrubbing && safeDuration > 0L,
            enter = fadeIn(tween(110)),
            exit = fadeOut(tween(120)),
            modifier = Modifier
                .align(Alignment.CenterHorizontally)
                .padding(bottom = 2.dp)
        ) {
            val previewShape = RoundedCornerShape(14.dp)
            ShreyRefractiveGlassSurface(
                role = ShreyGlassSurfaceRole.CONTROL,
                shape = previewShape,
                cornerRadius = 14.dp,
                elevation = 4.dp,
                shadowColor = Color(0x55000000)
            ) {
                Text(
                    text = "${formatVideoTimestamp(displayPositionMs)} / ${formatVideoTimestamp(safeDuration)}",
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontFamily = ShreyMonoFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 12.sp
                    ),
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                )
            }
        }

        // Music-player-matched interactive capsule scrubber + tightly tucked timestamps
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(1.dp)
        ) {
            VideoTimelineScrubber(
                fraction = displayFraction,
                bufferedFraction = bufferedFraction,
                positionLabel = formatVideoTimestamp(displayPositionMs),
                durationLabel = formatVideoTimestamp(safeDuration),
                isScrubbing = isScrubbing,
                enabled = safeDuration > 0L,
                reducedMotion = reducedMotion,
                onScrubStart = { fraction ->
                    isScrubbing = true
                    scrubFraction = fraction
                    onScrubbingChanged(true)
                    haptics.tap()
                },
                onScrubMove = { fraction ->
                    scrubFraction = fraction
                },
                onScrubEnd = { fraction ->
                    isScrubbing = false
                    onScrubbingChanged(false)
                    if (safeDuration > 0L) {
                        onSeekTo((fraction * safeDuration).roundToLong())
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("video_player_scrubber")
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = formatVideoTimestamp(displayPositionMs),
                    style = timeStyle,
                    color = if (isScrubbing) Color.White else Color.White.copy(alpha = 0.82f),
                    modifier = Modifier.testTag("video_player_elapsed_time")
                )

                Text(
                    text = if (showRemainingTime && safeDuration > 0L) {
                        "-${formatVideoTimestamp(remainingMs)}"
                    } else {
                        formatVideoTimestamp(safeDuration)
                    },
                    style = timeStyle,
                    color = Color.White.copy(alpha = 0.72f),
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(role = Role.Button) {
                            haptics.tap()
                            onToggleRemainingTime()
                        }
                        .padding(horizontal = 3.dp, vertical = 1.dp)
                        .testTag("video_player_total_time")
                )
            }
        }

        // Bottom Liquid Glass utility pills (uniform restrained brightness matching 1x Speed)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ShreyGlassPillButton(
                    onClick = onOpenSpeed,
                    contentDescription = "Playback speed ${formatSpeedLabel(playbackSpeed)}",
                    height = 36.dp,
                    active = abs(playbackSpeed - 1f) > 0.01f,
                    icon = Icons.Rounded.Speed,
                    label = formatSpeedLabel(playbackSpeed),
                    modifier = Modifier.testTag("video_player_speed_pill")
                )

                ShreyGlassPillButton(
                    onClick = onOpenTracks,
                    contentDescription = "Audio and subtitle tracks",
                    height = 36.dp,
                    active = subtitlesActive,
                    icon = Icons.Rounded.Subtitles,
                    label = if (subtitlesActive) "CC On" else null,
                    modifier = Modifier.testTag("video_player_tracks_pill")
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ShreyGlassPillButton(
                    onClick = onAspectOrResetZoom,
                    contentDescription = if (isZoomed) {
                        "Reset zoom"
                    } else {
                        "Aspect ratio ${aspectMode.label}"
                    },
                    height = 36.dp,
                    active = isZoomed || aspectMode == VideoAspectMode.FILL,
                    icon = if (aspectMode == VideoAspectMode.FILL || isZoomed) {
                        Icons.Rounded.FitScreen
                    } else {
                        Icons.Rounded.AspectRatio
                    },
                    label = if (isZoomed) {
                        String.format(Locale.US, "%.1f×", zoomScale)
                    } else {
                        aspectMode.label
                    },
                    modifier = Modifier.testTag("video_player_aspect_button")
                )

                ShreyGlassPillButton(
                    onClick = onToggleOrientation,
                    contentDescription = "Rotate screen orientation",
                    height = 36.dp,
                    icon = Icons.Rounded.ScreenRotation,
                    modifier = Modifier.testTag("video_player_rotate_button")
                )
            }
        }
        }
    }
}

/**
 * Refined capsule scrubber adapted directly from Shrey's music player (`ShreyInteractiveScrubber`)
 * with smooth buffered progress and a subtle interactive thumb that gently expands while scrubbing.
 */
@Composable
private fun VideoTimelineScrubber(
    fraction: Float,
    bufferedFraction: Float,
    positionLabel: String,
    durationLabel: String,
    isScrubbing: Boolean,
    enabled: Boolean,
    reducedMotion: Boolean,
    onScrubStart: (Float) -> Unit,
    onScrubMove: (Float) -> Unit,
    onScrubEnd: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    var trackWidthPx by remember { mutableFloatStateOf(1f) }
    var dragFraction by remember { mutableFloatStateOf(fraction) }
    val currentOnScrubStart by rememberUpdatedState(onScrubStart)
    val currentOnScrubMove by rememberUpdatedState(onScrubMove)
    val currentOnScrubEnd by rememberUpdatedState(onScrubEnd)

    val trackHeight by animateDpAsState(
        targetValue = if (isScrubbing) 8.5.dp else 5.dp,
        animationSpec = if (reducedMotion) snap() else spring(stiffness = Spring.StiffnessMedium),
        label = "video_scrubber_height"
    )
    val thumbRadius by animateDpAsState(
        targetValue = if (isScrubbing) 7.5.dp else 4.5.dp,
        animationSpec = if (reducedMotion) snap() else spring(dampingRatio = 0.74f, stiffness = Spring.StiffnessMedium),
        label = "video_scrubber_thumb"
    )
    val activeFillColor by animateColorAsState(
        targetValue = if (isScrubbing) Color.White else Color.White.copy(alpha = 0.88f),
        animationSpec = if (reducedMotion) snap() else tween(140),
        label = "video_scrubber_fill"
    )

    Box(
        modifier = modifier
            .height(28.dp)
            .onSizeChanged { size ->
                if (size.width > 0) trackWidthPx = size.width.toFloat()
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectTapGestures { offset ->
                    val target = (offset.x / trackWidthPx).coerceIn(0f, 1f)
                    currentOnScrubStart(target)
                    currentOnScrubEnd(target)
                }
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        val start = (offset.x / trackWidthPx).coerceIn(0f, 1f)
                        dragFraction = start
                        currentOnScrubStart(start)
                    },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        val next = (change.position.x / trackWidthPx).coerceIn(0f, 1f)
                        dragFraction = next
                        currentOnScrubMove(next)
                    },
                    onDragEnd = {
                        currentOnScrubEnd(dragFraction)
                    },
                    onDragCancel = {
                        currentOnScrubEnd(dragFraction)
                    }
                )
            }
            .semantics {
                contentDescription = "Video playback timeline"
                stateDescription = "$positionLabel of $durationLabel"
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(20.dp)
        ) {
            val h = trackHeight.toPx()
            val centerY = size.height * 0.5f
            val top = centerY - h * 0.5f
            val corner = CornerRadius(h * 0.5f, h * 0.5f)
            val clampedProgress = fraction.coerceIn(0f, 1f)
            val clampedBuffered = bufferedFraction.coerceIn(0f, 1f)

            // Subtle translucent capsule track matching Shrey's music scrubber
            drawRoundRect(
                color = Color.White.copy(alpha = 0.24f),
                topLeft = Offset(0f, top),
                size = Size(size.width, h),
                cornerRadius = corner
            )

            // Buffered range
            if (clampedBuffered > 0.002f) {
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.36f),
                    topLeft = Offset(0f, top),
                    size = Size(size.width * clampedBuffered, h),
                    cornerRadius = corner
                )
            }

            // Played capsule fill
            val filledWidth = (size.width * clampedProgress)
                .coerceAtLeast(if (clampedProgress > 0f) h else 0f)
            if (filledWidth > 0f) {
                drawRoundRect(
                    color = activeFillColor,
                    topLeft = Offset(0f, top),
                    size = Size(filledWidth, h),
                    cornerRadius = corner
                )
            }

            // Tasteful interactive thumb (compact at rest, expands gently when scrubbing)
            val r = thumbRadius.toPx()
            val thumbX = (size.width * clampedProgress).coerceIn(r, (size.width - r).coerceAtLeast(r))
            if (isScrubbing) {
                drawCircle(
                    color = Color.White.copy(alpha = 0.24f),
                    radius = r * 1.65f,
                    center = Offset(thumbX, centerY)
                )
            }
            drawCircle(
                color = Color.White,
                radius = r,
                center = Offset(thumbX, centerY)
            )
        }
    }
}

/**
 * Animated double-tap seek indicator (`-10s` / `+10s`) using canonical Shrey control glass.
 */
@Composable
fun DoubleTapSeekFeedbackOverlay(
    seekDeltaSeconds: Int,
    modifier: Modifier = Modifier
) {
    val isRewind = seekDeltaSeconds < 0
    val isForward = seekDeltaSeconds > 0
    val absSeconds = abs(seekDeltaSeconds)

    Box(modifier = modifier.fillMaxSize()) {
        AnimatedVisibility(
            visible = isRewind,
            enter = fadeIn(tween(130)) + scaleIn(initialScale = 0.90f, animationSpec = tween(160)),
            exit = fadeOut(tween(240)),
            modifier = Modifier
                .fillMaxHeight()
                .fillMaxWidth(0.42f)
                .align(Alignment.CenterStart)
        ) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                SeekFeedbackGlassPill(
                    icon = Icons.Rounded.FastRewind,
                    label = "-${absSeconds}s"
                )
            }
        }

        AnimatedVisibility(
            visible = isForward,
            enter = fadeIn(tween(130)) + scaleIn(initialScale = 0.90f, animationSpec = tween(160)),
            exit = fadeOut(tween(240)),
            modifier = Modifier
                .fillMaxHeight()
                .fillMaxWidth(0.42f)
                .align(Alignment.CenterEnd)
        ) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                SeekFeedbackGlassPill(
                    icon = Icons.Rounded.FastForward,
                    label = "+${absSeconds}s"
                )
            }
        }
    }
}

@Composable
private fun SeekFeedbackGlassPill(
    icon: ImageVector,
    label: String
) {
    val shape = RoundedCornerShape(24.dp)
    ShreyRefractiveGlassSurface(
        role = ShreyGlassSurfaceRole.CONTROL,
        shape = shape,
        cornerRadius = 24.dp,
        elevation = 6.dp,
        shadowColor = Color(0x66000000)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.titleSmall.copy(
                    fontFamily = ShreyMonoFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.5.sp
                ),
                color = Color.White
            )
        }
    }
}

/**
 * Floating screen-lock unlock pill rendered in canonical Shrey control glass.
 */
@Composable
fun ScreenLockUnlockPill(
    onUnlock: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = rememberShreyHaptics()
    val shape = RoundedCornerShape(22.dp)

    Box(
        modifier = modifier
            .statusBarsPadding()
            .displayCutoutPadding()
            .padding(14.dp)
            .minimumInteractiveComponentSize()
            .clip(shape)
            .clickable(
                role = Role.Button,
                onClickLabel = "Unlock screen controls"
            ) {
                haptics.confirm()
                onUnlock()
            }
            .testTag("video_player_unlock_button")
    ) {
        ShreyRefractiveGlassSurface(
            role = ShreyGlassSurfaceRole.CONTROL,
            shape = shape,
            cornerRadius = 22.dp,
            elevation = 6.dp,
            shadowColor = Color(0x66000000)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 15.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Lock,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(17.dp)
                )
                Text(
                    text = "Screen locked · Tap to unlock",
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontFamily = ShreySansFamily,
                        fontWeight = FontWeight.SemiBold
                    ),
                    color = Color.White
                )
            }
        }
    }
}

/**
 * Transient Liquid Glass HUD badge for Fit / Fill / Zoom / Speed feedback.
 */
@Composable
fun VideoTransientHudBadge(
    message: String?,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = !message.isNullOrBlank(),
        enter = fadeIn(tween(120)) + scaleIn(initialScale = 0.92f, animationSpec = tween(150)),
        exit = fadeOut(tween(200)),
        modifier = modifier
    ) {
        val text = message ?: return@AnimatedVisibility
        val shape = RoundedCornerShape(18.dp)
        ShreyRefractiveGlassSurface(
            role = ShreyGlassSurfaceRole.CONTROL,
            shape = shape,
            cornerRadius = 18.dp,
            elevation = 6.dp,
            shadowColor = Color(0x66000000)
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontFamily = ShreyDisplayFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp
                ),
                color = Color.White,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
            )
        }
    }
}

fun formatVideoTimestamp(ms: Long): String {
    val totalSeconds = (ms.coerceAtLeast(0L)) / 1000L
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%02d:%02d", minutes, seconds)
    }
}

fun formatSpeedLabel(speed: Float): String {
    return when {
        abs(speed - 1.0f) < 0.01f -> "1×"
        abs(speed - 2.0f) < 0.01f -> "2×"
        abs(speed - 0.5f) < 0.01f -> "0.5×"
        abs(speed - 1.5f) < 0.01f -> "1.5×"
        else -> String.format(Locale.US, "%.2f×", speed).replace("0×", "×")
    }
}
