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
    // 1 System Dynamic 3D Glass Theme
    AppVisualTheme.SYSTEM_AUTO -> {
        if (isSystemDark) {
            dynamicDark ?: SystemAdaptiveDarkPalette
        } else {
            dynamicLight ?: SystemAdaptiveLightPalette
        }
    }

    // 13 Glossy Enamel 3D Themes (2 Light + 11 Dark)
    AppVisualTheme.PEARL_PORCELAIN_GLOSS -> PearlPorcelainGlossPalette
    AppVisualTheme.MINT_MILK_ENAMEL -> MintMilkEnamelPalette
    AppVisualTheme.MINT_ENAMEL_ICON -> MintEnamelIconPalette
    AppVisualTheme.OBSIDIAN_CANDY_EMERALD -> ObsidianCandyEmeraldPalette
    AppVisualTheme.COBALT_LACQUER_DOME -> CobaltLacquerDomePalette
    AppVisualTheme.CRIMSON_SUPERCAR_GLOSS -> CrimsonSupercarGlossPalette
    AppVisualTheme.MIDNIGHT_SAPPHIRE_GEL -> MidnightSapphireGelPalette
    AppVisualTheme.AMBER_RESIN_CAPSULE -> AmberResinCapsulePalette
    AppVisualTheme.ULTRAVIOLET_VINYL -> UltravioletVinylPalette
    AppVisualTheme.JADE_CERAMIC_GLOSS -> JadeCeramicGlossPalette
    AppVisualTheme.TITANIUM_GLOSS_SHELL -> TitaniumGlossShellPalette
    AppVisualTheme.CHERRY_ESPRESSO_GLAZE -> CherryEspressoGlazePalette
    AppVisualTheme.CYBER_LIME_ENAMEL -> CyberLimeEnamelPalette

    // 13 Liquid Glass 3D Themes (2 Light + 11 Dark)
    AppVisualTheme.DIAMOND_ICE_CRYSTAL -> DiamondIceCrystalPalette
    AppVisualTheme.CLOUD_FROSTED_ALABASTER -> CloudFrostedAlabasterPalette
    AppVisualTheme.ARCTIC_LIQUID_GLASS -> ArcticLiquidGlassPalette
    AppVisualTheme.ABYSSAL_SEA_GLASS -> AbyssalSeaGlassPalette
    AppVisualTheme.AURORA_BOREALIS_PANE -> AuroraBorealisPanePalette
    AppVisualTheme.SMOKED_QUARTZ_LENS -> SmokedQuartzLensPalette
    AppVisualTheme.NEBULA_FROSTED_VIOLET -> NebulaFrostedVioletPalette
    AppVisualTheme.GLACIAL_CYAN_DEW -> GlacialCyanDewPalette
    AppVisualTheme.FOREST_MIST_GLASS -> ForestMistGlassPalette
    AppVisualTheme.BORDEAUX_WINE_CRYSTAL -> BordeauxWineCrystalPalette
    AppVisualTheme.RAINDROP_SLATE_GLASS -> RaindropSlateGlassPalette
    AppVisualTheme.STARLIGHT_INDIGO_VAPOR -> StarlightIndigoVaporPalette
    AppVisualTheme.HORIZON_TEAL_FROST -> HorizonTealFrostPalette

    // 7 Jewel Prism 3D Themes (1 Light + 6 Dark)
    AppVisualTheme.ROSE_OPAL_CRYSTAL -> RoseOpalCrystalPalette
    AppVisualTheme.RUBY_FACET_ICON -> RubyFacetIconPalette
    AppVisualTheme.AMETHYST_GEODE_GLOSS -> AmethystGeodeGlossPalette
    AppVisualTheme.TOURMALINE_LAGOON -> TourmalineLagoonPalette
    AppVisualTheme.TOPAZ_SOLAR_GEM -> TopazSolarGemPalette
    AppVisualTheme.TANZANITE_ION_PRISM -> TanzaniteIonPrismPalette
    AppVisualTheme.DRAGONFRUIT_NEON_GEM -> DragonfruitNeonGemPalette

    // 6 OLED 3D Chrome & Mirror Glass Themes (1 Light + 5 Dark)
    AppVisualTheme.SOLAR_QUARTZ_CHROME -> SolarQuartzChromePalette
    AppVisualTheme.OLED_MINT_CHROME -> OledMintChromePalette
    AppVisualTheme.OLED_INFRARED_GLASS -> OledInfraredGlassPalette
    AppVisualTheme.OLED_LIQUID_GOLD -> OledLiquidGoldPalette
    AppVisualTheme.OLED_CYBER_SAPPHIRE -> OledCyberSapphirePalette
    AppVisualTheme.OLED_PLATINUM_MERCURY -> OledPlatinumMercuryPalette

    // 10 Chromostereopsis (3D Optical Depth) Themes
    AppVisualTheme.CHROMO_CLASSIC_RED_BLUE -> ChromoClassicRedBluePalette
    AppVisualTheme.CHROMO_CRIMSON_ABYSS -> ChromoCrimsonAbyssPalette
    AppVisualTheme.CHROMO_SOLAR_ULTRAVIOLET -> ChromoSolarUltravioletPalette
    AppVisualTheme.CHROMO_NEON_CYBER -> ChromoNeonCyberPalette
    AppVisualTheme.CHROMO_BLOOD_AND_ICE -> ChromoBloodAndIcePalette
    AppVisualTheme.CHROMO_INFERNO_DEPTH -> ChromoInfernoDepthPalette
    AppVisualTheme.CHROMO_LASER_RUBY -> ChromoLaserRubyPalette
    AppVisualTheme.CHROMO_PLASMA_GOLD -> ChromoPlasmaGoldPalette
    AppVisualTheme.CHROMO_CORAL_TRENCH -> ChromoCoralTrenchPalette
    AppVisualTheme.CHROMO_INFRARED_VOID -> ChromoInfraredVoidPalette
}

