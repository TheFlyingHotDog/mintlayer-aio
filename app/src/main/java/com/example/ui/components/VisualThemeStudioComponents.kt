package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.AppVisualTheme
import com.example.data.model.VisualThemeStyleGroup
import com.example.ui.theme.ActiveVisualThemeState
import com.example.ui.theme.AppThemeCardShape
import com.example.ui.theme.AppThemeChipCornerRadius
import com.example.ui.theme.AppThemeSubCardCornerRadius
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.OnAccentPrimary
import com.example.ui.theme.RobotoMonoFontFamily
import com.example.ui.theme.SurfaceDark
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.SurfaceRecessed
import com.example.ui.theme.TABULAR_NUMERALS_FEATURE_SETTINGS
import com.example.ui.theme.TactileFinishMode
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.appTheme3dGlossPill
import com.example.ui.theme.appTheme3dSunkenWell
import com.example.ui.theme.appThemeTactileSurface
import com.example.ui.theme.effectiveIsLight
import com.example.ui.theme.geometry
import com.example.ui.theme.palette
import com.example.ui.theme.primaryFontFamily
import com.example.ui.theme.tactileSpec
import com.example.ui.theme.telemetryFontFamily
import java.util.Locale

private enum class ThemeStudioFilter(val labelPrefix: String) {
    ALL("All"),
    OLED_CHROME("Chrome"),
    LIQUID_GLASS("Glass"),
    GLOSSY_ENAMEL("Glossy"),
    JEWEL_PRISM("Jewel"),
    CHROMOSTEREOPSIS("3D Depth (Chromo)"),
    SYSTEM("System"),
    DARK("Dark"),
    LIGHT("Light")
}

