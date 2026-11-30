package com.shrey.downloader.core.design

import android.provider.Settings
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.TweenSpec
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.shrey.downloader.domain.model.GlassEffectMode
import com.shrey.downloader.domain.model.ThemeMode

// ---- Bundled Typography Families ----

val ShreyDisplayFamily = FontFamily(
    Font(R.font.outfit, FontWeight.Normal),
    Font(R.font.outfit, FontWeight.Medium),
    Font(R.font.outfit, FontWeight.SemiBold),
    Font(R.font.outfit, FontWeight.Bold)
)

val ShreySansFamily = FontFamily(
    Font(R.font.plus_jakarta_sans, FontWeight.Normal),
    Font(R.font.plus_jakarta_sans, FontWeight.Medium),
    Font(R.font.plus_jakarta_sans, FontWeight.SemiBold),
    Font(R.font.plus_jakarta_sans, FontWeight.Bold)
)

val ShreyMonoFamily = FontFamily(
    Font(R.font.jetbrains_mono, FontWeight.Normal),
    Font(R.font.jetbrains_mono, FontWeight.Medium)
)

// ---- Design Tokens ----

@Immutable
object ShreyRadii {
    val xs: Dp = 10.dp
    val sm: Dp = 14.dp
    val md: Dp = 18.dp
    val lg: Dp = 24.dp
    val xl: Dp = 30.dp
    val pill: Dp = 100.dp
}

@Immutable
object ShreySpacing {
    val xxs: Dp = 4.dp
    val xs: Dp = 8.dp
    val sm: Dp = 12.dp
    val md: Dp = 16.dp
    val lg: Dp = 20.dp
    val xl: Dp = 24.dp
    val xxl: Dp = 32.dp
}

@Immutable
object ShreyElevation {
    val none: Dp = 0.dp
    val subtle: Dp = 1.dp
    val card: Dp = 3.dp
    val raised: Dp = 8.dp
    val dock: Dp = 16.dp
}

@Immutable
object ShreyMotion {
    const val FastDurationMs = 150
    const val MediumDurationMs = 240
    const val SlowDurationMs = 340

    val pressSpring: SpringSpec<Float> = spring(
        dampingRatio = 0.72f,
        stiffness = Spring.StiffnessMedium
    )

    val dockSpring: SpringSpec<Float> = spring(
        dampingRatio = 0.92f,
        stiffness = 500f
    )

    val capsuleScaleSpring: SpringSpec<Float> = spring(
        dampingRatio = 0.85f,
        stiffness = 540f
    )

    val pageSpring: SpringSpec<Float> = spring(
        dampingRatio = 0.94f,
        stiffness = 460f
    )

    val progressSpring: SpringSpec<Float> = spring(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = Spring.StiffnessLow
    )

    fun <T> standardTween(durationMs: Int = MediumDurationMs): TweenSpec<T> = tween(
        durationMillis = durationMs,
        easing = FastOutSlowInEasing
    )
}

@Immutable
data class ShreyPalette(
    val isDark: Boolean,
    // Layered Canvas & Surfaces
    val backgroundPrimary: Color,
    val backgroundSecondary: Color,
    val surfacePrimary: Color,
    val surfaceElevated: Color,
    val surfaceTinted: Color,
    val surfaceRecessed: Color,
    // Subtle Atmospheric Light (static, zero blur cost)
    val ambientGlowTop: Color,
    val ambientGlowSecondary: Color,
    // Typography Ink Hierarchy
    val textPrimary: Color,
    val textSecondary: Color,
    val textTertiary: Color,
    // Signature Accent (Restrained Studio Cobalt)
    val accent: Color,
    val accentOnSolid: Color,
    val accentSoft: Color,
    val accentBorder: Color,
    // Primary Architectural CTA (Graphite in light, Porcelain in dark)
    val primaryAction: Color,
    val primaryActionContent: Color,
    // Navigation Dock & Sliding Capsule
    val dockSurface: Color,
    val dockBorder: Color,
    val dockCapsuleFill: Color,
    val dockCapsuleBorder: Color,
    val dockShadow: Color,
    // Borders, Hairlines & Shadows
    val outlineSubtle: Color,
    val divider: Color,
    val cardShadow: Color,
    // Progress & Status
    val progressTrack: Color,
    val progressFill: Color,
    val statusSuccess: Color,
    val statusSuccessSoft: Color,
    val statusWarning: Color,
    val statusWarningSoft: Color,
    val statusError: Color,
    val statusErrorSoft: Color
)

/**
 * Crisp monochrome editorial light palette — alabaster canvas, pure white surfaces, jet-black ink.
 */
