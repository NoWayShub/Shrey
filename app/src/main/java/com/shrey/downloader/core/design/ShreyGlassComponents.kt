package com.shrey.downloader.core.design

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

/**
 * Canonical Shrey Liquid Glass primitives built directly on [ShreyRefractiveGlassSurface].
 *
 * When rendered within a screen that provides [LocalShreyGlassBackdrop] (and
 * [LocalShreyGlassOverlayHost] for same-window dropdowns), every button, dropdown menu, and
 * modal sheet genuinely samples and Gaussian-blurs the live underlying UI or video backdrop
 * through the exact same GPU `RenderEffect` + React Bits AGSL refraction pipeline as Shrey's
 * bottom navigation dock.
 */

private val GlassDropdownShape = RoundedCornerShape(20.dp)
private val GlassSheetShape = RoundedCornerShape(24.dp)

internal class AnchoredGlassMenuEntry(
    val key: Any,
    val anchorBoundsInRoot: Rect,
    val offset: DpOffset,
    val shape: Shape,
    val cornerRadius: Dp,
    val onDismissRequest: () -> Unit,
    val content: @Composable ColumnScope.() -> Unit
)

/**
 * Same-window overlay coordinator for [ShreyGlassDropdownMenu].
 *
 * Material3's [DropdownMenu] opens a separate OS `PopupWindow`, which cannot safely sample the
 * main Activity window's GPU `GraphicsLayer` (`RenderNode`) across `HardwareRenderer` contexts
 * and breaks root coordinate alignment. Hosting dropdowns inside [ShreyGlassOverlayHost] in the
 * same window keeps root coordinates exact and lets every 3-dot menu run real GPU Gaussian blur
 * + React Bits edge refraction over the screen behind it.
 */
@Stable
class ShreyGlassOverlayHostState {
    internal var activeMenu by mutableStateOf<AnchoredGlassMenuEntry?>(null)
        private set

    internal var isOverlayRendered by mutableStateOf(false)

    val isOverlayVisible: Boolean
        get() = activeMenu != null

    /**
     * Stays `true` from the moment a dropdown opens until its exit animation fully finishes so
     * the underlying full-viewport backdrop snapshot remains intact throughout dismissal.
     */
    val isBackdropNeeded: Boolean
        get() = activeMenu != null || isOverlayRendered

    internal fun showOrUpdateMenu(entry: AnchoredGlassMenuEntry) {
        activeMenu = entry
    }

    internal fun dismissMenu(key: Any) {
        if (activeMenu?.key === key) {
            activeMenu = null
        }
    }

    fun dismissActive() {
        val current = activeMenu ?: return
        activeMenu = null
        current.onDismissRequest()
    }
}

val LocalShreyGlassOverlayHost = staticCompositionLocalOf<ShreyGlassOverlayHostState?> { null }

@Composable
fun rememberShreyGlassOverlayHostState(): ShreyGlassOverlayHostState {
    return remember { ShreyGlassOverlayHostState() }
}

/**
 * Fullscreen same-window overlay layer that renders anchored [ShreyGlassDropdownMenu] instances
 * directly above the main content so [ShreyRefractiveGlassSurface] (`PANEL`) can genuinely blur
 * and refract the screen or video behind the menu with smooth [ShreyMotion] entrance/exit
 * animations and zero flicker on dismissal.
 */
