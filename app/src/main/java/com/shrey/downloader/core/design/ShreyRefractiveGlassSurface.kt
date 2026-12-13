package com.shrey.downloader.core.design

import android.graphics.RenderEffect as AndroidRenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader as AndroidShader
import android.os.Build
import android.os.SystemClock
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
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
    CAPSULE,

    /** Standalone circular or pill glass controls (video transport, utility pills, icon buttons). */
    CONTROL,

    /** Floating rounded glass menus, sheets, and overlay panels with balanced legibility. */
    PANEL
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
 * Region captured by [shreyGlassBackdropSource].
 *
 * - [BOTTOM_STRIP]: Captures only the narrow bottom strip behind the navigation dock (ultra-low
 *   fill-rate during normal scrolling).
 * - [FULL_VIEWPORT]: Captures the full viewport at [BACKDROP_DOWNSAMPLE_SCALE] when floating
 *   controls, menus, sheets, or localized top/bottom video frost strips are actively visible.
 */
enum class ShreyBackdropCaptureMode {
    BOTTOM_STRIP,
    FULL_VIEWPORT
}

/**
 * Holds the GPU-backed [GraphicsLayer] display list recorded from the screen or hardware
 * [android.view.TextureView] video content behind Shrey's refractive glass surfaces.
 *
 * Uses plain primitive fields + direct [DrawModifierNode.invalidateDraw] callbacks instead of
 * Compose Snapshot `MutableState` so draw-phase backdrop updates never trigger Snapshot
 * notifications, Recomposer wakeups, or recompositions.
 */
@Stable
class ShreyGlassBackdropState(
    val graphicsLayer: GraphicsLayer,
    val overlayGraphicsLayer: GraphicsLayer,
    initialContentReady: Boolean = true
) {
    internal var hostOriginX: Float = 0f
    internal var hostOriginY: Float = 0f
    internal var stripTopOffsetPx: Float = 0f
    internal var backdropScale: Float = BACKDROP_DOWNSAMPLE_SCALE
    internal var isRecorded: Boolean = false

    /**
     * Separate full-viewport backdrop metadata used when a [ShreyBackdropCaptureMode.BOTTOM_STRIP]
     * host opens a floating [ShreyGlassSurfaceRole.PANEL] menu. Keeping this isolated from
     * [graphicsLayer] ensures opening or closing a 3-dot dropdown NEVER resizes or shifts the
     * bottom navigation dock's `GraphicsLayer` (zero dock or menu flicker).
     */
    internal var useDedicatedOverlayLayer: Boolean = false
    internal var overlayBackdropScale: Float = BACKDROP_DOWNSAMPLE_SCALE
    internal var isOverlayRecorded: Boolean = false

    /**
     * For UI screens this is `true` from frame 0. For live video surfaces (`TextureView`), starts
     * `false` until the first decoded video frame arrives so controls render a visually matched
     * frosted glass tone instead of sampling a blank/transparent uninitialized texture.
     */
    internal var hasContentFrame: Boolean = initialContentReady

    /**
     * Set to `true` while the user is actively dragging the dock's sliding glass capsule so
     * static screen content behind the dock is not redundantly re-captured mid-drag.
     */
    var pauseCapture: Boolean = false

    private val sliceInvalidators = mutableListOf<() -> Unit>()
    private val overlaySliceInvalidators = mutableListOf<() -> Unit>()
    private var sourceInvalidator: (() -> Unit)? = null
    private var overlaySourceInvalidator: (() -> Unit)? = null
    private var lastThrottledCaptureMs: Long = 0L

    internal fun registerSourceInvalidator(
        primaryInvalidator: () -> Unit,
        overlayInvalidator: () -> Unit
    ) {
        sourceInvalidator = primaryInvalidator
        overlaySourceInvalidator = overlayInvalidator
    }

    internal fun unregisterSourceInvalidator(primaryInvalidator: () -> Unit) {
        if (sourceInvalidator === primaryInvalidator) {
            sourceInvalidator = null
            overlaySourceInvalidator = null
        }
    }

    /**
     * Marks whether the underlying content source (e.g. video `TextureView`) has produced its
     * first valid frame. Notifies glass slices without triggering Compose recomposition.
     */
    fun setContentFrameReady(ready: Boolean) {
        if (hasContentFrame != ready) {
            hasContentFrame = ready
            notifyBackdropUpdated()
        }
    }

    /**
     * Requests the attached [shreyGlassBackdropSource] node to re-record the live backdrop
     * without triggering any Compose recomposition.
     *
     * When [force] is `false` (e.g., continuous 60fps video frame callbacks), updates are
     * throttled to ~30fps (`>= 32ms`) to keep GPU blur overhead low while controls are visible.
     */
    fun requestRecapture(force: Boolean = false) {
        val invalidator = sourceInvalidator ?: return
        val now = SystemClock.uptimeMillis()
        if (!force && (now - lastThrottledCaptureMs) < 32L) {
            return
        }
        lastThrottledCaptureMs = now
        invalidator.invoke()
    }

    /**
     * Requests a fresh full-viewport snapshot for the dedicated overlay layer (used when a
     * same-window 3-dot dropdown opens over a scrolling UI screen) without disturbing the dock's
     * bottom-strip layer.
     */
    fun requestOverlaySnapshot() {
        overlaySourceInvalidator?.invoke()
    }

    internal fun registerSliceInvalidator(
        invalidator: () -> Unit,
        forOverlayLayer: Boolean = false
    ) {
        val target = if (forOverlayLayer) overlaySliceInvalidators else sliceInvalidators
        if (target.none { it === invalidator }) {
            target.add(invalidator)
        }
    }

    internal fun unregisterSliceInvalidator(
        invalidator: () -> Unit,
        forOverlayLayer: Boolean = false
    ) {
        val target = if (forOverlayLayer) overlaySliceInvalidators else sliceInvalidators
        target.removeAll { it === invalidator }
    }

    internal fun notifyBackdropUpdated() {
        for (i in 0 until sliceInvalidators.size) {
            sliceInvalidators[i].invoke()
        }
    }

    internal fun notifyOverlayBackdropUpdated() {
        for (i in 0 until overlaySliceInvalidators.size) {
            overlaySliceInvalidators[i].invoke()
        }
    }
}

