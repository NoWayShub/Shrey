package com.shrey.downloader.core.design

import android.graphics.RenderEffect as AndroidRenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader as AndroidShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Master code-level toggle for Shrey's experimental React Bits GlassSurface-inspired
 * refractive bottom navigation dock.
 *
 * Set to `false` to immediately disable the experiment and restore the original monochrome
 * floating dock with zero backdrop recording or shader overhead.
 */
const val ENABLE_EXPERIMENTAL_GLASS_DOCK: Boolean = true

/**
 * Visual role of a [ShreyRefractiveGlassSurface].
 */
enum class ShreyGlassSurfaceRole {
    /** Outer floating navigation bar pill (samples & refracts live scrolling backdrop on API 33+). */
    DOCK,

    /** Outer monochrome optical glass pill track for compact filter bars (e.g. Library categories). */
    FILTER_TRACK,

    /** Sliding active-selection capsule inside glass tracks (stronger crystal bevel & specular rim). */
    CAPSULE
}

/**
 * Downsample scale used for live frosted backdrop strips (dock & sticky headers).
 * Capturing the blurred strip at 0.5x linear scale (0.25x area) reduces RenderNode fill-rate
 * by ~25-35x compared to full-screen 1x capture while hardware bilinear upscaling + Gaussian
 * blur produces visually identical frosted softness.
 */
internal const val BACKDROP_DOWNSAMPLE_SCALE: Float = 0.5f

/**
 * Main-thread draw-pass reentrancy guard so inner top-header backdrop recorders skip redundant
 * recording while the outer dock strip capture is traversing the screen tree.
 */
internal var isCapturingDockStrip: Boolean = false

/**
 * Holds the GPU-backed [GraphicsLayer] display list recorded strictly from the narrow bottom
 * screen strip behind the floating navigation dock.
 *
 * Uses plain primitive fields + direct [DrawModifierNode.invalidateDraw] callback instead of
 * Compose Snapshot `MutableState` so draw-phase backdrop updates never trigger Snapshot
 * notifications, Recomposer wakeups, or recompositions.
 */
@Stable
class ShreyGlassBackdropState(
    val graphicsLayer: GraphicsLayer
) {
    internal var hostOriginX: Float = 0f
    internal var hostOriginY: Float = 0f
    internal var stripTopOffsetPx: Float = 0f
    internal var backdropScale: Float = BACKDROP_DOWNSAMPLE_SCALE
    internal var isRecorded: Boolean = false

    /**
     * Set to `true` while the user is actively dragging the dock's sliding glass capsule so
     * static screen content behind the dock is not redundantly re-captured mid-drag.
     */
    var pauseCapture: Boolean = false

    private val sliceInvalidators = mutableListOf<() -> Unit>()

    internal fun registerSliceInvalidator(invalidator: () -> Unit) {
        if (sliceInvalidators.none { it === invalidator }) {
            sliceInvalidators.add(invalidator)
        }
    }

    internal fun unregisterSliceInvalidator(invalidator: () -> Unit) {
        sliceInvalidators.removeAll { it === invalidator }
    }

    internal fun notifyBackdropUpdated() {
        for (i in 0 until sliceInvalidators.size) {
            sliceInvalidators[i].invoke()
        }
    }
}

val LocalShreyGlassBackdrop = staticCompositionLocalOf<ShreyGlassBackdropState?> { null }

/**
 * Remembers a [ShreyGlassBackdropState] when the glass dock experiment is enabled and the
 * device supports RenderEffect-backed backdrop layers (Android 12+ / API 31+ with HW acceleration).
 */
@Composable
fun rememberShreyGlassBackdropState(
    enabled: Boolean = ENABLE_EXPERIMENTAL_GLASS_DOCK
): ShreyGlassBackdropState? {
    val view = LocalView.current
    val supportsBackdropEffect = enabled &&
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
        view.isHardwareAccelerated
    if (!supportsBackdropEffect) return null
    val layer = rememberGraphicsLayer()
    return remember(layer) { ShreyGlassBackdropState(layer) }
}

/**
 * Records ONLY the narrow bottom screen strip behind the floating navigation dock into [state]
 * at [BACKDROP_DOWNSAMPLE_SCALE] (0.5x) while drawing the real main screen directly to the
 * framebuffer (no full-screen offscreen [GraphicsLayer] flattening and no nested RenderNodes).
 *
 * When [active] is false (dock hidden, keyboard open, or debug-isolated) or [state.pauseCapture]
 * is true (active capsule finger drag), bypasses recording completely.
 */
fun Modifier.shreyGlassBackdropSource(
    state: ShreyGlassBackdropState?,
    active: Boolean,
    stripHeightPx: Int = 0
): Modifier {
    if (state == null || !active) return this
    return this
        .onGloballyPositioned { coords ->
            val pos = coords.positionInRoot()
            if (state.hostOriginX != pos.x || state.hostOriginY != pos.y) {
                state.hostOriginX = pos.x
                state.hostOriginY = pos.y
                state.notifyBackdropUpdated()
            }
        }
        .drawWithContent {
            // Always draw main content directly to screen (zero full-screen offscreen layer)
            drawContent()

            if (state.pauseCapture) return@drawWithContent

            val w = size.width
            val h = size.height
            if (w <= 1f || h <= 1f) return@drawWithContent

            val targetStripH = if (stripHeightPx > 0) {
                min(h, stripHeightPx.toFloat())
            } else {
                min(h, 132.dp.toPx())
            }.coerceAtLeast(1f)
            val stripTopY = (h - targetStripH).coerceAtLeast(0f)
            val captureScale = BACKDROP_DOWNSAMPLE_SCALE
            val recW = (w * captureScale).roundToInt().coerceAtLeast(1)
            val recH = (targetStripH * captureScale).roundToInt().coerceAtLeast(1)

            isCapturingDockStrip = true
            try {
                state.graphicsLayer.record(size = IntSize(recW, recH)) {
                    scale(scaleX = captureScale, scaleY = captureScale, pivot = Offset.Zero) {
                        translate(left = 0f, top = -stripTopY) {
                            this@drawWithContent.drawContent()
                        }
                    }
                }
            } finally {
                isCapturingDockStrip = false
            }

            state.stripTopOffsetPx = stripTopY
            state.backdropScale = captureScale
            state.isRecorded = true
            state.notifyBackdropUpdated()
        }
}

