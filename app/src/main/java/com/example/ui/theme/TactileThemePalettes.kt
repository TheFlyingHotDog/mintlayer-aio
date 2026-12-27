package com.example.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.data.model.AppVisualTheme

enum class TactileFinishMode {
    GLOSSY_ENAMEL,
    LIQUID_GLASS,
    JEWEL_PRISM,
    CHROME_MIRROR,
    CHROMOSTEREOPSIS
}

data class VisualThemeTactileSpec(
    val finishMode: TactileFinishMode,
    val shadowElevation: Dp,
    val ledgeHeightDp: Dp,
    val topRimAlpha: Float,
    val bottomBevelAlpha: Float,
    val innerSheenAlpha: Float,
    val glassRefractionAlpha: Float,
    val prismBounceAlpha: Float
)

internal val SystemAdaptiveDarkPalette = VisualThemePalette(
    background = Color(0xFF0C111C),
    surface = Color(0xFF151E30),
    surfaceElevated = Color(0xFF1E2B44),
    surfaceHighlight = Color(0xFF283959),
    surfaceRecessed = Color(0xFF070A12),
    borderSubtle = Color(0xFF3C527D),
    primaryAccent = Color(0xFF7DD3FC),
    primarySubdued = Color(0xFF163554),
    onPrimaryAccent = Color(0xFF041B2E),
    positiveGreen = Color(0xFF4ADE80),
    positiveSubdued = Color(0xFF0E3420),
    onPositiveGreen = Color(0xFF052112),
    negativeRed = Color(0xFFF87171),
    negativeSubdued = Color(0xFF3E1618),
    warningGold = Color(0xFFFBBF24),
    warningSubdued = Color(0xFF3D2E08),
    onWarningGold = Color(0xFF241A00),
    purpleAccent = Color(0xFFC4B5FD),
    textPrimary = Color(0xFFF8FAFC),
    textSecondary = Color(0xFFCBD5E1),
    textMuted = Color(0xFF94A3B8),
    chartGridLine = Color(0xFF212E47)
)

internal val SystemAdaptiveLightPalette = VisualThemePalette(
    background = Color(0xFFEDF3FC),
    surface = Color(0xFFFFFFFF),
    surfaceElevated = Color(0xFFE7EFFB),
    surfaceHighlight = Color(0xFFD8E5F8),
    surfaceRecessed = Color(0xFFDFE9F7),
    borderSubtle = Color(0xFFBCCCE6),
    primaryAccent = Color(0xFF1B5EF3),
    primarySubdued = Color(0xFFDCE7FF),
    onPrimaryAccent = Color(0xFFFFFFFF),
    positiveGreen = Color(0xFF0A7346),
    positiveSubdued = Color(0xFFD1FAE5),
    onPositiveGreen = Color(0xFFFFFFFF),
    negativeRed = Color(0xFFD92D20),
    negativeSubdued = Color(0xFFFEE4E2),
    warningGold = Color(0xFFB45309),
    warningSubdued = Color(0xFFFEF3C7),
    onWarningGold = Color(0xFFFFFFFF),
    purpleAccent = Color(0xFF6D28D9),
    textPrimary = Color(0xFF0F172A),
    textSecondary = Color(0xFF334155),
    textMuted = Color(0xFF475569),
    chartGridLine = Color(0xFFE1EAF5)
)

fun buildDynamicVisualPaletteFromM3(
    scheme: ColorScheme,
    isLight: Boolean
): VisualThemePalette {
    return if (isLight) {
        VisualThemePalette(
            background = scheme.background,
            surface = scheme.surface,
            surfaceElevated = scheme.surfaceContainerHigh,
            surfaceHighlight = scheme.surfaceContainerHighest,
            surfaceRecessed = scheme.surfaceContainerLow,
            borderSubtle = scheme.outlineVariant,
            primaryAccent = scheme.primary,
            primarySubdued = scheme.primaryContainer,
            onPrimaryAccent = scheme.onPrimary,
            positiveGreen = Color(0xFF0A7346),
            positiveSubdued = Color(0xFFD1FAE5),
            onPositiveGreen = Color(0xFFFFFFFF),
            negativeRed = Color(0xFFD92D20),
            negativeSubdued = Color(0xFFFEE4E2),
            warningGold = Color(0xFFB45309),
            warningSubdued = Color(0xFFFEF3C7),
            onWarningGold = Color(0xFFFFFFFF),
            purpleAccent = scheme.tertiary,
            textPrimary = scheme.onSurface,
            textSecondary = scheme.onSurfaceVariant,
            textMuted = scheme.outline,
            chartGridLine = scheme.surfaceContainerHighest
        )
    } else {
        VisualThemePalette(
            background = scheme.background,
            surface = scheme.surfaceContainer,
            surfaceElevated = scheme.surfaceContainerHigh,
            surfaceHighlight = scheme.surfaceContainerHighest,
            surfaceRecessed = scheme.surfaceContainerLowest,
            borderSubtle = scheme.outlineVariant,
            primaryAccent = scheme.primary,
            primarySubdued = scheme.primaryContainer,
            onPrimaryAccent = scheme.onPrimary,
            positiveGreen = Color(0xFF4ADE80),
            positiveSubdued = Color(0xFF0E3420),
            onPositiveGreen = Color(0xFF052112),
            negativeRed = Color(0xFFF87171),
            negativeSubdued = Color(0xFF3E1618),
            warningGold = Color(0xFFFBBF24),
            warningSubdued = Color(0xFF3D2E08),
            onWarningGold = Color(0xFF241A00),
            purpleAccent = scheme.tertiary,
            textPrimary = scheme.onSurface,
            textSecondary = scheme.onSurfaceVariant,
            textMuted = scheme.outline,
            chartGridLine = scheme.surfaceContainerHigh
        )
    }
}

// ==================== CURATED GLOSSY ENAMEL 3D PALETTES (1 LIGHT + 1 DARK) ====================