val LocalShreyGlassBackdrop = staticCompositionLocalOf<ShreyGlassBackdropState?> { null }

/**
 * Remembers a [ShreyGlassBackdropState] when enabled and the device supports RenderEffect-backed
 * backdrop layers (Android 12+ / API 31+ with hardware acceleration).
 */
@Composable
fun rememberShreyGlassBackdropState(
    enabled: Boolean = ENABLE_EXPERIMENTAL_GLASS_DOCK,
    initialContentReady: Boolean = true
): ShreyGlassBackdropState? {
    val view = LocalView.current
    val supportsBackdropEffect = enabled &&
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
        view.isHardwareAccelerated
    if (!supportsBackdropEffect) return null
    val primaryLayer = rememberGraphicsLayer()
    val overlayLayer = rememberGraphicsLayer()
    return remember(primaryLayer, overlayLayer) {
        ShreyGlassBackdropState(
            graphicsLayer = primaryLayer,
            overlayGraphicsLayer = overlayLayer,
            initialContentReady = initialContentReady
        )
    }
}

/**
 * Records either the narrow bottom strip ([ShreyBackdropCaptureMode.BOTTOM_STRIP]) or the full
 * viewport ([ShreyBackdropCaptureMode.FULL_VIEWPORT]) into [state] at [captureScale] (default 0.5x)
 * while drawing the real main content directly to the framebuffer (zero full-screen offscreen
 * layer flattening on normal draw).
 *
 * When [captureMode] is [ShreyBackdropCaptureMode.BOTTOM_STRIP] and [overlayActive] is `true`,
 * captures a full-viewport snapshot into [ShreyGlassBackdropState.overlayGraphicsLayer] without
 * resizing or invalidating the bottom dock's primary [ShreyGlassBackdropState.graphicsLayer]
 * (preventing all dock/menu flicker during dropdown open and dismissal).
 *
 * Implemented as a [DrawModifierNode] so external frame events (such as live
 * [android.view.TextureView] video frames) can invoke [ShreyGlassBackdropState.requestRecapture]
 * and refresh the GPU backdrop with zero Compose recompositions.
 */
fun Modifier.shreyGlassBackdropSource(
    state: ShreyGlassBackdropState?,
    active: Boolean,
    stripHeightPx: Int = 0,
    captureMode: ShreyBackdropCaptureMode = ShreyBackdropCaptureMode.BOTTOM_STRIP,
    captureScale: Float = BACKDROP_DOWNSAMPLE_SCALE,
    overlayActive: Boolean = false
): Modifier {
    if (state == null) return this
    return this
        .onGloballyPositioned { coords ->
            val pos = coords.positionInRoot()
            if (state.hostOriginX != pos.x || state.hostOriginY != pos.y) {
                state.hostOriginX = pos.x
                state.hostOriginY = pos.y
                state.notifyBackdropUpdated()
                state.notifyOverlayBackdropUpdated()
            }
        }
        .then(
            GlassBackdropSourceElement(
                state = state,
                active = active,
                stripHeightPx = stripHeightPx,
                captureMode = captureMode,
                captureScale = captureScale,
                overlayActive = overlayActive
            )
        )
}

private data class GlassBackdropSourceElement(
    val state: ShreyGlassBackdropState,
    val active: Boolean,
    val stripHeightPx: Int,
    val captureMode: ShreyBackdropCaptureMode,
    val captureScale: Float,
    val overlayActive: Boolean
) : ModifierNodeElement<GlassBackdropSourceNode>() {
    override fun create(): GlassBackdropSourceNode = GlassBackdropSourceNode(
        state = state,
        active = active,
        stripHeightPx = stripHeightPx,
        captureMode = captureMode,
        captureScale = captureScale,
        overlayActive = overlayActive
    )

    override fun update(node: GlassBackdropSourceNode) {
        node.updateState(
            newState = state,
            newActive = active,
            newStripHeightPx = stripHeightPx,
            newCaptureMode = captureMode,
            newCaptureScale = captureScale,
            newOverlayActive = overlayActive
        )
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "shreyGlassBackdropSource"
    }
}

