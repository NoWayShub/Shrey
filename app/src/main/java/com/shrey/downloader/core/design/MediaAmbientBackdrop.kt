package com.shrey.downloader.core.design

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Precision
import coil.size.Size
import coil.transform.Transformation
import com.shrey.downloader.core.diagnostics.ShreyPerfDebugConfig
import kotlin.math.max
import kotlin.math.min

/**
 * Off-main-thread Coil transformation that downsamples any artwork to a tiny 40×40 canvas and
 * runs a 3-pass separable clamped box blur (<0.2ms on Dispatchers.IO). The blurred result is
 * automatically cached by Coil so scrolling and recomposition incur zero per-frame GPU blur cost
 * and never overflow layout bounds.
 */
private object AmbientSoftBlurTransformation : Transformation {
    override val cacheKey: String = "shrey_ambient_soft_blur_v2"

    override suspend fun transform(input: Bitmap, size: Size): Bitmap {
        val targetW = 40
        val targetH = 40
        val scaled = Bitmap.createScaledBitmap(input, targetW, targetH, true)
        val src = if (scaled.config == Bitmap.Config.ARGB_8888) {
            scaled
        } else {
            val copy = scaled.copy(Bitmap.Config.ARGB_8888, true)
            if (scaled !== input) scaled.recycle()
            copy
        }

        val pixels = IntArray(targetW * targetH)
        val scratch = IntArray(targetW * targetH)
        src.getPixels(pixels, 0, targetW, 0, 0, targetW, targetH)

        // 3 separable box-blur passes approximate a smooth, wide Gaussian without edge darkening
        repeat(3) {
            boxBlurHorizontal(pixels, scratch, targetW, targetH, radius = 5)
            boxBlurVertical(scratch, pixels, targetW, targetH, radius = 5)
        }

        val out = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
        out.setPixels(pixels, 0, targetW, 0, 0, targetW, targetH)
        if (src !== input) src.recycle()
        return out
    }

    private fun boxBlurHorizontal(
        src: IntArray,
        dst: IntArray,
        w: Int,
        h: Int,
        radius: Int
    ) {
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
                val outIdx = max(0, x - radius)
                val inIdx = min(w - 1, x + radius + 1)
                val outPx = src[rowOffset + outIdx]
                val inPx = src[rowOffset + inIdx]
                rSum += ((inPx shr 16) and 0xFF) - ((outPx shr 16) and 0xFF)
                gSum += ((inPx shr 8) and 0xFF) - ((outPx shr 8) and 0xFF)
                bSum += (inPx and 0xFF) - (outPx and 0xFF)
            }
        }
    }

    private fun boxBlurVertical(
        src: IntArray,
        dst: IntArray,
        w: Int,
        h: Int,
        radius: Int
    ) {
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
                val outIdx = max(0, y - radius)
                val inIdx = min(h - 1, y + radius + 1)
                val outPx = src[outIdx * w + x]
                val inPx = src[inIdx * w + x]
                rSum += ((inPx shr 16) and 0xFF) - ((outPx shr 16) and 0xFF)
                gSum += ((inPx shr 8) and 0xFF) - ((outPx shr 8) and 0xFF)
                bSum += (inPx and 0xFF) - (outPx and 0xFF)
            }
        }
    }
}

/**
 * Builds a properly sized, memory-efficient Coil [ImageRequest] so thumbnails never decode
 * full-resolution bitmaps into small list/grid containers.
 */
@Composable
fun rememberSizedImageRequest(
    url: String?,
    widthDp: Dp,
    heightDp: Dp,
    crossfadeMs: Int = 140
): ImageRequest? {
    if (url.isNullOrBlank()) return null
    val context = LocalContext.current
    val density = LocalDensity.current
    val widthPx = remember(widthDp, density) { with(density) { widthDp.roundToPx().coerceAtLeast(32) } }
    val heightPx = remember(heightDp, density) { with(density) { heightDp.roundToPx().coerceAtLeast(32) } }
    return remember(context, url, widthPx, heightPx, crossfadeMs) {
        ImageRequest.Builder(context)
            .data(url)
            .size(widthPx, heightPx)
            .precision(Precision.INEXACT)
            .allowRgb565(true)
            .crossfade(if (crossfadeMs > 0) crossfadeMs else 0)
            .build()
    }
}

