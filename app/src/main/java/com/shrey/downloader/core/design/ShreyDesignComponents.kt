package com.shrey.downloader.core.design

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

private val PillShape = RoundedCornerShape(ShreyRadii.pill)
private val DefaultCardShape = RoundedCornerShape(ShreyRadii.lg)

/**
 * Draws Shrey's monochrome porcelain / obsidian studio canvas with whisper-soft static top
 * illumination anchored strictly to viewport width so IME height changes never shift or alter
 * background brightness.
 */
fun Modifier.shreyStudioCanvas(palette: ShreyPalette): Modifier = this
    .background(palette.backgroundPrimary)
    .drawWithCache {
        val w = size.width
        val topCenter = Offset(w * 0.20f, w * 0.08f)
        val topRadius = (w * 0.95f).coerceAtLeast(1f)
        val topBrush = Brush.radialGradient(
            colors = listOf(palette.ambientGlowTop, Color.Transparent),
            center = topCenter,
            radius = topRadius
        )
        val secondaryCenter = Offset(w * 0.88f, w * 0.44f)
        val secondaryRadius = (w * 0.72f).coerceAtLeast(1f)
        val secondaryBrush = Brush.radialGradient(
            colors = listOf(palette.ambientGlowSecondary, Color.Transparent),
            center = secondaryCenter,
            radius = secondaryRadius
        )
        onDrawBehind {
            drawCircle(brush = topBrush, radius = topRadius, center = topCenter)
            drawCircle(brush = secondaryBrush, radius = secondaryRadius, center = secondaryCenter)
        }
    }

/**
 * Clean light-first porcelain / dark-graphite studio canvas with whisper-soft static top illumination.
 * Uses drawWithCache so radial gradient brushes are allocated only when canvas width or theme changes.
 */
@Composable
fun ShreyCanvasBackground(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val palette = ShreyThemeTokens.palette
    Box(
        modifier = modifier
            .fillMaxSize()
            .shreyStudioCanvas(palette)
    ) {
        content()
    }
}

enum class ShreyCardTone {
    Elevated,
    Tonal,
    AccentSubtle,
    SuccessSubtle,
    WarningSubtle,
    ErrorSubtle
}

/**
 * Primary dimensional surface container for Shrey.
 * Replaces heavy outlined dark panels with refined ceramic elevation and hairline borders.
 */
@Composable
fun ShreySurfaceCard(
    modifier: Modifier = Modifier,
    tone: ShreyCardTone = ShreyCardTone.Elevated,
    shape: Shape = DefaultCardShape,
    elevation: Dp = if (tone == ShreyCardTone.Elevated) ShreyElevation.card else ShreyElevation.none,
    borderColorOverride: Color? = null,
    contentPadding: PaddingValues = PaddingValues(ShreySpacing.lg),
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val palette = ShreyThemeTokens.palette
    val containerColor = when (tone) {
        ShreyCardTone.Elevated -> palette.surfacePrimary
        ShreyCardTone.Tonal -> palette.surfaceTinted
        ShreyCardTone.AccentSubtle -> palette.accentSoft
        ShreyCardTone.SuccessSubtle -> palette.statusSuccessSoft
        ShreyCardTone.WarningSubtle -> palette.statusWarningSoft
        ShreyCardTone.ErrorSubtle -> palette.statusErrorSoft
    }
    val borderColor = borderColorOverride ?: when (tone) {
        ShreyCardTone.Elevated -> palette.outlineSubtle
        ShreyCardTone.Tonal -> Color.Transparent
        ShreyCardTone.AccentSubtle -> palette.accentBorder
        ShreyCardTone.SuccessSubtle -> palette.statusSuccess.copy(alpha = 0.24f)
        ShreyCardTone.WarningSubtle -> palette.statusWarning.copy(alpha = 0.24f)
        ShreyCardTone.ErrorSubtle -> palette.statusError.copy(alpha = 0.24f)
    }

    // In dark mode, low card elevation shadows (<= ShreyElevation.card) over #0A0B0D are visually
    // imperceptible yet still trigger per-card HWUI shadow caster passes during LazyColumn scroll.
    val needsShadow = elevation > 0.dp && (!palette.isDark || elevation > ShreyElevation.card)
    val shadowModifier = if (needsShadow) {
        Modifier.shadow(
            elevation = elevation,
            shape = shape,
            ambientColor = palette.cardShadow,
            spotColor = palette.cardShadow
        )
    } else {
        Modifier
    }

    val borderStroke = if (borderColor != Color.Transparent) {
        BorderStroke(0.75.dp, borderColor)
    } else {
        null
    }

    if (onClick != null) {
        Surface(
            onClick = onClick,
            modifier = modifier
                .fillMaxWidth()
                .then(shadowModifier),
            shape = shape,
            color = containerColor,
            border = borderStroke
        ) {
            Column(
                modifier = Modifier.padding(contentPadding),
                content = content
            )
        }
    } else {
        Surface(
            modifier = modifier
                .fillMaxWidth()
                .then(shadowModifier),
            shape = shape,
            color = containerColor,
            border = borderStroke
        ) {
            Column(
                modifier = Modifier.padding(contentPadding),
                content = content
            )
        }
    }
}