/**
 * Curated Top-10 3D Aesthetic Studio workspace showcasing rich, tactile 3D live preview cards
 * with real beveled ledges, specular rims, recessed wells, and accent pills.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ThemeStudioScreen(
    activeTheme: AppVisualTheme,
    onSelectTheme: (AppVisualTheme) -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedFilter by rememberSaveable { mutableStateOf(ThemeStudioFilter.ALL) }
    val allThemes = AppVisualTheme.entries
    val isSystemDark = ActiveVisualThemeState.isSystemDark
    val spacing = currentCardSpacing()

    val systemCount = remember(allThemes) { allThemes.count { it.styleGroup == VisualThemeStyleGroup.SYSTEM } }
    val glossyCount = remember(allThemes) { allThemes.count { it.styleGroup == VisualThemeStyleGroup.GLOSSY_ENAMEL } }
    val glassCount = remember(allThemes) { allThemes.count { it.styleGroup == VisualThemeStyleGroup.LIQUID_GLASS } }
    val jewelCount = remember(allThemes) { allThemes.count { it.styleGroup == VisualThemeStyleGroup.JEWEL_PRISM } }
    val chromeCount = remember(allThemes) { allThemes.count { it.styleGroup == VisualThemeStyleGroup.OLED_CHROME } }
    val chromoCount = remember(allThemes) { allThemes.count { it.styleGroup == VisualThemeStyleGroup.CHROMOSTEREOPSIS } }
    val darkCount = remember(allThemes, isSystemDark) {
        allThemes.count { !it.effectiveIsLight(isSystemDark) }
    }
    val lightCount = remember(allThemes, isSystemDark) {
        allThemes.count { it.effectiveIsLight(isSystemDark) }
    }

    val filteredThemes = remember(selectedFilter, allThemes, isSystemDark) {
        when (selectedFilter) {
            ThemeStudioFilter.ALL -> allThemes
            ThemeStudioFilter.SYSTEM -> allThemes.filter { it.styleGroup == VisualThemeStyleGroup.SYSTEM }
            ThemeStudioFilter.GLOSSY_ENAMEL -> allThemes.filter { it.styleGroup == VisualThemeStyleGroup.GLOSSY_ENAMEL }
            ThemeStudioFilter.LIQUID_GLASS -> allThemes.filter { it.styleGroup == VisualThemeStyleGroup.LIQUID_GLASS }
            ThemeStudioFilter.JEWEL_PRISM -> allThemes.filter { it.styleGroup == VisualThemeStyleGroup.JEWEL_PRISM }
            ThemeStudioFilter.OLED_CHROME -> allThemes.filter { it.styleGroup == VisualThemeStyleGroup.OLED_CHROME }
            ThemeStudioFilter.CHROMOSTEREOPSIS -> allThemes.filter { it.styleGroup == VisualThemeStyleGroup.CHROMOSTEREOPSIS }
            ThemeStudioFilter.DARK -> allThemes.filter { !it.effectiveIsLight(isSystemDark) }
            ThemeStudioFilter.LIGHT -> allThemes.filter { it.effectiveIsLight(isSystemDark) }
        }
    }
    val standardThemes = remember(filteredThemes) {
        filteredThemes.filter { it.styleGroup != VisualThemeStyleGroup.CHROMOSTEREOPSIS }
    }
    val chromoThemes = remember(filteredThemes) {
        filteredThemes.filter { it.styleGroup == VisualThemeStyleGroup.CHROMOSTEREOPSIS }
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("theme_studio_screen"),
        contentPadding = PaddingValues(
            start = spacing.listContentPadding,
            end = spacing.listContentPadding,
            top = spacing.listContentPadding,
            bottom = 36.dp
        ),
        verticalArrangement = Arrangement.spacedBy(spacing.cardVerticalGap)
    ) {
        item(key = "active_theme_hero") {
            ActiveThemeStudioHeroCard(
                activeTheme = activeTheme,
                isSystemDark = isSystemDark,
                totalCount = allThemes.size
            )
        }

        item(key = "posture_filter_bar") {
            Recessed3dWell(
                containerColor = SurfaceRecessed,
                accentColor = NeonCyan,
                cornerRadius = AppThemeSubCardCornerRadius,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                theme = activeTheme,
                modifier = Modifier.fillMaxWidth()
            ) {
                FlowRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("theme_posture_filter_row"),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ThemeStudioFilter.entries.forEach { filter ->
                        val isSelected = selectedFilter == filter
                        val count = when (filter) {
                            ThemeStudioFilter.ALL -> allThemes.size
                            ThemeStudioFilter.SYSTEM -> systemCount
                            ThemeStudioFilter.GLOSSY_ENAMEL -> glossyCount
                            ThemeStudioFilter.LIQUID_GLASS -> glassCount
                            ThemeStudioFilter.JEWEL_PRISM -> jewelCount
                            ThemeStudioFilter.OLED_CHROME -> chromeCount
                            ThemeStudioFilter.CHROMOSTEREOPSIS -> chromoCount
                            ThemeStudioFilter.DARK -> darkCount
                            ThemeStudioFilter.LIGHT -> lightCount
                        }
                        Tactile3dPill(
                            label = "${filter.labelPrefix} ($count)",
                            selected = isSelected,
                            onClick = { selectedFilter = filter },
                            accentColor = NeonCyan,
                            selectedContentColor = OnAccentPrimary,
                            unselectedContainerColor = SurfaceDark,
                            cornerRadius = AppThemeSubCardCornerRadius,
                            minHeight = 48.dp,
                            fontSize = 14.sp,
                            theme = activeTheme,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .heightIn(min = 48.dp)
                                .testTag("theme_filter_${filter.name}")
                        )
                    }
                }
            }
        }

        items(
            items = standardThemes,
            key = { it.name }
        ) { theme ->
            VisualThemeOptionCard(
                theme = theme,
                isSystemDark = isSystemDark,
                isSelected = theme == activeTheme,
                onSelect = { onSelectTheme(theme) }
            )
        }

        if (chromoThemes.isNotEmpty()) {
            item(key = "chromo_depth_section_header") {
                ChromoDepthSectionHeader(
                    count = chromoThemes.size,
                    activeTheme = activeTheme
                )
            }
            items(
                items = chromoThemes,
                key = { it.name }
            ) { theme ->
                VisualThemeOptionCard(
                    theme = theme,
                    isSystemDark = isSystemDark,
                    isSelected = theme == activeTheme,
                    onSelect = { onSelectTheme(theme) }
                )
            }
        }
    }
}

@Composable
private fun ChromoDepthSectionHeader(
    count: Int,
    activeTheme: AppVisualTheme
) {
    val activePalette = activeTheme.palette()
    val headerShape = AppThemeCardShape
    Elevated3dCard(
        accentColor = activePalette.primaryAccent,
        containerColor = activePalette.surface,
        shape = headerShape,
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
        verticalSpacing = 4.dp,
        theme = activeTheme,
        modifier = Modifier.testTag("theme_section_chromostereopsis")
    ) {
        Tactile3dSectionHeader(
            title = "3D Depth (Chromo) ($count)",
            subtitle = "Pure #000000 optical depth: Pop foreground highlights float cleanly above Recede 1dp depth outlines with crisp white numerals.",
            iconKind = Mintlayer3dIconKind.THEME_STUDIO_GEM,
            accentColor = activePalette.primaryAccent,
            titleColor = activePalette.textPrimary
        )
    }
}

/**
 * Cached 3D Beveled Square Swatch (zero per-frame Path or Brush allocations).
 * Renders 4 physical mitered 3D bevel facets framing an inner theme-reactive gloss/glass plate
 * with 4 raised 3D jewel emblem dots (or pure optical Chromostereopsis depth rings).
 */