internal val MintMilkEnamelPalette = VisualThemePalette(
    background = Color(0xFFE4F3ED),
    surface = Color(0xFFFAFFFC),
    surfaceElevated = Color(0xFFECF8F3),
    surfaceHighlight = Color(0xFFD6EFE5),
    surfaceRecessed = Color(0xFFCEE8DD),
    borderSubtle = Color(0xFFA7D4C2),
    primaryAccent = Color(0xFF047857),
    primarySubdued = Color(0xFFD1FAE5),
    onPrimaryAccent = Color(0xFFFFFFFF),
    positiveGreen = Color(0xFF0F766E),
    positiveSubdued = Color(0xFFCCFBF1),
    onPositiveGreen = Color(0xFFFFFFFF),
    negativeRed = Color(0xFFB91C1C),
    negativeSubdued = Color(0xFFFEE2E2),
    warningGold = Color(0xFFB45309),
    warningSubdued = Color(0xFFFEF3C7),
    onWarningGold = Color(0xFFFFFFFF),
    purpleAccent = Color(0xFF0369A1),
    textPrimary = Color(0xFF062419),
    textSecondary = Color(0xFF1E4637),
    textMuted = Color(0xFF356351),
    chartGridLine = Color(0xFFD4EBE2)
)

internal val CobaltLacquerDomePalette = VisualThemePalette(
    background = Color(0xFF050B1C),
    surface = Color(0xFF0D1B3B),
    surfaceElevated = Color(0xFF162B59),
    surfaceHighlight = Color(0xFF203E7A),
    surfaceRecessed = Color(0xFF030816),
    borderSubtle = Color(0xFF355EB0),
    primaryAccent = Color(0xFF60A5FA),
    primarySubdued = Color(0xFF12305E),
    onPrimaryAccent = Color(0xFF04152E),
    positiveGreen = Color(0xFF34D399),
    positiveSubdued = Color(0xFF0B3629),
    onPositiveGreen = Color(0xFF032117),
    negativeRed = Color(0xFFFB7185),
    negativeSubdued = Color(0xFF401422),
    warningGold = Color(0xFFFBBF24),
    warningSubdued = Color(0xFF3D2E08),
    onWarningGold = Color(0xFF241A00),
    purpleAccent = Color(0xFF38BDF8),
    textPrimary = Color(0xFFF8FAFC),
    textSecondary = Color(0xFFDBEAFE),
    textMuted = Color(0xFF93C5FD),
    chartGridLine = Color(0xFF193163)
)

// ==================== CURATED JEWEL PRISM 3D PALETTE ====================

internal val AmethystGeodeGlossPalette = VisualThemePalette(
    background = Color(0xFF0E051C),
    surface = Color(0xFF1B0B36),
    surfaceElevated = Color(0xFF291352),
    surfaceHighlight = Color(0xFF391C6E),
    surfaceRecessed = Color(0xFF07020F),
    borderSubtle = Color(0xFF6234B5),
    primaryAccent = Color(0xFFE879F9),
    primarySubdued = Color(0xFF3D144A),
    onPrimaryAccent = Color(0xFF24052E),
    positiveGreen = Color(0xFF2DD4BF),
    positiveSubdued = Color(0xFF0A3833),
    onPositiveGreen = Color(0xFF02211D),
    negativeRed = Color(0xFFFB7185),
    negativeSubdued = Color(0xFF401422),
    warningGold = Color(0xFFFCD34D),
    warningSubdued = Color(0xFF3D300B),
    onWarningGold = Color(0xFF241B00),
    purpleAccent = Color(0xFF22D3EE),
    textPrimary = Color(0xFFFAF5FF),
    textSecondary = Color(0xFFE9D5FF),
    textMuted = Color(0xFFC4B5FD),
    chartGridLine = Color(0xFF2F1759)
)

fun AppVisualTheme.tactileSpec(): VisualThemeTactileSpec = when (this) {
    // 1. System Dynamic 3D Glass
    AppVisualTheme.SYSTEM_AUTO -> VisualThemeTactileSpec(
        finishMode = TactileFinishMode.LIQUID_GLASS,
        shadowElevation = 9.dp,
        ledgeHeightDp = 3.5.dp,
        topRimAlpha = 0.72f,
        bottomBevelAlpha = 0.58f,
        innerSheenAlpha = 0.17f,
        glassRefractionAlpha = 0.16f,
        prismBounceAlpha = 0.30f
    )

    // 2–3. OLED 3D Chrome & Mirror Glass
    AppVisualTheme.OLED_MINT_CHROME,
    AppVisualTheme.OLED_LIQUID_GOLD -> VisualThemeTactileSpec(
        finishMode = TactileFinishMode.CHROME_MIRROR,
        shadowElevation = 8.dp,
        ledgeHeightDp = 3.8.dp,
        topRimAlpha = 0.84f,
        bottomBevelAlpha = 0.76f,
        innerSheenAlpha = 0.15f,
        glassRefractionAlpha = 0.12f,
        prismBounceAlpha = 0.42f
    )

    // 4–5. Liquid Glass 3D (Dark & Light)
    AppVisualTheme.AURORA_BOREALIS_PANE -> VisualThemeTactileSpec(
        finishMode = TactileFinishMode.LIQUID_GLASS,
        shadowElevation = 12.dp,
        ledgeHeightDp = 3.9.dp,
        topRimAlpha = 0.78f,
        bottomBevelAlpha = 0.64f,
        innerSheenAlpha = 0.18f,
        glassRefractionAlpha = 0.18f,
        prismBounceAlpha = 0.38f
    )
    AppVisualTheme.DIAMOND_ICE_CRYSTAL -> VisualThemeTactileSpec(
        finishMode = TactileFinishMode.LIQUID_GLASS,
        shadowElevation = 9.dp,
        ledgeHeightDp = 3.5.dp,
        topRimAlpha = 0.94f,
        bottomBevelAlpha = 0.42f,
        innerSheenAlpha = 0.21f,
        glassRefractionAlpha = 0.19f,
        prismBounceAlpha = 0.32f
    )

    // 6–7. Glossy Enamel 3D (Dark & Light)
    AppVisualTheme.COBALT_LACQUER_DOME -> VisualThemeTactileSpec(
        finishMode = TactileFinishMode.GLOSSY_ENAMEL,
        shadowElevation = 12.dp,
        ledgeHeightDp = 4.0.dp,
        topRimAlpha = 0.80f,
        bottomBevelAlpha = 0.72f,
        innerSheenAlpha = 0.19f,
        glassRefractionAlpha = 0.11f,
        prismBounceAlpha = 0.34f
    )
    AppVisualTheme.MINT_MILK_ENAMEL -> VisualThemeTactileSpec(
        finishMode = TactileFinishMode.GLOSSY_ENAMEL,
        shadowElevation = 9.dp,
        ledgeHeightDp = 3.6.dp,
        topRimAlpha = 0.92f,
        bottomBevelAlpha = 0.46f,
        innerSheenAlpha = 0.22f,
        glassRefractionAlpha = 0.10f,
        prismBounceAlpha = 0.28f
    )

    // 8. Jewel Prism 3D
    AppVisualTheme.AMETHYST_GEODE_GLOSS -> VisualThemeTactileSpec(
        finishMode = TactileFinishMode.JEWEL_PRISM,
        shadowElevation = 12.dp,
        ledgeHeightDp = 4.0.dp,
        topRimAlpha = 0.82f,
        bottomBevelAlpha = 0.72f,
        innerSheenAlpha = 0.19f,
        glassRefractionAlpha = 0.16f,
        prismBounceAlpha = 0.48f
    )

    // 9–10. Chromostereopsis (3D Optical Depth)
    AppVisualTheme.CHROMO_CLASSIC_RED_BLUE,
    AppVisualTheme.CHROMO_SOLAR_ULTRAVIOLET -> VisualThemeTactileSpec(
        finishMode = TactileFinishMode.CHROMOSTEREOPSIS,
        shadowElevation = 0.dp,
        ledgeHeightDp = 3.5.dp,
        topRimAlpha = 0.0f,
        bottomBevelAlpha = 0.72f,
        innerSheenAlpha = 0.0f,
        glassRefractionAlpha = 0.0f,
        prismBounceAlpha = 0.0f
    )
}

