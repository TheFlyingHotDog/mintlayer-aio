package com.example.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.example.data.model.AppVisualTheme
import com.example.data.model.VisualThemeStyleGroup

fun buildColorSchemeForTheme(
    theme: AppVisualTheme,
    isSystemDark: Boolean = ActiveVisualThemeState.isSystemDark,
    dynamicDark: VisualThemePalette? = ActiveVisualThemeState.dynamicDarkPalette,
    dynamicLight: VisualThemePalette? = ActiveVisualThemeState.dynamicLightPalette
): ColorScheme {
    val p = theme.palette(
        isSystemDark = isSystemDark,
        dynamicDark = dynamicDark,
        dynamicLight = dynamicLight
    )
    return if (theme.effectiveIsLight(isSystemDark)) {
        lightColorScheme(
            primary = p.primaryAccent,
            onPrimary = p.onPrimaryAccent,
            primaryContainer = p.primarySubdued,
            onPrimaryContainer = p.primaryAccent,
            secondary = p.positiveGreen,
            onSecondary = p.onPositiveGreen,
            secondaryContainer = p.positiveSubdued,
            onSecondaryContainer = p.positiveGreen,
            tertiary = p.warningGold,
            onTertiary = p.onWarningGold,
            tertiaryContainer = p.warningSubdued,
            onTertiaryContainer = p.warningGold,
            background = p.background,
            onBackground = p.textPrimary,
            surface = p.surface,
            onSurface = p.textPrimary,
            surfaceVariant = p.surfaceElevated,
            onSurfaceVariant = p.textSecondary,
            surfaceContainer = p.surfaceHighlight,
            outline = p.borderSubtle,
            error = p.negativeRed,
            onError = Color.White,
            errorContainer = p.negativeSubdued,
            onErrorContainer = p.negativeRed
        )
    } else {
        val baseDark = darkColorScheme(
            primary = p.primaryAccent,
            onPrimary = p.onPrimaryAccent,
            primaryContainer = p.primarySubdued,
            onPrimaryContainer = p.primaryAccent,
            secondary = p.positiveGreen,
            onSecondary = p.onPositiveGreen,
            secondaryContainer = p.positiveSubdued,
            onSecondaryContainer = p.positiveGreen,
            tertiary = p.warningGold,
            onTertiary = p.onWarningGold,
            tertiaryContainer = p.warningSubdued,
            onTertiaryContainer = p.warningGold,
            background = p.background,
            onBackground = p.textPrimary,
            surface = p.surface,
            onSurface = p.textPrimary,
            surfaceVariant = p.surfaceElevated,
            onSurfaceVariant = p.textSecondary,
            surfaceContainer = p.surfaceHighlight,
            outline = p.borderSubtle,
            error = p.negativeRed,
            onError = Color.White,
            errorContainer = p.negativeSubdued,
            onErrorContainer = p.negativeRed
        )
        if (theme.isChromostereopsis()) {
            baseDark.copy(outlineVariant = p.borderSubtle)
        } else {
            baseDark
        }
    }
}

fun buildShapesForTheme(theme: AppVisualTheme): Shapes {
    val g = theme.geometry()
    return Shapes(
        extraSmall = RoundedCornerShape(g.chipCorner),
        small = RoundedCornerShape(g.subCardCorner),
        medium = RoundedCornerShape(g.cardCorner),
        large = RoundedCornerShape(g.dialogCorner),
        extraLarge = RoundedCornerShape(g.dialogCorner)
    )
}

/**
 * Cached 3D glossy dome, dual-radial liquid glass aurora, jewel prism halo, or true #000000 AMOLED /
 * chromostereopsis backdrop tailored across the curated 10 visual themes.
 */