private class GlassBackdropSourceNode(
    private var state: ShreyGlassBackdropState,
    private var active: Boolean,
    private var stripHeightPx: Int,
    private var captureMode: ShreyBackdropCaptureMode,
    private var captureScale: Float,
    private var overlayActive: Boolean
) : Modifier.Node(), DrawModifierNode {
    private var needsOverlaySnapshot: Boolean = overlayActive

    private val primaryInvalidator: () -> Unit = {
        if (isAttached && active) {
            invalidateDraw()
        }
    }

    private val overlayInvalidator: () -> Unit = {
        if (isAttached) {
            needsOverlaySnapshot = true
            invalidateDraw()
        }
    }

    fun updateState(
        newState: ShreyGlassBackdropState,
        newActive: Boolean,
        newStripHeightPx: Int,
        newCaptureMode: ShreyBackdropCaptureMode,
        newCaptureScale: Float,
        newOverlayActive: Boolean
    ) {
        val primaryChanged = state !== newState ||
            active != newActive ||
            stripHeightPx != newStripHeightPx ||
            captureMode != newCaptureMode ||
            captureScale != newCaptureScale
        val overlayTurnedOn = !overlayActive && newOverlayActive
        if (state !== newState) {
            state.unregisterSourceInvalidator(primaryInvalidator)
            state = newState
            if (isAttached) {
                state.registerSourceInvalidator(primaryInvalidator, overlayInvalidator)
            }
        }
        active = newActive
        stripHeightPx = newStripHeightPx
        captureMode = newCaptureMode
        captureScale = newCaptureScale
        overlayActive = newOverlayActive
        state.useDedicatedOverlayLayer = (captureMode == ShreyBackdropCaptureMode.BOTTOM_STRIP)

        if (overlayTurnedOn && captureMode == ShreyBackdropCaptureMode.BOTTOM_STRIP) {
            needsOverlaySnapshot = true
            if (isAttached) {
                invalidateDraw()
            }
        } else if (primaryChanged && isAttached && active) {
            invalidateDraw()
        }
        // Notice: when overlayActive turns OFF (after dropdown exit animation finishes), we do NOT
        // invalidate or touch the primary dock GraphicsLayer — zero dock redraw and zero flicker.
    }

    override fun onAttach() {
        state.useDedicatedOverlayLayer = (captureMode == ShreyBackdropCaptureMode.BOTTOM_STRIP)
        state.registerSourceInvalidator(primaryInvalidator, overlayInvalidator)
    }

    override fun onDetach() {
        state.unregisterSourceInvalidator(primaryInvalidator)
    }

    override fun ContentDrawScope.draw() {
        // Always draw main content directly to screen (zero full-screen offscreen layer)
        drawContent()

        val w = size.width
        val h = size.height
        if (w <= 1f || h <= 1f) return

        val scaleFactor = captureScale.coerceIn(0.25f, 1.0f)

        // 1. Dedicated full-viewport overlay snapshot (for BOTTOM_STRIP hosts when a 3-dot menu opens).
        // Recorded independently so the bottom dock's GraphicsLayer never changes size or stripTopOffsetPx.
        if (captureMode == ShreyBackdropCaptureMode.BOTTOM_STRIP &&
            (needsOverlaySnapshot || (overlayActive && !state.isOverlayRecorded))
        ) {
            val fullW = (w * scaleFactor).roundToInt().coerceAtLeast(1)
            val fullH = (h * scaleFactor).roundToInt().coerceAtLeast(1)
            isCapturingDockStrip = true
            try {
                state.overlayGraphicsLayer.record(size = IntSize(fullW, fullH)) {
                    scale(scaleX = scaleFactor, scaleY = scaleFactor, pivot = Offset.Zero) {
                        this@draw.drawContent()
                    }
                }
            } finally {
                isCapturingDockStrip = false
            }
            state.overlayBackdropScale = scaleFactor
            state.isOverlayRecorded = true
            needsOverlaySnapshot = false
            state.notifyOverlayBackdropUpdated()
        }

        // 2. Primary backdrop capture (BOTTOM_STRIP for main app dock, FULL_VIEWPORT for video player)
        if (!active || state.pauseCapture) return

        val (stripTopY, targetStripH) = when (captureMode) {
            ShreyBackdropCaptureMode.FULL_VIEWPORT -> 0f to h
            ShreyBackdropCaptureMode.BOTTOM_STRIP -> {
                val stripH = if (stripHeightPx > 0) {
                    min(h, stripHeightPx.toFloat())
                } else {
                    min(h, 132.dp.toPx())
                }.coerceAtLeast(1f)
                (h - stripH).coerceAtLeast(0f) to stripH
            }
        }

        val recW = (w * scaleFactor).roundToInt().coerceAtLeast(1)
        val recH = (targetStripH * scaleFactor).roundToInt().coerceAtLeast(1)

        isCapturingDockStrip = true
        try {
            state.graphicsLayer.record(size = IntSize(recW, recH)) {
                scale(scaleX = scaleFactor, scaleY = scaleFactor, pivot = Offset.Zero) {
                    translate(left = 0f, top = -stripTopY) {
                        this@draw.drawContent()
                    }
                }
            }
        } finally {
            isCapturingDockStrip = false
        }

        state.stripTopOffsetPx = stripTopY
        state.backdropScale = scaleFactor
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
    isDark: Boolean,
    preferOverlayLayer: Boolean = false
): Modifier = this then GlassBackdropSliceElement(state, originHolder, isDark, preferOverlayLayer)

private data class GlassBackdropSliceElement(
    val state: ShreyGlassBackdropState,
    val originHolder: SurfaceOriginHolder,
    val isDark: Boolean,
    val preferOverlayLayer: Boolean
) : ModifierNodeElement<GlassBackdropSliceNode>() {
    override fun create(): GlassBackdropSliceNode =
        GlassBackdropSliceNode(state, originHolder, isDark, preferOverlayLayer)

    override fun update(node: GlassBackdropSliceNode) {
        node.updateState(state, originHolder, isDark, preferOverlayLayer)
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "shreyGlassBackdropSlice"
    }
}

private class GlassBackdropSliceNode(
    private var state: ShreyGlassBackdropState,
    private var originHolder: SurfaceOriginHolder,
    private var isDark: Boolean,
    private var preferOverlayLayer: Boolean
) : Modifier.Node(), DrawModifierNode {
    private var registeredForOverlay: Boolean = false

    private val invalidator: () -> Unit = {
        if (isAttached) {
            invalidateDraw()
        }
    }

    private fun shouldUseOverlayLayer(): Boolean =
        preferOverlayLayer && state.useDedicatedOverlayLayer

    fun updateState(
        newState: ShreyGlassBackdropState,
        newOriginHolder: SurfaceOriginHolder,
        newIsDark: Boolean,
        newPreferOverlayLayer: Boolean
    ) {
        val nextForOverlay = newPreferOverlayLayer && newState.useDedicatedOverlayLayer
        if (state !== newState || registeredForOverlay != nextForOverlay) {
            state.unregisterSliceInvalidator(invalidator, forOverlayLayer = registeredForOverlay)
            state = newState
            preferOverlayLayer = newPreferOverlayLayer
            registeredForOverlay = nextForOverlay
            if (isAttached) {
                state.registerSliceInvalidator(invalidator, forOverlayLayer = registeredForOverlay)
            }
        } else {
            preferOverlayLayer = newPreferOverlayLayer
        }
        originHolder = newOriginHolder
        isDark = newIsDark
        if (isAttached) {
            invalidateDraw()
        }
    }

    override fun onAttach() {
        registeredForOverlay = shouldUseOverlayLayer()
        state.registerSliceInvalidator(invalidator, forOverlayLayer = registeredForOverlay)
    }

    override fun onDetach() {
        state.unregisterSliceInvalidator(invalidator, forOverlayLayer = registeredForOverlay)
    }

    override fun ContentDrawScope.draw() {
        val useOverlay = shouldUseOverlayLayer()
        val ready = if (useOverlay) {
            state.isOverlayRecorded
        } else {
            state.isRecorded && state.hasContentFrame
        }
        if (!ready) {
            // Visually matched frosted neutral tone fed into the exact same AGSL/blur RenderEffect
            // so video controls and newly opening menus NEVER look transparent before frame 1 arrives.
            drawRect(if (isDark) Color(0xFF1A1E28) else Color(0xFFECEEF2))
            return
        }
        val layer = if (useOverlay) state.overlayGraphicsLayer else state.graphicsLayer
        val stripOffset = if (useOverlay) 0f else state.stripTopOffsetPx
        val scaleValue = if (useOverlay) state.overlayBackdropScale else state.backdropScale
        val dx = -(originHolder.x - state.hostOriginX)
        val dy = -(originHolder.y - (state.hostOriginY + stripOffset))
        val invScale = 1f / scaleValue.coerceAtLeast(0.1f)
        translate(left = dx, top = dy) {
            scale(scaleX = invScale, scaleY = invScale, pivot = Offset.Zero) {
                drawLayer(layer)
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

    val supportsLiveBackdropRole = role == ShreyGlassSurfaceRole.DOCK ||
        role == ShreyGlassSurfaceRole.CONTROL ||
        role == ShreyGlassSurfaceRole.PANEL
    val backdropState = if (supportsLiveBackdropRole) LocalShreyGlassBackdrop.current else null

    val isHardwareAccelerated = view.isHardwareAccelerated
    val apiLevel = Build.VERSION.SDK_INT
    val isDark = palette.isDark

    var surfaceSizePx by remember { mutableStateOf(IntSize.Zero) }
    val surfaceOriginHolder = remember { SurfaceOriginHolder() }

    val pxDensity = density.density
    val cornerRadiusPx = remember(cornerRadius, density) { with(density) { cornerRadius.toPx() } }
    // Balanced Gaussian blur radii paired with 0.5x downsampled backdrop + bilinear upscale:
    // - DOCK: preserves Shrey's exact footer navigation optical frost & bevel refraction.
    // - CONTROL: crisp frosted glass buttons matching the restrained 1x Speed / dock finish.
    // - PANEL: lush creamy blur behind menus & sheets for effortless text legibility.
    val frostBlurPx = remember(role, isDark, density) {
        with(density) {
            when (role) {
                ShreyGlassSurfaceRole.PANEL -> if (isDark) 8.5.dp else 8.0.dp
                ShreyGlassSurfaceRole.CONTROL -> 6.5.dp
                else -> if (isDark) 5.5.dp else 6.0.dp
            }.toPx().coerceAtLeast(1f)
        }
    }
    val bevelWidthPx = remember(role, density) {
        with(density) {
            when (role) {
                ShreyGlassSurfaceRole.CAPSULE -> 14.dp
                ShreyGlassSurfaceRole.FILTER_TRACK -> 11.dp
                ShreyGlassSurfaceRole.CONTROL -> 9.dp
                ShreyGlassSurfaceRole.PANEL -> 14.dp
                ShreyGlassSurfaceRole.DOCK -> 15.dp
            }.toPx()
        }
    }
    val baseRefractionStrengthPx = remember(role, isDark, density) {
        with(density) {
            when (role) {
                ShreyGlassSurfaceRole.CONTROL -> 7.5.dp
                ShreyGlassSurfaceRole.PANEL -> if (isDark) 10.5.dp else 9.5.dp
                else -> if (isDark) 13.dp else 11.5.dp
            }.toPx()
        }
    }
    val dispersionStrength = when (role) {
        ShreyGlassSurfaceRole.CONTROL -> 0.028f
        ShreyGlassSurfaceRole.PANEL -> 0.042f
        else -> 0.095f
    }
    val edgeTintAlpha = when (role) {
        ShreyGlassSurfaceRole.CONTROL -> if (isDark) 0.20f else 0.34f
        ShreyGlassSurfaceRole.PANEL -> if (isDark) 0.42f else 0.56f
        else -> if (isDark) 0.22f else 0.30f
    }
    val centerTintAlpha = when (role) {
        ShreyGlassSurfaceRole.CONTROL -> if (isDark) 0.34f else 0.50f
        ShreyGlassSurfaceRole.PANEL -> if (isDark) 0.60f else 0.74f
        else -> if (isDark) 0.44f else 0.52f
    }
    // Preserve micro-prism glint strictly on DOCK; disable on CONTROL/PANEL so circular buttons
    // over high-contrast video never show an artificial blue/cyan glow between controls.
    val prismStrength = if (role == ShreyGlassSurfaceRole.DOCK) 1.0f else 0.0f

    // Tier selection
    val useLiveBackdropLayer = supportsLiveBackdropRole &&
        backdropState != null &&
        isHardwareAccelerated &&
        apiLevel >= Build.VERSION_CODES.S

    val useLiveAgslRefraction = useLiveBackdropLayer &&
        apiLevel >= Build.VERSION_CODES.TIRAMISU &&
        !reducedMotion

    val useOpticalPillAgslShader = !useLiveBackdropLayer &&
        (role == ShreyGlassSurfaceRole.CAPSULE ||
            role == ShreyGlassSurfaceRole.FILTER_TRACK ||
            role == ShreyGlassSurfaceRole.CONTROL ||
            role == ShreyGlassSurfaceRole.PANEL) &&
        isHardwareAccelerated &&
        apiLevel >= Build.VERSION_CODES.TIRAMISU &&
        !reducedMotion

    // Cached RuntimeShader instances (compiled once, never re-allocated during drags or scrolls)
    val liveBackdropShader = remember(useLiveAgslRefraction) {
        if (useLiveAgslRefraction && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            compileRuntimeShaderSafely(DOCK_REFRACTIVE_GLASS_AGSL)
        } else {
            null
        }
    }

    val opticalPillShader = remember(useOpticalPillAgslShader, role) {
        if (useOpticalPillAgslShader && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val source = when (role) {
                ShreyGlassSurfaceRole.CAPSULE -> CAPSULE_OPTICAL_GLASS_AGSL
                ShreyGlassSurfaceRole.CONTROL -> CONTROL_OPTICAL_GLASS_AGSL
                ShreyGlassSurfaceRole.PANEL -> PANEL_OPTICAL_GLASS_AGSL
                else -> FILTER_TRACK_OPTICAL_GLASS_AGSL
            }
            compileRuntimeShaderSafely(source)
        } else {
            null
        }
    }

    // Cached RenderEffect for the live blurred & refracted backdrop slice
    // (rebuilt ONLY on layout size, density, role, or theme change)
    val liveBackdropRenderEffect: RenderEffect? = remember(
        useLiveBackdropLayer,
        liveBackdropShader,
        surfaceSizePx,
        pxDensity,
        cornerRadiusPx,
        bevelWidthPx,
        baseRefractionStrengthPx,
        dispersionStrength,
        edgeTintAlpha,
        centerTintAlpha,
        prismStrength,
        frostBlurPx,
        isDark
    ) {
        if (!useLiveBackdropLayer || surfaceSizePx.width <= 2 || surfaceSizePx.height <= 2) {
            null
        } else if (liveBackdropShader != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val minDimPx = min(surfaceSizePx.width, surfaceSizePx.height).toFloat()
            val safeRefractionPx = if (role == ShreyGlassSurfaceRole.CONTROL) {
                min(baseRefractionStrengthPx, minDimPx * 0.14f)
            } else {
                baseRefractionStrengthPx
            }
            val safeBevelPx = if (role == ShreyGlassSurfaceRole.CONTROL) {
                min(bevelWidthPx, minDimPx * 0.34f)
            } else {
                bevelWidthPx
            }
            buildDockRefractiveRenderEffect(
                shader = liveBackdropShader,
                widthPx = surfaceSizePx.width.toFloat(),
                heightPx = surfaceSizePx.height.toFloat(),
                density = pxDensity,
                cornerRadiusPx = cornerRadiusPx,
                bevelWidthPx = safeBevelPx,
                refractionPx = safeRefractionPx,
                dispersion = dispersionStrength,
                edgeTintAlpha = edgeTintAlpha,
                centerTintAlpha = centerTintAlpha,
                prismStrength = prismStrength,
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

    val preferOverlayLayer = role == ShreyGlassSurfaceRole.PANEL
    val positionModifier = if (useLiveBackdropLayer) {
        Modifier.onGloballyPositioned { coords ->
            val pos = coords.positionInRoot()
            if (surfaceOriginHolder.x != pos.x || surfaceOriginHolder.y != pos.y) {
                surfaceOriginHolder.x = pos.x
                surfaceOriginHolder.y = pos.y
                if (preferOverlayLayer && backdropState?.useDedicatedOverlayLayer == true) {
                    backdropState.notifyOverlayBackdropUpdated()
                } else {
                    backdropState?.notifyBackdropUpdated()
                }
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
        // Layer 1: Live GPU-blurred & refracted backdrop slice (DOCK, CONTROL, PANEL on API 31+)
        if (useLiveBackdropLayer && backdropState != null && liveBackdropRenderEffect != null) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .graphicsLayer {
                        clip = true
                        this.shape = shape
                        renderEffect = liveBackdropRenderEffect
                    }
                    .shreyGlassBackdropSlice(
                        state = backdropState,
                        originHolder = surfaceOriginHolder,
                        isDark = isDark,
                        preferOverlayLayer = preferOverlayLayer
                    )
            )
        }

        // Layer 2: Surface optical body, bevel reflections, and crisp perimeter rim
        val agslHandledSurfaceBody = (liveBackdropShader != null && liveBackdropRenderEffect != null)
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
                    hasLiveBlurBackdrop = useLiveBackdropLayer && liveBackdropRenderEffect != null && !agslHandledSurfaceBody
                )
        )

        // Layer 3: Crisp icons, labels, and interactive content above the blurred glass
        content()
    }
}

/**
 * Draws the cached optical glass treatment:
 * - Path B (Priority 1): For [ShreyGlassSurfaceRole.DOCK], [ShreyGlassSurfaceRole.CONTROL], and
 *   [ShreyGlassSurfaceRole.PANEL] with live AGSL blurred+refracted backdrop: adds ONLY a razor-crisp
 *   hairline specular outer contour so the shader's genuinely blurred & refracted interior shines
 *   completely unobstructed.
 * - Path A (Priority 2): For standalone optical surfaces without a live backdrop (`CAPSULE`,
 *   `FILTER_TRACK`, or `CONTROL`/`PANEL` on non-live-backdrop fallback paths like HDR `SurfaceView`):
 *   renders a single-pass AGSL optical glass surface.
 * - Path C (Priority 3): For API 31–32 GPU blur backdrop (translucent veil over real `createBlurEffect`)
 *   or API 29–30 / reduced-motion / fallback.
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

    // Path B: Surface already shaded by live GPU blur + AGSL refractive RenderEffect — add crisp hairline rim only
    if (hasLiveAgslBackdrop &&
        (role == ShreyGlassSurfaceRole.DOCK ||
            role == ShreyGlassSurfaceRole.CONTROL ||
            role == ShreyGlassSurfaceRole.PANEL)
    ) {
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

    // Path A: Non-backdrop optical glass surfaces with cached single-pass AGSL shader (API 33+)
    if (!hasLiveBlurBackdrop &&
        (role == ShreyGlassSurfaceRole.CAPSULE ||
            role == ShreyGlassSurfaceRole.FILTER_TRACK ||
            role == ShreyGlassSurfaceRole.CONTROL ||
            role == ShreyGlassSurfaceRole.PANEL) &&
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

    // Path C: Multi-layer optical glass surface (API 31–32 blur overlay OR API 29–30 / fallback)
    val strongEdge = role == ShreyGlassSurfaceRole.CAPSULE
    val baseFillColor = when {
        role == ShreyGlassSurfaceRole.CAPSULE && isDark -> Color(0x36FFFFFF)
        role == ShreyGlassSurfaceRole.CAPSULE && !isDark -> Color(0xB8FFFFFF)
        hasLiveBlurBackdrop && role == ShreyGlassSurfaceRole.CONTROL && isDark -> Color(0x4D12151C)
        hasLiveBlurBackdrop && role == ShreyGlassSurfaceRole.CONTROL && !isDark -> Color(0x82F7F7F5)
        hasLiveBlurBackdrop && role == ShreyGlassSurfaceRole.PANEL && isDark -> Color(0x8A12151C)
        hasLiveBlurBackdrop && role == ShreyGlassSurfaceRole.PANEL && !isDark -> Color(0xADF7F7F5)
        hasLiveBlurBackdrop && isDark -> Color(0x7814161B)
        hasLiveBlurBackdrop && !isDark -> Color(0x96FFFFFF)
        role == ShreyGlassSurfaceRole.CONTROL && isDark -> Color(0x7012151C)
        role == ShreyGlassSurfaceRole.CONTROL && !isDark -> Color(0xB0F5F5F2)
        role == ShreyGlassSurfaceRole.PANEL && isDark -> Color(0xCC12151C)
        role == ShreyGlassSurfaceRole.PANEL && !isDark -> Color(0xE8F7F7F5)
        role == ShreyGlassSurfaceRole.FILTER_TRACK && isDark -> Color(0x8814171D)
        role == ShreyGlassSurfaceRole.FILTER_TRACK && !isDark -> Color(0xA6FFFFFF)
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
        if (strongEdge || (hasLiveBlurBackdrop && role == ShreyGlassSurfaceRole.DOCK)) {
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
    dispersion: Float,
    edgeTintAlpha: Float,
    centerTintAlpha: Float,
    prismStrength: Float,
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
        shader.setFloatUniform("uDispersion", dispersion)
        shader.setFloatUniform("uEdgeTintAlpha", edgeTintAlpha)
        shader.setFloatUniform("uCenterTintAlpha", centerTintAlpha)
        shader.setFloatUniform("uPrismStrength", prismStrength)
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
uniform float uEdgeTintAlpha;
uniform float uCenterTintAlpha;
uniform float uPrismStrength;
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

    // Pull backdrop pixels inward along the bevel normal (React Bits optical bevel pull)
    float2 baseDisp = -n * (lensSlope * uRefractionStrength);
    float2 safeMin = float2(1.0, 1.0);
    float2 safeMax = max(uResolution - float2(1.0, 1.0), safeMin);

    // Minimal RGB chromatic dispersion strictly on curved bevel edges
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
    float tintAlpha = mix(uEdgeTintAlpha, uCenterTintAlpha, calm);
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

    float sheenStrength = mix(0.22, 0.085, uIsDark);
    float bounceStrength = mix(0.11, 0.038, uIsDark);
    glassRgb += float3(1.0) * (sheenTop * sheenStrength + sheenBottom * bounceStrength);

    // Subtle internal shadow along bottom bevel for dimensional glass thickness
    float innerShadow = innerBevel * specBottom * mix(0.085, 0.17, uIsDark);
    glassRgb -= float3(innerShadow);

    // Directional Fresnel edge catchlight + internal caustic + optional dock micro-prism
    float rimBoost = rimLine * (0.24 + 0.74 * specTop) * mix(0.48, 0.33, uIsDark)
                   + rimLine * specBottom * mix(0.22, 0.13, uIsDark);
    float bevelGlow = innerBevel * (0.30 + 0.68 * specTop) * mix(0.15, 0.080, uIsDark)
                    + causticBand * (0.45 + 0.55 * specTop) * mix(0.10, 0.060, uIsDark);
    float3 microPrism = float3(0.020, 0.004, -0.018) * rimLine * (specTop - specBottom * 0.55) * uPrismStrength;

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

/**
 * Single-pass AGSL optical glass shader for standalone circular and pill controls
 * ([ShreyGlassSurfaceRole.CONTROL]) on Android 13+ (API 33+).
 *
 * Uses the exact smoked-glass darkness, hairline bevel, 135° Fresnel sheen, and subtle
 * borosilicate edge micro-dispersion of Shrey's navigation dock and filter bar — keeping
 * controls refined, grounded, and legible over bright or dark video without bright milky fills.
 */
private const val CONTROL_OPTICAL_GLASS_AGSL = """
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
    float2 lightDir = normalize(float2(-0.36, -0.93));
    float specTop = max(dot(n, lightDir), 0.0);
    float specBottom = max(dot(n, -lightDir), 0.0);

    float rimSharp = exp(-edgeDp * 1.55);
    float rimSoft = exp(-edgeDp * 0.44) * invCalm;
    float causticDist = (edgeDp - 2.1) / 1.9;
    float innerCaustic = exp(-(causticDist * causticDist)) * invCalm;

    float2 uv = fragCoord / max(uResolution, float2(1.0));
    float diag = uv.x * 0.54 + uv.y * 0.86;
    float sheenTop = 1.0 - smoothstep(0.0, 0.42, diag);
    float sheenBottom = smoothstep(0.68, 1.0, diag);

    // Dark mode: restrained smoked obsidian glass matching Shrey's navigation dock & 1x pill
    float3 darkBase = float3(0.072, 0.080, 0.098);
    float darkRimBoost = rimSharp * (0.19 + 0.40 * specTop + 0.13 * specBottom)
                       + rimSoft * (0.045 + 0.085 * specTop)
                       + innerCaustic * (0.030 + 0.045 * specTop);
    float darkInnerShadow = rimSoft * specBottom * 0.10;
    float3 darkRgb = clamp(
        darkBase + float3(sheenTop * 0.055 + sheenBottom * 0.022 + darkRimBoost - darkInnerShadow),
        0.0,
        1.0
    );
    float darkFinalA = clamp(0.44 + bevelCurve * 0.12 + darkRimBoost * 0.40, 0.0, 0.78);

    // Light mode: crisp porcelain optical glass
    float3 lightBase = float3(0.955, 0.955, 0.946);
    float lightOuterEdge = exp(-edgeDp * 2.05) * (0.14 + 0.08 * specBottom);
    float lightTopArc = rimSharp * specTop * 0.38 + rimSoft * specTop * 0.13;
    float3 lightPrism = float3(-0.012, 0.003, 0.014) * rimSharp * (specTop - specBottom * 0.5);
    float3 lightRgb = clamp(
        lightBase + float3(sheenTop * 0.12 + lightTopArc * 0.32 - lightOuterEdge) + lightPrism,
        0.0,
        1.0
    );
    float lightFinalA = clamp(0.60 + bevelCurve * 0.12 + lightOuterEdge * 0.48 + lightTopArc * 0.30, 0.0, 0.86);

    float3 finalRgb = mix(lightRgb, darkRgb, uIsDark);
    float finalAlpha = mix(lightFinalA, darkFinalA, uIsDark);

    return half4(half3(finalRgb * finalAlpha), half(finalAlpha));
}
"""

/**
 * Single-pass AGSL optical glass shader for floating menus, sheets, and overlay panels
 * ([ShreyGlassSurfaceRole.PANEL]) on Android 13+ (API 33+).
 *
 * Delivers translucent smoked glass (Dark) or frosted porcelain glass (Light) with Shrey's
 * signature refractive bevel edge, restrained overhead catchlight, and effortless text contrast
 * without heavy opaque rectangles.
 */
private const val PANEL_OPTICAL_GLASS_AGSL = """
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
    float2 lightDir = normalize(float2(-0.32, -0.95));
    float specTop = max(dot(n, lightDir), 0.0);
    float specBottom = max(dot(n, -lightDir), 0.0);

    float rimSharp = exp(-edgeDp * 1.55);
    float rimSoft = exp(-edgeDp * 0.42) * invCalm;
    float causticDist = (edgeDp - 2.4) / 2.0;
    float innerCaustic = exp(-(causticDist * causticDist)) * invCalm;

    float2 uv = fragCoord / max(uResolution, float2(1.0));
    float diag = uv.x * 0.48 + uv.y * 0.88;
    float sheenTop = 1.0 - smoothstep(0.0, 0.40, diag);
    float sheenBottom = smoothstep(0.72, 1.0, diag);

    // Dark mode: translucent smoked obsidian optical panel (legible, never heavy opaque black)
    float3 darkBase = float3(0.068, 0.076, 0.094);
    float darkRimBoost = rimSharp * (0.17 + 0.36 * specTop + 0.11 * specBottom)
                       + rimSoft * (0.040 + 0.070 * specTop)
                       + innerCaustic * (0.025 + 0.038 * specTop);
    float darkInnerShadow = rimSoft * specBottom * 0.08;
    float3 darkPrism = float3(0.014, 0.003, -0.012) * rimSharp * (specTop - specBottom * 0.5);
    float3 darkRgb = clamp(
        darkBase + float3(sheenTop * 0.048 + sheenBottom * 0.018 + darkRimBoost - darkInnerShadow) + darkPrism,
        0.0,
        1.0
    );
    float darkFinalA = clamp(0.76 + bevelCurve * 0.10 + darkRimBoost * 0.32, 0.0, 0.90);

    // Light mode: crisp frosted alabaster panel with hairline border contrast
    float3 lightBase = float3(0.968, 0.968, 0.962);
    float lightOuterEdge = exp(-edgeDp * 2.05) * (0.15 + 0.08 * specBottom);
    float lightTopArc = rimSharp * specTop * 0.36 + rimSoft * specTop * 0.12;
    float3 lightPrism = float3(-0.010, 0.003, 0.012) * rimSharp * (specTop - specBottom * 0.5);
    float3 lightRgb = clamp(
        lightBase + float3(sheenTop * 0.09 + lightTopArc * 0.28 - lightOuterEdge) + lightPrism,
        0.0,
        1.0
    );
    float lightFinalA = clamp(0.86 + bevelCurve * 0.07 + lightOuterEdge * 0.35 + lightTopArc * 0.18, 0.0, 0.95);

    float3 finalRgb = mix(lightRgb, darkRgb, uIsDark);
    float finalAlpha = mix(lightFinalA, darkFinalA, uIsDark);

    return half4(half3(finalRgb * finalAlpha), half(finalAlpha));
}
"""

/**
 * Direction in which a [ShreyFrostedEdgeStrip] feathers its real GPU Gaussian blur to `0.0` alpha.
 */
enum class ShreyFrostFadeDirection {
    /** Full frost at the top edge, smoothly fading downward to transparent over the clear video. */
    TOP_TO_BOTTOM,

    /** Full frost at the bottom edge, smoothly fading upward to transparent over the clear video. */
    BOTTOM_TO_TOP
}

/**
 * Reusable localized Gaussian-blurred frosted edge strip sampling [LocalShreyGlassBackdrop].
 *
 * - **Tier 1 (API 33+, HW, live backdrop):** Chained `RenderEffect.createBlurEffect` + AGSL
 *   [EDGE_FROSTED_FADE_AGSL] that blurs ONLY this localized edge strip and feathers smoothly
 *   to `0.0` alpha so the center video remains 100% clear and at full brightness.
 * - **Tier 2 (API 31–32, HW, live backdrop):** `RenderEffect.createBlurEffect` inside an offscreen
 *   layer masked with `BlendMode.DstIn` vertical alpha feather.
 * - **Tier 3 (fallback when live backdrop is unavailable, e.g. HDR `SurfaceView` or API < 31):**
 *   Restrained edge-only translucent gradient (never darkens or blurs the center).
 */
@Composable
fun ShreyFrostedEdgeStrip(
    direction: ShreyFrostFadeDirection,
    modifier: Modifier = Modifier,
    blurRadius: Dp = 8.dp,
    fadeZoneFraction: Float = 0.56f,
    tintAlpha: Float = 0.28f
) {
    val reducedMotion = LocalReducedMotion.current
    val density = LocalDensity.current
    val view = LocalView.current
    val backdropState = LocalShreyGlassBackdrop.current

    val isHardwareAccelerated = view.isHardwareAccelerated
    val apiLevel = Build.VERSION.SDK_INT

    val useLiveBlur = backdropState != null &&
        isHardwareAccelerated &&
        !reducedMotion &&
        apiLevel >= Build.VERSION_CODES.S
    val useAgslFeather = useLiveBlur && apiLevel >= Build.VERSION_CODES.TIRAMISU

    var stripSizePx by remember { mutableStateOf(IntSize.Zero) }
    val originHolder = remember { SurfaceOriginHolder() }
    val blurRadiusPx = remember(blurRadius, density) {
        with(density) { blurRadius.toPx().coerceAtLeast(1f) }
    }

    val edgeShader = remember(useAgslFeather) {
        if (useAgslFeather && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            compileRuntimeShaderSafely(EDGE_FROSTED_FADE_AGSL)
        } else {
            null
        }
    }

    val agslRenderEffect: RenderEffect? = remember(
        useAgslFeather,
        edgeShader,
        stripSizePx,
        blurRadiusPx,
        direction,
        fadeZoneFraction,
        tintAlpha
    ) {
        if (!useAgslFeather || edgeShader == null || stripSizePx.width <= 2 || stripSizePx.height <= 2) {
            null
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            buildEdgeFrostedRenderEffect(
                shader = edgeShader,
                widthPx = stripSizePx.width.toFloat(),
                heightPx = stripSizePx.height.toFloat(),
                blurRadiusPx = blurRadiusPx,
                fadeZoneFraction = fadeZoneFraction,
                tintAlpha = tintAlpha,
                fromBottom = direction == ShreyFrostFadeDirection.BOTTOM_TO_TOP
            )
        } else {
            null
        }
    }

    val blurOnlyRenderEffect: RenderEffect? = remember(useLiveBlur, agslRenderEffect, blurRadiusPx) {
        if (!useLiveBlur || agslRenderEffect != null) {
            null
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            buildBlurOnlyRenderEffect(blurRadiusPx)
        } else {
            null
        }
    }

    val trackedModifier = modifier
        .onSizeChanged { newSize ->
            if (stripSizePx != newSize) {
                stripSizePx = newSize
            }
        }
        .onGloballyPositioned { coords ->
            val pos = coords.positionInRoot()
            if (originHolder.x != pos.x || originHolder.y != pos.y) {
                originHolder.x = pos.x
                originHolder.y = pos.y
                backdropState?.notifyBackdropUpdated()
            }
        }

    when {
        useAgslFeather && backdropState != null && agslRenderEffect != null -> {
            Box(
                modifier = trackedModifier
                    .graphicsLayer {
                        clip = true
                        renderEffect = agslRenderEffect
                    }
                    .shreyGlassBackdropSlice(
                        state = backdropState,
                        originHolder = originHolder,
                        isDark = true
                    )
            )
        }

        useLiveBlur && backdropState != null && blurOnlyRenderEffect != null -> {
            val fromBottom = direction == ShreyFrostFadeDirection.BOTTOM_TO_TOP
            Box(
                modifier = trackedModifier
                    .graphicsLayer {
                        compositingStrategy = CompositingStrategy.Offscreen
                    }
                    .drawWithCache {
                        val maskStops = if (fromBottom) {
                            arrayOf(
                                0.00f to Color.Transparent,
                                0.34f to Color.Black.copy(alpha = 0.24f),
                                0.64f to Color.Black.copy(alpha = 0.72f),
                                1.00f to Color.Black
                            )
                        } else {
                            arrayOf(
                                0.00f to Color.Black,
                                0.36f to Color.Black.copy(alpha = 0.72f),
                                0.66f to Color.Black.copy(alpha = 0.24f),
                                1.00f to Color.Transparent
                            )
                        }
                        val maskBrush = Brush.verticalGradient(colorStops = maskStops)
                        val veilColor = Color(0xFF0C0F16).copy(alpha = tintAlpha)
                        onDrawWithContent {
                            drawContent()
                            drawRect(color = veilColor)
                            drawRect(brush = maskBrush, blendMode = BlendMode.DstIn)
                        }
                    }
            ) {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .graphicsLayer {
                            clip = true
                            renderEffect = blurOnlyRenderEffect
                        }
                        .shreyGlassBackdropSlice(
                            state = backdropState,
                            originHolder = originHolder,
                            isDark = true
                        )
                )
            }
        }

        else -> {
            // Tier 3 fallback when live backdrop blur is unavailable (e.g. HDR SurfaceView / API < 31)
            val fromBottom = direction == ShreyFrostFadeDirection.BOTTOM_TO_TOP
            Box(
                modifier = trackedModifier.drawWithCache {
                    val stops = if (fromBottom) {
                        arrayOf(
                            0.00f to Color.Transparent,
                            0.30f to Color(0x120D1017),
                            0.66f to Color(0x320C0F16),
                            1.00f to Color(0x520B0E14)
                        )
                    } else {
                        arrayOf(
                            0.00f to Color(0x460D1017),
                            0.44f to Color(0x2A0D1017),
                            0.74f to Color(0x0E0D1017),
                            1.00f to Color.Transparent
                        )
                    }
                    val brush = Brush.verticalGradient(colorStops = stops)
                    onDrawBehind {
                        drawRect(brush = brush)
                    }
                }
            )
        }
    }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun buildEdgeFrostedRenderEffect(
    shader: RuntimeShader,
    widthPx: Float,
    heightPx: Float,
    blurRadiusPx: Float,
    fadeZoneFraction: Float,
    tintAlpha: Float,
    fromBottom: Boolean
): RenderEffect? {
    return runCatching {
        val safeBlur = blurRadiusPx.coerceAtLeast(1f)
        val safeFade = (heightPx * fadeZoneFraction.coerceIn(0.20f, 0.85f)).coerceAtLeast(4f)
        shader.setFloatUniform("uResolution", widthPx, heightPx)
        shader.setFloatUniform("uFadeHeight", safeFade)
        shader.setFloatUniform("uTintAlpha", tintAlpha.coerceIn(0.05f, 0.70f))
        shader.setFloatUniform("uFromBottom", if (fromBottom) 1f else 0f)

        val blurEffect = AndroidRenderEffect.createBlurEffect(
            safeBlur,
            safeBlur,
            AndroidShader.TileMode.CLAMP
        )
        val fadeEffect = AndroidRenderEffect.createRuntimeShaderEffect(shader, "content")
        AndroidRenderEffect.createChainEffect(fadeEffect, blurEffect).asComposeRenderEffect()
    }.getOrNull()
}

private const val EDGE_FROSTED_FADE_AGSL = """
uniform shader content;
uniform float2 uResolution;
uniform float uFadeHeight;
uniform float uTintAlpha;
uniform float uFromBottom;

half4 main(float2 fragCoord) {
    float h = max(uResolution.y, 1.0);
    // Distance from the transparent inner edge that borders the clear video
    float distFromClearEdge = mix(max(h - fragCoord.y, 0.0), max(fragCoord.y, 0.0), uFromBottom);
    float u = clamp(distFromClearEdge / max(uFadeHeight, 1.0), 0.0, 1.0);
    float s = u * u * (3.0 - 2.0 * u);
    float mask = s * sqrt(s);

    if (mask <= 0.001) {
        return half4(0.0);
    }

    float2 safeCoord = clamp(fragCoord, float2(0.5), max(uResolution - float2(0.5), float2(0.5)));
    half4 blurred = content.eval(safeCoord);

    float3 tintRgb = float3(0.052, 0.058, 0.072);
    float outerWeight = mix(1.0 - clamp(fragCoord.y / h, 0.0, 1.0), clamp(fragCoord.y / h, 0.0, 1.0), uFromBottom);
    float blendTint = uTintAlpha * (0.65 + 0.35 * outerWeight);
    float3 frostedRgb = clamp(mix(float3(blurred.rgb), tintRgb, blendTint), 0.0, 1.0);

    return half4(half3(frostedRgb * mask), half(mask));
}
"""