/**
 * Plane +1: Hardware-accelerated cached 3D Elevated Card surface renderer.
 * Draws soft ambient/spot shadows, sculpted bottom bevel/ledge, subtle top specular rim highlight,
 * clean upper inner sheen, and glass/jewel refraction while allocating zero per-frame objects.
 */
fun Modifier.appThemeTactileSurface(
    shape: Shape = AppThemeCardShape,
    theme: AppVisualTheme = ActiveVisualThemeState.currentTheme,
    accentColor: Color = Color.Unspecified,
    elevationScale: Float = 1f
): Modifier {
    val spec = theme.tactileSpec()
    val palette = theme.palette()
    val geometry = theme.geometry()
    val isLight = theme.effectiveIsLight()
    val isFlushEdgeToEdge = shape === RectangleShape
    val resolvedAccent = if (accentColor == Color.Unspecified) palette.primaryAccent else accentColor
    val effectiveElevation = (spec.shadowElevation * elevationScale.coerceIn(0f, 1.4f))

    val shadowMod = if (!isFlushEdgeToEdge && effectiveElevation > 0.dp) {
        val ambient = if (isLight) {
            palette.textPrimary.copy(alpha = 0.16f)
        } else {
            Color.Black.copy(alpha = 0.78f)
        }
        val spot = if (isLight) {
            palette.textPrimary.copy(alpha = 0.24f)
        } else {
            Color.Black.copy(alpha = 0.90f)
        }
        Modifier.shadow(
            elevation = effectiveElevation,
            shape = shape,
            clip = false,
            ambientColor = ambient,
            spotColor = spot
        )
    } else {
        Modifier
    }

    return this
        .then(shadowMod)
        .drawWithCache {
            val w = size.width
            val h = size.height

            val specularTint = if (isLight) {
                Color.White
            } else {
                Color(
                    red = (resolvedAccent.red * 0.28f + 0.72f).coerceIn(0f, 1f),
                    green = (resolvedAccent.green * 0.28f + 0.72f).coerceIn(0f, 1f),
                    blue = (resolvedAccent.blue * 0.28f + 0.72f).coerceIn(0f, 1f),
                    alpha = 1f
                )
            }

            val ledgePx = spec.ledgeHeightDp.toPx().coerceAtMost(h * 0.14f)
            val shadowGroovePx = if (isFlushEdgeToEdge) 2.2.dp.toPx().coerceAtMost(h * 0.08f) else 0f
            val topBevelRollPx = 6.dp.toPx().coerceAtMost(h * 0.22f)
            val sideBevelPx = 3.dp.toPx().coerceAtMost(w * 0.05f)

            val cornerPx = if (isFlushEdgeToEdge) {
                0f
            } else {
                geometry.cardCorner.toPx().coerceAtMost(minOf(w, h) * 0.45f)
            }

            val insetPx = if (isFlushEdgeToEdge) 0f else 0.75.dp.toPx()
            val bezelLeft = insetPx
            val bezelTop = insetPx
            val bezelRight = (w - insetPx).coerceAtLeast(bezelLeft + 1f)
            val bezelBottom = (h - insetPx - shadowGroovePx).coerceAtLeast(bezelTop + 1f)
            val bezelW = bezelRight - bezelLeft
            val bezelH = bezelBottom - bezelTop

            val clipSlabPath = Path().apply {
                if (cornerPx <= 0.5f) {
                    addRect(Rect(bezelLeft, bezelTop, bezelRight, bezelBottom))
                } else {
                    addRoundRect(
                        RoundRect(
                            rect = Rect(bezelLeft, bezelTop, bezelRight, bezelBottom),
                            cornerRadius = CornerRadius(cornerPx, cornerPx)
                        )
                    )
                }
            }

            // Clean upper inner sheen arc (kept refined in top ~26% so typography stays razor-crisp)
            val domeHeight = (bezelH * 0.28f).coerceIn(10f, 64.dp.toPx())
            val convexDomePath = Path().apply {
                moveTo(bezelLeft, bezelTop)
                lineTo(bezelRight, bezelTop)
                lineTo(bezelRight, bezelTop + domeHeight * 0.56f)
                quadraticTo(
                    bezelLeft + bezelW * 0.5f,
                    bezelTop + domeHeight * 1.04f,
                    bezelLeft,
                    bezelTop + domeHeight * 0.66f
                )
                close()
            }

            val sheenStrength = spec.innerSheenAlpha * 0.88f
            val domeBrush = Brush.verticalGradient(
                colorStops = arrayOf(
                    0.00f to specularTint.copy(alpha = sheenStrength),
                    0.38f to specularTint.copy(alpha = sheenStrength * 0.26f),
                    1.00f to Color.Transparent
                ),
                startY = bezelTop,
                endY = bezelTop + domeHeight * 1.04f
            )

            // Sculpted top specular rim highlight roll-off
            val topRoundedBevelBrush = Brush.verticalGradient(
                colorStops = arrayOf(
                    0.00f to specularTint.copy(alpha = (spec.topRimAlpha * 0.62f).coerceIn(0f, 1f)),
                    0.28f to resolvedAccent.copy(alpha = (spec.topRimAlpha * 0.26f).coerceIn(0f, 1f)),
                    0.64f to specularTint.copy(alpha = (spec.innerSheenAlpha * 0.20f).coerceIn(0f, 1f)),
                    1.00f to Color.Transparent
                ),
                startY = bezelTop,
                endY = bezelTop + topBevelRollPx
            )

            val leftBevelBrush = Brush.horizontalGradient(
                colors = listOf(
                    specularTint.copy(alpha = if (isLight) 0.42f else 0.18f),
                    Color.Transparent
                ),
                startX = bezelLeft,
                endX = bezelLeft + sideBevelPx
            )

            val rightBevelBrush = Brush.horizontalGradient(
                colors = listOf(
                    Color.Transparent,
                    if (isLight) palette.borderSubtle.copy(alpha = 0.34f) else Color.Black.copy(alpha = 0.42f)
                ),
                startX = bezelRight - sideBevelPx,
                endX = bezelRight
            )

            // Subtle diagonal liquid-glass / jewel prism refraction light streak
            val refractionBrush = Brush.linearGradient(
                colorStops = arrayOf(
                    0.00f to specularTint.copy(alpha = spec.glassRefractionAlpha * 0.50f),
                    0.18f to Color.Transparent,
                    0.44f to specularTint.copy(alpha = spec.glassRefractionAlpha * 0.58f),
                    0.54f to resolvedAccent.copy(alpha = spec.glassRefractionAlpha * 0.34f),
                    0.70f to Color.Transparent,
                    1.00f to palette.purpleAccent.copy(alpha = spec.prismBounceAlpha * 0.22f)
                ),
                start = Offset(bezelLeft, bezelTop),
                end = Offset(bezelRight, bezelBottom)
            )

            // Sculpted physical 3D bottom bevel/ledge wall
            val ledgeTopY = (bezelBottom - ledgePx).coerceAtLeast(bezelTop)
            val ledgeWallTopColor = if (isLight) {
                Color(
                    red = (palette.borderSubtle.red * 0.76f + resolvedAccent.red * 0.24f).coerceIn(0f, 1f),
                    green = (palette.borderSubtle.green * 0.76f + resolvedAccent.green * 0.24f).coerceIn(0f, 1f),
                    blue = (palette.borderSubtle.blue * 0.76f + resolvedAccent.blue * 0.24f).coerceIn(0f, 1f),
                    alpha = (spec.bottomBevelAlpha * 1.12f).coerceIn(0.28f, 0.72f)
                )
            } else {
                Color(
                    red = (palette.surfaceRecessed.red * 0.65f).coerceIn(0f, 1f),
                    green = (palette.surfaceRecessed.green * 0.65f).coerceIn(0f, 1f),
                    blue = (palette.surfaceRecessed.blue * 0.65f).coerceIn(0f, 1f),
                    alpha = (spec.bottomBevelAlpha * 1.12f).coerceIn(0.50f, 0.90f)
                )
            }
            val ledgeWallBottomColor = if (isLight) {
                palette.textPrimary.copy(alpha = (spec.bottomBevelAlpha * 0.62f).coerceIn(0.18f, 0.48f))
            } else {
                Color.Black.copy(alpha = 0.90f)
            }
            val ledgeWallBrush = Brush.verticalGradient(
                colors = listOf(ledgeWallTopColor, ledgeWallBottomColor),
                startY = ledgeTopY,
                endY = bezelBottom
            )

            val shadowGrooveBrush = Brush.verticalGradient(
                colors = listOf(
                    if (isLight) palette.textPrimary.copy(alpha = 0.22f) else Color.Black.copy(alpha = 0.90f),
                    if (isLight) palette.background.copy(alpha = 0.75f) else Color.Black.copy(alpha = 0.62f)
                ),
                startY = bezelBottom,
                endY = h
            )

            val rimTopLeft = if (isLight) {
                Color.White.copy(alpha = spec.topRimAlpha)
            } else {
                specularTint.copy(alpha = spec.topRimAlpha)
            }
            val rimMid = resolvedAccent.copy(alpha = (spec.topRimAlpha * 0.56f).coerceIn(0f, 1f))
            val rimBottomRight = when (spec.finishMode) {
                TactileFinishMode.JEWEL_PRISM -> palette.purpleAccent.copy(alpha = spec.prismBounceAlpha)
                TactileFinishMode.CHROME_MIRROR -> resolvedAccent.copy(alpha = spec.prismBounceAlpha)
                TactileFinishMode.LIQUID_GLASS -> specularTint.copy(alpha = spec.prismBounceAlpha * 0.72f)
                TactileFinishMode.GLOSSY_ENAMEL -> palette.borderSubtle.copy(alpha = 0.68f)
                TactileFinishMode.CHROMOSTEREOPSIS -> palette.borderSubtle
            }

            val rimBrush = Brush.linearGradient(
                colorStops = arrayOf(
                    0.0f to rimTopLeft,
                    0.36f to rimMid,
                    0.72f to palette.borderSubtle.copy(alpha = 0.42f),
                    1.0f to rimBottomRight
                ),
                start = Offset(bezelLeft, bezelTop),
                end = Offset(bezelRight, bezelBottom)
            )

            val innerRidgeInset = 1.6.dp.toPx()
            val innerRidgeCorner = (cornerPx - innerRidgeInset).coerceAtLeast(0f)
            val innerRidgeBrush = Brush.verticalGradient(
                colors = listOf(
                    Color.White.copy(alpha = if (isLight) 0.74f else 0.30f),
                    Color.Transparent
                ),
                startY = bezelTop + innerRidgeInset,
                endY = bezelTop + (bezelH * 0.38f)
            )

            val rimStrokeWidth = if (spec.finishMode == TactileFinishMode.CHROME_MIRROR) {
                1.65.dp.toPx()
            } else {
                1.4.dp.toPx()
            }
            val ledgeCreaseColor = resolvedAccent.copy(alpha = if (isLight) 0.24f else 0.34f)
            val sheenBlendMode = BlendMode.SrcOver

            onDrawWithContent {
                drawContent()
                if (w > 8f && h > 8f) {
                    if (spec.finishMode == TactileFinishMode.CHROMOSTEREOPSIS) {
                        if (isFlushEdgeToEdge) {
                            if (shadowGroovePx > 0f && h > shadowGroovePx * 3f) {
                                drawRect(
                                    color = palette.background,
                                    topLeft = Offset(0f, bezelBottom),
                                    size = Size(w, shadowGroovePx)
                                )
                            }
                        } else {
                            drawRoundRect(
                                color = if (accentColor != Color.Unspecified) accentColor else palette.borderSubtle,
                                topLeft = Offset(bezelLeft, bezelTop),
                                size = Size(bezelW, bezelH),
                                cornerRadius = CornerRadius(cornerPx, cornerPx),
                                style = Stroke(width = 1.dp.toPx())
                            )
                        }
                    } else {
                        clipPath(clipSlabPath) {
                            if (spec.finishMode == TactileFinishMode.LIQUID_GLASS ||
                                spec.finishMode == TactileFinishMode.JEWEL_PRISM
                            ) {
                                drawRect(
                                    brush = refractionBrush,
                                    topLeft = Offset(bezelLeft, bezelTop),
                                    size = Size(bezelW, bezelH),
                                    blendMode = sheenBlendMode
                                )
                            }

                            drawPath(
                                path = convexDomePath,
                                brush = domeBrush,
                                blendMode = sheenBlendMode
                            )

                            drawRect(
                                brush = topRoundedBevelBrush,
                                topLeft = Offset(bezelLeft, bezelTop),
                                size = Size(bezelW, topBevelRollPx),
                                blendMode = sheenBlendMode
                            )
                            drawRect(
                                brush = leftBevelBrush,
                                topLeft = Offset(bezelLeft, bezelTop),
                                size = Size(sideBevelPx, bezelH)
                            )
                            drawRect(
                                brush = rightBevelBrush,
                                topLeft = Offset(bezelRight - sideBevelPx, bezelTop),
                                size = Size(sideBevelPx, bezelH)
                            )

                            if (bezelH > ledgePx * 2.5f) {
                                drawRect(
                                    brush = ledgeWallBrush,
                                    topLeft = Offset(bezelLeft, ledgeTopY),
                                    size = Size(bezelW, ledgePx)
                                )
                                drawLine(
                                    color = ledgeCreaseColor,
                                    start = Offset(bezelLeft, ledgeTopY),
                                    end = Offset(bezelRight, ledgeTopY),
                                    strokeWidth = 1.dp.toPx()
                                )
                            }
                        }

                        if (isFlushEdgeToEdge) {
                            drawLine(
                                color = rimTopLeft,
                                start = Offset(0f, 0.75.dp.toPx()),
                                end = Offset(w, 0.75.dp.toPx()),
                                strokeWidth = 1.5.dp.toPx()
                            )
                            if (shadowGroovePx > 0f && h > shadowGroovePx * 3f) {
                                drawRect(
                                    brush = shadowGrooveBrush,
                                    topLeft = Offset(0f, bezelBottom),
                                    size = Size(w, shadowGroovePx)
                                )
                            }
                        } else {
                            drawRoundRect(
                                brush = rimBrush,
                                topLeft = Offset(bezelLeft, bezelTop),
                                size = Size(bezelW, bezelH),
                                cornerRadius = CornerRadius(cornerPx, cornerPx),
                                style = Stroke(width = rimStrokeWidth)
                            )
                            if (bezelW > innerRidgeInset * 4f && bezelH > innerRidgeInset * 4f) {
                                drawRoundRect(
                                    brush = innerRidgeBrush,
                                    topLeft = Offset(bezelLeft + innerRidgeInset, bezelTop + innerRidgeInset),
                                    size = Size(bezelW - innerRidgeInset * 2f, bezelH - innerRidgeInset * 2f),
                                    cornerRadius = CornerRadius(innerRidgeCorner, innerRidgeCorner),
                                    style = Stroke(width = 1.dp.toPx())
                                )
                            }
                        }
                    }
                }
            }
        }
}

