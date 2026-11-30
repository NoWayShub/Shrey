package com.shrey.downloader.core.design

import android.graphics.RenderEffect as AndroidRenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader as AndroidShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shrey.downloader.core.diagnostics.ShreyPerfDebugConfig
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.min
import kotlin.math.roundToInt

private val HeaderFadeTailDp = 26.dp
private val HeaderFadeShaderZoneDp = 30.dp
private val FilterTrackShape = RoundedCornerShape(23.dp)
private val FilterCapsuleShape = RoundedCornerShape(19.dp)

@Stable
private class LocalHeaderBackdropState(
    val graphicsLayer: GraphicsLayer
) {
    var isRecorded: Boolean = false
    var backdropScale: Float = BACKDROP_DOWNSAMPLE_SCALE

    private var sliceInvalidator: (() -> Unit)? = null

    fun registerSliceInvalidator(invalidator: () -> Unit) {
        sliceInvalidator = invalidator
    }

    fun unregisterSliceInvalidator(invalidator: () -> Unit) {
        if (sliceInvalidator === invalidator) {
            sliceInvalidator = null
        }
    }

    fun notifyUpdated() {
        sliceInvalidator?.invoke()
    }
}

/**
 * Reusable sticky frosted/blurred header layout for top-level scrollable screens
 * (Library, Downloads, Settings).
 *
 * Architecture & performance guarantees:
 * - Sibling isolation: records ONLY the scrollable list content into a local GPU [GraphicsLayer]
 *   (never samples `LocalShreyGlassBackdrop`, completely avoiding `RenderNode` recursion).
 * - Transparent canvas preservation: records only list items (no opaque rect), so Shrey's studio
 *   canvas shines untouched between cards, and fills the header's own local blur input with
 *   `palette.backgroundPrimary` so blurred edges never darken against empty gaps.
 * - Zero idle overhead: when resting at scroll offset 0, skips backdrop recording and header
 *   blur completely; smoothly emerges as content scrolls behind the header via deferred
 *   `graphicsLayer { alpha = ... }` (zero recompositions per scroll frame).
 * - Seamless gradual fade at the bottom edge on all API tiers:
 *   - API 33+ (HW, !reducedMotion): chained `RenderEffect.createBlurEffect` + AGSL
 *     `HEADER_FROSTED_FADE_AGSL` monochrome frost & smooth 1.5-power cubic alpha feather to `0.0`.
 *   - API 31–32 (HW, !reducedMotion): `RenderEffect.createBlurEffect` inside `CompositingStrategy.Offscreen`
 *     masked with `BlendMode.DstIn` smooth vertical gradient + monochrome frosted veil.
 *   - API 29–30 / reduced motion / non-HW (Robolectric): cached `drawWithCache` smooth multi-stop
 *     monochrome gradient fallback.
 */