/**
 * Flagship primary action button with tactile press physics, animated enabled/loading states,
 * and studio-grade typography.
 */
@Composable
fun ShreyActionButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false,
    useAccentFill: Boolean = false,
    leadingIcon: ImageVector? = null,
    height: Dp = 54.dp
) {
    val palette = ShreyThemeTokens.palette
    val haptics = rememberShreyHaptics()
    val reducedMotion = LocalReducedMotion.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()

    val scale by animateFloatAsState(
        targetValue = if (!reducedMotion && pressed && enabled && !loading) 0.975f else 1f,
        animationSpec = ShreyMotion.pressSpring,
        label = "action_btn_scale"
    )

    val activeBg = if (useAccentFill) palette.accent else palette.primaryAction
    val activeFg = if (useAccentFill) palette.accentOnSolid else palette.primaryActionContent

    val containerColor by animateColorAsState(
        targetValue = when {
            loading -> activeBg.copy(alpha = 0.88f)
            enabled -> activeBg
            else -> palette.surfaceRecessed
        },
        animationSpec = ShreyMotion.standardTween(ShreyMotion.FastDurationMs),
        label = "action_btn_bg"
    )
    val contentColor by animateColorAsState(
        targetValue = if (enabled || loading) activeFg else palette.textTertiary,
        animationSpec = ShreyMotion.standardTween(ShreyMotion.FastDurationMs),
        label = "action_btn_fg"
    )

    val shape = RoundedCornerShape(ShreyRadii.pill)
    val elev = if (enabled && !loading) ShreyElevation.card else 0.dp

    Box(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .then(
                if (elev > 0.dp) {
                    Modifier.shadow(
                        elevation = elev,
                        shape = shape,
                        ambientColor = palette.cardShadow,
                        spotColor = palette.cardShadow
                    )
                } else {
                    Modifier
                }
            )
            .defaultMinSize(minHeight = height)
            .clip(shape)
            .background(containerColor)
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(color = contentColor),
                enabled = enabled && !loading,
                role = Role.Button
            ) {
                haptics.confirm()
                onClick()
            }
            .padding(horizontal = 20.dp, vertical = 14.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            if (loading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.2.dp,
                    color = contentColor
                )
                Spacer(Modifier.width(10.dp))
            } else if (leadingIcon != null) {
                Icon(
                    imageVector = leadingIcon,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge,
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Refined tonal secondary button with gentle spring press and clean legibility.
 */
@Composable
fun ShreySecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    leadingIcon: ImageVector? = null,
    contentColor: Color = ShreyThemeTokens.palette.textPrimary,
    containerColor: Color = ShreyThemeTokens.palette.surfaceTinted,
    height: Dp = 44.dp,
    horizontalPadding: Dp = 14.dp,
    iconSpacing: Dp = 6.dp
) {
    val palette = ShreyThemeTokens.palette
    val haptics = rememberShreyHaptics()
    val reducedMotion = LocalReducedMotion.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (!reducedMotion && pressed && enabled) 0.975f else 1f,
        animationSpec = ShreyMotion.pressSpring,
        label = "secondary_btn_scale"
    )

    val shape = RoundedCornerShape(ShreyRadii.pill)
    Box(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .defaultMinSize(minHeight = height)
            .clip(shape)
            .background(containerColor)
            .border(0.6.dp, palette.outlineSubtle, shape)
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(color = contentColor),
                enabled = enabled,
                role = Role.Button
            ) {
                haptics.tap()
                onClick()
            }
            .padding(horizontal = if (text.isBlank()) 10.dp else horizontalPadding, vertical = 9.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            if (leadingIcon != null) {
                Icon(
                    imageVector = leadingIcon,
                    contentDescription = null,
                    tint = if (enabled) contentColor else palette.textTertiary,
                    modifier = Modifier.size(16.dp)
                )
                if (text.isNotEmpty()) {
                    Spacer(Modifier.width(iconSpacing))
                }
            }
            if (text.isNotEmpty()) {
                Text(
                    text = text,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (enabled) contentColor else palette.textTertiary,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/**
 * Tactile 48dp minimum touch target circular or rounded icon button.
 */
@Composable
fun ShreyIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    contentColor: Color = ShreyThemeTokens.palette.textPrimary,
    containerColor: Color = ShreyThemeTokens.palette.surfacePrimary,
    shape: Shape = CircleShape,
    size: Dp = 44.dp,
    elevated: Boolean = false
) {
    val palette = ShreyThemeTokens.palette
    val haptics = rememberShreyHaptics()
    val reducedMotion = LocalReducedMotion.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (!reducedMotion && pressed && enabled) 0.93f else 1f,
        animationSpec = ShreyMotion.pressSpring,
        label = "icon_btn_scale"
    )

    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .then(
                if (elevated) {
                    Modifier.shadow(
                        elevation = ShreyElevation.card,
                        shape = shape,
                        ambientColor = palette.cardShadow,
                        spotColor = palette.cardShadow
                    )
                } else {
                    Modifier
                }
            )
            .size(size)
            .clip(shape)
            .background(containerColor)
            .border(0.6.dp, palette.outlineSubtle, shape)
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(color = contentColor),
                enabled = enabled,
                role = Role.Button
            ) {
                haptics.tap()
                onClick()
            }
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (enabled) contentColor else palette.textTertiary,
            modifier = Modifier.size(19.dp)
        )
    }
}