fun AppVisualTheme.geometry(): VisualThemeGeometry = when (this) {
    // System 3D Rounded Bevel Glass (10dp)
    AppVisualTheme.SYSTEM_AUTO -> VisualThemeGeometry(
        cardCorner = 10.dp,
        subCardCorner = 8.dp,
        chipCorner = 6.dp,
        navPillCorner = 7.dp,
        dialogCorner = 13.dp,
        borderWidth = 1.3.dp
    )

    // 12dp Cushioned 3D Rounded Bevel Gel, Pane & Jewel Themes
    AppVisualTheme.MIDNIGHT_SAPPHIRE_GEL,
    AppVisualTheme.AURORA_BOREALIS_PANE,
    AppVisualTheme.AMETHYST_GEODE_GLOSS,
    AppVisualTheme.DRAGONFRUIT_NEON_GEM -> VisualThemeGeometry(
        cardCorner = 12.dp,
        subCardCorner = 9.dp,
        chipCorner = 7.dp,
        navPillCorner = 8.dp,
        dialogCorner = 14.dp,
        borderWidth = 1.4.dp
    )

    // 11dp Sculpted 3D Enamel, Crystal Glass & Faceted Gem Themes
    AppVisualTheme.PEARL_PORCELAIN_GLOSS,
    AppVisualTheme.MINT_ENAMEL_ICON,
    AppVisualTheme.COBALT_LACQUER_DOME,
    AppVisualTheme.ULTRAVIOLET_VINYL,
    AppVisualTheme.DIAMOND_ICE_CRYSTAL,
    AppVisualTheme.ARCTIC_LIQUID_GLASS,
    AppVisualTheme.NEBULA_FROSTED_VIOLET,
    AppVisualTheme.BORDEAUX_WINE_CRYSTAL,
    AppVisualTheme.STARLIGHT_INDIGO_VAPOR,
    AppVisualTheme.ROSE_OPAL_CRYSTAL,
    AppVisualTheme.RUBY_FACET_ICON,
    AppVisualTheme.TOURMALINE_LAGOON,
    AppVisualTheme.TANZANITE_ION_PRISM -> VisualThemeGeometry(
        cardCorner = 11.dp,
        subCardCorner = 8.dp,
        chipCorner = 7.dp,
        navPillCorner = 8.dp,
        dialogCorner = 14.dp,
        borderWidth = 1.35.dp
    )

    // 10dp Tactile 3D Enamel, Sea Glass & OLED Chrome Themes
    AppVisualTheme.MINT_MILK_ENAMEL,
    AppVisualTheme.OBSIDIAN_CANDY_EMERALD,
    AppVisualTheme.CRIMSON_SUPERCAR_GLOSS,
    AppVisualTheme.AMBER_RESIN_CAPSULE,
    AppVisualTheme.CHERRY_ESPRESSO_GLAZE,
    AppVisualTheme.CLOUD_FROSTED_ALABASTER,
    AppVisualTheme.ABYSSAL_SEA_GLASS,
    AppVisualTheme.GLACIAL_CYAN_DEW,
    AppVisualTheme.FOREST_MIST_GLASS,
    AppVisualTheme.HORIZON_TEAL_FROST,
    AppVisualTheme.TOPAZ_SOLAR_GEM,
    AppVisualTheme.OLED_MINT_CHROME,
    AppVisualTheme.OLED_LIQUID_GOLD,
    AppVisualTheme.OLED_CYBER_SAPPHIRE -> VisualThemeGeometry(
        cardCorner = 10.dp,
        subCardCorner = 8.dp,
        chipCorner = 6.dp,
        navPillCorner = 7.dp,
        dialogCorner = 13.dp,
        borderWidth = 1.35.dp
    )

    // 8dp Precision Glazed Alloy, Optical Lens & Mirror Chrome Themes
    AppVisualTheme.JADE_CERAMIC_GLOSS,
    AppVisualTheme.TITANIUM_GLOSS_SHELL,
    AppVisualTheme.CYBER_LIME_ENAMEL,
    AppVisualTheme.SMOKED_QUARTZ_LENS,
    AppVisualTheme.RAINDROP_SLATE_GLASS,
    AppVisualTheme.SOLAR_QUARTZ_CHROME,
    AppVisualTheme.OLED_INFRARED_GLASS,
    AppVisualTheme.OLED_PLATINUM_MERCURY -> VisualThemeGeometry(
        cardCorner = 8.dp,
        subCardCorner = 7.dp,
        chipCorner = 6.dp,
        navPillCorner = 6.dp,
        dialogCorner = 12.dp,
        borderWidth = 1.45.dp
    )

    // 10dp Chromostereopsis (3D Optical Depth) Themes — crisp 1.dp depth borders
    AppVisualTheme.CHROMO_CLASSIC_RED_BLUE,
    AppVisualTheme.CHROMO_CRIMSON_ABYSS,
    AppVisualTheme.CHROMO_SOLAR_ULTRAVIOLET,
    AppVisualTheme.CHROMO_NEON_CYBER,
    AppVisualTheme.CHROMO_BLOOD_AND_ICE,
    AppVisualTheme.CHROMO_INFERNO_DEPTH,
    AppVisualTheme.CHROMO_LASER_RUBY,
    AppVisualTheme.CHROMO_PLASMA_GOLD,
    AppVisualTheme.CHROMO_CORAL_TRENCH,
    AppVisualTheme.CHROMO_INFRARED_VOID -> VisualThemeGeometry(
        cardCorner = 10.dp,
        subCardCorner = 8.dp,
        chipCorner = 6.dp,
        navPillCorner = 7.dp,
        dialogCorner = 13.dp,
        borderWidth = 1.dp
    )
}

object ActiveVisualThemeState {
    var currentTheme by mutableStateOf(AppVisualTheme.OLED_MINT_CHROME)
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

val LocalAppVisualTheme = compositionLocalOf { AppVisualTheme.OLED_MINT_CHROME }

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
// Fixed WCAG AAA dark ink (~9.3:1 on #F7931A BitcoinOrange) independent of Light/Dark canvas (P1-16).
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
val AppThemeFlushCardShape: androidx.compose.ui.graphics.Shape = androidx.compose.ui.graphics.RectangleShape
val AppThemeSubCardShape: RoundedCornerShape get() = RoundedCornerShape(AppThemeSubCardCornerRadius)
val AppThemeChipShape: RoundedCornerShape get() = RoundedCornerShape(AppThemeChipCornerRadius)
val AppThemeNavPillShape: RoundedCornerShape get() = RoundedCornerShape(AppThemeNavPillCornerRadius)