private class SurfaceOriginHolder {
    var x: Float = 0f
    var y: Float = 0f
}

private fun Modifier.shreyGlassBackdropSlice(
    state: ShreyGlassBackdropState,
    originHolder: SurfaceOriginHolder,
    isDark: Boolean
): Modifier = this then GlassBackdropSliceElement(state, originHolder, isDark)

private data class GlassBackdropSliceElement(
    val state: ShreyGlassBackdropState,
    val originHolder: SurfaceOriginHolder,
    val isDark: Boolean
) : ModifierNodeElement<GlassBackdropSliceNode>() {
    override fun create(): GlassBackdropSliceNode =
        GlassBackdropSliceNode(state, originHolder, isDark)

    override fun update(node: GlassBackdropSliceNode) {
        node.updateState(state, originHolder, isDark)
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "shreyGlassBackdropSlice"
    }
}

private class GlassBackdropSliceNode(
    private var state: ShreyGlassBackdropState,
    private var originHolder: SurfaceOriginHolder,
    private var isDark: Boolean
) : Modifier.Node(), DrawModifierNode {
    private val invalidator: () -> Unit = {
        if (isAttached) {
            invalidateDraw()
        }
    }

    fun updateState(
        newState: ShreyGlassBackdropState,
        newOriginHolder: SurfaceOriginHolder,
        newIsDark: Boolean
    ) {
        if (state !== newState) {
            state.unregisterSliceInvalidator(invalidator)
            state = newState
            if (isAttached) {
                state.registerSliceInvalidator(invalidator)
            }
        }
        originHolder = newOriginHolder
        isDark = newIsDark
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
        if (!state.isRecorded) {
            drawRect(if (isDark) Color(0xCC14161B) else Color(0xDCF7F7F5))
            return
        }
        val dx = -(originHolder.x - state.hostOriginX)
        val dy = -(originHolder.y - (state.hostOriginY + state.stripTopOffsetPx))
        val invScale = 1f / state.backdropScale.coerceAtLeast(0.1f)
        translate(left = dx, top = dy) {
            scale(scaleX = invScale, scaleY = invScale, pivot = Offset.Zero) {
                drawLayer(state.graphicsLayer)
            }
        }
    }
}

/**
 * Native Android Jetpack Compose refractive glass surface inspired by React Bits GlassSurface.
 *
 * Rendering tiers:
 * - **Tier 1 (Android 13+ / API 33+, HW accelerated, non-reduced-motion):**
 *   - [ShreyGlassSurfaceRole.DOCK] with [LocalShreyGlassBackdrop]: True GPU-accelerated backdrop
 *     frost + AGSL `RuntimeShader` rounded-pill SDF refraction, calm undistorted center,
 *     extremely restrained bevel-only chromatic dispersion, directional Fresnel sheen, and
 *     delicate edge catchlights via `RenderEffect.createChainEffect`.
 *   - [ShreyGlassSurfaceRole.CAPSULE]: Single-pass cached AGSL `RuntimeShader` (`ShaderBrush`)
 *     producing a thicker crystal bevel, stronger specular rim, and zero-offscreen-pass 120fps
 *     finger tracking.
 * - **Tier 2 (Android 12 / API 31–32, HW accelerated, with backdrop):**
 *   - [ShreyGlassSurfaceRole.DOCK]: Real GPU `RenderEffect.createBlurEffect` over the recorded
 *     backdrop layered with cached optical edge highlights and directional sheen.
 * - **Tier 3 (Android 10–11 / API 29–30, software rendering, reduced motion, or shader fallback):**
 *   - Cached `drawWithCache` multi-layer monochrome optical glass surface with translucent frost,
 *     diagonal specular sheen, inner thickness depth, and crisp tapered bevel rim.
 */