@Composable
fun ShreyGlassOverlayHost(
    state: ShreyGlassOverlayHostState,
    modifier: Modifier = Modifier
) {
    val palette = ShreyThemeTokens.palette
    val reducedMotion = LocalReducedMotion.current
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current

    val activeEntry = state.activeMenu
    var renderedEntry by remember { mutableStateOf<AnchoredGlassMenuEntry?>(null) }
    val revealProgress = remember { Animatable(0f) }

    LaunchedEffect(activeEntry, reducedMotion) {
        if (activeEntry != null) {
            val isNewMenu = renderedEntry?.key !== activeEntry.key
            renderedEntry = activeEntry
            state.isOverlayRendered = true
            if (isNewMenu && revealProgress.value <= 0.01f) {
                revealProgress.snapTo(0f)
            }
            if (reducedMotion) {
                revealProgress.snapTo(1f)
            } else {
                revealProgress.animateTo(
                    targetValue = 1f,
                    animationSpec = ShreyMotion.standardTween(ShreyMotion.MediumDurationMs)
                )
            }
        } else if (renderedEntry != null) {
            if (reducedMotion) {
                revealProgress.snapTo(0f)
            } else {
                revealProgress.animateTo(
                    targetValue = 0f,
                    animationSpec = ShreyMotion.standardTween(ShreyMotion.FastDurationMs)
                )
            }
            renderedEntry = null
            state.isOverlayRendered = false
        }
    }

    BackHandler(enabled = activeEntry != null) {
        state.dismissActive()
    }

    var hostOriginInRoot by remember { mutableStateOf(Offset.Zero) }
    var hostSizePx by remember { mutableStateOf(IntSize.Zero) }
    var menuSizePx by remember { mutableStateOf(IntSize.Zero) }

    val statusBarTopPx = WindowInsets.statusBars.getTop(density)
    val navBarBottomPx = WindowInsets.navigationBars.getBottom(density)
    val cutoutLeftPx = WindowInsets.displayCutout.getLeft(density, layoutDirection)
    val cutoutRightPx = WindowInsets.displayCutout.getRight(density, layoutDirection)
    val cutoutTopPx = WindowInsets.displayCutout.getTop(density)
    val edgeMarginPx = with(density) { 12.dp.roundToPx() }
    val anchorGapPx = with(density) { 4.dp.roundToPx() }
    val liftTravelPx = with(density) { 7.dp.toPx() }

    Box(
        modifier = modifier
            .fillMaxSize()
            .onGloballyPositioned { coords ->
                hostOriginInRoot = coords.positionInRoot()
            }
            .onSizeChanged { newSize ->
                if (hostSizePx != newSize) {
                    hostSizePx = newSize
                }
            }
    ) {
        val entry = activeEntry ?: renderedEntry
        if (entry != null) {
            val dismissInteraction = remember { MutableInteractionSource() }
            val menuInteraction = remember { MutableInteractionSource() }

            val offsetXPx = with(density) { entry.offset.x.roundToPx() }
            val offsetYPx = with(density) { entry.offset.y.roundToPx() }

            val safeLeft = cutoutLeftPx + edgeMarginPx
            val safeRight = cutoutRightPx + edgeMarginPx
            val safeTop = maxOf(statusBarTopPx, cutoutTopPx) + edgeMarginPx
            val safeBottom = navBarBottomPx + edgeMarginPx

            val hostW = hostSizePx.width.coerceAtLeast(1)
            val hostH = hostSizePx.height.coerceAtLeast(1)
            val menuW = menuSizePx.width.coerceAtLeast(with(density) { 204.dp.roundToPx() })
            val menuH = menuSizePx.height.coerceAtLeast(with(density) { 120.dp.roundToPx() })

            val anchorLocalRight = (entry.anchorBoundsInRoot.right - hostOriginInRoot.x).roundToInt()
            val anchorLocalTop = (entry.anchorBoundsInRoot.top - hostOriginInRoot.y).roundToInt()
            val anchorLocalBottom = (entry.anchorBoundsInRoot.bottom - hostOriginInRoot.y).roundToInt()

            val maxX = (hostW - safeRight - menuW).coerceAtLeast(safeLeft)
            val desiredX = anchorLocalRight - menuW + offsetXPx
            val clampedX = desiredX.coerceIn(safeLeft, maxX)

            val fitsBelow = (anchorLocalBottom + anchorGapPx + offsetYPx + menuH) <= (hostH - safeBottom)
            val maxY = (hostH - safeBottom - menuH).coerceAtLeast(safeTop)
            val desiredY = if (fitsBelow) {
                anchorLocalBottom + anchorGapPx + offsetYPx
            } else {
                anchorLocalTop - menuH - anchorGapPx - offsetYPx
            }
            val clampedY = desiredY.coerceIn(safeTop, maxY)

            val pivotOrigin = if (fitsBelow) {
                TransformOrigin(0.88f, 0.0f)
            } else {
                TransformOrigin(0.88f, 1.0f)
            }
            val maxMenuHeightDp = with(density) {
                (hostH - safeTop - safeBottom).coerceAtLeast(160).toDp()
            }

            // Transparent touch catcher (NO fullscreen dimming; releases input immediately on exit)
            val backdropTouchModifier = if (activeEntry != null) {
                Modifier
                    .fillMaxSize()
                    .clickable(
                        interactionSource = dismissInteraction,
                        indication = null,
                        onClick = { state.dismissActive() }
                    )
            } else {
                Modifier.fillMaxSize()
            }

            Box(modifier = backdropTouchModifier) {
                Box(
                    modifier = Modifier
                        .offset { IntOffset(clampedX, clampedY) }
                        .onSizeChanged { newSize ->
                            if (menuSizePx != newSize) {
                                menuSizePx = newSize
                            }
                        }
                        .graphicsLayer {
                            val p = revealProgress.value.coerceIn(0f, 1f)
                            val sc = 0.90f + 0.10f * p
                            alpha = p
                            scaleX = sc
                            scaleY = sc
                            translationY = (1f - p) * if (fitsBelow) -liftTravelPx else liftTravelPx
                            transformOrigin = pivotOrigin
                        }
                        .clickable(
                            interactionSource = menuInteraction,
                            indication = null,
                            onClick = {}
                        )
                ) {
                    ShreyRefractiveGlassSurface(
                        role = ShreyGlassSurfaceRole.PANEL,
                        shape = entry.shape,
                        cornerRadius = entry.cornerRadius,
                        elevation = if (palette.isDark) 12.dp else 8.dp,
                        shadowColor = if (palette.isDark) Color(0x88000000) else Color(0x2A000000),
                        modifier = Modifier
                            .widthIn(min = 204.dp, max = 280.dp)
                            .heightIn(max = maxMenuHeightDp)
                    ) {
                        Column(
                            modifier = Modifier
                                .width(IntrinsicSize.Max)
                                .verticalScroll(rememberScrollState())
                                .padding(vertical = 6.dp),
                            content = entry.content
                        )
                    }
                }
            }
        }
    }
}

