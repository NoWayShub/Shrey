package com.shrey.downloader.feature.player

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.core.graphics.drawable.toBitmap
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import coil.size.Precision
import com.shrey.downloader.core.design.LocalReducedMotion
import com.shrey.downloader.core.diagnostics.ShreyPerfDebugConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Harmonized artwork-derived accent and shadow tokens paired with [PlayerAmbientBackdrop].
 * Full-screen Now Playing & Lyrics always render over an atmospheric artwork-driven dark-toned
 * canvas with crisp luminous white text, matching Apple Music's immersive presentation.
 */
@Immutable
data class PlayerAmbientColors(
    val base: Color,
    val primaryGlow: Color,
    val secondaryGlow: Color,
    val accentTint: Color,
    val artworkShadow: Color,
    val edgeScrim: Color,
    val surfaceGlassTint: Color
)

private data class RawArtworkSwatches(
    val primaryArgb: Int,
    val secondaryArgb: Int,
    val isNeutral: Boolean
)

private data class PreparedAmbientTexture(
    val uri: String,
    val baseBitmap: ImageBitmap,
    val cloudBitmap: ImageBitmap,
    val deepShadowColor: Color
)

private object ArtworkSwatchCache {
    private const val MAX_ENTRIES = 24
    private val lock = Any()
    private val cache = object : LinkedHashMap<String, RawArtworkSwatches>(MAX_ENTRIES, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, RawArtworkSwatches>?): Boolean {
            return size > MAX_ENTRIES
        }
    }

    fun get(key: String): RawArtworkSwatches? = synchronized(lock) { cache[key] }

    fun put(key: String, swatches: RawArtworkSwatches) {
        synchronized(lock) { cache[key] = swatches }
    }
}

private object AmbientTextureCache {
    private const val MAX_ENTRIES = 6
    private val lock = Any()
    private val cache = object : LinkedHashMap<String, PreparedAmbientTexture>(MAX_ENTRIES, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, PreparedAmbientTexture>?): Boolean {
            return size > MAX_ENTRIES
        }
    }

    fun get(key: String): PreparedAmbientTexture? = synchronized(lock) { cache[key] }

    fun put(key: String, texture: PreparedAmbientTexture) {
        synchronized(lock) { cache[key] = texture }
    }
}

/**
 * Extracts and smoothly animates an artwork-derived [PlayerAmbientColors] palette.
 * Used for subtle shadows and Queue highlights while [PlayerAmbientBackdrop] renders the actual
 * moving blurred artwork layers independently without triggering parent recompositions.
 */
@Composable
fun rememberPlayerAmbientColors(
    artworkUri: String?
): PlayerAmbientColors {
    val context = LocalContext.current
    val reducedMotion = LocalReducedMotion.current
    val ambientEnabled = ShreyPerfDebugConfig.ambientEffectsEnabled

    var extracted by remember(artworkUri, ambientEnabled) {
        mutableStateOf(
            if (ambientEnabled && !artworkUri.isNullOrBlank()) {
                ArtworkSwatchCache.get(artworkUri)
            } else {
                null
            }
        )
    }

    LaunchedEffect(artworkUri, ambientEnabled) {
        if (!ambientEnabled || artworkUri.isNullOrBlank()) {
            extracted = null
            return@LaunchedEffect
        }
        ArtworkSwatchCache.get(artworkUri)?.let { cached ->
            extracted = cached
            return@LaunchedEffect
        }
        val swatches = extractArtworkSwatches(context.applicationContext, artworkUri)
        if (swatches != null) {
            ArtworkSwatchCache.put(artworkUri, swatches)
        }
        extracted = swatches
    }

    val target = remember(extracted) {
        harmonizeForImmersivePlayer(extracted)
    }

    val colorSpec = remember(reducedMotion) {
        if (reducedMotion) {
            snap()
        } else {
            tween<Color>(durationMillis = 700, easing = FastOutSlowInEasing)
        }
    }

    val base by animateColorAsState(target.base, colorSpec, label = "ambient_base")
    val primaryGlow by animateColorAsState(target.primaryGlow, colorSpec, label = "ambient_primary")
    val secondaryGlow by animateColorAsState(target.secondaryGlow, colorSpec, label = "ambient_secondary")
    val accentTint by animateColorAsState(target.accentTint, colorSpec, label = "ambient_accent")
    val artworkShadow by animateColorAsState(target.artworkShadow, colorSpec, label = "ambient_shadow")
    val edgeScrim by animateColorAsState(target.edgeScrim, colorSpec, label = "ambient_scrim")
    val surfaceGlassTint by animateColorAsState(target.surfaceGlassTint, colorSpec, label = "ambient_glass_tint")

    return PlayerAmbientColors(
        base = base,
        primaryGlow = primaryGlow,
        secondaryGlow = secondaryGlow,
        accentTint = accentTint,
        artworkShadow = artworkShadow,
        edgeScrim = edgeScrim,
        surfaceGlassTint = surfaceGlassTint
    )
}