@Composable
fun Theme3dAppIconSwatch(
    theme: AppVisualTheme,
    isSystemDark: Boolean,
    iconSize: Dp = 44.dp,
    modifier: Modifier = Modifier
) {
    val p = theme.palette(isSystemDark = isSystemDark)
    val spec = theme.tactileSpec()
    val isLight = theme.effectiveIsLight(isSystemDark)

    Box(
        modifier = modifier
            .size(iconSize)
            .drawWithCache {
                val w = size.width.coerceAtLeast(1f)
                val h = size.height.coerceAtLeast(1f)
                val m = minOf(w, h)
                val cornerPx = (m * 0.22f).coerceAtMost(10.dp.toPx())

                if (spec.finishMode == TactileFinishMode.CHROMOSTEREOPSIS) {
                    val outerStroke = 2.dp.toPx()
                    val innerInset = (m * 0.16f).coerceAtLeast(4.dp.toPx())
                    val cx = w * 0.5f
                    val cy = h * 0.5f
                    val voidRadius = m * 0.30f
                    val diamondR = m * 0.22f
                    val diamondPath = Path().apply {
                        moveTo(cx, cy - diamondR)
                        lineTo(cx + diamondR, cy)
                        lineTo(cx, cy + diamondR)
                        lineTo(cx - diamondR, cy)
                        close()
                    }
                    onDrawBehind {
                        drawRoundRect(
                            color = p.background,
                            size = Size(w, h),
                            cornerRadius = CornerRadius(cornerPx, cornerPx)
                        )
                        drawRoundRect(
                            color = p.surface,
                            topLeft = Offset(outerStroke, outerStroke),
                            size = Size((w - outerStroke * 2f).coerceAtLeast(1f), (h - outerStroke * 2f).coerceAtLeast(1f)),
                            cornerRadius = CornerRadius((cornerPx - outerStroke).coerceAtLeast(2f), (cornerPx - outerStroke).coerceAtLeast(2f))
                        )
                        drawRoundRect(
                            color = p.borderSubtle,
                            topLeft = Offset(outerStroke * 0.5f, outerStroke * 0.5f),
                            size = Size((w - outerStroke).coerceAtLeast(1f), (h - outerStroke).coerceAtLeast(1f)),
                            cornerRadius = CornerRadius(cornerPx, cornerPx),
                            style = Stroke(width = outerStroke)
                        )
                        drawRoundRect(
                            color = p.purpleAccent.copy(alpha = 0.78f),
                            topLeft = Offset(innerInset, innerInset),
                            size = Size((w - innerInset * 2f).coerceAtLeast(1f), (h - innerInset * 2f).coerceAtLeast(1f)),
                            cornerRadius = CornerRadius((cornerPx * 0.6f).coerceAtLeast(2f), (cornerPx * 0.6f).coerceAtLeast(2f)),
                            style = Stroke(width = 1.dp.toPx())
                        )
                        drawCircle(color = p.background, radius = voidRadius, center = Offset(cx, cy))
                        drawPath(path = diamondPath, color = p.primaryAccent)
                        drawCircle(color = p.textPrimary, radius = diamondR * 0.28f, center = Offset(cx, cy))
                    }
                } else {
                    val bevel = (m * 0.145f).coerceAtLeast(4.dp.toPx())
                    val innerLeft = bevel
                    val innerTop = bevel
                    val innerRight = (w - bevel).coerceAtLeast(innerLeft + 2f)
                    val innerBottom = (h - bevel).coerceAtLeast(innerTop + 2f)
                    val innerW = innerRight - innerLeft
                    val innerH = innerBottom - innerTop

                    val outerClipPath = Path().apply {
                        addRoundRect(RoundRect(Rect(0f, 0f, w, h), CornerRadius(cornerPx, cornerPx)))
                    }
                    val innerClipPath = Path().apply {
                        addRoundRect(
                            RoundRect(
                                Rect(innerLeft, innerTop, innerRight, innerBottom),
                                CornerRadius((cornerPx * 0.55f).coerceAtLeast(2f), (cornerPx * 0.55f).coerceAtLeast(2f))
                            )
                        )
                    }
                    val topBevelPath = Path().apply {
                        moveTo(0f, 0f); lineTo(w, 0f); lineTo(innerRight, innerTop); lineTo(innerLeft, innerTop); close()
                    }
                    val leftBevelPath = Path().apply {
                        moveTo(0f, 0f); lineTo(innerLeft, innerTop); lineTo(innerLeft, innerBottom); lineTo(0f, h); close()
                    }
                    val rightBevelPath = Path().apply {
                        moveTo(w, 0f); lineTo(w, h); lineTo(innerRight, innerBottom); lineTo(innerRight, innerTop); close()
                    }
                    val bottomLedgePath = Path().apply {
                        moveTo(0f, h); lineTo(innerLeft, innerBottom); lineTo(innerRight, innerBottom); lineTo(w, h); close()
                    }

                    val topFacetColor = if (isLight) {
                        Color.White
                    } else {
                        Color(
                            red = (p.primaryAccent.red * 0.42f + 0.58f).coerceIn(0f, 1f),
                            green = (p.primaryAccent.green * 0.42f + 0.58f).coerceIn(0f, 1f),
                            blue = (p.primaryAccent.blue * 0.42f + 0.58f).coerceIn(0f, 1f),
                            alpha = 1f
                        )
                    }
                    val leftFacetColor = if (isLight) {
                        Color(
                            red = (p.surface.red * 0.72f + p.primaryAccent.red * 0.28f).coerceIn(0f, 1f),
                            green = (p.surface.green * 0.72f + p.primaryAccent.green * 0.28f).coerceIn(0f, 1f),
                            blue = (p.surface.blue * 0.72f + p.primaryAccent.blue * 0.28f).coerceIn(0f, 1f),
                            alpha = 1f
                        )
                    } else {
                        Color(
                            red = (p.surfaceHighlight.red * 0.52f + p.primaryAccent.red * 0.48f).coerceIn(0f, 1f),
                            green = (p.surfaceHighlight.green * 0.52f + p.primaryAccent.green * 0.48f).coerceIn(0f, 1f),
                            blue = (p.surfaceHighlight.blue * 0.52f + p.primaryAccent.blue * 0.48f).coerceIn(0f, 1f),
                            alpha = 1f
                        )
                    }
                    val rightFacetColor = if (isLight) {
                        p.borderSubtle
                    } else {
                        Color(
                            red = (p.surfaceRecessed.red * 0.65f + p.purpleAccent.red * 0.35f).coerceIn(0f, 1f),
                            green = (p.surfaceRecessed.green * 0.65f + p.purpleAccent.green * 0.35f).coerceIn(0f, 1f),
                            blue = (p.surfaceRecessed.blue * 0.65f + p.purpleAccent.blue * 0.35f).coerceIn(0f, 1f),
                            alpha = 1f
                        )
                    }
                    val bottomFacetColor = if (isLight) {
                        Color(
                            red = (p.borderSubtle.red * 0.72f).coerceIn(0f, 1f),
                            green = (p.borderSubtle.green * 0.72f).coerceIn(0f, 1f),
                            blue = (p.borderSubtle.blue * 0.78f).coerceIn(0f, 1f),
                            alpha = 1f
                        )
                    } else {
                        Color(
                            red = (p.surfaceRecessed.red * 0.45f).coerceIn(0f, 1f),
                            green = (p.surfaceRecessed.green * 0.45f).coerceIn(0f, 1f),
                            blue = (p.surfaceRecessed.blue * 0.45f).coerceIn(0f, 1f),
                            alpha = 1f
                        )
                    }

                    val coreTop = if (isLight) {
                        p.surface
                    } else {
                        Color(
                            red = (p.surfaceHighlight.red * 0.68f + p.primaryAccent.red * 0.32f).coerceIn(0f, 1f),
                            green = (p.surfaceHighlight.green * 0.68f + p.primaryAccent.green * 0.32f).coerceIn(0f, 1f),
                            blue = (p.surfaceHighlight.blue * 0.68f + p.primaryAccent.blue * 0.32f).coerceIn(0f, 1f),
                            alpha = 1f
                        )
                    }
                    val coreBottom = if (isLight) p.surfaceHighlight else p.background

                    val coreBrush = Brush.verticalGradient(
                        colors = listOf(coreTop, p.surfaceElevated, coreBottom),
                        startY = innerTop,
                        endY = innerBottom
                    )
                    val lowerGlowBrush = Brush.radialGradient(
                        colors = listOf(
                            p.primaryAccent.copy(alpha = if (isLight) 0.30f else 0.46f),
                            Color.Transparent
                        ),
                        center = Offset(w * 0.5f, innerBottom),
                        radius = (innerW * 0.75f).coerceAtLeast(1f)
                    )
                    val glassStreakBrush = Brush.linearGradient(
                        colorStops = arrayOf(
                            0.0f to Color.White.copy(alpha = spec.glassRefractionAlpha * 1.15f),
                            0.32f to Color.Transparent,
                            0.52f to p.primaryAccent.copy(alpha = spec.glassRefractionAlpha),
                            0.72f to Color.Transparent,
                            1.0f to p.purpleAccent.copy(alpha = spec.prismBounceAlpha * 0.45f)
                        ),
                        start = Offset(innerLeft, innerTop),
                        end = Offset(innerRight, innerBottom)
                    )
                    val domePath = Path().apply {
                        moveTo(innerLeft, innerTop)
                        lineTo(innerRight, innerTop)
                        lineTo(innerRight, innerTop + innerH * 0.38f)
                        quadraticTo(w * 0.5f, innerTop + innerH * 0.58f, innerLeft, innerTop + innerH * 0.44f)
                        close()
                    }
                    val domeBrush = Brush.verticalGradient(
                        colors = listOf(
                            Color.White.copy(alpha = if (isLight) 0.44f else 0.28f),
                            Color.White.copy(alpha = 0.08f),
                            Color.Transparent
                        ),
                        startY = innerTop,
                        endY = innerTop + innerH * 0.58f
                    )
                    val dotR = innerW * 0.135f
                    val dots = listOf(
                        Triple(innerLeft + innerW * 0.32f, innerTop + innerH * 0.34f, p.primaryAccent),
                        Triple(innerLeft + innerW * 0.68f, innerTop + innerH * 0.34f, p.positiveGreen),
                        Triple(innerLeft + innerW * 0.32f, innerTop + innerH * 0.68f, p.negativeRed),
                        Triple(innerLeft + innerW * 0.68f, innerTop + innerH * 0.68f, p.warningGold)
                    )
                    val dotShadow = if (isLight) p.textPrimary.copy(alpha = 0.20f) else Color.Black.copy(alpha = 0.54f)

                    onDrawBehind {
                        clipPath(outerClipPath) {
                            drawPath(path = topBevelPath, color = topFacetColor)
                            drawPath(path = leftBevelPath, color = leftFacetColor)
                            drawPath(path = rightBevelPath, color = rightFacetColor)
                            drawPath(path = bottomLedgePath, color = bottomFacetColor)
                        }
                        clipPath(innerClipPath) {
                            drawRect(brush = coreBrush, topLeft = Offset(innerLeft, innerTop), size = Size(innerW, innerH))
                            drawCircle(brush = lowerGlowBrush, radius = innerW * 0.75f, center = Offset(w * 0.5f, innerBottom))
                            if (spec.finishMode == TactileFinishMode.LIQUID_GLASS ||
                                spec.finishMode == TactileFinishMode.JEWEL_PRISM
                            ) {
                                drawRect(brush = glassStreakBrush, topLeft = Offset(innerLeft, innerTop), size = Size(innerW, innerH))
                            }
                            dots.forEach { (cx, cy, dotColor) ->
                                drawCircle(color = dotShadow, radius = dotR, center = Offset(cx, cy + dotR * 0.28f))
                                drawCircle(color = dotColor, radius = dotR, center = Offset(cx, cy))
                                drawCircle(
                                    color = Color.White.copy(alpha = 0.72f),
                                    radius = dotR * 0.34f,
                                    center = Offset(cx - dotR * 0.28f, cy - dotR * 0.28f)
                                )
                            }
                            drawPath(path = domePath, brush = domeBrush)
                        }
                        drawRoundRect(
                            color = Color.White.copy(alpha = if (isLight) 0.80f else 0.38f),
                            topLeft = Offset(innerLeft, innerTop),
                            size = Size(innerW, innerH),
                            cornerRadius = CornerRadius((cornerPx * 0.55f).coerceAtLeast(2f), (cornerPx * 0.55f).coerceAtLeast(2f)),
                            style = Stroke(width = 1.dp.toPx())
                        )
                        drawRoundRect(
                            color = if (isLight) p.borderSubtle else p.borderSubtle.copy(alpha = 0.68f),
                            topLeft = Offset.Zero,
                            size = Size(w, h),
                            cornerRadius = CornerRadius(cornerPx, cornerPx),
                            style = Stroke(width = 1.dp.toPx())
                        )
                    }
                }
            }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ActiveThemeStudioHeroCard(
    activeTheme: AppVisualTheme,
    isSystemDark: Boolean,
    totalCount: Int
) {
    val effectiveLight = activeTheme.effectiveIsLight(isSystemDark)
    val spec = activeTheme.tactileSpec()
    val postureText = buildString {
        append(if (effectiveLight) "Light" else "Dark")
        if (activeTheme.followsSystemDarkLight) append(" (Auto OS)")
    }

    Elevated3dCard(
        accentColor = NeonCyan,
        theme = activeTheme,
        modifier = Modifier.testTag("theme_studio_active_hero")
    ) {
        Tactile3dSectionHeader(
            title = "3D AESTHETIC STUDIO ($totalCount)",
            subtitle = "Curated tactile 3D finishes — tap any live preview card to apply",
            iconKind = Mintlayer3dIconKind.THEME_STUDIO_GEM,
            accentColor = NeonCyan,
            titleColor = NeonCyan,
            trailing = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier
                        .appTheme3dGlossPill(
                            containerColor = SurfaceElevated,
                            accentColor = NeonCyan,
                            cornerRadius = AppThemeChipCornerRadius,
                            isSelected = true,
                            theme = activeTheme
                        )
                        .padding(horizontal = 9.dp, vertical = 5.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(NeonCyan)
                    )
                    Text(
                        text = activeTheme.shortTag,
                        color = TextPrimary,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 14.sp,
                        softWrap = true
                    )
                }
            }
        )

        Recessed3dWell(
            containerColor = SurfaceRecessed,
            accentColor = NeonCyan,
            theme = activeTheme,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Theme3dAppIconSwatch(
                    theme = activeTheme,
                    isSystemDark = isSystemDark,
                    iconSize = 48.dp
                )
                Column(
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = activeTheme.displayName,
                        color = TextPrimary,
                        fontFamily = activeTheme.primaryFontFamily(),
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                        softWrap = true
                    )
                    Text(
                        text = activeTheme.aestheticTagline,
                        color = TextSecondary,
                        fontFamily = RobotoMonoFontFamily,
                        fontSize = 14.sp,
                        softWrap = true
                    )
                }
            }
        }

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            HeroSpecBadge(
                text = "Finish: ${activeTheme.styleGroup.displayLabel}",
                textColor = NeonCyan,
                activeTheme = activeTheme
            )
            HeroSpecBadge(
                text = "Mode: $postureText",
                textColor = TextPrimary,
                activeTheme = activeTheme
            )
            HeroSpecBadge(
                text = "Ledge: ${String.format(Locale.US, "%.1fdp", spec.ledgeHeightDp.value)}",
                textColor = TextPrimary,
                activeTheme = activeTheme
            )
            HeroSpecBadge(
                text = "Font: ${activeTheme.fontSummary}",
                textColor = TextPrimary,
                activeTheme = activeTheme
            )
        }
    }
}