@Composable
fun ShreyRefractiveGlassSurface(
    role: ShreyGlassSurfaceRole,
    shape: Shape,
    cornerRadius: Dp,
    modifier: Modifier = Modifier,
    elevation: Dp = 0.dp,
    shadowColor: Color = Color.Transparent,
    content: @Composable BoxScope.() -> Unit = {}
) {
    val palette = ShreyThemeTokens.palette
    val reducedMotion = LocalReducedMotion.current
    val density = LocalDensity.current
    val view = LocalView.current
    val backdropState = if (role == ShreyGlassSurfaceRole.DOCK) LocalShreyGlassBackdrop.current else null

    val isHardwareAccelerated = view.isHardwareAccelerated
    val apiLevel = Build.VERSION.SDK_INT
    val isDark = palette.isDark

    var surfaceSizePx by remember { mutableStateOf(IntSize.Zero) }
    val surfaceOriginHolder = remember { SurfaceOriginHolder() }

    val pxDensity = density.density
    val cornerRadiusPx = remember(cornerRadius, density) { with(density) { cornerRadius.toPx() } }
    // Balanced blur radius paired with the 0.5x downsampled strip + hardware bilinear upscale:
    // preserves visible underlying detail along the curved refractive bevel while keeping the
    // calm central region softly frosted and effortless to read.
    val frostBlurPx = remember(isDark, density) {
        with(density) { (if (isDark) 5.5.dp else 6.0.dp).toPx().coerceAtLeast(1f) }
    }
    val bevelWidthPx = remember(role, density) {
        with(density) {
            when (role) {
                ShreyGlassSurfaceRole.CAPSULE -> 14.dp
                ShreyGlassSurfaceRole.FILTER_TRACK -> 11.dp
                ShreyGlassSurfaceRole.DOCK -> 15.dp
            }.toPx()
        }
    }
    val refractionStrengthPx = remember(isDark, density) {
        with(density) { (if (isDark) 13.dp else 11.5.dp).toPx() }
    }

    // Tier selection
    val useLiveBackdropLayer = role == ShreyGlassSurfaceRole.DOCK &&
        backdropState != null &&
        isHardwareAccelerated &&
        apiLevel >= Build.VERSION_CODES.S

    val useDockAgslRefraction = useLiveBackdropLayer &&
        apiLevel >= Build.VERSION_CODES.TIRAMISU &&
        !reducedMotion

    val useOpticalPillAgslShader = (role == ShreyGlassSurfaceRole.CAPSULE || role == ShreyGlassSurfaceRole.FILTER_TRACK) &&
        isHardwareAccelerated &&
        apiLevel >= Build.VERSION_CODES.TIRAMISU &&
        !reducedMotion

    // Cached RuntimeShader instances (compiled once, never re-allocated during drags or scrolls)
    val dockShader = remember(useDockAgslRefraction) {
        if (useDockAgslRefraction && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            compileRuntimeShaderSafely(DOCK_REFRACTIVE_GLASS_AGSL)
        } else {
            null
        }
    }

    val opticalPillShader = remember(useOpticalPillAgslShader, role) {
        if (useOpticalPillAgslShader && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val source = if (role == ShreyGlassSurfaceRole.CAPSULE) {
                CAPSULE_OPTICAL_GLASS_AGSL
            } else {
                FILTER_TRACK_OPTICAL_GLASS_AGSL
            }
            compileRuntimeShaderSafely(source)
        } else {
            null
        }
    }

    // Cached RenderEffect for the dock backdrop slice (rebuilt ONLY on layout size, density, or theme change)
    val dockBackdropRenderEffect: RenderEffect? = remember(
        useLiveBackdropLayer,
        dockShader,
        surfaceSizePx,
        pxDensity,
        cornerRadiusPx,
        bevelWidthPx,
        refractionStrengthPx,
        frostBlurPx,
        isDark
    ) {
        if (!useLiveBackdropLayer || surfaceSizePx.width <= 2 || surfaceSizePx.height <= 2) {
            null
        } else if (dockShader != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            buildDockRefractiveRenderEffect(
                shader = dockShader,
                widthPx = surfaceSizePx.width.toFloat(),
                heightPx = surfaceSizePx.height.toFloat(),
                density = pxDensity,
                cornerRadiusPx = cornerRadiusPx,
                bevelWidthPx = bevelWidthPx,
                refractionPx = refractionStrengthPx,
                frostBlurPx = frostBlurPx,
                isDark = isDark
            ) ?: buildBlurOnlyRenderEffect(frostBlurPx)
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            buildBlurOnlyRenderEffect(frostBlurPx)
        } else {
            null
        }
    }

    val shadowModifier = if (elevation > 0.dp && shadowColor.alpha > 0f) {
        Modifier.shadow(
            elevation = elevation,
            shape = shape,
            ambientColor = shadowColor,
            spotColor = shadowColor
        )
    } else {
        Modifier
    }

    val positionModifier = if (useLiveBackdropLayer) {
        Modifier.onGloballyPositioned { coords ->
            val pos = coords.positionInRoot()
            if (surfaceOriginHolder.x != pos.x || surfaceOriginHolder.y != pos.y) {
                surfaceOriginHolder.x = pos.x
                surfaceOriginHolder.y = pos.y
                backdropState?.notifyBackdropUpdated()
            }
        }
    } else {
        Modifier
    }

    Box(
        modifier = modifier
            .then(shadowModifier)
            .clip(shape)
            .onSizeChanged { newSize ->
                if (surfaceSizePx != newSize) {
                    surfaceSizePx = newSize
                }
            }
            .then(positionModifier)
    ) {
        // Layer 1: Live GPU-refracted / frosted backdrop slice (Dock on API 31+)
        if (useLiveBackdropLayer && backdropState != null && dockBackdropRenderEffect != null) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .graphicsLayer {
                        clip = true
                        this.shape = shape
                        renderEffect = dockBackdropRenderEffect
                    }
                    .shreyGlassBackdropSlice(
                        state = backdropState,
                        originHolder = surfaceOriginHolder,
                        isDark = isDark
                    )
            )
        }

        // Layer 2: Surface optical body, bevel reflections, and crisp perimeter rim
        val agslHandledSurfaceBody = (dockShader != null && dockBackdropRenderEffect != null)
        Box(
            modifier = Modifier
                .matchParentSize()
                .drawOpticalGlassOverlay(
                    role = role,
                    isDark = isDark,
                    cornerRadiusPx = cornerRadiusPx,
                    bevelWidthPx = bevelWidthPx,
                    opticalPillShader = opticalPillShader,
                    hasLiveAgslBackdrop = agslHandledSurfaceBody,
                    hasLiveBlurBackdrop = useLiveBackdropLayer && dockBackdropRenderEffect != null && !agslHandledSurfaceBody
                )
        )

        // Layer 3: Crisp icons, labels, and interactive dock track above the glass
        content()
    }
}

/**
 * Draws the cached optical glass treatment:
 * - For [ShreyGlassSurfaceRole.CAPSULE] and [ShreyGlassSurfaceRole.FILTER_TRACK] on API 33+ with
 *   [opticalPillShader]: renders a single-pass AGSL crystal lens/track (`ShaderBrush`) with smooth
 *   SDF bevel curvature, specular arc, internal reflection, and restrained edge micro-dispersion.
 * - For [ShreyGlassSurfaceRole.DOCK] with live AGSL backdrop: adds only a razor-crisp hairline
 *   specular outer contour so the shader's refracted interior remains completely unobstructed.
 * - For API 31–32 blur backdrop or API 29–30 / reduced-motion / fallback: renders a multi-layer
 *   React Bits-inspired optical glass surface (translucent frost + 135° sheen + inner bevel
 *   thickness + 150° directional rim + subtle overhead catchlight).
 */
