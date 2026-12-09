package com.shrey.downloader.feature.player

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.shrey.downloader.core.design.LocalReducedMotion
import com.shrey.downloader.core.design.ShreyElevation
import com.shrey.downloader.core.design.ShreyGlassSurfaceRole
import com.shrey.downloader.core.design.ShreyRefractiveGlassSurface
import com.shrey.downloader.core.design.ShreyThemeTokens
import com.shrey.downloader.core.design.rememberShreyHaptics
import com.shrey.downloader.core.design.rememberSizedImageRequest
import com.shrey.downloader.core.diagnostics.ShreyPerfDebugConfig
import com.shrey.downloader.core.player.AudioPlaybackState
import com.shrey.downloader.core.player.AudioTrack
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

private val MiniPlayerHeight = 60.dp
private val MiniPlayerCornerRadius = 30.dp
private val MiniPlayerShape = RoundedCornerShape(MiniPlayerCornerRadius)

@Immutable
private data class MiniPlayerMetaSnapshot(
    val track: AudioTrack?,
    val isPlaying: Boolean,
    val isBuffering: Boolean,
    val hasNext: Boolean,
    val hasPrevious: Boolean
)

/**
 * Floating Apple Music-inspired mini-player anchored directly above [ShreyNavigationDock].
 *
 * Reuses the EXACT SAME [ShreyRefractiveGlassSurface] (`ShreyGlassSurfaceRole.DOCK`), live GPU
 * backdrop frost + AGSL refraction strip, `30.dp` rounded capsule curvature, shadow elevation,
 * horizontal padding, and monochrome fallback as Shrey's bottom navigation dock so both floating
 * pills read as one unified optical-glass family.
 *
 * Strictly bounded to [MiniPlayerHeight] (`60.dp`) inside `.wrapContentHeight()` parents so it
 * can never expand into a full-screen overlay or steal focus from browsing tabs.
 */