@Composable
private fun HeroSpecBadge(
    text: String,
    textColor: Color,
    activeTheme: AppVisualTheme
) {
    Box(
        modifier = Modifier
            .appTheme3dGlossPill(
                containerColor = SurfaceElevated,
                accentColor = NeonCyan,
                cornerRadius = AppThemeChipCornerRadius,
                isSelected = false,
                theme = activeTheme
            )
            .padding(horizontal = 9.dp, vertical = 4.dp)
    ) {
        Text(
            text = text,
            color = textColor,
            fontFamily = RobotoMonoFontFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 14.sp,
            softWrap = true
        )
    }
}

/**
 * Rich, tactile 3D live preview card for one of the curated Top 10 themes.
 * Renders the theme's real 3D bevel surface, specular rim highlight, recessed balance well,
 * and miniature accent CTA pills so users evaluate the exact 3D finish at a glance.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VisualThemeOptionCard(
    theme: AppVisualTheme,
    isSystemDark: Boolean,
    isSelected: Boolean,
    onSelect: () -> Unit
) {
    val p = theme.palette(isSystemDark = isSystemDark)
    val g = theme.geometry()
    val spec = theme.tactileSpec()
    val effectiveLight = theme.effectiveIsLight(isSystemDark)
    val cardShape = RoundedCornerShape(g.cardCorner)
    val chipShape = RoundedCornerShape(g.chipCorner)
    val headingFont = theme.primaryFontFamily()
    val bodyFont = theme.telemetryFontFamily()
    val interactionSource = remember { MutableInteractionSource() }
    val pressProgress = rememberTactilePressProgress(interactionSource)
    val postureTag = when {
        theme.followsSystemDarkLight -> "AUTO ${if (effectiveLight) "LIGHT" else "DARK"}"
        effectiveLight -> "LIGHT"
        else -> "DARK"
    }
    val isChromo = theme.styleGroup == VisualThemeStyleGroup.CHROMOSTEREOPSIS
    val borderWidth = if (isChromo) 1.dp else if (isSelected) g.borderWidth + 0.8.dp else g.borderWidth

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .appThemeTactileSurface(
                shape = cardShape,
                theme = theme,
                accentColor = if (isSelected) p.primaryAccent else Color.Unspecified
            )
            .clip(cardShape)
            .background(p.surface)
            .border(
                width = borderWidth,
                color = if (isSelected) p.primaryAccent else p.borderSubtle,
                shape = cardShape
            )
            .semantics {
                role = Role.RadioButton
                selected = isSelected
            }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onSelect
            )
            .padding(start = 14.dp, end = 14.dp, top = 14.dp, bottom = 16.dp)
            .testTag("theme_option_${theme.name}")
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            // 1. Header Row: 3D Swatch, Title, Finish/Mode & Active Pill
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.align(Alignment.CenterVertically)
                ) {
                    Theme3dAppIconSwatch(
                        theme = theme,
                        isSystemDark = isSystemDark,
                        iconSize = 44.dp
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = theme.displayName,
                            color = p.textPrimary,
                            fontFamily = headingFont,
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp,
                            softWrap = true
                        )
                        Text(
                            text = "${theme.styleGroup.displayLabel} • $postureTag",
                            color = p.textSecondary,
                            fontFamily = bodyFont,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 14.sp,
                            softWrap = true
                        )
                    }
                }

                if (isSelected) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier
                            .align(Alignment.CenterVertically)
                            .clip(chipShape)
                            .appTheme3dGlossPill(
                                containerColor = p.primaryAccent,
                                accentColor = p.primaryAccent,
                                cornerRadius = g.chipCorner,
                                isSelected = true,
                                theme = theme,
                                pressProgressProvider = { pressProgress.value }
                            )
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                            .testTag("theme_selected_badge_${theme.name}")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Check,
                            contentDescription = "Active Theme",
                            tint = p.onPrimaryAccent,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "ACTIVE",
                            color = p.onPrimaryAccent,
                            fontFamily = bodyFont,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 14.sp,
                            softWrap = true
                        )
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterVertically)
                            .clip(chipShape)
                            .appTheme3dGlossPill(
                                containerColor = p.surfaceElevated,
                                accentColor = p.primaryAccent,
                                cornerRadius = g.chipCorner,
                                isSelected = false,
                                theme = theme,
                                pressProgressProvider = { pressProgress.value }
                            )
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = "PREVIEW",
                            color = p.primaryAccent,
                            fontFamily = bodyFont,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                            softWrap = true
                        )
                    }
                }
            }

            // 2. Live 3D Miniature UI Stage (Recessed Balance Well + Live Tactile Accent Pills)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(g.subCardCorner))
                    .appTheme3dSunkenWell(
                        containerColor = p.surfaceRecessed,
                        accentColor = p.primaryAccent,
                        cornerRadius = g.subCardCorner,
                        theme = theme
                    )
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text(
                            text = "VAULT BALANCE",
                            color = p.textMuted,
                            fontFamily = bodyFont,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                            softWrap = true
                        )
                        Text(
                            text = "42,850 ML",
                            color = p.textPrimary,
                            fontFamily = headingFont,
                            fontWeight = FontWeight.Black,
                            fontSize = 18.sp,
                            style = TextStyle(fontFeatureSettings = TABULAR_NUMERALS_FEATURE_SETTINGS),
                            softWrap = true
                        )
                    }
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterVertically)
                            .clip(chipShape)
                            .appTheme3dGlossPill(
                                containerColor = p.positiveSubdued,
                                accentColor = p.positiveGreen,
                                cornerRadius = g.chipCorner,
                                isSelected = false,
                                theme = theme
                            )
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = "+14.2% APY",
                            color = p.positiveGreen,
                            fontFamily = bodyFont,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                            style = TextStyle(fontFeatureSettings = TABULAR_NUMERALS_FEATURE_SETTINGS),
                            softWrap = true
                        )
                    }
                }

                // Live 3D Tactile Accent Pills demonstrating bevel, specular rim & chromatic bounce
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .clip(chipShape)
                            .appTheme3dGlossPill(
                                containerColor = p.primaryAccent,
                                accentColor = p.primaryAccent,
                                cornerRadius = g.chipCorner,
                                isSelected = true,
                                theme = theme
                            )
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = "SEND",
                            color = p.onPrimaryAccent,
                            fontFamily = bodyFont,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 14.sp,
                            softWrap = true
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(chipShape)
                            .appTheme3dGlossPill(
                                containerColor = p.surfaceElevated,
                                accentColor = p.positiveGreen,
                                cornerRadius = g.chipCorner,
                                isSelected = false,
                                theme = theme
                            )
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = "STAKE",
                            color = p.positiveGreen,
                            fontFamily = bodyFont,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                            softWrap = true
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(chipShape)
                            .appTheme3dGlossPill(
                                containerColor = p.surfaceElevated,
                                accentColor = if (isChromo) p.borderSubtle else p.warningGold,
                                cornerRadius = g.chipCorner,
                                isSelected = false,
                                theme = theme
                            )
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = "SWAP",
                            color = if (isChromo) p.textPrimary else p.warningGold,
                            fontFamily = bodyFont,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                            softWrap = true
                        )
                    }
                }
            }

            // 3. Concise Craft Metadata (Zero Clutter)
            Text(
                text = theme.description,
                color = p.textSecondary,
                fontFamily = bodyFont,
                fontSize = 14.sp,
                lineHeight = 19.sp,
                softWrap = true
            )

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "Font: ${theme.fontSummary}",
                    color = p.textMuted,
                    fontFamily = bodyFont,
                    fontWeight = FontWeight.Medium,
                    fontSize = 14.sp,
                    softWrap = true
                )
                Text(
                    text = "•",
                    color = p.borderSubtle,
                    fontFamily = bodyFont,
                    fontSize = 14.sp
                )
                Text(
                    text = "Bevel ${g.cardCorner.value.toInt()}dp • Ledge ${String.format(Locale.US, "%.1fdp", spec.ledgeHeightDp.value)}",
                    color = p.primaryAccent,
                    fontFamily = bodyFont,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp,
                    softWrap = true
                )
            }
        }
    }
}
