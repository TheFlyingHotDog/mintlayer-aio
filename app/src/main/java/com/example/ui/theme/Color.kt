package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.data.model.AppVisualTheme
import com.example.data.model.VisualThemeStyleGroup

data class VisualThemePalette(
    val background: Color,
    val surface: Color,
    val surfaceElevated: Color,
    val surfaceHighlight: Color,
    val surfaceRecessed: Color,
    val borderSubtle: Color,
    val primaryAccent: Color,
    val primarySubdued: Color,
    val onPrimaryAccent: Color,
    val positiveGreen: Color,
    val positiveSubdued: Color,
    val onPositiveGreen: Color,
    val negativeRed: Color,
    val negativeSubdued: Color,
    val warningGold: Color,
    val warningSubdued: Color,
    val onWarningGold: Color,
    val purpleAccent: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val chartGridLine: Color
)

data class VisualThemeGeometry(
    val cardCorner: Dp,
    val subCardCorner: Dp,
    val chipCorner: Dp,
    val navPillCorner: Dp,
    val dialogCorner: Dp,
    val borderWidth: Dp
)

fun AppVisualTheme.isChromostereopsis(): Boolean {
    return styleGroup == VisualThemeStyleGroup.CHROMOSTEREOPSIS
}

fun AppVisualTheme.effectiveIsLight(
    isSystemDark: Boolean = ActiveVisualThemeState.isSystemDark
): Boolean {
    return if (followsSystemDarkLight) !isSystemDark else isLight
}

fun AppVisualTheme.palette(
    isSystemDark: Boolean = ActiveVisualThemeState.isSystemDark,
    dynamicDark: VisualThemePalette? = ActiveVisualThemeState.dynamicDarkPalette,
    dynamicLight: VisualThemePalette? = ActiveVisualThemeState.dynamicLightPalette
): VisualThemePalette = when (this) {
    // 1. System Dynamic 3D Glass
    AppVisualTheme.SYSTEM_AUTO -> {
        if (isSystemDark) {
            dynamicDark ?: SystemAdaptiveDarkPalette
        } else {
            dynamicLight ?: SystemAdaptiveLightPalette
        }
    }

    // 2–3. OLED 3D Chrome & Mirror Glass
    AppVisualTheme.OLED_MINT_CHROME -> OledMintChromePalette
    AppVisualTheme.OLED_LIQUID_GOLD -> OledLiquidGoldPalette

    // 4–5. Liquid Glass 3D (Dark & Light)
    AppVisualTheme.AURORA_BOREALIS_PANE -> AuroraBorealisPanePalette
    AppVisualTheme.DIAMOND_ICE_CRYSTAL -> DiamondIceCrystalPalette

    // 6–7. Glossy Enamel 3D (Dark & Light)
    AppVisualTheme.COBALT_LACQUER_DOME -> CobaltLacquerDomePalette
    AppVisualTheme.MINT_MILK_ENAMEL -> MintMilkEnamelPalette

    // 8. Jewel Prism 3D
    AppVisualTheme.AMETHYST_GEODE_GLOSS -> AmethystGeodeGlossPalette

    // 9–10. Chromostereopsis (3D Optical Depth)
    AppVisualTheme.CHROMO_CLASSIC_RED_BLUE -> ChromoClassicRedBluePalette
    AppVisualTheme.CHROMO_SOLAR_ULTRAVIOLET -> ChromoSolarUltravioletPalette
}

fun AppVisualTheme.geometry(): VisualThemeGeometry = when (this) {
    // Cushioned 14dp 3D Glass & Jewel Prism Themes
    AppVisualTheme.AURORA_BOREALIS_PANE,
    AppVisualTheme.AMETHYST_GEODE_GLOSS -> VisualThemeGeometry(
        cardCorner = 14.dp,
        subCardCorner = 10.dp,
        chipCorner = 8.dp,
        navPillCorner = 12.dp,
        dialogCorner = 16.dp,
        borderWidth = 1.4.dp
    )

    // Sculpted 13dp 3D Enamel & Crystal Glass Themes
    AppVisualTheme.COBALT_LACQUER_DOME,
    AppVisualTheme.DIAMOND_ICE_CRYSTAL -> VisualThemeGeometry(
        cardCorner = 13.dp,
        subCardCorner = 10.dp,
        chipCorner = 8.dp,
        navPillCorner = 12.dp,
        dialogCorner = 16.dp,
        borderWidth = 1.35.dp
    )

    // Precision 12dp Tactile 3D Enamel, System Glass & OLED Chrome Themes
    AppVisualTheme.SYSTEM_AUTO,
    AppVisualTheme.MINT_MILK_ENAMEL,
    AppVisualTheme.OLED_MINT_CHROME,
    AppVisualTheme.OLED_LIQUID_GOLD -> VisualThemeGeometry(
        cardCorner = 12.dp,
        subCardCorner = 9.dp,
        chipCorner = 8.dp,
        navPillCorner = 12.dp,
        dialogCorner = 15.dp,
        borderWidth = 1.35.dp
    )

    // Crisp 12dp Chromostereopsis Optical Depth Themes (1dp Recede/Pop borders)
    AppVisualTheme.CHROMO_CLASSIC_RED_BLUE,
    AppVisualTheme.CHROMO_SOLAR_ULTRAVIOLET -> VisualThemeGeometry(
        cardCorner = 12.dp,
        subCardCorner = 9.dp,
        chipCorner = 7.dp,
        navPillCorner = 12.dp,
        dialogCorner = 15.dp,
        borderWidth = 1.dp
    )
}