/**
 * Canonical circular Shrey Liquid Glass button using [ShreyGlassSurfaceRole.CONTROL].
 *
 * When a [LocalShreyGlassBackdrop] is present (API 31+ HW accelerated), genuinely blurs and
 * refracts the live pixels behind the circle with the exact restrained darkness of the 1× pill
 * and footer navigation dock.
 */
@Composable
fun ShreyGlassCircleButton(
    onClick: () -> Unit,
    contentDescription: String,
    size: Dp,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    active: Boolean = false,
    strongHaptic: Boolean = false,
    elevation: Dp = 6.dp,
    content: @Composable () -> Unit
) {
    val palette = ShreyThemeTokens.palette
    val haptics = rememberShreyHaptics()
    val reducedMotion = LocalReducedMotion.current
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    val scale by animateFloatAsState(
        targetValue = if (isPressed && enabled) 0.91f else 1f,
        animationSpec = if (reducedMotion) snap() else ShreyMotion.pressSpring,
        label = "shrey_glass_circle_scale"
    )

    val contentAlpha = if (enabled) 1f else 0.42f
    val activeBorderColor = if (palette.isDark) {
        Color.White.copy(alpha = 0.36f)
    } else {
        palette.textPrimary.copy(alpha = 0.24f)
    }

    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClickLabel = contentDescription
            ) {
                if (strongHaptic) haptics.confirm() else haptics.tap()
                onClick()
            }
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center
    ) {
        // Keep the refractive glass disc at full alpha = 1f even when disabled so Previous,
        // Play/Pause, and Next ALWAYS share identical live GPU backdrop blur; dim ONLY the glyph.
        ShreyRefractiveGlassSurface(
            role = ShreyGlassSurfaceRole.CONTROL,
            shape = CircleShape,
            cornerRadius = size / 2f,
            elevation = elevation,
            shadowColor = if (palette.isDark) Color(0x66000000) else Color(0x26000000),
            modifier = Modifier
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
                .size(size)
                .then(
                    if (active) Modifier.border(0.9.dp, activeBorderColor, CircleShape) else Modifier
                )
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = contentAlpha },
                contentAlignment = Alignment.Center
            ) {
                content()
            }
        }
    }
}