@Composable
fun ShreyMiniPlayerBar(
    playbackStateFlow: StateFlow<AudioPlaybackState>,
    onExpand: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val meta by remember(playbackStateFlow) {
        playbackStateFlow
            .map { s ->
                MiniPlayerMetaSnapshot(
                    track = s.currentTrack,
                    isPlaying = s.isPlaying,
                    isBuffering = s.isBuffering,
                    hasNext = s.hasNext,
                    hasPrevious = s.hasPrevious
                )
            }
            .distinctUntilChanged()
    }.collectAsStateWithLifecycle(
        initialValue = playbackStateFlow.value.let { s ->
            MiniPlayerMetaSnapshot(
                track = s.currentTrack,
                isPlaying = s.isPlaying,
                isBuffering = s.isBuffering,
                hasNext = s.hasNext,
                hasPrevious = s.hasPrevious
            )
        }
    )

    val track = meta.track ?: return
    val palette = ShreyThemeTokens.palette
    val haptics = rememberShreyHaptics()
    val reducedMotion = LocalReducedMotion.current
    val density = LocalDensity.current
    val coroutineScope = rememberCoroutineScope()
    val useGlassDock = ShreyPerfDebugConfig.glassDockEnabled

    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val pressScaleState = animateFloatAsState(
        targetValue = if (isPressed) 0.975f else 1f,
        animationSpec = if (reducedMotion) snap() else spring(dampingRatio = 0.80f, stiffness = 540f),
        label = "mini_player_press_scale"
    )

    val swipeOffsetX = remember { Animatable(0f) }
    var verticalAccumulatedPx by remember { mutableFloatStateOf(0f) }
    val swipeSkipThresholdPx = remember(density) { with(density) { 64.dp.toPx() } }
    val swipeUpThresholdPx = remember(density) { with(density) { 28.dp.toPx() } }

    val titleStyle = remember {
        TextStyle(
            fontFamily = FontFamily.SansSerif,
            fontSize = 14.5.sp,
            lineHeight = 18.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = (-0.15).sp
        )
    }
    val artistStyle = remember {
        TextStyle(
            fontFamily = FontFamily.SansSerif,
            fontSize = 12.5.sp,
            lineHeight = 16.sp,
            fontWeight = FontWeight.Normal
        )
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .wrapContentHeight(),
        contentAlignment = Alignment.Center
    ) {
        // Exact horizontal alignment with ShreyNavigationDock directly beneath
        val outerHorizontalPad = if (maxWidth < 360.dp) 14.dp else 20.dp

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .wrapContentHeight()
                .padding(start = outerHorizontalPad, end = outerHorizontalPad, top = 4.dp, bottom = 2.dp),
            contentAlignment = Alignment.Center
        ) {
            val containerModifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 420.dp)
                .height(MiniPlayerHeight)
                .graphicsLayer {
                    val sc = pressScaleState.value
                    scaleX = sc
                    scaleY = sc
                }
                .pointerInput(Unit) {
                    detectVerticalDragGestures(
                        onDragStart = { verticalAccumulatedPx = 0f },
                        onVerticalDrag = { _, dragAmount ->
                            verticalAccumulatedPx += dragAmount
                        },
                        onDragEnd = {
                            if (verticalAccumulatedPx <= -swipeUpThresholdPx) {
                                haptics.tap()
                                onExpand()
                            }
                            verticalAccumulatedPx = 0f
                        },
                        onDragCancel = { verticalAccumulatedPx = 0f }
                    )
                }
                .clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    role = Role.Button
                ) {
                    haptics.tap()
                    onExpand()
                }
                .semantics {
                    contentDescription = "Now playing ${track.title}. Tap or swipe up to open audio player."
                }
                .testTag("shrey_mini_player")

            val miniPlayerBody: @Composable () -> Unit = {
                Box(modifier = Modifier.fillMaxSize()) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(start = 10.dp, end = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // Artwork + Title/Artist swipeable track area
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .pointerInput(track.id, meta.hasNext, meta.hasPrevious) {
                                    detectHorizontalDragGestures(
                                        onHorizontalDrag = { _, dragAmount ->
                                            coroutineScope.launch {
                                                val current = swipeOffsetX.value
                                                val goingNext = (current + dragAmount) < 0f
                                                val allowed = if (goingNext) meta.hasNext else meta.hasPrevious
                                                val resistance = if (allowed) 0.65f else 0.18f
                                                val nextOffset = (current + dragAmount * resistance)
                                                    .coerceIn(
                                                        -swipeSkipThresholdPx * 1.4f,
                                                        swipeSkipThresholdPx * 1.4f
                                                    )
                                                swipeOffsetX.snapTo(nextOffset)
                                            }
                                        },
                                        onDragEnd = {
                                            coroutineScope.launch {
                                                val offset = swipeOffsetX.value
                                                when {
                                                    offset <= -swipeSkipThresholdPx && meta.hasNext -> {
                                                        haptics.confirm()
                                                        onSkipNext()
                                                    }
                                                    offset >= swipeSkipThresholdPx && meta.hasPrevious -> {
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
                                                            dampingRatio = 0.80f,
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
                                    translationX = swipeOffsetX.value
                                },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            AnimatedContent(
                                targetState = track.artworkUri,
                                transitionSpec = {
                                    if (reducedMotion) {
                                        fadeIn(snap()) togetherWith fadeOut(snap())
                                    } else {
                                        fadeIn(tween(220, easing = FastOutSlowInEasing)) togetherWith
                                            fadeOut(tween(150))
                                    }
                                },
                                label = "mini_artwork_transition"
                            ) { artworkUri ->
                                val artworkRequest = rememberSizedImageRequest(
                                    url = artworkUri,
                                    widthDp = 40.dp,
                                    heightDp = 40.dp
                                )
                                val artShape = RoundedCornerShape(10.dp)
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(artShape)
                                        .background(palette.surfaceTinted)
                                        .border(
                                            width = 0.5.dp,
                                            color = if (palette.isDark) {
                                                Color.White.copy(alpha = 0.16f)
                                            } else {
                                                Color.Black.copy(alpha = 0.08f)
                                            },
                                            shape = artShape
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (artworkRequest != null) {
                                        AsyncImage(
                                            model = artworkRequest,
                                            contentDescription = null,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.Rounded.MusicNote,
                                            contentDescription = null,
                                            tint = palette.textSecondary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }

                            Spacer(Modifier.width(12.dp))

                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(1.dp)
                            ) {
                                Text(
                                    text = track.title,
                                    style = titleStyle,
                                    color = palette.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = track.artist?.takeIf { it.isNotBlank() } ?: "Shrey Audio",
                                    style = artistStyle,
                                    color = palette.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        // Apple Music-proportioned borderless Play/Pause + Next controls
                        IconButton(
                            onClick = {
                                haptics.tap()
                                onTogglePlayPause()
                            },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .size(44.dp)
                                .testTag("mini_player_play_pause")
                        ) {
                            if (meta.isBuffering) {
                                CircularProgressIndicator(
                                    strokeWidth = 2.dp,
                                    color = palette.textPrimary,
                                    modifier = Modifier.size(19.dp)
                                )
                            } else {
                                PlayerPlayPauseGlyph(
                                    isPlaying = meta.isPlaying,
                                    color = palette.textPrimary,
                                    modifier = Modifier.size(21.dp)
                                )
                            }
                        }

                        IconButton(
                            onClick = {
                                if (meta.hasNext) {
                                    haptics.tap()
                                    onSkipNext()
                                }
                            },
                            enabled = meta.hasNext,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .size(42.dp)
                                .testTag("mini_player_next")
                        ) {
                            PlayerDoubleArrowGlyph(
                                isForward = true,
                                color = if (meta.hasNext) {
                                    palette.textPrimary.copy(alpha = 0.88f)
                                } else {
                                    palette.textPrimary.copy(alpha = 0.28f)
                                },
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }

                    // Sleek inset bottom progress indicator (0 recompositions on parent glass surface)
                    MiniPlayerProgressHairline(
                        playbackStateFlow = playbackStateFlow,
                        reducedMotion = reducedMotion,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp)
                            .height(2.dp)
                            .align(Alignment.BottomCenter)
                    )
                }
            }

            if (useGlassDock) {
                // EXACT reuse of ShreyNavigationDock's optical glass surface, live backdrop frost,
                // refractive bevel, specular highlights, and 30.dp rounded capsule geometry.
                ShreyRefractiveGlassSurface(
                    role = ShreyGlassSurfaceRole.DOCK,
                    shape = MiniPlayerShape,
                    cornerRadius = MiniPlayerCornerRadius,
                    elevation = ShreyElevation.dock,
                    shadowColor = palette.dockShadow,
                    modifier = containerModifier
                ) {
                    miniPlayerBody()
                }
            } else {
                Box(
                    modifier = containerModifier
                        .shadow(
                            elevation = ShreyElevation.dock,
                            shape = MiniPlayerShape,
                            ambientColor = palette.dockShadow,
                            spotColor = palette.dockShadow
                        )
                        .clip(MiniPlayerShape)
                        .background(palette.dockSurface)
                        .border(0.75.dp, palette.dockBorder, MiniPlayerShape)
                ) {
                    miniPlayerBody()
                }
            }
        }
    }
}

@Composable
private fun MiniPlayerProgressHairline(
    playbackStateFlow: StateFlow<AudioPlaybackState>,
    reducedMotion: Boolean,
    modifier: Modifier = Modifier
) {
    val palette = ShreyThemeTokens.palette
    val progress by remember(playbackStateFlow) {
        playbackStateFlow
            .map { it.progressFraction }
            .distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = playbackStateFlow.value.progressFraction)

    val animatedProgressState = animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        animationSpec = if (reducedMotion) snap() else tween(durationMillis = 120, easing = LinearEasing),
        label = "mini_progress_hairline"
    )

    val trackColor = palette.textPrimary.copy(alpha = if (palette.isDark) 0.12f else 0.10f)
    val fillColor = palette.textPrimary.copy(alpha = 0.86f)

    Box(
        modifier = modifier.drawBehind {
            val cr = CornerRadius(size.height * 0.5f, size.height * 0.5f)
            drawRoundRect(color = trackColor, cornerRadius = cr)
            val fillWidth = size.width * animatedProgressState.value.coerceIn(0f, 1f)
            if (fillWidth > 0.5f) {
                drawRoundRect(
                    color = fillColor,
                    topLeft = Offset.Zero,
                    size = Size(fillWidth, size.height),
                    cornerRadius = cr
                )
            }
        }
    )
}