@Composable
fun ShreyFrostedHeaderLayout(
    listState: LazyListState,
    estimatedHeaderHeight: Dp,
    modifier: Modifier = Modifier,
    headerContent: @Composable ColumnScope.() -> Unit,
    content: @Composable (topContentPadding: Dp) -> Unit
) {
    val reducedMotion = LocalReducedMotion.current
    val density = LocalDensity.current
    val view = LocalView.current

    val statusBarTop = with(density) { WindowInsets.statusBars.getTop(this).toDp() }
    val scrollFadeThresholdPx = remember(density) {
        with(density) { 20.dp.toPx().coerceAtLeast(1f) }
    }

    val isHardwareAccelerated = view.isHardwareAccelerated
    val apiLevel = Build.VERSION.SDK_INT
    val frostedHeadersEnabled = ShreyPerfDebugConfig.frostedHeadersEnabled
    val supportsHeaderBlur = frostedHeadersEnabled &&
        isHardwareAccelerated &&
        !reducedMotion &&
        apiLevel >= Build.VERSION_CODES.S

    val headerBackdropState: LocalHeaderBackdropState? = if (supportsHeaderBlur) {
        val layer = rememberGraphicsLayer()
        remember(layer) { LocalHeaderBackdropState(layer) }
    } else {
        null
    }

    // Measure the interactive header content height (excluding the bottom feather tail) so the
    // scrollable list starts cleanly beneath the sticky header with zero overlap or jump.
    var measuredHeaderContentHeightPx by remember { mutableIntStateOf(0) }
    val topContentPadding = if (measuredHeaderContentHeightPx > 0) {
        with(density) { measuredHeaderContentHeightPx.toDp() } + 4.dp
    } else {
        statusBarTop + estimatedHeaderHeight + 4.dp
    }

    // Narrow top strip height needed for the frosted header + feather tail + blur kernel margin
    val headerStripHeightPx = remember(measuredHeaderContentHeightPx, statusBarTop, estimatedHeaderHeight, density) {
        with(density) {
            val basePx = if (measuredHeaderContentHeightPx > 0) {
                measuredHeaderContentHeightPx
            } else {
                (statusBarTop + estimatedHeaderHeight).roundToPx()
            }
            basePx + (HeaderFadeTailDp + 14.dp).roundToPx()
        }
    }

    // Deferred scroll progress reader — evaluated only inside draw/graphicsLayer phases
    val readFrostAlpha: () -> Float = remember(listState, scrollFadeThresholdPx) {
        {
            if (listState.firstVisibleItemIndex > 0) {
                1f
            } else {
                (listState.firstVisibleItemScrollOffset / scrollFadeThresholdPx).coerceIn(0f, 1f)
            }
        }
    }

    Box(
        modifier = modifier.fillMaxSize()
    ) {
        // Child 1: Scrollable screen content (drawn directly to screen; records only a tiny 0.5x
        // top strip while scrolled so there is zero full-screen GraphicsLayer nesting).
        Box(
            modifier = Modifier
                .fillMaxSize()
                .recordForFrostedHeader(
                    state = headerBackdropState,
                    listState = listState,
                    stripHeightPx = headerStripHeightPx
                ),
            contentAlignment = Alignment.TopCenter
        ) {
            content(topContentPadding)
        }

        // Child 2: Sticky frosted header pinned to top safe area
        ShreyFrostedHeader(
            backdropState = headerBackdropState,
            frostedHeadersEnabled = frostedHeadersEnabled,
            readFrostAlpha = readFrostAlpha,
            measuredContentHeightPx = measuredHeaderContentHeightPx,
            onHeaderContentHeightChanged = { newHeightPx ->
                if (newHeightPx > 0 && newHeightPx != measuredHeaderContentHeightPx) {
                    measuredHeaderContentHeightPx = newHeightPx
                }
            },
            estimatedFallbackHeight = statusBarTop + estimatedHeaderHeight,
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter),
            content = headerContent
        )
    }
}

private fun Modifier.recordForFrostedHeader(
    state: LocalHeaderBackdropState?,
    listState: LazyListState,
    stripHeightPx: Int
): Modifier {
    if (state == null) return this
    return this.drawWithContent {
        // Always draw scrollable list directly to screen (zero full-screen offscreen layer)
        drawContent()

        // Skip top-strip capture during outer dock strip capture pass
        if (isCapturingDockStrip) return@drawWithContent

        val needsBackdrop = listState.firstVisibleItemIndex > 0 ||
            listState.firstVisibleItemScrollOffset > 0 ||
            listState.isScrollInProgress
        if (!needsBackdrop) return@drawWithContent

        val w = size.width
        val h = size.height
        if (w <= 1f || h <= 1f || stripHeightPx <= 0) return@drawWithContent

        val targetStripH = min(h, stripHeightPx.toFloat()).coerceAtLeast(1f)
        val captureScale = BACKDROP_DOWNSAMPLE_SCALE
        val recW = (w * captureScale).roundToInt().coerceAtLeast(1)
        val recH = (targetStripH * captureScale).roundToInt().coerceAtLeast(1)

        state.graphicsLayer.record(size = IntSize(recW, recH)) {
            scale(scaleX = captureScale, scaleY = captureScale, pivot = Offset.Zero) {
                this@drawWithContent.drawContent()
            }
        }
        state.backdropScale = captureScale
        state.isRecorded = true
        state.notifyUpdated()
    }
}