fun Modifier.visualThemeAtmosphereBackdrop(theme: AppVisualTheme): Modifier = this.drawWithCache {
    val palette = theme.palette()
    val isLight = theme.effectiveIsLight()
    val w = size.width.coerceAtLeast(1f)
    val h = size.height.coerceAtLeast(1f)
    val minDim = size.minDimension.coerceAtLeast(1f)

    val topGlowRadius = (minDim * 0.86f).coerceAtLeast(1f)
    val bottomGlowRadius = (minDim * 0.74f).coerceAtLeast(1f)
    val topSpotlightCenter = Offset(w * 0.5f, -h * 0.04f)
    val glassTopLeftCenter = Offset(w * 0.16f, h * 0.10f)
    val glassBottomRightCenter = Offset(w * 0.86f, h * 0.84f)

    val topSkylightBrush = Brush.verticalGradient(
        colors = listOf(
            if (isLight) Color.White.copy(alpha = 0.72f) else palette.primaryAccent.copy(alpha = 0.12f),
            Color.Transparent
        ),
        startY = 0f,
        endY = (h * 0.32f).coerceAtLeast(1f)
    )
    val overheadDomeBrush = Brush.radialGradient(
        colors = listOf(
            palette.primaryAccent.copy(alpha = if (isLight) 0.12f else 0.15f),
            Color.Transparent
        ),
        center = topSpotlightCenter,
        radius = topGlowRadius
    )
    val glassAuroraPrimaryBrush = Brush.radialGradient(
        colors = listOf(
            palette.primaryAccent.copy(alpha = if (isLight) 0.14f else 0.16f),
            Color.Transparent
        ),
        center = glassTopLeftCenter,
        radius = topGlowRadius
    )
    val glassAuroraSecondaryBrush = Brush.radialGradient(
        colors = listOf(
            palette.purpleAccent.copy(alpha = if (isLight) 0.10f else 0.14f),
            Color.Transparent
        ),
        center = glassBottomRightCenter,
        radius = bottomGlowRadius
    )

    onDrawBehind {
        drawRect(color = palette.background)
        when {
            // True #000000 AMOLED Chrome Glass & Chromostereopsis 3D Depth (keep pure pitch-black background unlit)
            (theme.styleGroup == VisualThemeStyleGroup.OLED_CHROME && !isLight) ||
                theme.styleGroup == VisualThemeStyleGroup.CHROMOSTEREOPSIS -> Unit

            // Light Crystal, Pearl Enamel, Opal & Solar Quartz: Studio Skylight + Soft Prism Halo
            isLight -> {
                drawRect(brush = topSkylightBrush)
                drawCircle(
                    brush = glassAuroraPrimaryBrush,
                    radius = topGlowRadius,
                    center = glassTopLeftCenter
                )
            }

            // System Dynamic & Liquid Glass: Dual-Radial Frosted Refraction Glow
            theme.styleGroup == VisualThemeStyleGroup.SYSTEM ||
                theme.styleGroup == VisualThemeStyleGroup.LIQUID_GLASS -> {
                drawCircle(
                    brush = glassAuroraPrimaryBrush,
                    radius = topGlowRadius,
                    center = glassTopLeftCenter
                )
                drawCircle(
                    brush = glassAuroraSecondaryBrush,
                    radius = bottomGlowRadius,
                    center = glassBottomRightCenter
                )
            }

            // Jewel Prism: Overhead Gem Spotlight + Chromatic Bottom Bounce
            theme.styleGroup == VisualThemeStyleGroup.JEWEL_PRISM -> {
                drawCircle(
                    brush = overheadDomeBrush,
                    radius = topGlowRadius,
                    center = topSpotlightCenter
                )
                drawCircle(
                    brush = glassAuroraSecondaryBrush,
                    radius = bottomGlowRadius,
                    center = glassBottomRightCenter
                )
            }

            // Glossy Enamel: Overhead Showroom Dome Illumination
            else -> {
                drawCircle(
                    brush = overheadDomeBrush,
                    radius = topGlowRadius,
                    center = topSpotlightCenter
                )
            }
        }
    }
}

@Composable
fun MyApplicationTheme(
    visualTheme: AppVisualTheme = ActiveVisualThemeState.currentTheme,
    isSystemDarkOverride: Boolean? = null,
    content: @Composable () -> Unit
) {
    val systemDark = isSystemDarkOverride ?: isSystemInDarkTheme()
    val context = LocalContext.current

    val dynamicDark = remember(context, systemDark) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching {
                buildDynamicVisualPaletteFromM3(dynamicDarkColorScheme(context), isLight = false)
            }.getOrNull()
        } else {
            null
        }
    }
    val dynamicLight = remember(context, systemDark) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching {
                buildDynamicVisualPaletteFromM3(dynamicLightColorScheme(context), isLight = true)
            }.getOrNull()
        } else {
            null
        }
    }

    ActiveVisualThemeState.isSystemDark = systemDark
    ActiveVisualThemeState.dynamicDarkPalette = dynamicDark
    ActiveVisualThemeState.dynamicLightPalette = dynamicLight
    ActiveVisualThemeState.currentTheme = visualTheme

    val colorScheme = remember(visualTheme, systemDark, dynamicDark, dynamicLight) {
        buildColorSchemeForTheme(
            theme = visualTheme,
            isSystemDark = systemDark,
            dynamicDark = dynamicDark,
            dynamicLight = dynamicLight
        )
    }
    val shapes = remember(visualTheme) { buildShapesForTheme(visualTheme) }
    val typography = remember(visualTheme, systemDark, dynamicDark, dynamicLight) {
        buildAppTypography(visualTheme)
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val activityContext = view.context
            if (activityContext is Activity) {
                val window = activityContext.window
                val effectiveLight = visualTheme.effectiveIsLight(systemDark)
                val scrimArgb = visualTheme.palette(
                    isSystemDark = systemDark,
                    dynamicDark = dynamicDark,
                    dynamicLight = dynamicLight
                ).surface.toArgb()
                @Suppress("DEPRECATION")
                window.statusBarColor = scrimArgb
                @Suppress("DEPRECATION")
                window.navigationBarColor = scrimArgb
                val insetsController = WindowCompat.getInsetsController(window, view)
                insetsController.isAppearanceLightStatusBars = effectiveLight
                insetsController.isAppearanceLightNavigationBars = effectiveLight
            }
        }
    }

    CompositionLocalProvider(LocalAppVisualTheme provides visualTheme) {
        MaterialTheme(
            colorScheme = colorScheme,
            shapes = shapes,
            typography = typography,
            content = content
        )
    }
}
