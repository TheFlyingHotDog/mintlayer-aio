package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.AppVisualTheme
import com.example.data.model.VisualThemeStyleGroup
import com.example.ui.theme.ActiveVisualThemeState
import com.example.ui.theme.AppThemeBorderWidth
import com.example.ui.theme.AppThemeChipCornerRadius
import com.example.ui.theme.AppThemeFlushCardShape
import com.example.ui.theme.AppThemeSubCardCornerRadius
import com.example.ui.theme.AppThemeSubCardShape
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.OnAccentPrimary
import com.example.ui.theme.RobotoMonoFontFamily
import com.example.ui.theme.SurfaceDark
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.TactileFinishMode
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

private enum class ThemeStudioFilter(val labelPrefix: String) {
    ALL("All"),
    SYSTEM("System"),
    GLOSSY_ENAMEL("Glossy"),
    LIQUID_GLASS("Glass"),
    JEWEL_PRISM("Jewel"),
    OLED_CHROME("Chrome"),
    CHROMOSTEREOPSIS("3D Depth (Chromo)"),
    DARK("Dark"),
    LIGHT("Light")
}

/**
 * Dedicated full-screen 3D Glossy, Liquid Glass & Chromostereopsis UI Aesthetic Studio workspace
 * (50 themes opened from the Top Bar Palette icon).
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
        contentPadding = PaddingValues(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(0.dp)
    ) {
        item(key = "active_theme_hero") {
            ActiveThemeStudioHeroCard(
                activeTheme = activeTheme,
                isSystemDark = isSystemDark,
                totalCount = allThemes.size
            )
        }

        item(key = "posture_filter_bar") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .appTheme3dSunkenWell(
                        containerColor = SurfaceElevated,
                        accentColor = NeonCyan,
                        cornerRadius = 0.dp,
                        theme = activeTheme
                    )
            ) {
                FlowRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 8.dp)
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
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .heightIn(min = 48.dp)
                                .clip(AppThemeSubCardShape)
                                .appTheme3dGlossPill(
                                    containerColor = if (isSelected) NeonCyan else SurfaceDark,
                                    accentColor = NeonCyan,
                                    cornerRadius = AppThemeSubCardCornerRadius,
                                    isSelected = isSelected,
                                    theme = activeTheme
                                )
                                .semantics {
                                    role = Role.Tab
                                    selected = isSelected
                                }
                                .clickable { selectedFilter = filter }
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                                .testTag("theme_filter_${filter.name}")
                        ) {
                            Text(
                                text = "${filter.labelPrefix} ($count)",
                                color = if (isSelected) OnAccentPrimary else TextPrimary,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                softWrap = true
                            )
                        }
                    }
                }
                HorizontalDivider(color = BorderSubtle, thickness = 0.5.dp)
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
    val isChromoActive = activeTheme.styleGroup == VisualThemeStyleGroup.CHROMOSTEREOPSIS
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xFF000000))
            .border(
                width = 1.dp,
                color = if (isChromoActive) BorderSubtle else BorderSubtle.copy(alpha = 0.7f),
                shape = RectangleShape
            )
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .testTag("theme_section_chromostereopsis"),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Text(
            text = "3D Depth (Chromo) ($count)",
            color = Color(0xFFFFFFFF),
            fontFamily = RobotoMonoFontFamily,
            fontWeight = FontWeight.ExtraBold,
            fontSize = 15.sp,
            softWrap = true
        )
        Text(
            text = "Pure #000000 optical depth: Pop foreground highlights float above Recede 1dp card outlines with crisp white financial text.",
            color = Color(0xFFB8C0CC),
            fontFamily = RobotoMonoFontFamily,
            fontSize = 14.sp,
            lineHeight = 19.sp,
            softWrap = true
        )
    }
}

/**
 * Sharp 4-Sided Mitered 3D Beveled Square Swatch (zero squircle rounding).
 * Renders 4 physical trapezoidal 3D bevel facets (bright sunlit top facet, side-lit left facet,
 * shaded right facet, deep extruded bottom ledge facet) framing an inner glossy/liquid-glass
 * square plate with 4 raised 3D jewel emblem dots.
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

    Canvas(
        modifier = modifier.size(iconSize)
    ) {
        val w = size.width
        val h = size.height
        if (spec.finishMode == TactileFinishMode.CHROMOSTEREOPSIS) {
            // Optical Chromostereopsis 3D Depth Swatch:
            // Pure #000000 field + #050508 card plate framed by Recede depth rings,
            // optically separated by pure black from the floating Pop foreground diamond.
            drawRect(color = Color(0xFF000000), topLeft = Offset.Zero, size = Size(w, h))
            val outerStroke = 2.dp.toPx()
            val innerInset = (minOf(w, h) * 0.14f).coerceAtLeast(4.dp.toPx())
            drawRect(
                color = p.surface,
                topLeft = Offset(outerStroke, outerStroke),
                size = Size((w - outerStroke * 2f).coerceAtLeast(1f), (h - outerStroke * 2f).coerceAtLeast(1f))
            )
            drawRect(
                color = p.borderSubtle,
                topLeft = Offset(outerStroke * 0.5f, outerStroke * 0.5f),
                size = Size((w - outerStroke).coerceAtLeast(1f), (h - outerStroke).coerceAtLeast(1f)),
                style = Stroke(width = outerStroke)
            )
            drawRect(
                color = p.purpleAccent.copy(alpha = 0.78f),
                topLeft = Offset(innerInset, innerInset),
                size = Size((w - innerInset * 2f).coerceAtLeast(1f), (h - innerInset * 2f).coerceAtLeast(1f)),
                style = Stroke(width = 1.dp.toPx())
            )
            // Pure #000000 channel behind Pop emblem so Pop and Recede never directly collide
            val cx = w * 0.5f
            val cy = h * 0.5f
            val voidRadius = minOf(w, h) * 0.30f
            drawCircle(color = Color(0xFF000000), radius = voidRadius, center = Offset(cx, cy))
            val diamondR = minOf(w, h) * 0.22f
            val diamondPath = Path().apply {
                moveTo(cx, cy - diamondR)
                lineTo(cx + diamondR, cy)
                lineTo(cx, cy + diamondR)
                lineTo(cx - diamondR, cy)
                close()
            }
            drawPath(path = diamondPath, color = p.primaryAccent)
            drawCircle(
                color = Color(0xFFFFFFFF),
                radius = diamondR * 0.28f,
                center = Offset(cx, cy)
            )
            return@Canvas
        }
        val bevel = (minOf(w, h) * 0.145f).coerceAtLeast(4.dp.toPx())
        val innerLeft = bevel
        val innerTop = bevel
        val innerRight = (w - bevel).coerceAtLeast(innerLeft + 2f)
        val innerBottom = (h - bevel).coerceAtLeast(innerTop + 2f)
        val innerW = innerRight - innerLeft
        val innerH = innerBottom - innerTop

        val topBevelPath = Path().apply {
            moveTo(0f, 0f)
            lineTo(w, 0f)
            lineTo(innerRight, innerTop)
            lineTo(innerLeft, innerTop)
            close()
        }
        val leftBevelPath = Path().apply {
            moveTo(0f, 0f)
            lineTo(innerLeft, innerTop)
            lineTo(innerLeft, innerBottom)
            lineTo(0f, h)
            close()
        }
        val rightBevelPath = Path().apply {
            moveTo(w, 0f)
            lineTo(w, h)
            lineTo(innerRight, innerBottom)
            lineTo(innerRight, innerTop)
            close()
        }
        val bottomLedgePath = Path().apply {
            moveTo(0f, h)
            lineTo(innerLeft, innerBottom)
            lineTo(innerRight, innerBottom)
            lineTo(w, h)
            close()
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

        // Draw 4 mitered 3D square bevel facets
        drawPath(path = topBevelPath, color = topFacetColor)
        drawPath(path = leftBevelPath, color = leftFacetColor)
        drawPath(path = rightBevelPath, color = rightFacetColor)
        drawPath(path = bottomLedgePath, color = bottomFacetColor)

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

        val innerPlatePath = Path().apply {
            addRect(Rect(innerLeft, innerTop, innerRight, innerBottom))
        }

        clipPath(innerPlatePath) {
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(coreTop, p.surfaceElevated, coreBottom),
                    startY = innerTop,
                    endY = innerBottom
                ),
                topLeft = Offset(innerLeft, innerTop),
                size = Size(innerW, innerH)
            )

            // Ambient lower jewel glow
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        p.primaryAccent.copy(alpha = if (isLight) 0.32f else 0.48f),
                        Color.Transparent
                    ),
                    center = Offset(w * 0.5f, innerBottom),
                    radius = innerW * 0.75f
                ),
                radius = innerW * 0.75f,
                center = Offset(w * 0.5f, innerBottom)
            )

            // Medium diagonal liquid-glass / jewel refraction streak
            if (spec.finishMode == TactileFinishMode.LIQUID_GLASS ||
                spec.finishMode == TactileFinishMode.JEWEL_PRISM
            ) {
                drawRect(
                    brush = Brush.linearGradient(
                        colorStops = arrayOf(
                            0.0f to Color.White.copy(alpha = 0.22f),
                            0.32f to Color.Transparent,
                            0.52f to p.primaryAccent.copy(alpha = 0.19f),
                            0.72f to Color.Transparent,
                            1.0f to p.purpleAccent.copy(alpha = 0.17f)
                        ),
                        start = Offset(innerLeft, innerTop),
                        end = Offset(innerRight, innerBottom)
                    ),
                    topLeft = Offset(innerLeft, innerTop),
                    size = Size(innerW, innerH)
                )
            }

            // 2x2 raised 3D jewel color dots with specular glints
            val dotR = innerW * 0.135f
            val cx1 = innerLeft + innerW * 0.32f
            val cx2 = innerLeft + innerW * 0.68f
            val cy1 = innerTop + innerH * 0.34f
            val cy2 = innerTop + innerH * 0.68f
            val dots = listOf(
                Triple(cx1, cy1, p.primaryAccent),
                Triple(cx2, cy1, p.positiveGreen),
                Triple(cx1, cy2, p.negativeRed),
                Triple(cx2, cy2, p.warningGold)
            )
            dots.forEach { (cx, cy, dotColor) ->
                drawCircle(
                    color = Color.Black.copy(alpha = if (isLight) 0.22f else 0.55f),
                    radius = dotR,
                    center = Offset(cx, cy + dotR * 0.28f)
                )
                drawCircle(color = dotColor, radius = dotR, center = Offset(cx, cy))
                drawCircle(
                    color = Color.White.copy(alpha = 0.72f),
                    radius = dotR * 0.34f,
                    center = Offset(cx - dotR * 0.28f, cy - dotR * 0.28f)
                )
            }

            // Medium top-half 3D gloss dome on the inner plate
            val domePath = Path().apply {
                moveTo(innerLeft, innerTop)
                lineTo(innerRight, innerTop)
                lineTo(innerRight, innerTop + innerH * 0.38f)
                quadraticTo(w * 0.5f, innerTop + innerH * 0.58f, innerLeft, innerTop + innerH * 0.44f)
                close()
            }
            drawPath(
                path = domePath,
                brush = Brush.verticalGradient(
                    colors = listOf(
                        Color.White.copy(alpha = if (isLight) 0.44f else 0.28f),
                        Color.White.copy(alpha = 0.08f),
                        Color.Transparent
                    ),
                    startY = innerTop,
                    endY = innerTop + innerH * 0.58f
                )
            )
        }

        // Crisp inner bevel ridge + sharp outer 90-degree square edge
        drawRect(
            color = Color.White.copy(alpha = if (isLight) 0.80f else 0.42f),
            topLeft = Offset(innerLeft, innerTop),
            size = Size(innerW, innerH),
            style = Stroke(width = 1.dp.toPx())
        )
        drawRect(
            color = if (isLight) p.borderSubtle else Color.Black.copy(alpha = 0.78f),
            topLeft = Offset.Zero,
            size = Size(w, h),
            style = Stroke(width = 1.dp.toPx())
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ActiveThemeStudioHeroCard(
    activeTheme: AppVisualTheme,
    isSystemDark: Boolean,
    totalCount: Int
) {
    val effectiveLight = activeTheme.effectiveIsLight(isSystemDark)
    val postureText = buildString {
        append(if (effectiveLight) "Mode: Light" else "Mode: Dark")
        if (activeTheme.followsSystemDarkLight) {
            append(" (Auto OS)")
        }
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .appThemeTactileSurface(shape = AppThemeFlushCardShape, theme = activeTheme)
            .testTag("theme_studio_active_hero"),
        shape = AppThemeFlushCardShape,
        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        border = CardDefaults.outlinedCardBorder().copy(
            width = AppThemeBorderWidth,
            brush = SolidColor(
                if (activeTheme.styleGroup == VisualThemeStyleGroup.CHROMOSTEREOPSIS) {
                    NeonCyan
                } else {
                    NeonCyan.copy(alpha = 0.7f)
                }
            )
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 14.dp, top = 14.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.align(Alignment.CenterVertically)
                ) {
                    Icon(
                        imageVector = Icons.Default.Palette,
                        contentDescription = null,
                        tint = NeonCyan,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = "3D AESTHETIC STUDIO ($totalCount)",
                        style = MaterialTheme.typography.titleSmall,
                        color = NeonCyan,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 15.sp,
                        softWrap = true
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier
                        .align(Alignment.CenterVertically)
                        .appTheme3dGlossPill(
                            containerColor = SurfaceElevated,
                            accentColor = NeonCyan,
                            cornerRadius = AppThemeChipCornerRadius,
                            isSelected = true,
                            theme = activeTheme
                        )
                        .padding(horizontal = 9.dp, vertical = 4.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(9.dp)
                            .clip(CircleShape)
                            .background(NeonCyan)
                    )
                    Text(
                        text = "ACTIVE: ${activeTheme.shortTag}",
                        color = TextPrimary,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        softWrap = true
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Theme3dAppIconSwatch(
                    theme = activeTheme,
                    isSystemDark = isSystemDark,
                    iconSize = 46.dp
                )
                Column(
                    verticalArrangement = Arrangement.spacedBy(2.dp),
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

            Text(
                text = "Tap any of the $totalCount sculpted 3D glossy enamel, liquid-glass, and chromostereopsis 3D depth themes below to apply live.",
                color = TextSecondary,
                fontFamily = RobotoMonoFontFamily,
                fontSize = 14.sp,
                lineHeight = 19.sp,
                softWrap = true
            )

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                HeroSpecBadge(
                    text = "Finish: ${activeTheme.styleGroup.displayLabel}",
                    textColor = NeonCyan,
                    activeTheme = activeTheme
                )
                HeroSpecBadge(
                    text = postureText,
                    textColor = TextPrimary,
                    activeTheme = activeTheme
                )
                HeroSpecBadge(
                    text = "Shape: ${activeTheme.shapeSummary}",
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
            .padding(horizontal = 8.dp, vertical = 4.dp)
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
    val effectiveLight = theme.effectiveIsLight(isSystemDark)
    val optionShape = RectangleShape
    val optionChipShape = RoundedCornerShape(g.chipCorner)
    val headingFont = theme.primaryFontFamily()
    val bodyFont = theme.telemetryFontFamily()
    val postureTag = if (theme.followsSystemDarkLight) {
        "AUTO ${if (effectiveLight) "LIGHT" else "DARK"}"
    } else if (effectiveLight) {
        "LIGHT"
    } else {
        "DARK"
    }

    val optionBorderWidth = if (theme.styleGroup == VisualThemeStyleGroup.CHROMOSTEREOPSIS) {
        1.dp
    } else if (isSelected) {
        g.borderWidth + 0.8.dp
    } else {
        g.borderWidth
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .heightIn(min = 64.dp)
            .appThemeTactileSurface(shape = optionShape, theme = theme)
            .clip(optionShape)
            .background(p.surface)
            .border(
                width = optionBorderWidth,
                color = if (isSelected) p.primaryAccent else p.borderSubtle,
                shape = optionShape
            )
            .semantics {
                role = Role.RadioButton
                selected = isSelected
            }
            .clickable { onSelect() }
            .padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 15.dp)
            .testTag("theme_option_${theme.name}")
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.align(Alignment.CenterVertically)
                ) {
                    Theme3dAppIconSwatch(
                        theme = theme,
                        isSystemDark = isSystemDark,
                        iconSize = 42.dp
                    )

                    Text(
                        text = theme.displayName,
                        color = p.textPrimary,
                        fontFamily = headingFont,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                        softWrap = true
                    )
                }

                if (isSelected) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier
                            .align(Alignment.CenterVertically)
                            .clip(optionChipShape)
                            .appTheme3dGlossPill(
                                containerColor = p.primaryAccent,
                                accentColor = p.primaryAccent,
                                cornerRadius = g.chipCorner,
                                isSelected = true,
                                theme = theme
                            )
                            .padding(horizontal = 9.dp, vertical = 4.dp)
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
                            .clip(optionChipShape)
                            .appTheme3dGlossPill(
                                containerColor = p.surfaceElevated,
                                accentColor = p.primaryAccent,
                                cornerRadius = g.chipCorner,
                                isSelected = false,
                                theme = theme
                            )
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = "${theme.styleGroup.displayLabel.uppercase()} • $postureTag",
                            color = p.textSecondary,
                            fontFamily = bodyFont,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                            softWrap = true
                        )
                    }
                }
            }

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
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .clip(optionChipShape)
                        .appTheme3dGlossPill(
                            containerColor = p.surfaceElevated,
                            accentColor = p.primaryAccent,
                            cornerRadius = g.chipCorner,
                            isSelected = false,
                            theme = theme
                        )
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = "Finish: ${theme.styleGroup.displayLabel}",
                        color = p.primaryAccent,
                        fontFamily = bodyFont,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.sp,
                        softWrap = true
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(optionChipShape)
                        .appTheme3dGlossPill(
                            containerColor = p.surfaceElevated,
                            accentColor = p.primaryAccent,
                            cornerRadius = g.chipCorner,
                            isSelected = false,
                            theme = theme
                        )
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = "Shape: ${theme.shapeSummary}",
                        color = p.textPrimary,
                        fontFamily = bodyFont,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.sp,
                        softWrap = true
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(optionChipShape)
                        .appTheme3dGlossPill(
                            containerColor = p.surfaceElevated,
                            accentColor = p.primaryAccent,
                            cornerRadius = g.chipCorner,
                            isSelected = false,
                            theme = theme
                        )
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = "Font: ${theme.fontSummary}",
                        color = p.textPrimary,
                        fontFamily = bodyFont,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.sp,
                        softWrap = true
                    )
                }
            }
        }
    }
}