private fun Modifier.drawOpticalGlassOverlay(
    role: ShreyGlassSurfaceRole,
    isDark: Boolean,
    cornerRadiusPx: Float,
    bevelWidthPx: Float,
    opticalPillShader: RuntimeShader?,
    hasLiveAgslBackdrop: Boolean,
    hasLiveBlurBackdrop: Boolean
): Modifier = this.drawWithCache {
    val w = size.width
    val h = size.height
    if (w <= 1f || h <= 1f) {
        return@drawWithCache onDrawBehind { }
    }

    val radius = min(cornerRadiusPx, min(w, h) * 0.5f)
    val cr = CornerRadius(radius, radius)
    val pxDensity = density

    // Path A: Capsule or Filter Track with cached single-pass AGSL optical glass shader (API 33+)
    if ((role == ShreyGlassSurfaceRole.CAPSULE || role == ShreyGlassSurfaceRole.FILTER_TRACK) &&
        opticalPillShader != null &&
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
    ) {
        val shaderBrush = buildOpticalPillShaderBrush(
            shader = opticalPillShader,
            widthPx = w,
            heightPx = h,
            density = pxDensity,
            cornerRadiusPx = radius,
            bevelWidthPx = bevelWidthPx,
            isDark = isDark
        )
        if (shaderBrush != null) {
            return@drawWithCache onDrawBehind {
                drawRoundRect(brush = shaderBrush, cornerRadius = cr)
            }
        }
    }

    // Path B: Dock already shaded by live AGSL refractive RenderEffect — add crisp hairline rim
    if (role == ShreyGlassSurfaceRole.DOCK && hasLiveAgslBackdrop) {
        val rimBrush = buildDirectionalRimBrush(
            width = w,
            height = h,
            isDark = isDark,
            strongEdge = false
        )
        val rimStroke = Stroke(width = 0.85f * pxDensity)
        val inset = 0.42f * pxDensity
        val innerSize = Size((w - inset * 2f).coerceAtLeast(1f), (h - inset * 2f).coerceAtLeast(1f))
        val innerCr = CornerRadius((radius - inset).coerceAtLeast(0f))
        return@drawWithCache onDrawBehind {
            drawRoundRect(
                brush = rimBrush,
                topLeft = Offset(inset, inset),
                size = innerSize,
                cornerRadius = innerCr,
                style = rimStroke
            )
        }
    }

    // Path C: Multi-layer optical glass surface (API 31–32 blur overlay OR API 29–30 / fallback)
    val strongEdge = role == ShreyGlassSurfaceRole.CAPSULE
    val baseFillColor = when {
        role == ShreyGlassSurfaceRole.CAPSULE && isDark -> Color(0x36FFFFFF)
        role == ShreyGlassSurfaceRole.CAPSULE && !isDark -> Color(0xB8FFFFFF)
        role == ShreyGlassSurfaceRole.FILTER_TRACK && isDark -> Color(0x8814171D)
        role == ShreyGlassSurfaceRole.FILTER_TRACK && !isDark -> Color(0xA6FFFFFF)
        hasLiveBlurBackdrop && isDark -> Color(0x7814161B)
        hasLiveBlurBackdrop && !isDark -> Color(0x96FFFFFF)
        isDark -> Color(0xD8161920)
        else -> Color(0xDEFFFFFF)
    }

    // Diagonal 135° Fresnel sheen (mirrors React Bits .glass-surface__sheen)
    val sheenBrush = Brush.linearGradient(
        colorStops = if (isDark) {
            arrayOf(
                0.00f to Color.White.copy(alpha = if (strongEdge) 0.24f else 0.14f),
                0.38f to Color.White.copy(alpha = if (strongEdge) 0.04f else 0.02f),
                0.66f to Color.Transparent,
                1.00f to Color.White.copy(alpha = if (strongEdge) 0.10f else 0.05f)
            )
        } else {
            arrayOf(
                0.00f to Color.White.copy(alpha = if (strongEdge) 0.72f else 0.50f),
                0.40f to Color.White.copy(alpha = 0.08f),
                0.66f to Color.Transparent,
                1.00f to Color.White.copy(alpha = if (strongEdge) 0.34f else 0.20f)
            )
        },
        start = Offset(0f, 0f),
        end = Offset(w * 0.92f, h * 1.15f)
    )

    // Subtle vertical internal reflection (overhead light -> calm middle -> soft bottom bounce)
    val internalDepthBrush = Brush.verticalGradient(
        colorStops = if (isDark) {
            arrayOf(
                0.00f to Color.White.copy(alpha = if (strongEdge) 0.18f else 0.09f),
                0.22f to Color.Transparent,
                0.78f to Color.Black.copy(alpha = if (strongEdge) 0.10f else 0.16f),
                1.00f to Color.White.copy(alpha = if (strongEdge) 0.09f else 0.04f)
            )
        } else {
            arrayOf(
                0.00f to Color.White.copy(alpha = if (strongEdge) 0.55f else 0.42f),
                0.24f to Color.Transparent,
                0.82f to Color(0xFF0E0F12).copy(alpha = if (strongEdge) 0.05f else 0.04f),
                1.00f to Color.White.copy(alpha = if (strongEdge) 0.30f else 0.20f)
            )
        },
        startY = 0f,
        endY = h
    )

    // Outer optical rim (mirrors React Bits .glass-surface__rim at ~150deg)
    val outerRimBrush = buildDirectionalRimBrush(
        width = w,
        height = h,
        isDark = isDark,
        strongEdge = strongEdge
    )

    // Subtle secondary bevel contour inset by ~1.5dp for glass thickness
    val innerBevelBrush = Brush.verticalGradient(
        colorStops = if (isDark) {
            arrayOf(
                0.0f to Color.White.copy(alpha = if (strongEdge) 0.26f else 0.12f),
                0.5f to Color.Transparent,
                1.0f to Color.White.copy(alpha = if (strongEdge) 0.11f else 0.05f)
            )
        } else {
            arrayOf(
                0.0f to Color.White.copy(alpha = if (strongEdge) 0.85f else 0.72f),
                0.5f to Color.Transparent,
                1.0f to Color(0xFF0E0F12).copy(alpha = if (strongEdge) 0.07f else 0.05f)
            )
        },
        startY = 0f,
        endY = h
    )

    // Extremely restrained monochrome-cool chromatic edge glint (barely perceptible crystal glint)
    val spectralGlintBrush = Brush.horizontalGradient(
        colorStops = arrayOf(
            0.00f to Color(0xFFA8D8FF).copy(alpha = if (isDark) 0.07f else 0.09f),
            0.18f to Color.Transparent,
            0.82f to Color.Transparent,
            1.00f to Color(0xFFFFD4C8).copy(alpha = if (isDark) 0.06f else 0.08f)
        ),
        startX = 0f,
        endX = w
    )

    val outerStrokeWidth = (if (strongEdge) 1.15f else 0.9f) * pxDensity
    val outerInset = outerStrokeWidth * 0.5f
    val outerRectSize = Size(
        (w - outerStrokeWidth).coerceAtLeast(1f),
        (h - outerStrokeWidth).coerceAtLeast(1f)
    )
    val outerCr = CornerRadius((radius - outerInset).coerceAtLeast(0f))

    val innerStrokeWidth = 1.0f * pxDensity
    val innerInset = 1.6f * pxDensity
    val innerRectSize = Size(
        (w - innerInset * 2f).coerceAtLeast(1f),
        (h - innerInset * 2f).coerceAtLeast(1f)
    )
    val innerCr = CornerRadius((radius - innerInset).coerceAtLeast(0f))

    onDrawBehind {
        drawRoundRect(color = baseFillColor, cornerRadius = cr)
        drawRoundRect(brush = internalDepthBrush, cornerRadius = cr)
        drawRoundRect(brush = sheenBrush, cornerRadius = cr)
        if (strongEdge || hasLiveBlurBackdrop) {
            drawRoundRect(
                brush = spectralGlintBrush,
                topLeft = Offset(outerInset, outerInset),
                size = outerRectSize,
                cornerRadius = outerCr,
                style = Stroke(width = 1.4f * pxDensity)
            )
        }
        drawRoundRect(
            brush = innerBevelBrush,
            topLeft = Offset(innerInset, innerInset),
            size = innerRectSize,
            cornerRadius = innerCr,
            style = Stroke(width = innerStrokeWidth)
        )
        drawRoundRect(
            brush = outerRimBrush,
            topLeft = Offset(outerInset, outerInset),
            size = outerRectSize,
            cornerRadius = outerCr,
            style = Stroke(width = outerStrokeWidth)
        )
    }
}