private fun Modifier.shreyHeaderBackdropSlice(
    state: LocalHeaderBackdropState,
    readFrostAlpha: () -> Float,
    backgroundFill: Color
): Modifier = this then HeaderBackdropSliceElement(state, readFrostAlpha, backgroundFill)

private data class HeaderBackdropSliceElement(
    val state: LocalHeaderBackdropState,
    val readFrostAlpha: () -> Float,
    val backgroundFill: Color
) : ModifierNodeElement<HeaderBackdropSliceNode>() {
    override fun create(): HeaderBackdropSliceNode =
        HeaderBackdropSliceNode(state, readFrostAlpha, backgroundFill)

    override fun update(node: HeaderBackdropSliceNode) {
        node.updateState(state, readFrostAlpha, backgroundFill)
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "shreyHeaderBackdropSlice"
    }
}

private class HeaderBackdropSliceNode(
    private var state: LocalHeaderBackdropState,
    private var readFrostAlpha: () -> Float,
    private var backgroundFill: Color
) : Modifier.Node(), DrawModifierNode {
    private val invalidator: () -> Unit = {
        if (isAttached) {
            invalidateDraw()
        }
    }

    fun updateState(
        newState: LocalHeaderBackdropState,
        newReadFrostAlpha: () -> Float,
        newBackgroundFill: Color
    ) {
        if (state !== newState) {
            state.unregisterSliceInvalidator(invalidator)
            state = newState
            if (isAttached) {
                state.registerSliceInvalidator(invalidator)
            }
        }
        readFrostAlpha = newReadFrostAlpha
        backgroundFill = newBackgroundFill
        if (isAttached) {
            invalidateDraw()
        }
    }

    override fun onAttach() {
        state.registerSliceInvalidator(invalidator)
    }

    override fun onDetach() {
        state.unregisterSliceInvalidator(invalidator)
    }

    override fun ContentDrawScope.draw() {
        if (readFrostAlpha() <= 0.001f) return
        drawRect(backgroundFill)
        if (state.isRecorded) {
            val invScale = 1f / state.backdropScale.coerceAtLeast(0.1f)
            scale(scaleX = invScale, scaleY = invScale, pivot = Offset.Zero) {
                drawLayer(state.graphicsLayer)
            }
        }
    }
}