/**
 * Translucent dark circular floating button designed for full-bleed hero artwork headers
 * (back arrow, share, overflow menu) with crisp legibility over bright or dark thumbnails.
 */
@Composable
fun ShreyFloatingHeroIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 42.dp
) {
    val haptics = rememberShreyHaptics()
    val reducedMotion = LocalReducedMotion.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (!reducedMotion && pressed) 0.92f else 1f,
        animationSpec = ShreyMotion.pressSpring,
        label = "hero_icon_btn_scale"
    )

    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .size(size)
            .clip(CircleShape)
            .background(Color(0x99121418))
            .border(0.75.dp, Color(0x33FFFFFF), CircleShape)
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(color = Color.White),
                role = Role.Button
            ) {
                haptics.tap()
                onClick()
            }
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = Color(0xFFFAFAFB),
            modifier = Modifier.size(20.dp)
        )
    }
}

/**
 * Editorial URL input component with animated accent focus ring, recognizable link icon,
 * integrated Paste pill when empty, and Clear button when populated.
 */
@Composable
fun ShreyUrlInput(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    onPasteClick: () -> Unit,
    onClearClick: () -> Unit,
    onSubmit: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    isError: Boolean = false
) {
    val palette = ShreyThemeTokens.palette
    val haptics = rememberShreyHaptics()
    var isFocused by remember { mutableStateOf(false) }

    val borderColor by animateColorAsState(
        targetValue = when {
            isError -> palette.statusError
            isFocused -> palette.accent
            else -> palette.outlineSubtle
        },
        animationSpec = ShreyMotion.standardTween(ShreyMotion.FastDurationMs),
        label = "url_border"
    )
    val borderWidth by animateDpAsState(
        targetValue = if (isFocused || isError) 1.5.dp else 0.75.dp,
        animationSpec = ShreyMotion.standardTween(ShreyMotion.FastDurationMs),
        label = "url_border_width"
    )
    val iconTint by animateColorAsState(
        targetValue = when {
            isError -> palette.statusError
            isFocused -> palette.accent
            else -> palette.textTertiary
        },
        animationSpec = ShreyMotion.standardTween(ShreyMotion.FastDurationMs),
        label = "url_icon_tint"
    )

    val shape = RoundedCornerShape(ShreyRadii.md)

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .shadow(
                elevation = if (isFocused) ShreyElevation.raised else ShreyElevation.subtle,
                shape = shape,
                ambientColor = palette.cardShadow,
                spotColor = palette.cardShadow
            ),
        shape = shape,
        color = palette.surfaceElevated,
        border = BorderStroke(borderWidth, borderColor)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Outlined.Link,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.width(12.dp))
            Box(
                modifier = Modifier
                    .weight(1f)
                    .padding(vertical = 12.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                if (value.isEmpty()) {
                    Text(
                        text = placeholder,
                        style = MaterialTheme.typography.bodyLarge,
                        color = palette.textTertiary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    enabled = enabled,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = palette.textPrimary),
                    cursorBrush = SolidColor(palette.accent),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Search
                    ),
                    keyboardActions = KeyboardActions(onSearch = { onSubmit() }),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("url_input_field")
                        .onFocusChanged { isFocused = it.isFocused }
                )
            }
            if (value.isNotEmpty()) {
                IconButton(
                    onClick = {
                        haptics.tap()
                        onClearClick()
                    },
                    enabled = enabled,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("clear_url_button")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = "Clear link",
                        tint = palette.textSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            } else {
                Row(
                    modifier = Modifier
                        .defaultMinSize(minHeight = 40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(palette.accentSoft)
                        .clickable(
                            enabled = enabled,
                            role = Role.Button
                        ) {
                            haptics.tap()
                            onPasteClick()
                        }
                        .semantics { contentDescription = "Paste link from clipboard" }
                        .testTag("paste_url_button")
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.ContentPaste,
                        contentDescription = null,
                        tint = palette.accent,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = "Paste",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = palette.accent,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

/**
 * Fluid sliding-capsule segmented control matching Shrey's navigation motion language.
 */
@Composable
fun <T> ShreySegmentedControl(
    items: List<T>,
    selectedItem: T,
    labelFor: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    testTagPrefix: String = "segment",
    itemHeight: Dp = 40.dp
) {
    val palette = ShreyThemeTokens.palette
    val haptics = rememberShreyHaptics()
    val reducedMotion = LocalReducedMotion.current
    val selectedIndex = items.indexOf(selectedItem).coerceAtLeast(0)

    val trackShape = remember { RoundedCornerShape(15.dp) }
    val capsuleShape = remember { RoundedCornerShape(12.dp) }
    val density = LocalDensity.current

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .clip(trackShape)
            .background(palette.surfaceRecessed)
            .padding(3.dp)
    ) {
        val count = items.size.coerceAtLeast(1)
        val slotWidth = maxWidth / count
        val slotWidthPx = with(density) { slotWidth.toPx() }
        val animatedIndex by animateFloatAsState(
            targetValue = selectedIndex.toFloat(),
            animationSpec = if (reducedMotion) tween(0) else ShreyMotion.dockSpring,
            label = "segment_capsule_index"
        )

        // Sliding elevated ceramic capsule (pure render-thread translation, zero per-frame relayout)
        Box(
            modifier = Modifier
                .width(slotWidth)
                .height(itemHeight)
                .graphicsLayer {
                    translationX = slotWidthPx * animatedIndex
                }
                .shadow(
                    elevation = 2.dp,
                    shape = capsuleShape,
                    ambientColor = palette.cardShadow,
                    spotColor = palette.cardShadow
                )
                .clip(capsuleShape)
                .background(palette.surfaceElevated)
                .border(0.5.dp, palette.outlineSubtle, capsuleShape)
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            items.forEach { item ->
                val isSelected = item == selectedItem
                val textColor by animateColorAsState(
                    targetValue = if (isSelected) palette.textPrimary else palette.textSecondary,
                    animationSpec = ShreyMotion.standardTween(ShreyMotion.FastDurationMs),
                    label = "segment_text"
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(itemHeight)
                        .clip(capsuleShape)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            role = Role.Tab,
                            onClick = {
                                if (!isSelected) {
                                    haptics.tap()
                                    onSelect(item)
                                }
                            }
                        )
                        .semantics { selected = isSelected }
                        .testTag("${testTagPrefix}_${labelFor(item).lowercase().replace(" ", "_")}")
                        .padding(horizontal = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = labelFor(item),
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium
                        ),
                        color = textColor,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/**
 * Clean selectable pill chip for quality, format, and subtitle controls.
 */
@Composable
fun ShreySelectableChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: ImageVector? = null,
    role: Role = Role.RadioButton,
    testTag: String? = null
) {
    val palette = ShreyThemeTokens.palette
    val haptics = rememberShreyHaptics()
    val reducedMotion = LocalReducedMotion.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (!reducedMotion && pressed) 0.96f else 1f,
        animationSpec = ShreyMotion.pressSpring,
        label = "chip_scale"
    )
    val bg by animateColorAsState(
        targetValue = if (selected) palette.accent else palette.surfaceTinted,
        animationSpec = ShreyMotion.standardTween(ShreyMotion.FastDurationMs),
        label = "chip_bg"
    )
    val fg by animateColorAsState(
        targetValue = if (selected) palette.accentOnSolid else palette.textSecondary,
        animationSpec = ShreyMotion.standardTween(ShreyMotion.FastDurationMs),
        label = "chip_fg"
    )
    val border = if (selected) Color.Transparent else palette.outlineSubtle
    val shape = RoundedCornerShape(ShreyRadii.pill)

    Box(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .defaultMinSize(minHeight = 38.dp)
            .clip(shape)
            .background(bg)
            .border(0.6.dp, border, shape)
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(color = fg),
                role = role
            ) {
                haptics.tap()
                onClick()
            }
            .semantics { this.selected = selected }
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier)
            .padding(horizontal = 13.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            if (leadingIcon != null) {
                Icon(
                    imageVector = leadingIcon,
                    contentDescription = null,
                    tint = fg,
                    modifier = Modifier.size(14.dp)
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                ),
                color = fg,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

/**
 * Smooth, lightweight animated progress indicator with genuine indeterminate sweep
 * (automatically simplified when reduced motion is enabled).
 */
@Composable
fun ShreyProgressBar(
    progressFraction: Float,
    modifier: Modifier = Modifier,
    indeterminate: Boolean = false,
    fillColor: Color = ShreyThemeTokens.palette.progressFill,
    height: Dp = 6.dp
) {
    val palette = ShreyThemeTokens.palette
    val reducedMotion = LocalReducedMotion.current
    val animatedFraction by animateFloatAsState(
        targetValue = progressFraction.coerceIn(0f, 1f),
        animationSpec = if (reducedMotion) tween(0) else ShreyMotion.progressSpring,
        label = "shrey_progress"
    )

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(CircleShape)
            .background(palette.progressTrack)
    ) {
        if (indeterminate && !reducedMotion) {
            val density = LocalDensity.current
            val infiniteTransition = rememberInfiniteTransition(label = "indeterminate_progress")
            val sweep by infiniteTransition.animateFloat(
                initialValue = -0.42f,
                targetValue = 1.0f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 1350, easing = LinearEasing),
                    repeatMode = RepeatMode.Restart
                ),
                label = "indeterminate_sweep"
            )
            val maxWidthPx = with(density) { maxWidth.toPx() }
            val barWidth = maxWidth * 0.42f
            val sweepBrush = remember(fillColor) {
                Brush.horizontalGradient(
                    colors = listOf(
                        Color.Transparent,
                        fillColor.copy(alpha = 0.72f),
                        fillColor,
                        fillColor.copy(alpha = 0.72f),
                        Color.Transparent
                    )
                )
            }
            Box(
                modifier = Modifier
                    .width(barWidth)
                    .fillMaxHeight()
                    .graphicsLayer {
                        translationX = maxWidthPx * sweep
                    }
                    .clip(CircleShape)
                    .background(sweepBrush)
            )
        } else if (indeterminate) {
            // Reduced-motion indeterminate state: soft centered gradient bar rather than a left-anchored fill
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.horizontalGradient(
                            colors = listOf(
                                Color.Transparent,
                                fillColor.copy(alpha = 0.42f),
                                fillColor.copy(alpha = 0.58f),
                                fillColor.copy(alpha = 0.42f),
                                Color.Transparent
                            )
                        )
                    )
            )
        } else if (animatedFraction > 0.005f) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(animatedFraction.coerceIn(0.015f, 1f))
                    .fillMaxHeight()
                    .clip(CircleShape)
                    .background(fillColor)
            )
        }
    }
}