val LightShreyPalette = ShreyPalette(
    isDark = false,
    backgroundPrimary = Color(0xFFF6F6F4),
    backgroundSecondary = Color(0xFFECECE8),
    surfacePrimary = Color(0xFFFFFFFF),
    surfaceElevated = Color(0xFFFFFFFF),
    surfaceTinted = Color(0xFFF0F0EC),
    surfaceRecessed = Color(0xFFE7E7E2),
    ambientGlowTop = Color(0x88FFFFFF),
    ambientGlowSecondary = Color(0x0A0E0F12),
    textPrimary = Color(0xFF0E0F12),
    textSecondary = Color(0xFF5A5D66),
    textTertiary = Color(0xFF8A8E98),
    accent = Color(0xFF0E0F12),
    accentOnSolid = Color(0xFFFFFFFF),
    accentSoft = Color(0x120E0F12),
    accentBorder = Color(0x280E0F12),
    primaryAction = Color(0xFF0E0F12),
    primaryActionContent = Color(0xFFFFFFFF),
    dockSurface = Color(0xFAFFFFFF),
    dockBorder = Color(0x140E0F12),
    dockCapsuleFill = Color(0x140E0F12),
    dockCapsuleBorder = Color(0x1F0E0F12),
    dockShadow = Color(0x220E0F12),
    outlineSubtle = Color(0x120E0F12),
    divider = Color(0x120E0F12),
    cardShadow = Color(0x140E0F12),
    progressTrack = Color(0xFFE5E5E0),
    progressFill = Color(0xFF0E0F12),
    statusSuccess = Color(0xFF17824F),
    statusSuccessSoft = Color(0x1717824F),
    statusWarning = Color(0xFFB57214),
    statusWarningSoft = Color(0x18B57214),
    statusError = Color(0xFFC7363E),
    statusErrorSoft = Color(0x14C7363E)
)

/**
 * Flagship monochrome obsidian-charcoal palette.
 * Pure black/graphite depth, layered charcoal surfaces, crisp white typography and pill CTAs.
 */
val DarkShreyPalette = ShreyPalette(
    isDark = true,
    backgroundPrimary = Color(0xFF0A0B0D),
    backgroundSecondary = Color(0xFF111317),
    surfacePrimary = Color(0xFF15171C),
    surfaceElevated = Color(0xFF1D2027),
    surfaceTinted = Color(0xFF1B1E24),
    surfaceRecessed = Color(0xFF101216),
    ambientGlowTop = Color(0x0DFFFFFF),
    ambientGlowSecondary = Color(0x06FFFFFF),
    textPrimary = Color(0xFFFAFAFB),
    textSecondary = Color(0xFFA0A4AE),
    textTertiary = Color(0xFF6B707B),
    accent = Color(0xFFFFFFFF),
    accentOnSolid = Color(0xFF0A0B0D),
    accentSoft = Color(0x17FFFFFF),
    accentBorder = Color(0x33FFFFFF),
    primaryAction = Color(0xFFFFFFFF),
    primaryActionContent = Color(0xFF0A0B0D),
    dockSurface = Color(0xF614161B),
    dockBorder = Color(0x18FFFFFF),
    dockCapsuleFill = Color(0x1FFFFFFF),
    dockCapsuleBorder = Color(0x2EFFFFFF),
    dockShadow = Color(0x99000000),
    outlineSubtle = Color(0x12FFFFFF),
    divider = Color(0x10FFFFFF),
    cardShadow = Color(0x66000000),
    progressTrack = Color(0xFF23262E),
    progressFill = Color(0xFFFFFFFF),
    statusSuccess = Color(0xFF56CF94),
    statusSuccessSoft = Color(0x1C56CF94),
    statusWarning = Color(0xFFE8B55E),
    statusWarningSoft = Color(0x1CE8B55E),
    statusError = Color(0xFFF07379),
    statusErrorSoft = Color(0x1CF07379)
)

val LocalShreyPalette = staticCompositionLocalOf { DarkShreyPalette }
val LocalGlassEffectMode = staticCompositionLocalOf { GlassEffectMode.FULL }
val LocalHapticsEnabled = staticCompositionLocalOf { true }
val LocalReducedMotion = staticCompositionLocalOf { false }

val ShreyShapes = Shapes(
    extraSmall = RoundedCornerShape(ShreyRadii.xs),
    small = RoundedCornerShape(ShreyRadii.sm),
    medium = RoundedCornerShape(ShreyRadii.md),
    large = RoundedCornerShape(ShreyRadii.lg),
    extraLarge = RoundedCornerShape(ShreyRadii.xl)
)