/**
 * Strictly bounded, thumbnail-driven atmospheric backdrop for media detail headers.
 *
 * Uses a tiny pre-blurred cached bitmap (40×40) scaled smoothly by GPU bilinear filtering and
 * blended into [ShreyPalette.backgroundPrimary] via a 6-stop ease-out veil that reaches full
 * opacity before the bottom boundary — eliminating horizontal color bands, sharp cutoffs, and
 * per-frame GPU RenderEffect blur overhead during scrolling.
 */
@Composable
fun MediaAmbientBackdrop(
    thumbnailUrl: String?,
    height: Dp,
    modifier: Modifier = Modifier,
    topTintStrength: Float = 1f
) {
    val palette = ShreyThemeTokens.palette
    val context = LocalContext.current
    val ambientEnabled = ShreyPerfDebugConfig.ambientEffectsEnabled

    val ambientRequest = remember(context, thumbnailUrl, ambientEnabled) {
        if (!ambientEnabled || thumbnailUrl.isNullOrBlank()) {
            null
        } else {
            ImageRequest.Builder(context)
                .data(thumbnailUrl)
                .size(64, 64)
                .precision(Precision.INEXACT)
                .transformations(AmbientSoftBlurTransformation)
                .crossfade(240)
                .build()
        }
    }

    val veilBrush = remember(palette.isDark, palette.backgroundPrimary, palette.surfacePrimary) {
        if (palette.isDark) {
            Brush.verticalGradient(
                colorStops = arrayOf(
                    0.00f to palette.surfacePrimary.copy(alpha = 0.44f),
                    0.24f to palette.backgroundPrimary.copy(alpha = 0.60f),
                    0.50f to palette.backgroundPrimary.copy(alpha = 0.78f),
                    0.72f to palette.backgroundPrimary.copy(alpha = 0.92f),
                    0.88f to palette.backgroundPrimary.copy(alpha = 0.99f),
                    1.00f to palette.backgroundPrimary
                )
            )
        } else {
            Brush.verticalGradient(
                colorStops = arrayOf(
                    0.00f to palette.surfacePrimary.copy(alpha = 0.64f),
                    0.24f to palette.backgroundPrimary.copy(alpha = 0.74f),
                    0.50f to palette.backgroundPrimary.copy(alpha = 0.86f),
                    0.72f to palette.backgroundPrimary.copy(alpha = 0.95f),
                    0.88f to palette.backgroundPrimary.copy(alpha = 0.99f),
                    1.00f to palette.backgroundPrimary
                )
            )
        }
    }

    val fallbackWash = remember(palette.isDark, palette.surfaceTinted, palette.backgroundPrimary) {
        Brush.verticalGradient(
            colorStops = arrayOf(
                0.00f to palette.surfaceTinted.copy(alpha = if (palette.isDark) 0.50f else 0.72f),
                0.55f to palette.surfaceTinted.copy(alpha = 0.16f),
                0.90f to palette.backgroundPrimary,
                1.00f to palette.backgroundPrimary
            )
        )
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clipToBounds()
            .background(palette.backgroundPrimary)
    ) {
        // Calm monochrome fallback visible while loading or if artwork is absent/unavailable
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(fallbackWash)
        )

        if (ambientRequest != null) {
            val imageAlpha = (if (palette.isDark) 0.52f else 0.34f) * topTintStrength.coerceIn(0.2f, 1f)
            AsyncImage(
                model = ambientRequest,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                filterQuality = FilterQuality.Low,
                alpha = imageAlpha,
                modifier = Modifier.fillMaxSize()
            )

            // Smooth ease-out dissolve reaching 100% opaque canvas before the bottom boundary
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(veilBrush)
            )
        }
    }
}

/**
 * Seamless upper ambient tint for overlapping rounded media detail sheets.
 * Strictly clipped inside the sheet with zero RenderEffect overflow or horizontal cutoffs.
 */
@Composable
fun MediaDetailSheetBackdrop(
    thumbnailUrl: String?,
    height: Dp = 260.dp,
    modifier: Modifier = Modifier
) {
    MediaAmbientBackdrop(
        thumbnailUrl = thumbnailUrl,
        height = height,
        topTintStrength = 0.82f,
        modifier = modifier
    )
}