@Composable
private fun ShreyFrostedHeader(
    backdropState: LocalHeaderBackdropState?,
    frostedHeadersEnabled: Boolean,
    readFrostAlpha: () -> Float,
    measuredContentHeightPx: Int,
    onHeaderContentHeightChanged: (Int) -> Unit,
    estimatedFallbackHeight: Dp,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val palette = ShreyThemeTokens.palette
    val reducedMotion = LocalReducedMotion.current
    val density = LocalDensity.current
    val view = LocalView.current

    val isDark = palette.isDark
    val apiLevel = Build.VERSION.SDK_INT
    val isHardwareAccelerated = view.isHardwareAccelerated

    val useBlurBackdrop = frostedHeadersEnabled &&
        backdropState != null &&
        isHardwareAccelerated &&
        !reducedMotion &&
        apiLevel >= Build.VERSION_CODES.S
    val useAgslHeaderFade = useBlurBackdrop && apiLevel >= Build.VERSION_CODES.TIRAMISU

    val contentHeightDp = if (measuredContentHeightPx > 0) {
        with(density) { measuredContentHeightPx.toDp() }
    } else {
        estimatedFallbackHeight
    }
    val totalBackdropHeightDp = contentHeightDp + HeaderFadeTailDp
    var backdropSizePx by remember { mutableStateOf(IntSize.Zero) }

    // Paired with 0.5x downsampled top strip + 2x hardware bilinear upscale for equivalent
    // frosted softness at substantially lower GPU blur bandwidth.
    val blurRadiusPx = remember(isDark, density) {
        with(density) { (if (isDark) 7.dp else 7.5.dp).toPx().coerceAtLeast(1f) }
    }
    val fadeHeightPx = remember(density) {
        with(density) { HeaderFadeShaderZoneDp.toPx().coerceAtLeast(1f) }
    }

    val headerShader = remember(useAgslHeaderFade) {
        if (useAgslHeaderFade && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            compileHeaderShaderSafely(HEADER_FROSTED_FADE_AGSL)
        } else {
            null
        }
    }

    val agslHeaderRenderEffect: RenderEffect? = remember(
        useAgslHeaderFade,
        headerShader,
        backdropSizePx,
        blurRadiusPx,
        fadeHeightPx,
        isDark
    ) {
        if (!useAgslHeaderFade || headerShader == null || backdropSizePx.width <= 2 || backdropSizePx.height <= 2) {
            null
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            buildHeaderFrostedRenderEffect(
                shader = headerShader,
                widthPx = backdropSizePx.width.toFloat(),
                heightPx = backdropSizePx.height.toFloat(),
                fadeHeightPx = fadeHeightPx,
                blurRadiusPx = blurRadiusPx,
                isDark = isDark
            )
        } else {
            null
        }
    }

    val blurOnlyRenderEffect: RenderEffect? = remember(
        useBlurBackdrop,
        agslHeaderRenderEffect,
        blurRadiusPx
    ) {
        if (!useBlurBackdrop || agslHeaderRenderEffect != null) {
            null
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            buildHeaderBlurOnlyRenderEffect(blurRadiusPx)
        } else {
            null
        }
    }

    Box(modifier = modifier) {
        // Layer 1: Purely visual frosted/blurred backdrop + progressive bottom feather tail.
        // Contains no pointer listeners so touches pass through the soft bottom tail to list items.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(totalBackdropHeightDp)
                .onSizeChanged { newSize ->
                    if (backdropSizePx != newSize) {
                        backdropSizePx = newSize
                    }
                }
        ) {
            when {
                useAgslHeaderFade && backdropState != null && agslHeaderRenderEffect != null -> {
                    // Tier 1 (API 33+): Real GPU blur chained with AGSL monochrome frost & cubic bottom fade
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                alpha = readFrostAlpha()
                                clip = true
                                renderEffect = agslHeaderRenderEffect
                            }
                            .shreyHeaderBackdropSlice(
                                state = backdropState,
                                readFrostAlpha = readFrostAlpha,
                                backgroundFill = palette.backgroundPrimary
                            )
                    )
                }

                useBlurBackdrop && backdropState != null && blurOnlyRenderEffect != null -> {
                    // Tier 2 (API 31–32): Real GPU blur + Offscreen DstIn smooth vertical alpha fade
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                alpha = readFrostAlpha()
                                compositingStrategy = CompositingStrategy.Offscreen
                            }
                            .drawWithCache {
                                val h = size.height.coerceAtLeast(1f)
                                val fadeStart = ((h - fadeHeightPx) / h).coerceIn(0.45f, 0.88f)
                                val fadeMid1 = fadeStart + (1f - fadeStart) * 0.36f
                                val fadeMid2 = fadeStart + (1f - fadeStart) * 0.72f
                                val maskBrush = Brush.verticalGradient(
                                    colorStops = arrayOf(
                                        0.0f to Color.Black,
                                        fadeStart to Color.Black,
                                        fadeMid1 to Color.Black.copy(alpha = 0.68f),
                                        fadeMid2 to Color.Black.copy(alpha = 0.22f),
                                        1.0f to Color.Transparent
                                    )
                                )
                                val veilBrush = Brush.verticalGradient(
                                    colorStops = arrayOf(
                                        0.0f to palette.backgroundPrimary.copy(alpha = if (isDark) 0.78f else 0.80f),
                                        0.55f to palette.backgroundPrimary.copy(alpha = if (isDark) 0.62f else 0.66f),
                                        1.0f to palette.backgroundPrimary.copy(alpha = if (isDark) 0.50f else 0.56f)
                                    )
                                )
                                onDrawWithContent {
                                    if (readFrostAlpha() <= 0.001f) return@onDrawWithContent
                                    drawContent()
                                    drawRect(brush = veilBrush)
                                    drawRect(brush = maskBrush, blendMode = BlendMode.DstIn)
                                }
                            }
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    clip = true
                                    renderEffect = blurOnlyRenderEffect
                                }
                                .shreyHeaderBackdropSlice(
                                    state = backdropState,
                                    readFrostAlpha = readFrostAlpha,
                                    backgroundFill = palette.backgroundPrimary
                                )
                        )
                    }
                }

                else -> {
                    // Tier 3 (API 29–30, reduced motion, or non-HW / Robolectric): cached smooth vertical scrim
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                alpha = readFrostAlpha()
                            }
                            .drawWithCache {
                                val h = size.height.coerceAtLeast(1f)
                                val fadeStart = ((h - fadeHeightPx) / h).coerceIn(0.45f, 0.88f)
                                val fadeMid1 = fadeStart + (1f - fadeStart) * 0.36f
                                val fadeMid2 = fadeStart + (1f - fadeStart) * 0.72f
                                val scrimBrush = Brush.verticalGradient(
                                    colorStops = arrayOf(
                                        0.0f to palette.backgroundPrimary.copy(alpha = 0.96f),
                                        fadeStart to palette.backgroundPrimary.copy(alpha = 0.92f),
                                        fadeMid1 to palette.backgroundPrimary.copy(alpha = 0.64f),
                                        fadeMid2 to palette.backgroundPrimary.copy(alpha = 0.22f),
                                        1.0f to Color.Transparent
                                    )
                                )
                                onDrawBehind {
                                    if (readFrostAlpha() <= 0.001f) return@onDrawBehind
                                    drawRect(brush = scrimBrush)
                                }
                            }
                    )
                }
            }
        }

        // Layer 2: Sticky editorial header foreground (status bar safe padding + centered max width)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .onSizeChanged { newSize ->
                    onHeaderContentHeightChanged(newSize.height)
                }
                .statusBarsPadding()
                .padding(top = 12.dp, bottom = 10.dp),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 640.dp)
                    .padding(horizontal = 20.dp),
                content = content
            )
        }
    }
}