private fun buildDirectionalRimBrush(
    width: Float,
    height: Float,
    isDark: Boolean,
    strongEdge: Boolean
): Brush {
    val stops = if (isDark) {
        arrayOf(
            0.00f to Color.White.copy(alpha = if (strongEdge) 0.52f else 0.34f),
            0.35f to Color.White.copy(alpha = if (strongEdge) 0.14f else 0.08f),
            0.62f to Color.White.copy(alpha = if (strongEdge) 0.09f else 0.05f),
            1.00f to Color.White.copy(alpha = if (strongEdge) 0.32f else 0.18f)
        )
    } else {
        arrayOf(
            0.00f to Color.White.copy(alpha = if (strongEdge) 0.96f else 0.88f),
            0.36f to Color(0xFF0E0F12).copy(alpha = if (strongEdge) 0.14f else 0.10f),
            0.66f to Color(0xFF0E0F12).copy(alpha = if (strongEdge) 0.10f else 0.08f),
            1.00f to Color.White.copy(alpha = if (strongEdge) 0.72f else 0.56f)
        )
    }
    return Brush.linearGradient(
        colorStops = stops,
        start = Offset(0f, 0f),
        end = Offset(width * 0.86f, height * 1.35f)
    )
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun compileRuntimeShaderSafely(source: String): RuntimeShader? {
    return runCatching { RuntimeShader(source) }.getOrNull()
}

@RequiresApi(Build.VERSION_CODES.S)
private fun buildBlurOnlyRenderEffect(blurRadiusPx: Float): RenderEffect? {
    val safeRadius = blurRadiusPx.coerceAtLeast(1f)
    return runCatching {
        AndroidRenderEffect
            .createBlurEffect(safeRadius, safeRadius, AndroidShader.TileMode.CLAMP)
            .asComposeRenderEffect()
    }.getOrNull()
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun buildDockRefractiveRenderEffect(
    shader: RuntimeShader,
    widthPx: Float,
    heightPx: Float,
    density: Float,
    cornerRadiusPx: Float,
    bevelWidthPx: Float,
    refractionPx: Float,
    frostBlurPx: Float,
    isDark: Boolean
): RenderEffect? {
    return runCatching {
        val safeRadius = min(cornerRadiusPx, min(widthPx, heightPx) * 0.5f)
        val safeBevel = bevelWidthPx.coerceIn(4f, min(widthPx, heightPx) * 0.44f)
        val safeBlur = frostBlurPx.coerceAtLeast(1f)
        val safeDensity = density.coerceAtLeast(1f)

        shader.setFloatUniform("uResolution", widthPx, heightPx)
        shader.setFloatUniform("uDensity", safeDensity)
        shader.setFloatUniform("uRadius", safeRadius)
        shader.setFloatUniform("uBevelWidth", safeBevel)
        shader.setFloatUniform("uRefractionStrength", refractionPx)
        shader.setFloatUniform("uDispersion", 0.095f)
        shader.setFloatUniform("uIsDark", if (isDark) 1f else 0f)

        val blurEffect = AndroidRenderEffect.createBlurEffect(
            safeBlur,
            safeBlur,
            AndroidShader.TileMode.CLAMP
        )
        val refractionEffect = AndroidRenderEffect.createRuntimeShaderEffect(shader, "backdrop")
        AndroidRenderEffect.createChainEffect(refractionEffect, blurEffect).asComposeRenderEffect()
    }.getOrNull()
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun buildOpticalPillShaderBrush(
    shader: RuntimeShader,
    widthPx: Float,
    heightPx: Float,
    density: Float,
    cornerRadiusPx: Float,
    bevelWidthPx: Float,
    isDark: Boolean
): ShaderBrush? {
    return runCatching {
        val safeRadius = min(cornerRadiusPx, min(widthPx, heightPx) * 0.5f)
        val safeBevel = bevelWidthPx.coerceIn(4f, min(widthPx, heightPx) * 0.46f)
        val safeDensity = density.coerceAtLeast(1f)
        shader.setFloatUniform("uResolution", widthPx, heightPx)
        shader.setFloatUniform("uDensity", safeDensity)
        shader.setFloatUniform("uRadius", safeRadius)
        shader.setFloatUniform("uBevelWidth", safeBevel)
        shader.setFloatUniform("uIsDark", if (isDark) 1f else 0f)
        ShaderBrush(shader)
    }.getOrNull()
}

/**
 * AGSL fragment shader for the outer navigation dock (Android 13+ / API 33+).
 *
 * Implements the React Bits GlassSurface optical structure natively on the GPU:
 * 1. Exact rounded-pill signed distance field (`sdRoundedBox`) and perimeter normal (`sdNormal`).
 * 2. Smooth curvature falloff from a clear refractive bevel to a softly frosted calm center.
 * 3. Inward pixel refraction along the bevel normal (`backdrop.eval`) with clamped safe bounds.
 * 4. Extremely restrained bevel-only RGB chromatic dispersion (borosilicate crystal, never rainbow).
 * 5. Density-normalized optical rim highlights, internal caustic glow, 135° Fresnel sheen,
 *    soft internal bottom bounce reflection, and crisp monochrome Light/Dark balance.
 */
private const val DOCK_REFRACTIVE_GLASS_AGSL = """
uniform shader backdrop;
uniform float2 uResolution;
uniform float uDensity;
uniform float uRadius;
uniform float uBevelWidth;
uniform float uRefractionStrength;
uniform float uDispersion;
uniform float uIsDark;

float sdRoundedBox(float2 p, float2 halfSize, float r) {
    float2 q = abs(p) - halfSize + float2(r);
    return min(max(q.x, q.y), 0.0) + length(max(q, float2(0.0))) - r;
}

float2 sdNormal(float2 p, float2 halfSize, float r) {
    float2 s = float2(p.x >= 0.0 ? 1.0 : -1.0, p.y >= 0.0 ? 1.0 : -1.0);
    float2 q = abs(p) - halfSize + float2(r);
    float2 m = max(q, float2(0.0));
    float mLen = length(m);
    if (mLen > 0.0001) {
        return s * (m / mLen);
    }
    float k = smoothstep(-2.0, 2.0, q.x - q.y);
    float2 interior = s * float2(k, 1.0 - k);
    float iLen = length(interior);
    return iLen > 0.0001 ? (interior / iLen) : float2(0.0, -1.0);
}

half4 main(float2 fragCoord) {
    float2 halfSize = uResolution * 0.5;
    float2 p = fragCoord - halfSize;
    float dist = sdRoundedBox(p, halfSize, uRadius);
    float edgeDepth = max(-dist, 0.0);
    float edgeDp = edgeDepth / max(uDensity, 1.0);

    // Smooth transition from curved refractive rim (t=0) to calm center (t=1)
    float t = clamp(edgeDepth / max(uBevelWidth, 1.0), 0.0, 1.0);
    float calm = smoothstep(0.0, 1.0, t);
    float invCalm = clamp(1.0 - calm, 0.0, 1.0);
    float lensSlope = invCalm * sqrt(invCalm);

    float2 n = sdNormal(p, halfSize, uRadius);

    // Pull backdrop pixels inward along the bevel normal (negative distortionScale optical pull)
    float2 baseDisp = -n * (lensSlope * uRefractionStrength);
    float2 safeMin = float2(1.0, 1.0);
    float2 safeMax = max(uResolution - float2(1.0, 1.0), safeMin);

    // Extremely restrained RGB chromatic dispersion strictly on curved bevel edges
    float2 coordR = clamp(fragCoord + baseDisp * (1.0 + uDispersion), safeMin, safeMax);
    float2 coordG = clamp(fragCoord + baseDisp, safeMin, safeMax);
    float2 coordB = clamp(fragCoord + baseDisp * (1.0 - uDispersion), safeMin, safeMax);

    float r = backdrop.eval(coordR).r;
    float g = backdrop.eval(coordG).g;
    float b = backdrop.eval(coordB).b;
    float3 refracted = float3(r, g, b);

    // Subtle monochrome-respecting contrast & saturation balance
    float luma = dot(refracted, float3(0.2126, 0.7152, 0.0722));
    refracted = mix(float3(luma), refracted, 1.08);

    // Spatially modulated frost veil: clearer along the curved refractive bevel so real
    // underlying details visibly bend, softly frosted in the calm center for effortless legibility.
    float3 darkTint = float3(0.068, 0.075, 0.090);
    float3 lightTint = float3(0.976, 0.976, 0.968);
    float edgeTintAlpha = mix(0.30, 0.22, uIsDark);
    float centerTintAlpha = mix(0.52, 0.44, uIsDark);
    float tintAlpha = mix(edgeTintAlpha, centerTintAlpha, calm);
    float3 tintColor = mix(lightTint, darkTint, uIsDark);
    float3 glassRgb = mix(refracted, tintColor, tintAlpha);

    // Optical lighting: top-left key light + bottom-right internal bounce
    float2 lightDir = normalize(float2(-0.36, -0.93));
    float specTop = max(dot(n, lightDir), 0.0);
    float specBottom = max(dot(n, -lightDir), 0.0);

    // Density-normalized optical rim, curved inner bevel thickness, and focused internal caustic
    float rimLine = exp(-edgeDp * 1.45);
    float innerBevel = exp(-edgeDp * 0.36) * invCalm;
    float causticDist = (edgeDp - 2.3) / 2.1;
    float causticBand = exp(-(causticDist * causticDist)) * invCalm;

    // 135-degree diagonal Fresnel glass sheen (React Bits .glass-surface__sheen)
    float2 uv = fragCoord / max(uResolution, float2(1.0));
    float diag = uv.x * 0.54 + uv.y * 0.86;
    float sheenTop = 1.0 - smoothstep(0.0, 0.43, diag);
    float sheenBottom = smoothstep(0.66, 1.0, diag);

    float sheenStrength = mix(0.22, 0.09, uIsDark);
    float bounceStrength = mix(0.11, 0.04, uIsDark);
    glassRgb += float3(1.0) * (sheenTop * sheenStrength + sheenBottom * bounceStrength);

    // Subtle internal shadow along bottom bevel for dimensional glass thickness
    float innerShadow = innerBevel * specBottom * mix(0.085, 0.17, uIsDark);
    glassRgb -= float3(innerShadow);

    // Directional Fresnel edge catchlight + internal caustic + micro-spectral crystal glint
    float rimBoost = rimLine * (0.26 + 0.74 * specTop) * mix(0.48, 0.34, uIsDark)
                   + rimLine * specBottom * mix(0.22, 0.13, uIsDark);
    float bevelGlow = innerBevel * (0.32 + 0.68 * specTop) * mix(0.15, 0.085, uIsDark)
                    + causticBand * (0.45 + 0.55 * specTop) * mix(0.10, 0.065, uIsDark);
    float3 microPrism = float3(0.020, 0.004, -0.018) * rimLine * (specTop - specBottom * 0.55);

    glassRgb += float3(rimBoost + bevelGlow) + microPrism;

    // Delicate dark hairline outer contour in Light mode (mirrors React Bits inset box-shadow)
    float lightOuterEdge = (1.0 - uIsDark) * exp(-edgeDp * 2.1) * (0.12 + 0.07 * specBottom);
    glassRgb -= float3(lightOuterEdge);

    glassRgb = clamp(glassRgb, 0.0, 1.0);
    return half4(half3(glassRgb), half(1.0));
}
"""

/**
 * Single-pass AGSL optical glass shader for the sliding active-selection capsule (API 33+).
 *
 * Renders a thicker, crisper refractive crystal lens over the frosted dock with stronger edge
 * highlights, density-normalized specular bevel curvature, and zero offscreen RenderEffect pass —
 * keeping horizontal finger dragging fluid on midrange hardware.
 */
private const val CAPSULE_OPTICAL_GLASS_AGSL = """
uniform float2 uResolution;
uniform float uDensity;
uniform float uRadius;
uniform float uBevelWidth;
uniform float uIsDark;

float sdRoundedBox(float2 p, float2 halfSize, float r) {
    float2 q = abs(p) - halfSize + float2(r);
    return min(max(q.x, q.y), 0.0) + length(max(q, float2(0.0))) - r;
}

float2 sdNormal(float2 p, float2 halfSize, float r) {
    float2 s = float2(p.x >= 0.0 ? 1.0 : -1.0, p.y >= 0.0 ? 1.0 : -1.0);
    float2 q = abs(p) - halfSize + float2(r);
    float2 m = max(q, float2(0.0));
    float mLen = length(m);
    if (mLen > 0.0001) {
        return s * (m / mLen);
    }
    float k = smoothstep(-2.0, 2.0, q.x - q.y);
    float2 interior = s * float2(k, 1.0 - k);
    float iLen = length(interior);
    return iLen > 0.0001 ? (interior / iLen) : float2(0.0, -1.0);
}

half4 main(float2 fragCoord) {
    float2 halfSize = uResolution * 0.5;
    float2 p = fragCoord - halfSize;
    float dist = sdRoundedBox(p, halfSize, uRadius);
    float edgeDepth = max(-dist, 0.0);
    float edgeDp = edgeDepth / max(uDensity, 1.0);

    float t = clamp(edgeDepth / max(uBevelWidth, 1.0), 0.0, 1.0);
    float calm = smoothstep(0.0, 1.0, t);
    float invCalm = clamp(1.0 - calm, 0.0, 1.0);
    float bevelCurve = invCalm * sqrt(invCalm);

    float2 n = sdNormal(p, halfSize, uRadius);
    float2 lightDir = normalize(float2(-0.34, -0.94));
    float specTop = max(dot(n, lightDir), 0.0);
    float specBottom = max(dot(n, -lightDir), 0.0);

    float rimSharp = exp(-edgeDp * 1.35);
    float rimSoft = exp(-edgeDp * 0.42) * invCalm;
    float causticDist = (edgeDp - 2.0) / 1.8;
    float innerCaustic = exp(-(causticDist * causticDist)) * invCalm;

    float2 uv = fragCoord / max(uResolution, float2(1.0));
    float diag = uv.x * 0.50 + uv.y * 0.90;
    float sheenTop = 1.0 - smoothstep(0.0, 0.45, diag);
    float sheenBottom = smoothstep(0.65, 1.0, diag);

    // Dark mode: crystal lens with noticeably crisper bevel & rim than the outer dock
    float3 darkBase = float3(0.96, 0.97, 1.00);
    float darkAlpha = 0.14 + bevelCurve * 0.11 + sheenTop * 0.075 + sheenBottom * 0.04;
    float darkRim = rimSharp * (0.28 + 0.56 * specTop + 0.22 * specBottom)
                  + rimSoft * (0.10 + 0.14 * specTop)
                  + innerCaustic * (0.06 + 0.08 * specTop);
    float3 darkPrism = float3(0.036, 0.008, -0.032) * rimSharp * (specTop - specBottom * 0.5);
    float3 darkRgb = clamp(darkBase + darkPrism, 0.0, 1.0);
    float darkFinalA = clamp(darkAlpha + darkRim * 0.62, 0.0, 0.82);

    // Light mode: sculpted crystal lens with bright top highlight, subtle internal reflection,
    // and clean monochrome edge definition over the translucent light dock.
    float3 lightBase = float3(0.996, 0.996, 0.994);
    float lightAlpha = 0.58 + bevelCurve * 0.15 + sheenTop * 0.12 + sheenBottom * 0.05;
    float lightOuterGroove = exp(-edgeDp * 1.95) * (0.17 + 0.12 * specBottom);
    float lightTopArc = rimSharp * specTop * 0.48 + rimSoft * specTop * 0.16 + innerCaustic * specTop * 0.10;
    float3 lightPrism = float3(-0.020, 0.004, 0.024) * rimSharp * (specTop - specBottom * 0.5);
    float3 lightRgb = clamp(lightBase - float3(lightOuterGroove) + float3(lightTopArc * 0.36) + lightPrism, 0.0, 1.0);
    float lightFinalA = clamp(lightAlpha + lightTopArc * 0.42 + lightOuterGroove * 0.52, 0.0, 0.94);

    float3 finalRgb = mix(lightRgb, darkRgb, uIsDark);
    float finalAlpha = mix(lightFinalA, darkFinalA, uIsDark);

    // Output premultiplied alpha as required by AGSL RuntimeShader
    return half4(half3(finalRgb * finalAlpha), half(finalAlpha));
}
"""

/**
 * Single-pass AGSL optical glass shader for compact translucent pill tracks (e.g., Library's
 * category filter bar) on Android 13+ (API 33+).
 *
 * Matches the outer bottom dock's monochrome glass lighting, curved SDF bevel, 135° Fresnel sheen,
 * and delicate edge catchlights without allocating a second full-screen backdrop layer — allowing
 * the sticky frosted header behind it to breathe cleanly through the translucent track.
 */
private const val FILTER_TRACK_OPTICAL_GLASS_AGSL = """
uniform float2 uResolution;
uniform float uDensity;
uniform float uRadius;
uniform float uBevelWidth;
uniform float uIsDark;

float sdRoundedBox(float2 p, float2 halfSize, float r) {
    float2 q = abs(p) - halfSize + float2(r);
    return min(max(q.x, q.y), 0.0) + length(max(q, float2(0.0))) - r;
}

float2 sdNormal(float2 p, float2 halfSize, float r) {
    float2 s = float2(p.x >= 0.0 ? 1.0 : -1.0, p.y >= 0.0 ? 1.0 : -1.0);
    float2 q = abs(p) - halfSize + float2(r);
    float2 m = max(q, float2(0.0));
    float mLen = length(m);
    if (mLen > 0.0001) {
        return s * (m / mLen);
    }
    float k = smoothstep(-2.0, 2.0, q.x - q.y);
    float2 interior = s * float2(k, 1.0 - k);
    float iLen = length(interior);
    return iLen > 0.0001 ? (interior / iLen) : float2(0.0, -1.0);
}

half4 main(float2 fragCoord) {
    float2 halfSize = uResolution * 0.5;
    float2 p = fragCoord - halfSize;
    float dist = sdRoundedBox(p, halfSize, uRadius);
    float edgeDepth = max(-dist, 0.0);
    float edgeDp = edgeDepth / max(uDensity, 1.0);

    float t = clamp(edgeDepth / max(uBevelWidth, 1.0), 0.0, 1.0);
    float calm = smoothstep(0.0, 1.0, t);
    float invCalm = clamp(1.0 - calm, 0.0, 1.0);
    float bevelCurve = invCalm * sqrt(invCalm);

    float2 n = sdNormal(p, halfSize, uRadius);
    float2 lightDir = normalize(float2(-0.38, -0.92));
    float specTop = max(dot(n, lightDir), 0.0);
    float specBottom = max(dot(n, -lightDir), 0.0);

    float rimSharp = exp(-edgeDp * 1.50);
    float rimSoft = exp(-edgeDp * 0.42) * invCalm;

    float2 uv = fragCoord / max(uResolution, float2(1.0));
    float diag = uv.x * 0.55 + uv.y * 0.85;
    float sheenTop = 1.0 - smoothstep(0.0, 0.44, diag);
    float sheenBottom = smoothstep(0.68, 1.0, diag);

    // Dark mode: deep translucent smoked-glass track with crisp specular perimeter
    float3 darkBase = float3(0.095, 0.105, 0.125);
    float darkRimBoost = rimSharp * (0.20 + 0.42 * specTop + 0.14 * specBottom)
                       + rimSoft * (0.05 + 0.09 * specTop);
    float3 darkPrism = float3(0.016, 0.004, -0.014) * rimSharp * (specTop - specBottom * 0.5);
    float3 darkRgb = clamp(darkBase + float3(sheenTop * 0.07 + sheenBottom * 0.03 + darkRimBoost) + darkPrism, 0.0, 1.0);
    float darkFinalA = clamp(0.54 + bevelCurve * 0.14 + darkRimBoost * 0.42, 0.0, 0.82);

    // Light mode: airy translucent porcelain-glass track with crisp hairline contrast
    float3 lightBase = float3(0.955, 0.955, 0.946);
    float lightOuterEdge = exp(-edgeDp * 2.05) * (0.14 + 0.08 * specBottom);
    float lightTopArc = rimSharp * specTop * 0.40 + rimSoft * specTop * 0.14;
    float3 lightPrism = float3(-0.012, 0.003, 0.014) * rimSharp * (specTop - specBottom * 0.5);
    float3 lightRgb = clamp(lightBase + float3(sheenTop * 0.14 + lightTopArc * 0.35 - lightOuterEdge) + lightPrism, 0.0, 1.0);
    float lightFinalA = clamp(0.56 + bevelCurve * 0.12 + lightOuterEdge * 0.50 + lightTopArc * 0.32, 0.0, 0.84);

    float3 finalRgb = mix(lightRgb, darkRgb, uIsDark);
    float finalAlpha = mix(lightFinalA, darkFinalA, uIsDark);

    return half4(half3(finalRgb * finalAlpha), half(finalAlpha));
}
"""