val ShreyTypography = Typography(
    displayMedium = TextStyle(
        fontFamily = ShreyDisplayFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 36.sp,
        lineHeight = 40.sp,
        letterSpacing = (-1.0).sp
    ),
    displaySmall = TextStyle(
        fontFamily = ShreyDisplayFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 30.sp,
        lineHeight = 35.sp,
        letterSpacing = (-0.7).sp
    ),
    headlineMedium = TextStyle(
        fontFamily = ShreyDisplayFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 26.sp,
        lineHeight = 31.sp,
        letterSpacing = (-0.5).sp
    ),
    headlineSmall = TextStyle(
        fontFamily = ShreyDisplayFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 25.sp,
        letterSpacing = (-0.3).sp
    ),
    titleLarge = TextStyle(
        fontFamily = ShreyDisplayFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 18.sp,
        lineHeight = 24.sp,
        letterSpacing = (-0.2).sp
    ),
    titleMedium = TextStyle(
        fontFamily = ShreySansFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.5.sp,
        lineHeight = 21.sp,
        letterSpacing = (-0.15).sp
    ),
    titleSmall = TextStyle(
        fontFamily = ShreySansFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 19.sp,
        letterSpacing = (-0.05).sp
    ),
    bodyLarge = TextStyle(
        fontFamily = ShreySansFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 22.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = ShreySansFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 13.5.sp,
        lineHeight = 19.5.sp
    ),
    bodySmall = TextStyle(
        fontFamily = ShreySansFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.5.sp
    ),
    labelLarge = TextStyle(
        fontFamily = ShreySansFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 18.sp,
        letterSpacing = 0.sp
    ),
    labelMedium = TextStyle(
        fontFamily = ShreySansFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.1.sp
    ),
    labelSmall = TextStyle(
        fontFamily = ShreyMonoFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.5.sp,
        letterSpacing = 0.15.sp
    )
)

@Composable
fun ShreyTheme(
    themeMode: ThemeMode = ThemeMode.DARK,
    glassEffectMode: GlassEffectMode = GlassEffectMode.FULL,
    hapticsEnabled: Boolean = true,
    content: @Composable () -> Unit
) {
    val isDark = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
    }

    val palette = if (isDark) DarkShreyPalette else LightShreyPalette
    val context = LocalContext.current
    val reducedMotion = remember(context) {
        runCatching {
            val scale = Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f
            )
            scale == 0f
        }.getOrDefault(false)
    }

    val m3Scheme = remember(isDark, palette) {
        if (isDark) {
            darkColorScheme(
                primary = palette.accent,
                onPrimary = palette.accentOnSolid,
                primaryContainer = palette.accentSoft,
                onPrimaryContainer = palette.textPrimary,
                secondary = palette.primaryAction,
                onSecondary = palette.primaryActionContent,
                background = palette.backgroundPrimary,
                onBackground = palette.textPrimary,
                surface = palette.surfacePrimary,
                onSurface = palette.textPrimary,
                surfaceVariant = palette.surfaceTinted,
                onSurfaceVariant = palette.textSecondary,
                surfaceContainerHigh = palette.surfaceElevated,
                outline = palette.outlineSubtle,
                outlineVariant = palette.divider,
                error = palette.statusError
            )
        } else {
            lightColorScheme(
                primary = palette.accent,
                onPrimary = palette.accentOnSolid,
                primaryContainer = palette.accentSoft,
                onPrimaryContainer = palette.textPrimary,
                secondary = palette.primaryAction,
                onSecondary = palette.primaryActionContent,
                background = palette.backgroundPrimary,
                onBackground = palette.textPrimary,
                surface = palette.surfacePrimary,
                onSurface = palette.textPrimary,
                surfaceVariant = palette.surfaceTinted,
                onSurfaceVariant = palette.textSecondary,
                surfaceContainerHigh = palette.surfaceElevated,
                outline = palette.outlineSubtle,
                outlineVariant = palette.divider,
                error = palette.statusError
            )
        }
    }

    CompositionLocalProvider(
        LocalShreyPalette provides palette,
        LocalGlassEffectMode provides glassEffectMode,
        LocalHapticsEnabled provides hapticsEnabled,
        LocalReducedMotion provides reducedMotion
    ) {
        MaterialTheme(
            colorScheme = m3Scheme,
            typography = ShreyTypography,
            shapes = ShreyShapes,
            content = content
        )
    }
}

object ShreyThemeTokens {
    val palette: ShreyPalette
        @Composable get() = LocalShreyPalette.current
}

class ShreyHaptics(
    private val feedback: HapticFeedback,
    private val enabled: Boolean
) {
    fun tap() {
        if (enabled) {
            feedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
    }

    fun confirm() {
        if (enabled) {
            feedback.performHapticFeedback(HapticFeedbackType.LongPress)
        }
    }
}

@Composable
fun rememberShreyHaptics(): ShreyHaptics {
    val feedback = LocalHapticFeedback.current
    val enabled = LocalHapticsEnabled.current
    return remember(feedback, enabled) { ShreyHaptics(feedback, enabled) }
}