/**
 * Canonical rounded pill Shrey Liquid Glass button using [ShreyGlassSurfaceRole.CONTROL].
 * Keeps identical restrained smoked-glass brightness across all utility actions; active states
 * add a subtle optical edge highlight rather than turning into a bright milky fill.
 */
@Composable
fun ShreyGlassPillButton(
    onClick: () -> Unit,
    contentDescription: String,
    modifier: Modifier = Modifier,
    height: Dp = 36.dp,
    active: Boolean = false,
    icon: ImageVector? = null,
    label: String? = null,
    contentColor: Color = Color.White
) {
    val palette = ShreyThemeTokens.palette
    val haptics = rememberShreyHaptics()
    val reducedMotion = LocalReducedMotion.current
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.94f else 1f,
        animationSpec = if (reducedMotion) snap() else ShreyMotion.pressSpring,
        label = "shrey_glass_pill_scale"
    )
    val corner = height / 2f
    val pillShape = RoundedCornerShape(corner)
    val activeBorderColor = if (palette.isDark) {
        Color.White.copy(alpha = 0.38f)
    } else {
        palette.textPrimary.copy(alpha = 0.24f)
    }

    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClickLabel = contentDescription
            ) {
                haptics.tap()
                onClick()
            }
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center
    ) {
        ShreyRefractiveGlassSurface(
            role = ShreyGlassSurfaceRole.CONTROL,
            shape = pillShape,
            cornerRadius = corner,
            elevation = 4.dp,
            shadowColor = if (palette.isDark) Color(0x55000000) else Color(0x22000000),
            modifier = Modifier
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
                .height(height)
                .then(
                    if (active) Modifier.border(0.9.dp, activeBorderColor, pillShape) else Modifier
                )
        ) {
            Row(
                modifier = Modifier
                    .fillMaxHeight()
                    .padding(horizontal = if (label != null) 12.dp else 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                if (icon != null) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = contentColor,
                        modifier = Modifier.size(17.dp)
                    )
                }
                if (label != null) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontFamily = ShreySansFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 12.sp
                        ),
                        color = contentColor,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

/**
 * Canonical Shrey Liquid Glass overflow dropdown menu ([ShreyGlassSurfaceRole.PANEL]).
 *
 * When hosted inside a screen providing [LocalShreyGlassOverlayHost] (Library, Downloads, and
 * Video Player), renders in the same window anchored to its parent trigger button so
 * [ShreyRefractiveGlassSurface] samples and genuinely Gaussian-blurs the real screen/video behind
 * the menu. Falls back safely to Material3 [DropdownMenu] if no overlay host is present.
 */
@Composable
fun ShreyGlassDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    offset: DpOffset = DpOffset(0.dp, 0.dp),
    shape: Shape = GlassDropdownShape,
    cornerRadius: Dp = 20.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    val overlayHost = LocalShreyGlassOverlayHost.current
    val backdropState = LocalShreyGlassBackdrop.current

    if (overlayHost != null) {
        val menuKey = remember { Any() }
        var anchorBounds by remember { mutableStateOf(Rect.Zero) }
        val latestDismiss by rememberUpdatedState(onDismissRequest)
        val latestContent by rememberUpdatedState(content)

        // Zero-size anchor probe capturing the enclosing trigger Box's exact root bounds
        Box(
            modifier = Modifier
                .size(0.dp)
                .onGloballyPositioned { coords ->
                    val bounds = coords.parentLayoutCoordinates?.boundsInRoot() ?: coords.boundsInRoot()
                    if (bounds != anchorBounds && bounds != Rect.Zero) {
                        anchorBounds = bounds
                    }
                }
        )

        LaunchedEffect(expanded, anchorBounds, offset, shape, cornerRadius) {
            if (expanded) {
                if (backdropState?.useDedicatedOverlayLayer == true) {
                    backdropState.requestOverlaySnapshot()
                } else {
                    backdropState?.requestRecapture(force = true)
                }
                overlayHost.showOrUpdateMenu(
                    AnchoredGlassMenuEntry(
                        key = menuKey,
                        anchorBoundsInRoot = anchorBounds,
                        offset = offset,
                        shape = shape,
                        cornerRadius = cornerRadius,
                        onDismissRequest = { latestDismiss() },
                        content = { latestContent() }
                    )
                )
            } else {
                overlayHost.dismissMenu(menuKey)
            }
        }

        DisposableEffect(menuKey) {
            onDispose {
                overlayHost.dismissMenu(menuKey)
            }
        }
        return
    }

    // Fallback when no same-window ShreyGlassOverlayHost is installed
    val palette = ShreyThemeTokens.palette
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        offset = offset,
        shape = RectangleShape,
        containerColor = Color.Transparent,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 2.dp)
        ) {
            ShreyRefractiveGlassSurface(
                role = ShreyGlassSurfaceRole.PANEL,
                shape = shape,
                cornerRadius = cornerRadius,
                elevation = if (palette.isDark) 10.dp else 8.dp,
                shadowColor = if (palette.isDark) Color(0x88000000) else Color(0x2A000000),
                modifier = Modifier.widthIn(min = 196.dp)
            ) {
                Column(
                    modifier = Modifier.padding(vertical = 6.dp),
                    content = content
                )
            }
        }
    }
}