/**
 * Refractive monochrome glass category filter bar matching Shrey's experimental bottom glass dock.
 *
 * Reuses [ShreyRefractiveGlassSurface] (`FILTER_TRACK` + `CAPSULE`), [ShreyDockPhysics], and
 * [ShreyMotion] so Library's `All | Videos | Audio | Images` selector shares the exact visual
 * finish and tactile horizontal drag-and-snap feel of the bottom navigation dock without
 * duplicating backdrop capture or interfering with vertical [androidx.compose.foundation.lazy.LazyColumn]
 * scrolling.
 */
@Composable
fun <T> ShreyGlassFilterBar(
    items: List<T>,
    selectedItem: T,
    labelFor: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    testTagPrefix: String = "filter",
    height: Dp = 48.dp
) {
    val palette = ShreyThemeTokens.palette
    val haptics = rememberShreyHaptics()
    val reducedMotion = LocalReducedMotion.current
    val density = LocalDensity.current
    val coroutineScope = rememberCoroutineScope()
    val useRefractiveGlass = ShreyPerfDebugConfig.refractiveFilterEnabled

    val count = items.size.coerceAtLeast(1)
    val selectedIndex = items.indexOf(selectedItem).coerceIn(0, count - 1)

    val latestItems by rememberUpdatedState(items)
    val latestSelectedIndex by rememberUpdatedState(selectedIndex)
    val latestOnSelect by rememberUpdatedState(onSelect)
    val latestHaptics by rememberUpdatedState(haptics)
    val latestReducedMotion by rememberUpdatedState(reducedMotion)

    var isDragging by remember { mutableStateOf(false) }
    var rawDragPosition by remember { mutableFloatStateOf(selectedIndex.toFloat()) }
    var lastHapticSlot by remember { mutableIntStateOf(selectedIndex) }
    val capsulePosition = remember { Animatable(selectedIndex.toFloat()) }
    var settleJob by remember { mutableStateOf<Job?>(null) }

    LaunchedEffect(selectedIndex) {
        if (!isDragging) {
            if (reducedMotion) {
                capsulePosition.snapTo(selectedIndex.toFloat())
            } else {
                capsulePosition.animateTo(
                    targetValue = selectedIndex.toFloat(),
                    animationSpec = ShreyMotion.dockSpring
                )
            }
        }
    }

    val readDisplayPosition: () -> Float = remember {
        {
            if (isDragging) rawDragPosition else capsulePosition.value
        }
    }

    val capsuleScaleY by animateFloatAsState(
        targetValue = if (!reducedMotion && isDragging) 1.035f else 1f,
        animationSpec = ShreyMotion.capsuleScaleSpring,
        label = "filter_capsule_scale_y"
    )
    val capsuleScaleX by animateFloatAsState(
        targetValue = if (!reducedMotion && isDragging) 1.015f else 1f,
        animationSpec = ShreyMotion.capsuleScaleSpring,
        label = "filter_capsule_scale_x"
    )

    val trackContent: @Composable () -> Unit = {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(4.dp)
        ) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(count) {
                        val trackWidthPx = size.width.toFloat()
                        detectHorizontalDragGestures(
                            onDragStart = { startOffset ->
                                settleJob?.cancel()
                                isDragging = true
                                val pos = ShreyDockPhysics.pointerXToContinuousPosition(
                                    pointerX = startOffset.x,
                                    trackWidthPx = trackWidthPx,
                                    tabCount = count
                                )
                                rawDragPosition = pos
                                lastHapticSlot = ShreyDockPhysics.snapToNearestTab(pos, count)
                                latestHaptics.tap()
                            },
                            onHorizontalDrag = { change, _ ->
                                change.consume()
                                val pos = ShreyDockPhysics.pointerXToContinuousPosition(
                                    pointerX = change.position.x,
                                    trackWidthPx = trackWidthPx,
                                    tabCount = count
                                )
                                rawDragPosition = pos
                                val hoveredSlot = ShreyDockPhysics.snapToNearestTab(pos, count)
                                if (hoveredSlot != lastHapticSlot) {
                                    lastHapticSlot = hoveredSlot
                                    latestHaptics.tap()
                                }
                            },
                            onDragEnd = {
                                val targetIndex = ShreyDockPhysics.snapToNearestTab(rawDragPosition, count)
                                val startPos = rawDragPosition
                                isDragging = false
                                latestHaptics.confirm()
                                if (targetIndex != latestSelectedIndex) {
                                    latestItems.getOrNull(targetIndex)?.let { latestOnSelect(it) }
                                }
                                settleJob?.cancel()
                                settleJob = coroutineScope.launch {
                                    capsulePosition.snapTo(startPos)
                                    if (latestReducedMotion) {
                                        capsulePosition.snapTo(targetIndex.toFloat())
                                    } else {
                                        capsulePosition.animateTo(
                                            targetValue = targetIndex.toFloat(),
                                            animationSpec = ShreyMotion.dockSpring
                                        )
                                    }
                                }
                            },
                            onDragCancel = {
                                val restoreIndex = latestSelectedIndex
                                val startPos = rawDragPosition
                                isDragging = false
                                settleJob?.cancel()
                                settleJob = coroutineScope.launch {
                                    capsulePosition.snapTo(startPos)
                                    if (latestReducedMotion) {
                                        capsulePosition.snapTo(restoreIndex.toFloat())
                                    } else {
                                        capsulePosition.animateTo(
                                            targetValue = restoreIndex.toFloat(),
                                            animationSpec = ShreyMotion.dockSpring
                                        )
                                    }
                                }
                            }
                        )
                    }
                    .testTag("${testTagPrefix}_track")
            ) {
                val slotWidthDp = maxWidth / count
                val slotWidthPx = with(density) { slotWidthDp.toPx() }

                val capsuleMotionModifier = Modifier
                    .width(slotWidthDp)
                    .fillMaxHeight()
                    .graphicsLayer {
                        translationX = slotWidthPx * readDisplayPosition()
                        scaleX = capsuleScaleX
                        scaleY = capsuleScaleY
                    }

                if (useRefractiveGlass) {
                    ShreyRefractiveGlassSurface(
                        role = ShreyGlassSurfaceRole.CAPSULE,
                        shape = FilterCapsuleShape,
                        cornerRadius = 19.dp,
                        modifier = capsuleMotionModifier
                            .testTag("${testTagPrefix}_active_capsule")
                    )
                } else {
                    Box(
                        modifier = capsuleMotionModifier
                            .clip(FilterCapsuleShape)
                            .background(palette.dockCapsuleFill)
                            .border(0.75.dp, palette.dockCapsuleBorder, FilterCapsuleShape)
                            .testTag("${testTagPrefix}_active_capsule")
                    )
                }

                val inactiveTint = if (useRefractiveGlass) {
                    palette.textSecondary
                } else {
                    palette.textTertiary
                }

                Row(
                    modifier = Modifier.fillMaxSize(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    items.forEachIndexed { index, item ->
                        val label = labelFor(item)
                        val isSelected = index == selectedIndex
                        val isHighlighted by remember(index, readDisplayPosition) {
                            derivedStateOf {
                                ShreyDockPhysics.proximityWeight(readDisplayPosition(), index) >= 0.52f
                            }
                        }
                        val labelTint by animateColorAsState(
                            targetValue = if (isHighlighted) palette.textPrimary else inactiveTint,
                            animationSpec = if (reducedMotion) tween(0) else tween(110),
                            label = "filter_label_tint_$index"
                        )

                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clip(FilterCapsuleShape)
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    role = Role.Tab,
                                    onClick = {
                                        if (index != selectedIndex) {
                                            settleJob?.cancel()
                                            haptics.tap()
                                            onSelect(item)
                                        }
                                    }
                                )
                                .semantics {
                                    selected = isSelected
                                    contentDescription = label
                                }
                                .testTag("${testTagPrefix}_${label.lowercase().replace(" ", "_")}")
                                .padding(horizontal = 6.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Medium
                                ),
                                color = labelTint,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.graphicsLayer {
                                    if (!reducedMotion) {
                                        val p = ShreyDockPhysics.proximityWeight(readDisplayPosition(), index)
                                        val s = 1f + (0.03f * p)
                                        scaleX = s
                                        scaleY = s
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    val containerModifier = modifier
        .fillMaxWidth()
        .height(height)

    if (useRefractiveGlass) {
        ShreyRefractiveGlassSurface(
            role = ShreyGlassSurfaceRole.FILTER_TRACK,
            shape = FilterTrackShape,
            cornerRadius = 23.dp,
            elevation = if (palette.isDark) 0.dp else 4.dp,
            shadowColor = palette.cardShadow,
            modifier = containerModifier
        ) {
            trackContent()
        }
    } else {
        Box(
            modifier = containerModifier
                .then(
                    if (palette.isDark) {
                        Modifier
                    } else {
                        Modifier.shadow(
                            elevation = 2.dp,
                            shape = FilterTrackShape,
                            ambientColor = palette.cardShadow,
                            spotColor = palette.cardShadow
                        )
                    }
                )
                .clip(FilterTrackShape)
                .background(palette.dockSurface)
                .border(0.75.dp, palette.dockBorder, FilterTrackShape)
        ) {
            trackContent()
        }
    }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun compileHeaderShaderSafely(source: String): RuntimeShader? {
    return runCatching { RuntimeShader(source) }.getOrNull()
}

@RequiresApi(Build.VERSION_CODES.S)
private fun buildHeaderBlurOnlyRenderEffect(blurRadiusPx: Float): RenderEffect? {
    val safeRadius = blurRadiusPx.coerceAtLeast(1f)
    return runCatching {
        AndroidRenderEffect
            .createBlurEffect(safeRadius, safeRadius, AndroidShader.TileMode.CLAMP)
            .asComposeRenderEffect()
    }.getOrNull()
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun buildHeaderFrostedRenderEffect(
    shader: RuntimeShader,
    widthPx: Float,
    heightPx: Float,
    fadeHeightPx: Float,
    blurRadiusPx: Float,
    isDark: Boolean
): RenderEffect? {
    return runCatching {
        val safeBlur = blurRadiusPx.coerceAtLeast(1f)
        val safeFade = fadeHeightPx.coerceIn(4f, heightPx * 0.65f)

        shader.setFloatUniform("uResolution", widthPx, heightPx)
        shader.setFloatUniform("uFadeHeight", safeFade)
        shader.setFloatUniform("uIsDark", if (isDark) 1f else 0f)

        val blurEffect = AndroidRenderEffect.createBlurEffect(
            safeBlur,
            safeBlur,
            AndroidShader.TileMode.CLAMP
        )
        val fadeEffect = AndroidRenderEffect.createRuntimeShaderEffect(shader, "content")
        AndroidRenderEffect.createChainEffect(fadeEffect, blurEffect).asComposeRenderEffect()
    }.getOrNull()
}

/**
 * AGSL shader chained after GPU blur for Shrey's sticky top frosted headers (API 33+).
 *
 * Blends blurred scrolling content with Shrey's monochrome alabaster / obsidian veil (stronger
 * behind status bar & header typography, airier lower down) and feathers alpha smoothly to `0.0`
 * across the bottom tail using a 1.5-power smoothstep curve so there is zero hard horizontal line
 * or milky fog in either Light or Dark theme.
 */
private const val HEADER_FROSTED_FADE_AGSL = """
uniform shader content;
uniform float2 uResolution;
uniform float uFadeHeight;
uniform float uIsDark;

half4 main(float2 fragCoord) {
    float h = max(uResolution.y, 1.0);
    float distFromBottom = max(h - fragCoord.y, 0.0);
    float u = clamp(distFromBottom / max(uFadeHeight, 1.0), 0.0, 1.0);
    float s = u * u * (3.0 - 2.0 * u);
    float mask = s * sqrt(s);

    if (mask <= 0.001) {
        return half4(0.0);
    }

    float2 safeCoord = clamp(fragCoord, float2(0.5), max(uResolution - float2(0.5), float2(0.5)));
    half4 blurred = content.eval(safeCoord);

    float yNorm = clamp(fragCoord.y / h, 0.0, 1.0);
    float3 darkTint = float3(0.039, 0.043, 0.051);
    float3 lightTint = float3(0.965, 0.965, 0.957);
    float3 tintRgb = mix(lightTint, darkTint, uIsDark);

    float topReinforce = 1.0 - smoothstep(0.0, 0.56, yNorm);
    float tintWeight = mix(
        mix(0.60, 0.78, topReinforce),
        mix(0.56, 0.76, topReinforce),
        uIsDark
    );

    float overheadSheen = (1.0 - smoothstep(0.0, 0.22, yNorm)) * mix(0.06, 0.03, uIsDark);
    float3 frostedRgb = clamp(mix(float3(blurred.rgb), tintRgb, tintWeight) + float3(overheadSheen), 0.0, 1.0);

    return half4(half3(frostedRgb * mask), half(mask));
}
"""