/**
 * Plane +2: Tactile 3D Extruded Pill, Button, Navigation Tab, and Status Badge renderer.
 *
 * All brushes and paths are allocated once inside [drawWithCache] (never per frame). When
 * [pressProgressProvider] is supplied (0f = resting, 1f = fully pressed), the keycap physically
 * depresses inside [onDrawWithContent] by reducing its sculpted bottom ledge and translating its
 * top face and content downward without triggering layout passes or GC allocations.
 */
fun Modifier.appTheme3dGlossPill(
    containerColor: Color,
    accentColor: Color = NeonCyan,
    cornerRadius: Dp = 10.dp,
    isSelected: Boolean = false,
    insetDp: Dp = 0.dp,
    theme: AppVisualTheme = ActiveVisualThemeState.currentTheme,
    pressProgressProvider: (() -> Float)? = null
): Modifier {
    val spec = theme.tactileSpec()
    val palette = theme.palette()
    val isLight = theme.effectiveIsLight()

    return this.drawWithCache {
        val insetPx = insetDp.toPx()
        val left = insetPx
        val top = insetPx
        val right = (size.width - insetPx).coerceAtLeast(left + 1f)
        val bottom = (size.height - insetPx).coerceAtLeast(top + 1f)
        val w = right - left
        val h = bottom - top
        val radiusPx = cornerRadius.toPx().coerceAtMost(minOf(w, h) * 0.50f)

        val shadowDropPx = (h * 0.08f).coerceIn(1.2.dp.toPx(), 2.6.dp.toPx())
        val baseLedgeFromSpec = (spec.ledgeHeightDp * 0.92f).toPx()
        val ledgeHeight = baseLedgeFromSpec.coerceIn(2.0.dp.toPx(), (h * 0.22f).coerceAtLeast(2.2.dp.toPx()))
        val faceBottom = (bottom - shadowDropPx).coerceAtLeast(top + 2f)
        val faceH = (faceBottom - top).coerceAtLeast(2f)

        val outerShadowPath = Path().apply {
            addRoundRect(
                RoundRect(
                    rect = Rect(left, top + shadowDropPx, right, bottom),
                    cornerRadius = CornerRadius(radiusPx, radiusPx)
                )
            )
        }

        val pillFacePath = Path().apply {
            addRoundRect(
                RoundRect(
                    rect = Rect(left, top, right, faceBottom),
                    cornerRadius = CornerRadius(radiusPx, radiusPx)
                )
            )
        }

        val domeH = (faceH * 0.48f).coerceAtLeast(4f)
        val domePath = Path().apply {
            moveTo(left, top)
            lineTo(right, top)
            lineTo(right, top + domeH * 0.64f)
            quadraticTo(left + w * 0.5f, top + domeH * 1.10f, left, top + domeH * 0.72f)
            close()
        }

        val resolvedContainer = if (containerColor.alpha < 0.05f) {
            palette.surfaceElevated
        } else {
            containerColor
        }

        val crownColor = if (isSelected) {
            Color(
                red = (resolvedContainer.red * 0.74f + 0.26f).coerceIn(0f, 1f),
                green = (resolvedContainer.green * 0.74f + 0.26f).coerceIn(0f, 1f),
                blue = (resolvedContainer.blue * 0.74f + 0.26f).coerceIn(0f, 1f),
                alpha = resolvedContainer.alpha.coerceAtLeast(0.90f)
            )
        } else if (isLight) {
            Color(
                red = (resolvedContainer.red * 0.86f + 0.14f).coerceIn(0f, 1f),
                green = (resolvedContainer.green * 0.86f + 0.14f).coerceIn(0f, 1f),
                blue = (resolvedContainer.blue * 0.86f + 0.14f).coerceIn(0f, 1f),
                alpha = resolvedContainer.alpha.coerceAtLeast(0.94f)
            )
        } else {
            Color(
                red = (palette.surfaceHighlight.red * 0.66f + accentColor.red * 0.18f + 0.16f).coerceIn(0f, 1f),
                green = (palette.surfaceHighlight.green * 0.66f + accentColor.green * 0.18f + 0.16f).coerceIn(0f, 1f),
                blue = (palette.surfaceHighlight.blue * 0.66f + accentColor.blue * 0.18f + 0.16f).coerceIn(0f, 1f),
                alpha = resolvedContainer.alpha.coerceAtLeast(0.78f)
            )
        }

        val baseBottomColor = if (isLight) {
            Color(
                red = (resolvedContainer.red * 0.90f).coerceIn(0f, 1f),
                green = (resolvedContainer.green * 0.90f).coerceIn(0f, 1f),
                blue = (resolvedContainer.blue * 0.92f).coerceIn(0f, 1f),
                alpha = resolvedContainer.alpha.coerceAtLeast(0.94f)
            )
        } else {
            Color(
                red = (resolvedContainer.red * 0.66f).coerceIn(0f, 1f),
                green = (resolvedContainer.green * 0.66f).coerceIn(0f, 1f),
                blue = (resolvedContainer.blue * 0.66f).coerceIn(0f, 1f),
                alpha = resolvedContainer.alpha.coerceAtLeast(0.88f)
            )
        }

        val bodyConvexBrush = Brush.verticalGradient(
            colorStops = arrayOf(
                0.00f to crownColor,
                0.52f to resolvedContainer,
                1.00f to baseBottomColor
            ),
            startY = top,
            endY = faceBottom
        )

        val glossBoost = when {
            isSelected && isLight -> (spec.innerSheenAlpha * 1.45f).coerceIn(0.20f, 0.34f)
            isSelected -> (spec.innerSheenAlpha * 1.35f).coerceIn(0.16f, 0.28f)
            isLight -> (spec.innerSheenAlpha * 1.50f).coerceIn(0.20f, 0.34f)
            else -> (spec.innerSheenAlpha * 1.05f).coerceIn(0.12f, 0.22f)
        }
        val glossDomeBrush = Brush.verticalGradient(
            colors = listOf(
                Color.White.copy(alpha = glossBoost),
                Color.White.copy(alpha = glossBoost * 0.26f),
                Color.Transparent
            ),
            startY = top,
            endY = top + domeH * 1.10f
        )

        val glassStreakBrush = Brush.linearGradient(
            colorStops = arrayOf(
                0.0f to Color.White.copy(alpha = if (isSelected) spec.glassRefractionAlpha * 0.95f else spec.glassRefractionAlpha * 0.62f),
                0.32f to Color.Transparent,
                0.52f to accentColor.copy(alpha = if (isSelected) spec.prismBounceAlpha * 0.42f else spec.prismBounceAlpha * 0.26f),
                1.0f to Color.Transparent
            ),
            start = Offset(left, top),
            end = Offset(right, faceBottom)
        )

        val ledgeTopY = (faceBottom - ledgeHeight).coerceAtLeast(top)
        val ledgeColorTop = if (isSelected) {
            Color(
                red = (accentColor.red * 0.46f).coerceIn(0f, 1f),
                green = (accentColor.green * 0.46f).coerceIn(0f, 1f),
                blue = (accentColor.blue * 0.46f).coerceIn(0f, 1f),
                alpha = (spec.bottomBevelAlpha * 1.18f).coerceIn(0.55f, 0.90f)
            )
        } else if (isLight) {
            palette.borderSubtle.copy(alpha = (spec.bottomBevelAlpha * 1.65f).coerceIn(0.55f, 0.85f))
        } else {
            Color.Black.copy(alpha = (spec.bottomBevelAlpha * 0.98f).coerceIn(0.52f, 0.78f))
        }
        val ledgeColorBottom = if (isLight) {
            palette.textPrimary.copy(alpha = 0.30f)
        } else {
            Color.Black.copy(alpha = 0.88f)
        }
        val ledgeBrush = Brush.verticalGradient(
            colors = listOf(ledgeColorTop, ledgeColorBottom),
            startY = ledgeTopY,
            endY = faceBottom
        )

        val rimTop = when {
            isSelected -> Color.White.copy(alpha = (spec.topRimAlpha * 1.12f).coerceIn(0.75f, 0.96f))
            isLight -> Color.White.copy(alpha = spec.topRimAlpha.coerceIn(0.78f, 0.96f))
            else -> Color(
                red = (accentColor.red * 0.42f + 0.58f).coerceIn(0f, 1f),
                green = (accentColor.green * 0.42f + 0.58f).coerceIn(0f, 1f),
                blue = (accentColor.blue * 0.42f + 0.58f).coerceIn(0f, 1f),
                alpha = (spec.topRimAlpha * 0.92f).coerceIn(0.52f, 0.86f)
            )
        }
        val rimBottom = if (isSelected) {
            accentColor.copy(alpha = 0.92f)
        } else if (isLight) {
            palette.borderSubtle.copy(alpha = 0.90f)
        } else {
            Color.Black.copy(alpha = 0.82f)
        }
        val rimBrush = Brush.linearGradient(
            colorStops = arrayOf(
                0.0f to rimTop,
                0.45f to accentColor.copy(alpha = if (isSelected) 0.85f else 0.46f),
                1.0f to rimBottom
            ),
            start = Offset(left, top),
            end = Offset(right, faceBottom)
        )
        val strokePx = if (isSelected) 1.6.dp.toPx() else 1.25.dp.toPx()
        val dropShadowColor = if (isLight) {
            palette.textPrimary.copy(alpha = if (isSelected) 0.24f else 0.16f)
        } else {
            Color.Black.copy(alpha = if (isSelected) 0.82f else 0.70f)
        }
        val chromoPressTravelPx = 1.4.dp.toPx()

        onDrawWithContent {
            val press = (pressProgressProvider?.invoke() ?: 0f).coerceIn(0f, 1f)
            if (w > 4f && h > 4f) {
                if (spec.finishMode == TactileFinishMode.CHROMOSTEREOPSIS) {
                    if (insetPx > 0f) {
                        drawRect(color = palette.background)
                    }
                    val chromoFill = if (isSelected) resolvedContainer else palette.surface
                    val chromoBorder = if (isSelected || press > 0.25f) accentColor else palette.borderSubtle
                    val dy = chromoPressTravelPx * press
                    translate(top = dy) {
                        drawRoundRect(
                            color = chromoFill,
                            topLeft = Offset(left, top),
                            size = Size(w, (h - dy).coerceAtLeast(2f)),
                            cornerRadius = CornerRadius(radiusPx, radiusPx)
                        )
                        drawRoundRect(
                            color = chromoBorder,
                            topLeft = Offset(left, top),
                            size = Size(w, (h - dy).coerceAtLeast(2f)),
                            cornerRadius = CornerRadius(radiusPx, radiusPx),
                            style = Stroke(width = 1.dp.toPx())
                        )
                        this@onDrawWithContent.drawContent()
                    }
                } else {
                    if (insetPx > 0f) {
                        drawRect(color = palette.surfaceRecessed)
                    }

                    // Physical press-down travel compresses ledge height & shifts face downward
                    val pressTravelPx = (ledgeHeight * 0.65f).coerceAtMost(shadowDropPx + ledgeHeight * 0.45f) * press
                    val activeLedgeH = (ledgeHeight * (1f - press * 0.68f)).coerceAtLeast(0.8.dp.toPx())
                    val activeLedgeTopY = (faceBottom - activeLedgeH).coerceAtLeast(top)

                    // 1. Anchored cast shadow underneath the 3D keycap (diminishes subtly when pressed)
                    if (press < 0.92f) {
                        drawPath(
                            path = outerShadowPath,
                            color = dropShadowColor.copy(alpha = dropShadowColor.alpha * (1f - press * 0.48f))
                        )
                    }

                    // 2. Translate keycap face + foreground content downward during press
                    translate(top = pressTravelPx) {
                        clipPath(pillFacePath) {
                            drawRect(
                                color = palette.surface,
                                topLeft = Offset(left, top),
                                size = Size(w, faceH)
                            )
                            drawRect(
                                brush = bodyConvexBrush,
                                topLeft = Offset(left, top),
                                size = Size(w, faceH)
                            )
                            if (spec.finishMode == TactileFinishMode.LIQUID_GLASS ||
                                spec.finishMode == TactileFinishMode.JEWEL_PRISM
                            ) {
                                drawRect(
                                    brush = glassStreakBrush,
                                    topLeft = Offset(left, top),
                                    size = Size(w, faceH)
                                )
                            }
                            drawPath(path = domePath, brush = glossDomeBrush)

                            if (faceH > activeLedgeH * 1.8f) {
                                drawRect(
                                    brush = ledgeBrush,
                                    topLeft = Offset(left, activeLedgeTopY),
                                    size = Size(w, activeLedgeH)
                                )
                            }
                        }

                        drawRoundRect(
                            brush = rimBrush,
                            topLeft = Offset(left, top),
                            size = Size(w, faceH),
                            cornerRadius = CornerRadius(radiusPx, radiusPx),
                            style = Stroke(width = strokePx)
                        )
                        this@onDrawWithContent.drawContent()
                    }
                }
            } else {
                drawContent()
            }
        }
    }
}