/**
 * Canonical floating Shrey Liquid Glass sheet/panel ([ShreyGlassSurfaceRole.PANEL]) for player
 * overlays (Audio & Subtitles, Playback Speed, Video Details) and future modal controls.
 *
 * Uses a minimal outside touch-catcher (no heavy fullscreen dimming) so the genuinely blurred
 * underlying video/UI remains visibly frosted behind the panel with generous spacing.
 */
@Composable
fun ShreyGlassSheetPanel(
    title: String,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    maxWidth: Dp = 440.dp,
    maxHeight: Dp = 400.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    val palette = ShreyThemeTokens.palette
    val dismissInteraction = remember { MutableInteractionSource() }
    val panelInteraction = remember { MutableInteractionSource() }
    val primaryText = if (palette.isDark) Color.White else palette.textPrimary
    val dividerColor = if (palette.isDark) Color.White.copy(alpha = 0.11f) else palette.divider

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.10f))
            .clickable(
                interactionSource = dismissInteraction,
                indication = null,
                onClick = onDismiss
            )
            .statusBarsPadding()
            .navigationBarsPadding()
            .displayCutoutPadding()
            .padding(horizontal = 20.dp, vertical = 16.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .widthIn(min = 280.dp, max = maxWidth)
                .heightIn(max = maxHeight)
                .clickable(
                    interactionSource = panelInteraction,
                    indication = null,
                    onClick = {}
                )
        ) {
            ShreyRefractiveGlassSurface(
                role = ShreyGlassSurfaceRole.PANEL,
                shape = GlassSheetShape,
                cornerRadius = 24.dp,
                elevation = if (palette.isDark) 16.dp else 10.dp,
                shadowColor = if (palette.isDark) Color(0x99000000) else Color(0x2E000000),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 16.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleLarge.copy(
                                fontFamily = ShreyDisplayFamily,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 18.sp
                            ),
                            color = primaryText
                        )

                        ShreyGlassCircleButton(
                            onClick = onDismiss,
                            contentDescription = "Close $title",
                            size = 34.dp,
                            elevation = 0.dp,
                            modifier = Modifier.testTag("video_panel_close")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = null,
                                tint = primaryText,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }

                    Spacer(Modifier.height(10.dp))
                    HorizontalDivider(color = dividerColor)
                    Spacer(Modifier.height(12.dp))

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .padding(bottom = 8.dp),
                        content = content
                    )
                }
            }
        }
    }
}