/**
 * Apple Music-inspired living blurred-artwork ambient backdrop shared by Now Playing & Lyrics.
 *
 * Rendering architecture:
 * - Builds two tiny 96x96 pre-blurred [ImageBitmap]s once off the main thread per track:
 *   1. `baseBitmap`: full opaque tone-mapped blurred artwork field drawn inside a mathematically
 *      oversized square (`side >= viewportDiagonal * 1.48`) so no texture edge or corner can ever
 *      enter the viewport at any rotation (`0°..360°`) or aspect ratio.
 *   2. `cloudBitmap`: identical blurred artwork with a smooth radial cosine alpha feather falling
 *      to `0` well before all four borders (`r >= 0.46`), eliminating straight edges and diagonal
 *      seams permanently across counter-drifting overlay layers.
 * - Renders all layers in a single draw-phase [Canvas] -> zero Compose recompositions while moving,
 *   zero per-frame bitmap/brush allocations, smooth crossfades between tracks, and 0% CPU/GPU work
 *   when paused or when Reduced Motion is enabled.
 */
@Composable
fun PlayerAmbientBackdrop(
    artworkUri: String?,
    ambientColors: PlayerAmbientColors,
    isPlaying: Boolean,
    dimIntensity: Float = 0f,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val reducedMotion = LocalReducedMotion.current
    val ambientEnabled = ShreyPerfDebugConfig.ambientEffectsEnabled
    val shouldMove = isPlaying && !reducedMotion && ambientEnabled

    var currentTexture by remember {
        mutableStateOf(artworkUri?.let { AmbientTextureCache.get(it) })
    }
    var previousTexture by remember { mutableStateOf<PreparedAmbientTexture?>(null) }
    val crossfadeProgress = remember { Animatable(1f) }

    LaunchedEffect(artworkUri, ambientEnabled) {
        if (!ambientEnabled || artworkUri.isNullOrBlank()) {
            previousTexture = currentTexture
            currentTexture = null
            if (reducedMotion) {
                crossfadeProgress.snapTo(1f)
            } else {
                crossfadeProgress.snapTo(0f)
                crossfadeProgress.animateTo(1f, tween(760, easing = FastOutSlowInEasing))
            }
            previousTexture = null
            return@LaunchedEffect
        }

        if (currentTexture?.uri == artworkUri) return@LaunchedEffect

        val prepared = AmbientTextureCache.get(artworkUri)
            ?: buildPreparedAmbientTexture(context.applicationContext, artworkUri)?.also {
                AmbientTextureCache.put(artworkUri, it)
            }

        if (prepared != null) {
            previousTexture = currentTexture
            currentTexture = prepared
            if (reducedMotion || previousTexture == null) {
                crossfadeProgress.snapTo(1f)
            } else {
                crossfadeProgress.snapTo(0f)
                crossfadeProgress.animateTo(1f, tween(880, easing = FastOutSlowInEasing))
            }
            previousTexture = null
        }
    }

    // Continuous non-repeating phase accumulator driven strictly in draw phase
    val phaseState = remember { mutableFloatStateOf(0.85f) }
    LaunchedEffect(shouldMove) {
        if (!shouldMove) return@LaunchedEffect
        var lastFrameNanos = 0L
        val wrapCycle = (2.0 * PI * 100.0).toFloat()
        while (isActive) {
            withFrameNanos { frameNanos ->
                if (lastFrameNanos != 0L) {
                    val dtSec = ((frameNanos - lastFrameNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
                    // Graceful slow atmospheric drift (~22-35s per organic cloud sweep)
                    phaseState.floatValue = (phaseState.floatValue + dtSec * 0.28f) % wrapCycle
                }
                lastFrameNanos = frameNanos
            }
        }
    }

    val fallbackDeep = currentTexture?.deepShadowColor ?: ambientColors.base

    Box(
        modifier = modifier
            .fillMaxSize()
            .clipToBounds()
            .background(fallbackDeep)
    ) {
        // Fallback luminous smoky slate clouds when artwork is missing or ambient effects disabled
        if (currentTexture == null && previousTexture == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .drawWithCache {
                        val w = size.width.coerceAtLeast(1f)
                        val h = size.height.coerceAtLeast(1f)
                        val topLight = Brush.radialGradient(
                            colorStops = arrayOf(
                                0.0f to Color(0xFF566275),
                                0.52f to Color(0xFF394456).copy(alpha = 0.72f),
                                1.0f to Color.Transparent
                            ),
                            center = Offset(w * 0.18f, h * 0.14f),
                            radius = max(w, h) * 0.85f
                        )
                        val midRight = Brush.radialGradient(
                            colorStops = arrayOf(
                                0.0f to Color(0xFF475468),
                                0.55f to Color(0xFF283446).copy(alpha = 0.60f),
                                1.0f to Color.Transparent
                            ),
                            center = Offset(w * 0.86f, h * 0.58f),
                            radius = max(w, h) * 0.78f
                        )
                        val bottomDeep = Brush.verticalGradient(
                            colorStops = arrayOf(
                                0.0f to Color(0xFF2E3848),
                                0.55f to Color(0xFF212B3B),
                                1.0f to Color(0xFF17202E)
                            )
                        )
                        onDrawBehind {
                            drawRect(bottomDeep)
                            drawRect(topLight)
                            drawRect(midRight)
                        }
                    }
            )
        }

        // Single draw-phase Canvas for both outgoing (during track crossfade) and active textures
        if (previousTexture != null || currentTexture != null) {
            MovingBlurredArtworkCanvas(
                outgoingTexture = previousTexture,
                activeTexture = currentTexture,
                phaseState = phaseState,
                crossfadeProvider = { crossfadeProgress.value.coerceIn(0f, 1f) }
            )
        }

        // Subtle atmospheric legibility anchor: preserves rich moving cloud variation while keeping
        // white controls & timestamps crisp near the bottom edge (never a flat muddy grey wash).
        Box(
            modifier = Modifier
                .fillMaxSize()
                .drawWithCache {
                    val shadowTint = fallbackDeep
                    val legibilityAnchor = Brush.verticalGradient(
                        colorStops = arrayOf(
                            0.00f to shadowTint.copy(alpha = 0.06f),
                            0.48f to Color.Transparent,
                            0.78f to shadowTint.copy(alpha = 0.18f),
                            1.00f to shadowTint.copy(alpha = 0.34f)
                        )
                    )
                    val extraDim = (dimIntensity * 0.24f).coerceIn(0f, 0.28f)
                    onDrawBehind {
                        drawRect(brush = legibilityAnchor)
                        if (extraDim > 0.005f) {
                            drawRect(color = shadowTint.copy(alpha = extraDim))
                        }
                    }
                }
        )
    }
}

/**
 * Seam-free single-Canvas renderer for the moving blurred artwork field.
 *
 * Geometry guarantees (zero diagonal seams at any aspect ratio or rotation):
 * - Layer 1 draws `baseBitmap` into a **square** of side `baseSide = viewportDiagonal * 1.48f`,
 *   centered at the viewport center with bounded drift `<= 0.10f * viewportDiagonal` and minimum
 *   scale `>= 0.96f`. Because the inscribed circle radius (`0.96 * 0.74 * D = 0.71 * D`) always
 *   exceeds the furthest corner distance (`0.50 * D + 0.10 * D = 0.60 * D`), no rectangular edge
 *   of Layer 1 can ever enter the visible screen.
 * - Layers 2 & 3 draw `cloudBitmap` (whose alpha tapers smoothly via cosine falloff to `0.0` well
 *   before its square perimeter). Soft circular cloud swells drift freely without any straight
 *   boundaries anywhere in 2D space.
 */
@Composable
private fun MovingBlurredArtworkCanvas(
    outgoingTexture: PreparedAmbientTexture?,
    activeTexture: PreparedAmbientTexture?,
    phaseState: State<Float>,
    crossfadeProvider: () -> Float
) {
    Canvas(modifier = Modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        if (w <= 1f || h <= 1f) return@Canvas

        val p = phaseState.value
        val cf = crossfadeProvider()
        val cx = w * 0.5f
        val cy = h * 0.5f
        val diag = hypot(w, h)

        fun drawSeamlessField(texture: PreparedAmbientTexture, masterAlpha: Float) {
            if (masterAlpha <= 0.004f) return

            // Layer 1: Full-bleed continuous square base field (mathematically guaranteed no edges)
            val baseSide = (diag * 1.48f).roundToInt().coerceAtLeast(2)
            val baseHalf = baseSide / 2
            val baseDstOffset = IntOffset(-baseHalf, -baseHalf)
            val baseDstSize = IntSize(baseSide, baseSide)
            val baseTx = diag * 0.085f * cos(p * 0.43f)
            val baseTy = diag * 0.075f * sin(p * 0.37f)
            val baseScaleX = 1.04f + 0.06f * sin(p * 0.67f)
            val baseScaleY = 1.04f + 0.06f * cos(p * 0.53f)
            val baseRot = 18f * sin(p * 0.29f)

            withTransform({
                translate(left = cx + baseTx, top = cy + baseTy)
                rotate(degrees = baseRot, pivot = Offset.Zero)
                scale(scaleX = baseScaleX, scaleY = baseScaleY, pivot = Offset.Zero)
            }) {
                drawImage(
                    image = texture.baseBitmap,
                    dstOffset = baseDstOffset,
                    dstSize = baseDstSize,
                    alpha = masterAlpha,
                    filterQuality = FilterQuality.Medium
                )
            }

            // Layer 2: Soft radially feathered counter-drifting luminous cloud (~118° offset)
            val cloud2Side = (diag * 1.24f).roundToInt().coerceAtLeast(2)
            val cloud2Half = cloud2Side / 2
            val cloud2Offset = IntOffset(-cloud2Half, -cloud2Half)
            val cloud2Size = IntSize(cloud2Side, cloud2Side)
            val cloud2Tx = -w * 0.24f * sin(p * 0.51f + 1.1f)
            val cloud2Ty = h * 0.18f * cos(p * 0.41f + 2.0f)
            val cloud2ScaleX = -(1.02f + 0.10f * cos(p * 0.59f + 1.3f))
            val cloud2ScaleY = 1.02f + 0.10f * sin(p * 0.47f + 0.7f)
            val cloud2Rot = 118f + 24f * cos(p * 0.31f)
            val cloud2Alpha = (masterAlpha * (0.56f + 0.10f * sin(p * 0.73f))).coerceIn(0f, 1f)

            withTransform({
                translate(left = cx + cloud2Tx, top = cy + cloud2Ty)
                rotate(degrees = cloud2Rot, pivot = Offset.Zero)
                scale(scaleX = cloud2ScaleX, scaleY = cloud2ScaleY, pivot = Offset.Zero)
            }) {
                drawImage(
                    image = texture.cloudBitmap,
                    dstOffset = cloud2Offset,
                    dstSize = cloud2Size,
                    alpha = cloud2Alpha,
                    filterQuality = FilterQuality.Medium
                )
            }

            // Layer 3: Soft radially feathered deep asymmetric swell (~235° offset)
            val cloud3Side = (diag * 1.18f).roundToInt().coerceAtLeast(2)
            val cloud3Half = cloud3Side / 2
            val cloud3Offset = IntOffset(-cloud3Half, -cloud3Half)
            val cloud3Size = IntSize(cloud3Side, cloud3Side)
            val cloud3Tx = w * 0.22f * sin(p * 0.33f + 3.1f)
            val cloud3Ty = -h * 0.20f * cos(p * 0.49f + 1.4f)
            val cloud3ScaleX = 1.04f + 0.12f * sin(p * 0.41f + 2.4f)
            val cloud3ScaleY = -(1.02f + 0.10f * cos(p * 0.61f + 0.4f))
            val cloud3Rot = 235f - 22f * sin(p * 0.23f)
            val cloud3Alpha = (masterAlpha * (0.42f + 0.08f * cos(p * 0.63f + 1.7f))).coerceIn(0f, 1f)

            withTransform({
                translate(left = cx + cloud3Tx, top = cy + cloud3Ty)
                rotate(degrees = cloud3Rot, pivot = Offset.Zero)
                scale(scaleX = cloud3ScaleX, scaleY = cloud3ScaleY, pivot = Offset.Zero)
            }) {
                drawImage(
                    image = texture.cloudBitmap,
                    dstOffset = cloud3Offset,
                    dstSize = cloud3Size,
                    alpha = cloud3Alpha,
                    filterQuality = FilterQuality.Medium
                )
            }
        }

        if (outgoingTexture != null && cf < 0.996f) {
            val outgoingAlpha = if (activeTexture != null) 1f else (1f - cf)
            drawSeamlessField(outgoingTexture, outgoingAlpha)
        }
        if (activeTexture != null) {
            drawSeamlessField(activeTexture, cf)
        }
    }
}

/**
 * Off-main-thread pipeline that produces a paired 96x96 opaque blurred base texture and a
 * radially cosine-feathered cloud texture from the album artwork.
 *
 * Also populates [ArtworkSwatchCache] from the same decoded bitmap so [rememberPlayerAmbientColors]
 * does not need a second Coil decode pass on track changes.
 */
private suspend fun buildPreparedAmbientTexture(
    context: Context,
    artworkUri: String
): PreparedAmbientTexture? = withContext(Dispatchers.Default) {
    runCatching {
        val request = ImageRequest.Builder(context)
            .data(artworkUri)
            .size(128, 128)
            .precision(Precision.INEXACT)
            .allowHardware(false)
            .build()
        val result = context.imageLoader.execute(request) as? SuccessResult ?: return@runCatching null
        val dim = 96
        val srcBitmap = result.drawable.toBitmap(width = dim, height = dim, config = Bitmap.Config.ARGB_8888)
        val pixels = IntArray(dim * dim)
        val scratch = IntArray(dim * dim)
        srcBitmap.getPixels(pixels, 0, dim, 0, 0, dim, dim)
        if (ArtworkSwatchCache.get(artworkUri) == null) {
            ArtworkSwatchCache.put(artworkUri, analyzePixelsSwatches(pixels, stride = 4))
        }
        srcBitmap.recycle()

        // Step 1: Analyze dominant chromatic hue and cool-blue presence across the artwork
        val hsv = FloatArray(3)
        val hueBuckets = FloatArray(12)
        val hueCos = FloatArray(12)
        val hueSin = FloatArray(12)
        var coolBlueWeight = 0f
        var totalChromaticWeight = 0f

        for (px in pixels) {
            val r = (px shr 16) and 0xFF
            val g = (px shr 8) and 0xFF
            val b = px and 0xFF
            AndroidColor.RGBToHSV(r, g, b, hsv)
            val h = hsv[0]
            val s = hsv[1]
            val v = hsv[2]
            if (s < 0.14f || v < 0.10f || v > 0.96f) continue
            val w = s * (0.45f + 0.55f * (1f - abs(v - 0.52f)))
            val bucket = ((h / 360f) * 12f).toInt().coerceIn(0, 11)
            hueBuckets[bucket] += w
            val rad = h * (PI / 180.0)
            hueCos[bucket] += (cos(rad) * w).toFloat()
            hueSin[bucket] += (sin(rad) * w).toFloat()
            totalChromaticWeight += w
            if (h in 185f..252f) {
                coolBlueWeight += w
            }
        }

        val bestBucket = (0 until 12).maxByOrNull { hueBuckets[it] } ?: -1
        val rawDominantHue = if (bestBucket >= 0 && hueBuckets[bestBucket] > 4f) {
            val angle = kotlin.math.atan2(
                hueSin[bestBucket].toDouble(),
                hueCos[bestBucket].toDouble()
            ) * (180.0 / PI)
            ((angle + 360.0) % 360.0).toFloat()
        } else {
            216f // Cool smoky steel-blue default for monochrome/achromatic covers
        }
        val coolBlueShare = if (totalChromaticWeight > 0.01f) coolBlueWeight / totalChromaticWeight else 0f
        val hasCoolAnchor = coolBlueShare >= 0.22f || totalChromaticWeight < 18f
        val refinedDominantHue = refineMoodHue(rawDominantHue, strongCoolBias = hasCoolAnchor)

        // Step 2: Atmospheric tone-mapping BEFORE spatial blur so light/dark clouds stay distinct
        var shadowR = 0L
        var shadowG = 0L
        var shadowB = 0L
        var shadowCount = 0L

        for (i in pixels.indices) {
            val px = pixels[i]
            val r = (px shr 16) and 0xFF
            val g = (px shr 8) and 0xFF
            val b = px and 0xFF
            AndroidColor.RGBToHSV(r, g, b, hsv)

            var h = hsv[0]
            var s = hsv[1]
            var v = hsv[2]

            when {
                // Bright white/paper regions: compress into luminous smoky slate tinted with dominant hue
                s < 0.22f && v > 0.56f -> {
                    val whiteFactor = ((v - 0.56f) / 0.44f).coerceIn(0f, 1f)
                    h = refinedDominantHue
                    s = lerpFloat(0.18f, 0.14f, whiteFactor)
                    v = lerpFloat(0.41f, 0.52f, whiteFactor)
                }

                // Deep dark shadows: preserve deep atmospheric graphite/navy depth
                v < 0.26f -> {
                    val darkFactor = (v / 0.26f).coerceIn(0f, 1f)
                    h = if (s < 0.16f) refinedDominantHue else refineMoodHue(h, strongCoolBias = hasCoolAnchor)
                    s = (s * 0.95f).coerceIn(0.22f, 0.46f)
                    v = lerpFloat(0.16f, 0.28f, darkFactor)
                }

                // Chromatic mid-tones & highlights: keep real artwork color variation rich & alive
                else -> {
                    h = refineMoodHue(h, strongCoolBias = hasCoolAnchor)
                    s = if (h in 260f..332f && hasCoolAnchor) {
                        (s * 0.55f).coerceIn(0.16f, 0.34f)
                    } else if (s < 0.16f) {
                        h = refinedDominantHue
                        0.18f
                    } else {
                        (s * 1.24f).coerceIn(0.20f, 0.64f)
                    }
                    // Smooth contrast-preserving S-curve capped for crisp white text legibility
                    v = when {
                        v < 0.45f -> lerpFloat(0.22f, 0.42f, (v - 0.26f) / 0.19f)
                        else -> lerpFloat(0.42f, 0.58f, ((v - 0.45f) / 0.55f).coerceIn(0f, 1f))
                    }
                }
            }

            hsv[0] = h
            hsv[1] = s
            hsv[2] = v
            var mapped = AndroidColor.HSVToColor(0xFF, hsv)

            // Perceptual luminance safety knee so white lyrics & controls always stay sharp
            val mr = (mapped shr 16) and 0xFF
            val mg = (mapped shr 8) and 0xFF
            val mb = mapped and 0xFF
            val luma = (0.2126f * mr + 0.7152f * mg + 0.0722f * mb) / 255f
            if (luma > 0.53f) {
                val scale = (0.53f / luma).coerceIn(0.70f, 1f)
                mapped = (0xFF shl 24) or
                    ((mr * scale).toInt().coerceIn(0, 255) shl 16) or
                    ((mg * scale).toInt().coerceIn(0, 255) shl 8) or
                    (mb * scale).toInt().coerceIn(0, 255)
            }

            pixels[i] = mapped
            if (v <= 0.34f) {
                shadowR += (mapped shr 16) and 0xFF
                shadowG += (mapped shr 8) and 0xFF
                shadowB += mapped and 0xFF
                shadowCount++
            }
        }

        // Step 3: Controlled 2-pass separable box blur on 96x96 (radius 8 -> smooth clouds, zero seams)
        repeat(2) {
            boxBlurHorizontal(pixels, scratch, dim, dim, radius = 8)
            boxBlurVertical(scratch, pixels, dim, dim, radius = 8)
        }

        val baseBitmap = Bitmap.createBitmap(dim, dim, Bitmap.Config.ARGB_8888)
        baseBitmap.setPixels(pixels, 0, dim, 0, 0, dim, dim)

        // Step 4: Build radially cosine-feathered cloud texture in scratch buffer (alpha == 0 at all edges)
        val innerR = 0.12f
        val outerR = 0.46f
        val invRange = 1f / (outerR - innerR)
        val invDim = 1f / dim.toFloat()
        for (y in 0 until dim) {
            val dy = (y + 0.5f) * invDim - 0.5f
            val rowOffset = y * dim
            for (x in 0 until dim) {
                val dx = (x + 0.5f) * invDim - 0.5f
                val dist = hypot(dx, dy)
                val alphaFactor = when {
                    dist <= innerR -> 1f
                    dist >= outerR -> 0f
                    else -> {
                        val t = (dist - innerR) * invRange
                        (0.5f * (1f + cos(t * PI).toFloat())).coerceIn(0f, 1f)
                    }
                }
                val a = (alphaFactor * 255f).roundToInt().coerceIn(0, 255)
                scratch[rowOffset + x] = (a shl 24) or (pixels[rowOffset + x] and 0x00FFFFFF)
            }
        }
        val cloudBitmap = Bitmap.createBitmap(dim, dim, Bitmap.Config.ARGB_8888)
        cloudBitmap.setPixels(scratch, 0, dim, 0, 0, dim, dim)

        val deepShadowColor = if (shadowCount > 0L) {
            val avgR = (shadowR / shadowCount).toInt().coerceIn(0, 255)
            val avgG = (shadowG / shadowCount).toInt().coerceIn(0, 255)
            val avgB = (shadowB / shadowCount).toInt().coerceIn(0, 255)
            lerp(Color(0xFF141C28), Color(avgR, avgG, avgB), 0.55f)
        } else {
            Color(0xFF1A2433)
        }

        PreparedAmbientTexture(
            uri = artworkUri,
            baseBitmap = baseBitmap.asImageBitmap(),
            cloudBitmap = cloudBitmap.asImageBitmap(),
            deepShadowColor = deepShadowColor
        )
    }.getOrNull()
}

private fun boxBlurHorizontal(src: IntArray, dst: IntArray, w: Int, h: Int, radius: Int) {
    val window = radius * 2 + 1
    for (y in 0 until h) {
        val rowOffset = y * w
        var rSum = 0
        var gSum = 0
        var bSum = 0
        for (k in -radius..radius) {
            val px = src[rowOffset + k.coerceIn(0, w - 1)]
            rSum += (px shr 16) and 0xFF
            gSum += (px shr 8) and 0xFF
            bSum += px and 0xFF
        }
        for (x in 0 until w) {
            dst[rowOffset + x] = (0xFF shl 24) or
                ((rSum / window) shl 16) or
                ((gSum / window) shl 8) or
                (bSum / window)
            val outPx = src[rowOffset + max(0, x - radius)]
            val inPx = src[rowOffset + min(w - 1, x + radius + 1)]
            rSum += ((inPx shr 16) and 0xFF) - ((outPx shr 16) and 0xFF)
            gSum += ((inPx shr 8) and 0xFF) - ((outPx shr 8) and 0xFF)
            bSum += (inPx and 0xFF) - (outPx and 0xFF)
        }
    }
}

private fun boxBlurVertical(src: IntArray, dst: IntArray, w: Int, h: Int, radius: Int) {
    val window = radius * 2 + 1
    for (x in 0 until w) {
        var rSum = 0
        var gSum = 0
        var bSum = 0
        for (k in -radius..radius) {
            val px = src[k.coerceIn(0, h - 1) * w + x]
            rSum += (px shr 16) and 0xFF
            gSum += (px shr 8) and 0xFF
            bSum += px and 0xFF
        }
        for (y in 0 until h) {
            dst[y * w + x] = (0xFF shl 24) or
                ((rSum / window) shl 16) or
                ((gSum / window) shl 8) or
                (bSum / window)
            val outPx = src[max(0, y - radius) * w + x]
            val inPx = src[min(h - 1, y + radius + 1) * w + x]
            rSum += ((inPx shr 16) and 0xFF) - ((outPx shr 16) and 0xFF)
            gSum += ((inPx shr 8) and 0xFF) - ((outPx shr 8) and 0xFF)
            bSum += (inPx and 0xFF) - (outPx and 0xFF)
        }
    }
}

private suspend fun extractArtworkSwatches(
    context: Context,
    artworkUri: String
): RawArtworkSwatches? = withContext(Dispatchers.Default) {
    runCatching {
        val request = ImageRequest.Builder(context)
            .data(artworkUri)
            .size(28, 28)
            .precision(Precision.INEXACT)
            .allowHardware(false)
            .build()
        val result = context.imageLoader.execute(request) as? SuccessResult ?: return@runCatching null
        val bitmap = result.drawable.toBitmap(width = 24, height = 24, config = Bitmap.Config.ARGB_8888)
        try {
            analyzeBitmapSwatches(bitmap)
        } finally {
            bitmap.recycle()
        }
    }.getOrNull()
}

private fun analyzeBitmapSwatches(bitmap: Bitmap): RawArtworkSwatches {
    val w = bitmap.width
    val h = bitmap.height
    val pixels = IntArray(w * h)
    bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
    return analyzePixelsSwatches(pixels, stride = 1)
}

private fun analyzePixelsSwatches(pixels: IntArray, stride: Int = 1): RawArtworkSwatches {
    val step = stride.coerceAtLeast(1)
    val bucketCount = 12
    val weightSum = FloatArray(bucketCount)
    val rSum = FloatArray(bucketCount)
    val gSum = FloatArray(bucketCount)
    val bSum = FloatArray(bucketCount)
    val hsv = FloatArray(3)

    var totalWeight = 0f
    var avgR = 0f
    var avgG = 0f
    var avgB = 0f

    var idx = 0
    while (idx < pixels.size) {
        val px = pixels[idx]
        idx += step
        val alpha = (px ushr 24) and 0xFF
        if (alpha < 180) continue
        val r = (px shr 16) and 0xFF
        val g = (px shr 8) and 0xFF
        val b = px and 0xFF
        AndroidColor.RGBToHSV(r, g, b, hsv)
        val sat = hsv[1]
        val value = hsv[2]

        avgR += r
        avgG += g
        avgB += b
        totalWeight += 1f

        if (sat < 0.14f || value < 0.12f || value > 0.96f) continue
        val bucket = ((hsv[0] / 360f) * bucketCount).toInt().coerceIn(0, bucketCount - 1)
        val chromaticWeight = sat * (0.5f + 0.5f * (1f - abs(value - 0.56f)))
        weightSum[bucket] += chromaticWeight
        rSum[bucket] += r * chromaticWeight
        gSum[bucket] += g * chromaticWeight
        bSum[bucket] += b * chromaticWeight
    }

    val bestBucket = (0 until bucketCount).maxByOrNull { weightSum[it] } ?: -1
    if (bestBucket < 0 || weightSum[bestBucket] < 2.2f) {
        val count = totalWeight.coerceAtLeast(1f)
        val neutral = AndroidColor.rgb(
            (avgR / count).toInt().coerceIn(0, 255),
            (avgG / count).toInt().coerceIn(0, 255),
            (avgB / count).toInt().coerceIn(0, 255)
        )
        return RawArtworkSwatches(
            primaryArgb = neutral,
            secondaryArgb = neutral,
            isNeutral = true
        )
    }

    val primaryArgb = bucketAverageArgb(rSum[bestBucket], gSum[bestBucket], bSum[bestBucket], weightSum[bestBucket])

    var secondBucket = -1
    var secondBestWeight = 0f
    for (i in 0 until bucketCount) {
        val dist = minOf(abs(i - bestBucket), bucketCount - abs(i - bestBucket))
        if (dist >= 2 && weightSum[i] > secondBestWeight) {
            secondBestWeight = weightSum[i]
            secondBucket = i
        }
    }

    val secondaryArgb = if (secondBucket >= 0 && secondBestWeight > 1.1f) {
        bucketAverageArgb(rSum[secondBucket], gSum[secondBucket], bSum[secondBucket], weightSum[secondBucket])
    } else {
        shiftHueSlightly(primaryArgb, deltaDegrees = -26f)
    }

    return RawArtworkSwatches(
        primaryArgb = primaryArgb,
        secondaryArgb = secondaryArgb,
        isNeutral = false
    )
}

private fun bucketAverageArgb(rSum: Float, gSum: Float, bSum: Float, weight: Float): Int {
    val safe = weight.coerceAtLeast(0.001f)
    return AndroidColor.rgb(
        (rSum / safe).toInt().coerceIn(0, 255),
        (gSum / safe).toInt().coerceIn(0, 255),
        (bSum / safe).toInt().coerceIn(0, 255)
    )
}

private fun shiftHueSlightly(argb: Int, deltaDegrees: Float): Int {
    val hsv = FloatArray(3)
    AndroidColor.colorToHSV(argb, hsv)
    hsv[0] = (hsv[0] + deltaDegrees + 360f) % 360f
    return AndroidColor.HSVToColor(hsv)
}

private fun refineMoodHue(hue: Float, strongCoolBias: Boolean): Float {
    return if (hue in 266f..334f) {
        val factor = if (strongCoolBias) 0.72f else 0.34f
        lerpFloat(hue, 218f, factor)
    } else {
        hue
    }
}

private fun lerpFloat(a: Float, b: Float, t: Float): Float = a + (b - a) * t

private fun harmonizeForImmersivePlayer(
    swatches: RawArtworkSwatches?
): PlayerAmbientColors {
    if (swatches == null || swatches.isNeutral) {
        val base = Color(0xFF1A2331)
        return PlayerAmbientColors(
            base = base,
            primaryGlow = Color(0x52455770),
            secondaryGlow = Color(0x42263447),
            accentTint = Color(0xFFDCE7F5),
            artworkShadow = Color(0x9E060A12),
            edgeScrim = base,
            surfaceGlassTint = Color(0x2829394D)
        )
    }

    val primaryHsv = FloatArray(3).also { AndroidColor.colorToHSV(swatches.primaryArgb, it) }
    val secondaryHsv = FloatArray(3).also { AndroidColor.colorToHSV(swatches.secondaryArgb, it) }
    val pHue = refineMoodHue(primaryHsv[0], strongCoolBias = true)
    val sHue = refineMoodHue(secondaryHsv[0], strongCoolBias = true)

    val coolObsidian = Color(0xFF141C28)
    val pColor = Color(
        AndroidColor.HSVToColor(
            floatArrayOf(
                pHue,
                primaryHsv[1].coerceIn(0.18f, 0.44f),
                primaryHsv[2].coerceIn(0.32f, 0.50f)
            )
        )
    )
    val sColor = Color(
        AndroidColor.HSVToColor(
            floatArrayOf(
                sHue,
                secondaryHsv[1].coerceIn(0.16f, 0.38f),
                secondaryHsv[2].coerceIn(0.22f, 0.40f)
            )
        )
    )
    val base = lerp(coolObsidian, pColor, 0.24f)
    val accent = Color(
        AndroidColor.HSVToColor(
            floatArrayOf(
                pHue,
                primaryHsv[1].coerceIn(0.12f, 0.28f),
                0.96f
            )
        )
    )
    return PlayerAmbientColors(
        base = base,
        primaryGlow = pColor.copy(alpha = 0.48f),
        secondaryGlow = sColor.copy(alpha = 0.40f),
        accentTint = accent,
        artworkShadow = lerp(Color.Black, pColor, 0.28f).copy(alpha = 0.68f),
        edgeScrim = base,
        surfaceGlassTint = pColor.copy(alpha = 0.24f)
    )
}