/**
 * Compact semantic status badge pill.
 */
@Composable
fun ShreyStatusPill(
    text: String,
    textColor: Color,
    backgroundColor: Color,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(ShreyRadii.pill))
            .background(backgroundColor)
            .padding(horizontal = 10.dp, vertical = 4.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            color = textColor,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Editorial section header label.
 */
@Composable
fun ShreySectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    trailingAction: (@Composable () -> Unit)? = null
) {
    val palette = ShreyThemeTokens.palette
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = palette.textSecondary
        )
        trailingAction?.invoke()
    }
}

/**
 * Refined, compact editorial empty state. Never occupies half the screen with heavy dark boxes.
 */
@Composable
fun ShreyEmptyState(
    icon: ImageVector,
    title: String,
    body: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    actionIcon: ImageVector? = null,
    onAction: (() -> Unit)? = null
) {
    val palette = ShreyThemeTokens.palette
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(58.dp)
                .clip(CircleShape)
                .background(palette.surfaceElevated)
                .border(0.75.dp, palette.outlineSubtle, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = palette.textPrimary,
                modifier = Modifier.size(24.dp)
            )
        }
        Spacer(Modifier.height(16.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = palette.textPrimary,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = body,
            style = MaterialTheme.typography.bodyMedium,
            color = palette.textSecondary,
            textAlign = TextAlign.Center
        )
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(20.dp))
            ShreyActionButton(
                text = actionLabel,
                leadingIcon = actionIcon,
                onClick = onAction,
                height = 46.dp
            )
        }
    }
}

