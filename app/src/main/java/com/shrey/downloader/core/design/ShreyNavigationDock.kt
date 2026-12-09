package com.shrey.downloader.core.design

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shrey.downloader.core.diagnostics.ShreyPerfDebugConfig
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs
import kotlin.math.roundToInt

@Immutable
data class ShreyNavDestination(
    val id: String,
    val label: String,
    val icon: ImageVector,
    val selectedIcon: ImageVector,
    val badgeCount: Int = 0
)

object ShreyBottomBarDefaults {
    /**
     * Conservative minimum height of the floating navigation dock itself (excluding system
     * gesture / 3-button navigation bar insets): 6dp top + 10dp bottom + 64dp pill dock.
     */
    val MinBarHeight = 80.dp

    /**
     * Comfortable breathing room below the final scrollable item so cards and CTAs clear the dock cleanly.
     */
    val ExtraScrollClearance = 20.dp
}

/**
 * Pure math helpers for continuous dock finger-tracking, rubber-band edge clamping,
 * slot snapping, and icon proximity weighting — exposed internally for deterministic verification.
 */
object ShreyDockPhysics {
    fun pointerXToContinuousPosition(
        pointerX: Float,
        trackWidthPx: Float,
        tabCount: Int,
        edgeResistance: Float = 0.16f
    ): Float {
        if (tabCount <= 1 || trackWidthPx <= 0f) return 0f
        val slotWidth = trackWidthPx / tabCount
        val maxIndex = (tabCount - 1).toFloat()
        val raw = (pointerX - slotWidth / 2f) / slotWidth
        return when {
            raw < 0f -> (raw * edgeResistance).coerceAtLeast(-0.18f)
            raw > maxIndex -> (maxIndex + (raw - maxIndex) * edgeResistance).coerceAtMost(maxIndex + 0.18f)
            else -> raw
        }
    }

    fun snapToNearestTab(position: Float, tabCount: Int): Int {
        if (tabCount <= 1) return 0
        return position.roundToInt().coerceIn(0, tabCount - 1)
    }

    fun proximityWeight(indicatorPosition: Float, tabIndex: Int): Float {
        return (1f - abs(indicatorPosition - tabIndex)).coerceIn(0f, 1f)
    }
}

private val DockOuterShape = RoundedCornerShape(30.dp)
private val DockCapsuleShape = RoundedCornerShape(24.dp)

/**
 * Fluid, sliding, touch-reactive floating navigation dock.
 *
 * Performance & motion architecture:
 * - Reads continuous pager/drag positions inside `graphicsLayer` lambdas so neither the dock
 *   nor parent navigation root recomposes on intermediate swipe/drag frames.
 * - Uses critically damped springs without excessive bounce and synchronizes drag release with
 *   the attached pager to prevent competing-animation snap-back.
 * - Keeps consistent tab label metrics during transitions to eliminate horizontal text jitter.
 */