/**
 * Plane -1: Carved 3D Recessed Container / Sunken Well renderer for input fields, address boxes,
 * balance pills, and stat sub-cards.
 */
fun Modifier.appTheme3dSunkenWell(
    containerColor: Color = Color.Unspecified,
    accentColor: Color = NeonCyan,
    cornerRadius: Dp = 9.dp,
    insetDp: Dp = 0.dp,
    theme: AppVisualTheme = ActiveVisualThemeState.currentTheme
): Modifier {
    val palette = theme.palette()
    val spec = theme.tactileSpec()
    val isLight = theme.effectiveIsLight()

    return this.drawWithCache {
        val insetPx = insetDp.toPx()
        val left = insetPx
        val top = insetPx
        val right = (size.width - insetPx).coerceAtLeast(left + 1f)
        val bottom = (size.height - insetPx).coerceAtLeast(top + 1f)
        val w = right - left
        val h = bottom - top
        val radiusPx = cornerRadius.toPx().coerceAtMost(minOf(w, h) * 0.48f)

        val wellPath = Path().apply {
            addRoundRect(
                RoundRect(
                    rect = Rect(left, top, right, bottom),
                    cornerRadius = CornerRadius(radiusPx, radiusPx)
                )
            )
        }

        val resolvedBase = if (containerColor == Color.Unspecified) {
            palette.surfaceRecessed
        } else if (isLight) {
            Color(
                red = (containerColor.red * 0.90f + palette.surfaceRecessed.red * 0.10f).coerceIn(0f, 1f),
                green = (containerColor.green * 0.90f + palette.surfaceRecessed.green * 0.10f).coerceIn(0f, 1f),
                blue = (containerColor.blue * 0.90f + palette.surfaceRecessed.blue * 0.10f).coerceIn(0f, 1f),
                alpha = 1f
            )
        } else {
            Color(
                red = (palette.surfaceRecessed.red * 0.76f + containerColor.red * 0.24f).coerceIn(0f, 1f),
                green = (palette.surfaceRecessed.green * 0.76f + containerColor.green * 0.24f).coerceIn(0f, 1f),
                blue = (palette.surfaceRecessed.blue * 0.76f + containerColor.blue * 0.24f).coerceIn(0f, 1f),
                alpha = 1f
            )
        }

        val lowerWellTone = if (isLight) {
            palette.surface
        } else {
            palette.surface.copy(alpha = 0.94f)
        }

        val concaveFillBrush = Brush.verticalGradient(
            colors = listOf(resolvedBase, lowerWellTone),
            startY = top,
            endY = bottom
        )

        val topInnerShadowH = 5.5.dp.toPx().coerceAtMost(h * 0.42f)
        val leftInnerShadowW = 4.dp.toPx().coerceAtMost(w * 0.14f)

        val topShadowBrush = Brush.verticalGradient(
            colors = listOf(
                if (isLight) {
                    palette.textPrimary.copy(alpha = (spec.bottomBevelAlpha * 0.42f).coerceIn(0.14f, 0.26f))
                } else {
                    Color.Black.copy(alpha = (spec.bottomBevelAlpha * 1.05f).coerceIn(0.56f, 0.80f))
                },
                Color.Transparent
            ),
            startY = top,
            endY = top + topInnerShadowH
        )

        val leftShadowBrush = Brush.horizontalGradient(
            colors = listOf(
                if (isLight) {
                    palette.textPrimary.copy(alpha = (spec.bottomBevelAlpha * 0.30f).coerceIn(0.10f, 0.20f))
                } else {
                    Color.Black.copy(alpha = (spec.bottomBevelAlpha * 0.78f).coerceIn(0.42f, 0.62f))
                },
                Color.Transparent
            ),
            startX = left,
            endX = left + leftInnerShadowW
        )

        val rimDarkTopLeft = if (isLight) {
            palette.borderSubtle.copy(alpha = 0.92f)
        } else {
            Color.Black.copy(alpha = 0.88f)
        }
        val rimBrightBottomRight = if (isLight) {
            Color.White.copy(alpha = spec.topRimAlpha.coerceIn(0.75f, 0.96f))
        } else {
            Color(
                red = (accentColor.red * 0.52f + 0.48f).coerceIn(0f, 1f),
                green = (accentColor.green * 0.52f + 0.48f).coerceIn(0f, 1f),
                blue = (accentColor.blue * 0.52f + 0.48f).coerceIn(0f, 1f),
                alpha = (spec.topRimAlpha * 0.68f).coerceIn(0.36f, 0.62f)
            )
        }
        val sunkenRimBrush = Brush.linearGradient(
            colorStops = arrayOf(
                0.0f to rimDarkTopLeft,
                0.48f to palette.borderSubtle.copy(alpha = 0.55f),
                1.0f to rimBrightBottomRight
            ),
            start = Offset(left, top),
            end = Offset(right, bottom)
        )

        onDrawWithContent {
            if (w > 4f && h > 4f) {
                if (spec.finishMode == TactileFinishMode.CHROMOSTEREOPSIS) {
                    drawRoundRect(
                        color = palette.background,
                        topLeft = Offset(left, top),
                        size = Size(w, h),
                        cornerRadius = CornerRadius(radiusPx, radiusPx)
                    )
                    drawRoundRect(
                        color = palette.borderSubtle,
                        topLeft = Offset(left, top),
                        size = Size(w, h),
                        cornerRadius = CornerRadius(radiusPx, radiusPx),
                        style = Stroke(width = 1.dp.toPx())
                    )
                } else {
                    clipPath(wellPath) {
                        drawRect(
                            brush = concaveFillBrush,
                            topLeft = Offset(left, top),
                            size = Size(w, h)
                        )
                        drawRect(
                            brush = topShadowBrush,
                            topLeft = Offset(left, top),
                            size = Size(w, topInnerShadowH)
                        )
                        drawRect(
                            brush = leftShadowBrush,
                            topLeft = Offset(left, top),
                            size = Size(leftInnerShadowW, h)
                        )
                    }
                    drawRoundRect(
                        brush = sunkenRimBrush,
                        topLeft = Offset(left, top),
                        size = Size(w, h),
                        cornerRadius = CornerRadius(radiusPx, radiusPx),
                        style = Stroke(width = 1.2.dp.toPx())
                    )
                }
            }
            drawContent()
        }
    }
}