/**
 * Human-friendly error banner — never exposes internal engine version numbers or developer jargon.
 */
@Composable
fun ShreyErrorCard(
    title: String,
    message: String,
    actionHint: String,
    onRetry: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val palette = ShreyThemeTokens.palette
    ShreySurfaceCard(
        modifier = modifier,
        tone = ShreyCardTone.ErrorSubtle,
        shape = RoundedCornerShape(ShreyRadii.lg),
        contentPadding = PaddingValues(18.dp)
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(palette.statusError.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Outlined.ErrorOutline,
                    contentDescription = null,
                    tint = palette.statusError,
                    modifier = Modifier.size(18.dp)
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = palette.textPrimary
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.textSecondary
                )
                if (actionHint.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = actionHint,
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textTertiary
                    )
                }
            }
        }

        if (onRetry != null) {
            Spacer(Modifier.height(14.dp))
            ShreySecondaryButton(
                text = "Try Again",
                onClick = onRetry,
                containerColor = palette.surfacePrimary,
                contentColor = palette.textPrimary,
                height = 44.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("error_retry_button")
            )
        }
    }
}

/**
 * Clean grouped settings row with leading icon badge, title, subtitle, and chevron.
 */
@Composable
fun ShreySettingsRow(
    title: String,
    subtitle: String? = null,
    icon: ImageVector? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null
) {
    val palette = ShreyThemeTokens.palette
    val haptics = rememberShreyHaptics()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 56.dp)
            .clickable(role = Role.Button) {
                haptics.tap()
                onClick()
            }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(palette.surfaceTinted),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = palette.textPrimary,
                    modifier = Modifier.size(18.dp)
                )
            }
            Spacer(Modifier.width(13.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = palette.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        if (trailing != null) {
            trailing()
        } else {
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                contentDescription = null,
                tint = palette.textTertiary,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

/**
 * Clean consumer toggle row inside a settings card.
 */
@Composable
fun ShreySettingsToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true
) {
    val palette = ShreyThemeTokens.palette
    val haptics = rememberShreyHaptics()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 58.dp)
            .clickable(enabled = enabled, role = Role.Switch) {
                haptics.tap()
                onCheckedChange(!checked)
            }
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        if (icon != null) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(palette.surfaceTinted),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (enabled) palette.textPrimary else palette.textTertiary,
                    modifier = Modifier.size(18.dp)
                )
            }
            Spacer(Modifier.width(13.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = if (enabled) palette.textPrimary else palette.textSecondary
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = palette.textTertiary
            )
        }
        Spacer(Modifier.width(12.dp))
        Switch(
            checked = checked,
            enabled = enabled,
            onCheckedChange = { next ->
                haptics.tap()
                onCheckedChange(next)
            },
            modifier = Modifier.testTag(testTag),
            colors = SwitchDefaults.colors(
                checkedThumbColor = palette.accentOnSolid,
                checkedTrackColor = palette.accent,
                uncheckedThumbColor = palette.surfaceElevated,
                uncheckedTrackColor = palette.surfaceRecessed,
                uncheckedBorderColor = palette.outlineSubtle
            )
        )
    }
}

/**
 * Animated expandable container helper with smooth vertical reveal.
 */
@Composable
fun ShreyExpandableContent(
    visible: Boolean,
    content: @Composable () -> Unit
) {
    val reducedMotion = LocalReducedMotion.current
    AnimatedVisibility(
        visible = visible,
        enter = if (reducedMotion) {
            androidx.compose.animation.EnterTransition.None
        } else {
            fadeIn(ShreyMotion.standardTween(ShreyMotion.FastDurationMs)) +
                expandVertically(ShreyMotion.standardTween(ShreyMotion.MediumDurationMs))
        },
        exit = if (reducedMotion) {
            androidx.compose.animation.ExitTransition.None
        } else {
            fadeOut(ShreyMotion.standardTween(ShreyMotion.FastDurationMs)) +
                shrinkVertically(ShreyMotion.standardTween(ShreyMotion.MediumDurationMs))
        }
    ) {
        content()
    }
}