object ActiveVisualThemeState {
    var currentTheme by mutableStateOf(AppVisualTheme.DEFAULT)
    var isSystemDark by mutableStateOf(true)
    var dynamicDarkPalette by mutableStateOf<VisualThemePalette?>(null)
    var dynamicLightPalette by mutableStateOf<VisualThemePalette?>(null)

    val palette: VisualThemePalette
        get() = currentTheme.palette(
            isSystemDark = isSystemDark,
            dynamicDark = dynamicDarkPalette,
            dynamicLight = dynamicLightPalette
        )

    val geometry: VisualThemeGeometry
        get() = currentTheme.geometry()

    val tactile: VisualThemeTactileSpec
        get() = currentTheme.tactileSpec()

    val isChromostereopsis: Boolean
        get() = currentTheme.isChromostereopsis()
}

val LocalAppVisualTheme = compositionLocalOf { AppVisualTheme.DEFAULT }

// Reactive Semantic Theme Color Tokens (automatically recompose & redraw Canvas scopes on theme change)
val ObsidianBackground: Color get() = ActiveVisualThemeState.palette.background
val SurfaceDark: Color get() = ActiveVisualThemeState.palette.surface
val SurfaceElevated: Color get() = ActiveVisualThemeState.palette.surfaceElevated
val SurfaceHighlight: Color get() = ActiveVisualThemeState.palette.surfaceHighlight
val SurfaceRecessed: Color get() = ActiveVisualThemeState.palette.surfaceRecessed
val BorderSubtle: Color get() = ActiveVisualThemeState.palette.borderSubtle

// Brand & Financial Signal Tokens
val NeonCyan: Color get() = ActiveVisualThemeState.palette.primaryAccent
val OnAccentPrimary: Color get() = ActiveVisualThemeState.palette.onPrimaryAccent

val MintlayerGreen: Color get() = ActiveVisualThemeState.palette.positiveGreen
val OnAccentSecondary: Color get() = ActiveVisualThemeState.palette.onPositiveGreen

val FieryRed: Color get() = ActiveVisualThemeState.palette.negativeRed

val WhaleGold: Color get() = ActiveVisualThemeState.palette.warningGold
val OnAccentWarning: Color get() = ActiveVisualThemeState.palette.onWarningGold

val PurpleAccent: Color get() = ActiveVisualThemeState.palette.purpleAccent
val ChartGridLineColor: Color get() = ActiveVisualThemeState.palette.chartGridLine
// Fixed WCAG AAA dark ink (~8.6:1 on #F7931A BitcoinOrange) independent of Light/Dark canvas (P1-16).
val BitcoinOnOrangeInk: Color = Color(0xFF0A0A0F)

// Typography Contrast Tokens
val TextPrimary: Color get() = ActiveVisualThemeState.palette.textPrimary
val TextSecondary: Color get() = ActiveVisualThemeState.palette.textSecondary
val TextMuted: Color get() = ActiveVisualThemeState.palette.textMuted

// Reactive Shape, Border & Tactile Elevation Tokens
val AppThemeCardCornerRadius: Dp get() = ActiveVisualThemeState.geometry.cardCorner
val AppThemeSubCardCornerRadius: Dp get() = ActiveVisualThemeState.geometry.subCardCorner
val AppThemeChipCornerRadius: Dp get() = ActiveVisualThemeState.geometry.chipCorner
val AppThemeNavPillCornerRadius: Dp get() = ActiveVisualThemeState.geometry.navPillCorner
val AppThemeDialogCornerRadius: Dp get() = ActiveVisualThemeState.geometry.dialogCorner
val AppThemeBorderWidth: Dp get() = ActiveVisualThemeState.geometry.borderWidth

val AppThemeCardShape: RoundedCornerShape get() = RoundedCornerShape(AppThemeCardCornerRadius)
val AppThemeFlushCardShape: androidx.compose.ui.graphics.Shape get() = AppThemeCardShape
val AppThemeSubCardShape: RoundedCornerShape get() = RoundedCornerShape(AppThemeSubCardCornerRadius)
val AppThemeChipShape: RoundedCornerShape get() = RoundedCornerShape(AppThemeChipCornerRadius)
val AppThemeNavPillShape: RoundedCornerShape get() = RoundedCornerShape(AppThemeNavPillCornerRadius)