@Composable
fun ShreyNavigationDock(
    destinations: List<ShreyNavDestination>,
    selectedIndex: Int,
    onSelectIndex: (Int) -> Unit,
    modifier: Modifier = Modifier,
    pageOffsetFraction: Float? = null,
    pagePositionProvider: (() -> Float)? = null
) {
    val palette = ShreyThemeTokens.palette
    val haptics = rememberShreyHaptics()
    val reducedMotion = LocalReducedMotion.current
    val density = LocalDensity.current
    val coroutineScope = rememberCoroutineScope()
    val useGlassDock = ShreyPerfDebugConfig.glassDockEnabled
    val backdropState = LocalShreyGlassBackdrop.current

    val tabCount = destinations.size.coerceAtLeast(1)
    val clampedSelectedIndex = selectedIndex.coerceIn(0, tabCount - 1)
    val hasExternalPager = pagePositionProvider != null || pageOffsetFraction != null

    val latestSelectedIndex by rememberUpdatedState(clampedSelectedIndex)
    val latestOnSelectIndex by rememberUpdatedState(onSelectIndex)
    val latestHaptics by rememberUpdatedState(haptics)
    val latestReducedMotion by rememberUpdatedState(reducedMotion)
    val latestPagePositionProvider by rememberUpdatedState(pagePositionProvider)
    val latestPageOffsetFraction by rememberUpdatedState(pageOffsetFraction)

    // Gesture & smooth handoff state
    var isDragging by remember { mutableStateOf(false) }
    var isSettlingFromDrag by remember { mutableStateOf(false) }
    var rawDragPosition by remember { mutableFloatStateOf(clampedSelectedIndex.toFloat()) }
    var lastHapticSlot by remember { mutableIntStateOf(clampedSelectedIndex) }
    val settleAnimatable = remember { Animatable(clampedSelectedIndex.toFloat()) }
    val standaloneAnimatable = remember { Animatable(clampedSelectedIndex.toFloat()) }
    var settleJob by remember { mutableStateOf<Job?>(null) }

    // Pause redundant bottom-strip backdrop re-captures while the user drags the sliding capsule
    // over a stationary screen behind the dock.
    DisposableEffect(backdropState, isDragging) {
        backdropState?.pauseCapture = isDragging
        onDispose {
            backdropState?.pauseCapture = false
        }
    }

    // Smoothly animate standalone dock (when not attached to a HorizontalPager)
    LaunchedEffect(clampedSelectedIndex, hasExternalPager) {
        if (!hasExternalPager && !isDragging && !isSettlingFromDrag) {
            if (reducedMotion) {
                standaloneAnimatable.snapTo(clampedSelectedIndex.toFloat())
            } else {
                standaloneAnimatable.animateTo(
                    targetValue = clampedSelectedIndex.toFloat(),
                    animationSpec = ShreyMotion.dockSpring
                )
            }
        }
    }

    // Deferred continuous position reader — safe to call inside graphicsLayer / derivedStateOf
    val readDisplayPosition: () -> Float = remember(tabCount, hasExternalPager) {
        {
            when {
                isDragging -> rawDragPosition
                isSettlingFromDrag -> settleAnimatable.value
                latestPagePositionProvider != null ->
                    latestPagePositionProvider!!.invoke().coerceIn(0f, (tabCount - 1).toFloat())
                latestPageOffsetFraction != null ->
                    latestPageOffsetFraction!!.coerceIn(0f, (tabCount - 1).toFloat())
                else -> standaloneAnimatable.value
            }
        }
    }

    // Subtle tactile lift while user drags the sliding capsule
    val capsuleScaleY by animateFloatAsState(
        targetValue = if (!reducedMotion && isDragging) 1.04f else 1f,
        animationSpec = ShreyMotion.capsuleScaleSpring,
        label = "dock_capsule_scale_y"
    )
    val capsuleScaleX by animateFloatAsState(
        targetValue = if (!reducedMotion && isDragging) 1.02f else 1f,
        animationSpec = ShreyMotion.capsuleScaleSpring,
        label = "dock_capsule_scale_x"
    )

    val bottomFadeBrush = remember(palette.backgroundPrimary, useGlassDock) {
        if (useGlassDock) {
            // Whisper-subtle lower scrim so scrolling content flows behind and visibly refracts
            // through the floating glass dock while keeping the system gesture bar clean.
            Brush.verticalGradient(
                colorStops = arrayOf(
                    0.0f to Color.Transparent,
                    0.46f to Color.Transparent,
                    0.78f to palette.backgroundPrimary.copy(alpha = 0.30f),
                    1.0f to palette.backgroundPrimary.copy(alpha = 0.70f)
                )
            )
        } else {
            Brush.verticalGradient(
                colorStops = arrayOf(
                    0.0f to Color.Transparent,
                    0.34f to palette.backgroundPrimary.copy(alpha = 0.84f),
                    0.72f to palette.backgroundPrimary.copy(alpha = 0.96f),
                    1.0f to palette.backgroundPrimary
                )
            )
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .background(bottomFadeBrush)
            .navigationBarsPadding()
            .testTag("shrey_floating_bottom_bar"),
        contentAlignment = Alignment.Center
    ) {
        val isCompactWidth = maxWidth < 360.dp
        val outerHorizontalPad = if (isCompactWidth) 14.dp else 20.dp
        val fontScale = density.fontScale
        val compactLabels = isCompactWidth || fontScale > 1.25f

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = outerHorizontalPad, end = outerHorizontalPad, top = 6.dp, bottom = 10.dp),
            contentAlignment = Alignment.Center
        ) {
            val dockContainerModifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 420.dp)
                .height(64.dp)

            val dockTrackContent: @Composable () -> Unit = {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(5.dp)
                ) {
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(tabCount) {
                            val trackWidthPx = size.width.toFloat()
                            // Crisp 4dp drag-start threshold keeps finger tracking immediate on the
                            // non-vertically-scrollable dock while leaving taps cleanly unconsumed.
                            val dragStartSlopPx = 4.dp.toPx()
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                val pointerId = down.id
                                var dragStarted = false
                                var completedNormally = false
                                var accumulatedDx = 0f
                                var accumulatedDy = 0f

                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == pointerId } ?: break
                                    if (!change.pressed) {
                                        completedNormally = true
                                        if (dragStarted) {
                                            change.consume()
                                            val target = ShreyDockPhysics.snapToNearestTab(rawDragPosition, tabCount)
                                            val startPos = rawDragPosition
                                            isDragging = false
                                            isSettlingFromDrag = true
                                            latestHaptics.confirm()
                                            if (target != latestSelectedIndex) {
                                                latestOnSelectIndex(target)
                                            }
                                            settleJob?.cancel()
                                            settleJob = coroutineScope.launch {
                                                settleAnimatable.snapTo(startPos)
                                                if (latestReducedMotion) {
                                                    settleAnimatable.snapTo(target.toFloat())
                                                } else {
                                                    settleAnimatable.animateTo(
                                                        targetValue = target.toFloat(),
                                                        animationSpec = ShreyMotion.dockSpring
                                                    )
                                                }
                                                // Wait briefly for an attached pager to converge so handoff never snaps backward
                                                val externalProvider = latestPagePositionProvider
                                                if (externalProvider != null) {
                                                    kotlinx.coroutines.withTimeoutOrNull(420L) {
                                                        snapshotFlow { externalProvider.invoke() }
                                                            .first { pos -> abs(pos - target.toFloat()) < 0.025f }
                                                    }
                                                }
                                                isSettlingFromDrag = false
                                            }
                                        }
                                        break
                                    }

                                    val delta = change.position - change.previousPosition
                                    if (!dragStarted) {
                                        accumulatedDx += delta.x
                                        accumulatedDy += delta.y
                                        if (abs(accumulatedDx) >= dragStartSlopPx &&
                                            abs(accumulatedDx) >= abs(accumulatedDy)
                                        ) {
                                            dragStarted = true
                                            change.consume()
                                            settleJob?.cancel()
                                            isSettlingFromDrag = false
                                            isDragging = true
                                            val pos = ShreyDockPhysics.pointerXToContinuousPosition(
                                                pointerX = change.position.x,
                                                trackWidthPx = trackWidthPx,
                                                tabCount = tabCount
                                            )
                                            rawDragPosition = pos
                                            lastHapticSlot = ShreyDockPhysics.snapToNearestTab(pos, tabCount)
                                            latestHaptics.tap()
                                        }
                                    } else {
                                        change.consume()
                                        val pos = ShreyDockPhysics.pointerXToContinuousPosition(
                                            pointerX = change.position.x,
                                            trackWidthPx = trackWidthPx,
                                            tabCount = tabCount
                                        )
                                        rawDragPosition = pos
                                        val hoveredSlot = ShreyDockPhysics.snapToNearestTab(pos, tabCount)
                                        if (hoveredSlot != lastHapticSlot) {
                                            lastHapticSlot = hoveredSlot
                                            latestHaptics.tap()
                                        }
                                    }
                                }

                                if (dragStarted && !completedNormally) {
                                    val restoreTarget = latestSelectedIndex
                                    val startPos = rawDragPosition
                                    isDragging = false
                                    isSettlingFromDrag = true
                                    settleJob?.cancel()
                                    settleJob = coroutineScope.launch {
                                        settleAnimatable.snapTo(startPos)
                                        if (latestReducedMotion) {
                                            settleAnimatable.snapTo(restoreTarget.toFloat())
                                        } else {
                                            settleAnimatable.animateTo(
                                                targetValue = restoreTarget.toFloat(),
                                                animationSpec = ShreyMotion.dockSpring
                                            )
                                        }
                                        isSettlingFromDrag = false
                                    }
                                }
                            }
                        }
                        .testTag("shrey_dock_track")
                ) {
                    val slotWidthDp = maxWidth / tabCount
                    val slotWidthPx = with(density) { slotWidthDp.toPx() }
                    val iconLiftMaxPx = with(density) { 1.2.dp.toPx() }

                    // Sliding active-selection capsule (deferred graphicsLayer read = 0 recompositions/frame)
                    val capsuleMotionModifier = Modifier
                        .width(slotWidthDp)
                        .fillMaxHeight()
                        .graphicsLayer {
                            translationX = slotWidthPx * readDisplayPosition()
                            scaleX = capsuleScaleX
                            scaleY = capsuleScaleY
                        }

                    if (useGlassDock) {
                        ShreyRefractiveGlassSurface(
                            role = ShreyGlassSurfaceRole.CAPSULE,
                            shape = DockCapsuleShape,
                            cornerRadius = 24.dp,
                            elevation = if (palette.isDark) 2.dp else 4.dp,
                            shadowColor = if (palette.isDark) {
                                Color.Black.copy(alpha = 0.40f)
                            } else {
                                Color.Black.copy(alpha = 0.16f)
                            },
                            modifier = capsuleMotionModifier
                                .testTag("shrey_dock_active_capsule")
                        )
                    } else {
                        Box(
                            modifier = capsuleMotionModifier
                                .clip(DockCapsuleShape)
                                .background(palette.dockCapsuleFill)
                                .border(0.75.dp, palette.dockCapsuleBorder, DockCapsuleShape)
                                .testTag("shrey_dock_active_capsule")
                        )
                    }

                    // Interactive tab slots with deferred motion & jitter-free typography
                    val inactiveTint = if (useGlassDock) {
                        palette.textSecondary
                    } else {
                        palette.textTertiary
                    }
                    Row(
                        modifier = Modifier.fillMaxSize(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        destinations.forEachIndexed { index, dest ->
                            val isSelected = index == clampedSelectedIndex
                            val isHighlighted by remember(index, readDisplayPosition) {
                                derivedStateOf {
                                    ShreyDockPhysics.proximityWeight(readDisplayPosition(), index) >= 0.52f
                                }
                            }
                            val iconTint by animateColorAsState(
                                targetValue = if (isHighlighted) palette.accent else inactiveTint,
                                animationSpec = if (reducedMotion) tween(0) else tween(110),
                                label = "dock_icon_tint_$index"
                            )
                            val labelTint by animateColorAsState(
                                targetValue = if (isHighlighted) palette.textPrimary else inactiveTint,
                                animationSpec = if (reducedMotion) tween(0) else tween(110),
                                label = "dock_label_tint_$index"
                            )

                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .clip(DockCapsuleShape)
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null,
                                        role = Role.Tab,
                                        onClick = {
                                            if (index != clampedSelectedIndex) {
                                                settleJob?.cancel()
                                                isSettlingFromDrag = false
                                                haptics.tap()
                                                onSelectIndex(index)
                                            }
                                        }
                                    )
                                    .semantics {
                                        selected = isSelected
                                        contentDescription = dest.label
                                        if (dest.badgeCount > 0) {
                                            stateDescription = "${dest.badgeCount} active"
                                        }
                                    }
                                    .testTag("nav_${dest.id}"),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Box(
                                        modifier = Modifier.graphicsLayer {
                                            if (!reducedMotion) {
                                                val p = ShreyDockPhysics.proximityWeight(readDisplayPosition(), index)
                                                val s = 1f + (0.07f * p)
                                                scaleX = s
                                                scaleY = s
                                                translationY = -iconLiftMaxPx * p
                                            }
                                        }
                                    ) {
                                        Icon(
                                            imageVector = if (isHighlighted) dest.selectedIcon else dest.icon,
                                            contentDescription = null,
                                            tint = iconTint,
                                            modifier = Modifier.size(21.dp)
                                        )
                                        this@Column.AnimatedVisibility(
                                            visible = dest.badgeCount > 0,
                                            enter = if (reducedMotion) {
                                                androidx.compose.animation.EnterTransition.None
                                            } else {
                                                fadeIn(tween(140)) + scaleIn(tween(180))
                                            },
                                            exit = if (reducedMotion) {
                                                androidx.compose.animation.ExitTransition.None
                                            } else {
                                                fadeOut(tween(120)) + scaleOut(tween(140))
                                            },
                                            modifier = Modifier.align(Alignment.TopEnd)
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(8.dp)
                                                    .clip(CircleShape)
                                                    .background(palette.accent)
                                                    .border(1.2.dp, palette.dockSurface, CircleShape)
                                            )
                                        }
                                    }
                                    Text(
                                        text = dest.label,
                                        style = (if (compactLabels) {
                                            MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp)
                                        } else {
                                            MaterialTheme.typography.labelMedium.copy(fontSize = 11.5.sp)
                                        }).copy(fontWeight = FontWeight.Medium),
                                        color = labelTint,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }
            }

            if (useGlassDock) {
                ShreyRefractiveGlassSurface(
                    role = ShreyGlassSurfaceRole.DOCK,
                    shape = DockOuterShape,
                    cornerRadius = 30.dp,
                    elevation = ShreyElevation.dock,
                    shadowColor = palette.dockShadow,
                    modifier = dockContainerModifier
                ) {
                    dockTrackContent()
                }
            } else {
                Box(
                    modifier = dockContainerModifier
                        .shadow(
                            elevation = ShreyElevation.dock,
                            shape = DockOuterShape,
                            ambientColor = palette.dockShadow,
                            spotColor = palette.dockShadow
                        )
                        .clip(DockOuterShape)
                        .background(palette.dockSurface)
                        .border(0.75.dp, palette.dockBorder, DockOuterShape)
                ) {
                    dockTrackContent()
                }
            }
        }
    }
}
