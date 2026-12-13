package com.example.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.model.AppVisualTheme

val BundledRobotoMonoFontFamily = FontFamily(
    Font(R.font.roboto_mono, FontWeight.Normal)
)

val BundledPlusJakartaSansFontFamily = FontFamily(
    Font(R.font.plus_jakarta_sans, FontWeight.Normal)
)

val BundledSpaceGroteskFontFamily = FontFamily(
    Font(R.font.space_grotesk, FontWeight.Normal)
)

val BundledJetBrainsMonoFontFamily = FontFamily(
    Font(R.font.jetbrains_mono, FontWeight.Normal)
)

val BundledChakraPetchFontFamily = FontFamily(
    Font(R.font.chakra_petch, FontWeight.Normal)
)

val BundledIbmPlexMonoFontFamily = FontFamily(
    Font(R.font.ibm_plex_mono, FontWeight.Normal)
)

val BundledLoraFontFamily = FontFamily(
    Font(R.font.lora, FontWeight.Normal)
)

val BundledOutfitFontFamily = FontFamily(
    Font(R.font.outfit, FontWeight.Normal)
)

val BundledSyneFontFamily = FontFamily(
    Font(R.font.syne, FontWeight.Normal)
)

val BundledSoraFontFamily = FontFamily(
    Font(R.font.sora, FontWeight.Normal)
)

fun AppVisualTheme.primaryFontFamily(): FontFamily = when (this) {
    // 1 System Dynamic 3D Glass
    AppVisualTheme.SYSTEM_AUTO -> BundledSoraFontFamily

    // 13 Glossy Enamel 3D Themes
    AppVisualTheme.PEARL_PORCELAIN_GLOSS -> BundledOutfitFontFamily
    AppVisualTheme.MINT_MILK_ENAMEL -> BundledSoraFontFamily
    AppVisualTheme.MINT_ENAMEL_ICON -> BundledOutfitFontFamily
    AppVisualTheme.OBSIDIAN_CANDY_EMERALD -> BundledSpaceGroteskFontFamily
    AppVisualTheme.COBALT_LACQUER_DOME -> BundledSoraFontFamily
    AppVisualTheme.CRIMSON_SUPERCAR_GLOSS -> BundledSyneFontFamily
    AppVisualTheme.MIDNIGHT_SAPPHIRE_GEL -> BundledChakraPetchFontFamily
    AppVisualTheme.AMBER_RESIN_CAPSULE -> BundledChakraPetchFontFamily
    AppVisualTheme.ULTRAVIOLET_VINYL -> BundledSyneFontFamily
    AppVisualTheme.JADE_CERAMIC_GLOSS -> BundledLoraFontFamily
    AppVisualTheme.TITANIUM_GLOSS_SHELL -> BundledSpaceGroteskFontFamily
    AppVisualTheme.CHERRY_ESPRESSO_GLAZE -> BundledLoraFontFamily
    AppVisualTheme.CYBER_LIME_ENAMEL -> BundledChakraPetchFontFamily

    // 13 Liquid Glass 3D Themes
    AppVisualTheme.DIAMOND_ICE_CRYSTAL -> BundledPlusJakartaSansFontFamily
    AppVisualTheme.CLOUD_FROSTED_ALABASTER -> BundledOutfitFontFamily
    AppVisualTheme.ARCTIC_LIQUID_GLASS -> BundledSoraFontFamily
    AppVisualTheme.ABYSSAL_SEA_GLASS -> BundledOutfitFontFamily
    AppVisualTheme.AURORA_BOREALIS_PANE -> BundledSoraFontFamily
    AppVisualTheme.SMOKED_QUARTZ_LENS -> BundledSpaceGroteskFontFamily
    AppVisualTheme.NEBULA_FROSTED_VIOLET -> BundledOutfitFontFamily
    AppVisualTheme.GLACIAL_CYAN_DEW -> BundledPlusJakartaSansFontFamily
    AppVisualTheme.FOREST_MIST_GLASS -> BundledLoraFontFamily
    AppVisualTheme.BORDEAUX_WINE_CRYSTAL -> BundledLoraFontFamily
    AppVisualTheme.RAINDROP_SLATE_GLASS -> BundledSpaceGroteskFontFamily
    AppVisualTheme.STARLIGHT_INDIGO_VAPOR -> BundledSyneFontFamily
    AppVisualTheme.HORIZON_TEAL_FROST -> BundledChakraPetchFontFamily

    // 7 Jewel Prism 3D Themes
    AppVisualTheme.ROSE_OPAL_CRYSTAL -> BundledOutfitFontFamily
    AppVisualTheme.RUBY_FACET_ICON -> BundledSyneFontFamily
    AppVisualTheme.AMETHYST_GEODE_GLOSS -> BundledChakraPetchFontFamily
    AppVisualTheme.TOURMALINE_LAGOON -> BundledOutfitFontFamily
    AppVisualTheme.TOPAZ_SOLAR_GEM -> BundledSyneFontFamily
    AppVisualTheme.TANZANITE_ION_PRISM -> BundledSpaceGroteskFontFamily
    AppVisualTheme.DRAGONFRUIT_NEON_GEM -> BundledChakraPetchFontFamily

    // 6 OLED 3D Chrome & Mirror Glass Themes
    AppVisualTheme.SOLAR_QUARTZ_CHROME -> BundledLoraFontFamily
    AppVisualTheme.OLED_MINT_CHROME -> BundledJetBrainsMonoFontFamily
    AppVisualTheme.OLED_INFRARED_GLASS -> BundledRobotoMonoFontFamily
    AppVisualTheme.OLED_LIQUID_GOLD -> BundledSyneFontFamily
    AppVisualTheme.OLED_CYBER_SAPPHIRE -> BundledSpaceGroteskFontFamily
    AppVisualTheme.OLED_PLATINUM_MERCURY -> BundledIbmPlexMonoFontFamily

    // 10 Chromostereopsis (3D Optical Depth) Themes
    AppVisualTheme.CHROMO_CLASSIC_RED_BLUE -> BundledSpaceGroteskFontFamily
    AppVisualTheme.CHROMO_CRIMSON_ABYSS -> BundledChakraPetchFontFamily
    AppVisualTheme.CHROMO_SOLAR_ULTRAVIOLET -> BundledSoraFontFamily
    AppVisualTheme.CHROMO_NEON_CYBER -> BundledChakraPetchFontFamily
    AppVisualTheme.CHROMO_BLOOD_AND_ICE -> BundledOutfitFontFamily
    AppVisualTheme.CHROMO_INFERNO_DEPTH -> BundledSyneFontFamily
    AppVisualTheme.CHROMO_LASER_RUBY -> BundledSpaceGroteskFontFamily
    AppVisualTheme.CHROMO_PLASMA_GOLD -> BundledSoraFontFamily
    AppVisualTheme.CHROMO_CORAL_TRENCH -> BundledPlusJakartaSansFontFamily
    AppVisualTheme.CHROMO_INFRARED_VOID -> BundledIbmPlexMonoFontFamily
}

fun AppVisualTheme.telemetryFontFamily(): FontFamily = when (this) {
    // 1 System Dynamic 3D Glass
    AppVisualTheme.SYSTEM_AUTO -> BundledPlusJakartaSansFontFamily

    // 13 Glossy Enamel 3D Themes
    AppVisualTheme.PEARL_PORCELAIN_GLOSS -> BundledPlusJakartaSansFontFamily
    AppVisualTheme.MINT_MILK_ENAMEL -> BundledPlusJakartaSansFontFamily
    AppVisualTheme.MINT_ENAMEL_ICON -> BundledJetBrainsMonoFontFamily
    AppVisualTheme.OBSIDIAN_CANDY_EMERALD -> BundledJetBrainsMonoFontFamily
    AppVisualTheme.COBALT_LACQUER_DOME -> BundledPlusJakartaSansFontFamily
    AppVisualTheme.CRIMSON_SUPERCAR_GLOSS -> BundledIbmPlexMonoFontFamily
    AppVisualTheme.MIDNIGHT_SAPPHIRE_GEL -> BundledSoraFontFamily
    AppVisualTheme.AMBER_RESIN_CAPSULE -> BundledSpaceGroteskFontFamily
    AppVisualTheme.ULTRAVIOLET_VINYL -> BundledSoraFontFamily
    AppVisualTheme.JADE_CERAMIC_GLOSS -> BundledJetBrainsMonoFontFamily
    AppVisualTheme.TITANIUM_GLOSS_SHELL -> BundledRobotoMonoFontFamily
    AppVisualTheme.CHERRY_ESPRESSO_GLAZE -> BundledPlusJakartaSansFontFamily
    AppVisualTheme.CYBER_LIME_ENAMEL -> BundledIbmPlexMonoFontFamily

    // 13 Liquid Glass 3D Themes
    AppVisualTheme.DIAMOND_ICE_CRYSTAL -> BundledPlusJakartaSansFontFamily
    AppVisualTheme.CLOUD_FROSTED_ALABASTER -> BundledSoraFontFamily
    AppVisualTheme.ARCTIC_LIQUID_GLASS -> BundledPlusJakartaSansFontFamily
    AppVisualTheme.ABYSSAL_SEA_GLASS -> BundledJetBrainsMonoFontFamily
    AppVisualTheme.AURORA_BOREALIS_PANE -> BundledPlusJakartaSansFontFamily
    AppVisualTheme.SMOKED_QUARTZ_LENS -> BundledJetBrainsMonoFontFamily
    AppVisualTheme.NEBULA_FROSTED_VIOLET -> BundledSoraFontFamily
    AppVisualTheme.GLACIAL_CYAN_DEW -> BundledRobotoMonoFontFamily
    AppVisualTheme.FOREST_MIST_GLASS -> BundledJetBrainsMonoFontFamily
    AppVisualTheme.BORDEAUX_WINE_CRYSTAL -> BundledPlusJakartaSansFontFamily
    AppVisualTheme.RAINDROP_SLATE_GLASS -> BundledSoraFontFamily
    AppVisualTheme.STARLIGHT_INDIGO_VAPOR -> BundledPlusJakartaSansFontFamily
    AppVisualTheme.HORIZON_TEAL_FROST -> BundledSoraFontFamily

    // 7 Jewel Prism 3D Themes
    AppVisualTheme.ROSE_OPAL_CRYSTAL -> BundledPlusJakartaSansFontFamily
    AppVisualTheme.RUBY_FACET_ICON -> BundledSpaceGroteskFontFamily
    AppVisualTheme.AMETHYST_GEODE_GLOSS -> BundledSoraFontFamily
    AppVisualTheme.TOURMALINE_LAGOON -> BundledJetBrainsMonoFontFamily
    AppVisualTheme.TOPAZ_SOLAR_GEM -> BundledRobotoMonoFontFamily
    AppVisualTheme.TANZANITE_ION_PRISM -> BundledIbmPlexMonoFontFamily
    AppVisualTheme.DRAGONFRUIT_NEON_GEM -> BundledSpaceGroteskFontFamily

    // 6 OLED 3D Chrome & Mirror Glass Themes
    AppVisualTheme.SOLAR_QUARTZ_CHROME -> BundledSoraFontFamily
    AppVisualTheme.OLED_MINT_CHROME -> BundledJetBrainsMonoFontFamily
    AppVisualTheme.OLED_INFRARED_GLASS -> BundledRobotoMonoFontFamily
    AppVisualTheme.OLED_LIQUID_GOLD -> BundledIbmPlexMonoFontFamily
    AppVisualTheme.OLED_CYBER_SAPPHIRE -> BundledJetBrainsMonoFontFamily
    AppVisualTheme.OLED_PLATINUM_MERCURY -> BundledIbmPlexMonoFontFamily

    // 10 Chromostereopsis (3D Optical Depth) Themes
    AppVisualTheme.CHROMO_CLASSIC_RED_BLUE -> BundledJetBrainsMonoFontFamily
    AppVisualTheme.CHROMO_CRIMSON_ABYSS -> BundledJetBrainsMonoFontFamily
    AppVisualTheme.CHROMO_SOLAR_ULTRAVIOLET -> BundledIbmPlexMonoFontFamily
    AppVisualTheme.CHROMO_NEON_CYBER -> BundledSpaceGroteskFontFamily
    AppVisualTheme.CHROMO_BLOOD_AND_ICE -> BundledJetBrainsMonoFontFamily
    AppVisualTheme.CHROMO_INFERNO_DEPTH -> BundledRobotoMonoFontFamily
    AppVisualTheme.CHROMO_LASER_RUBY -> BundledRobotoMonoFontFamily
    AppVisualTheme.CHROMO_PLASMA_GOLD -> BundledJetBrainsMonoFontFamily
    AppVisualTheme.CHROMO_CORAL_TRENCH -> BundledJetBrainsMonoFontFamily
    AppVisualTheme.CHROMO_INFRARED_VOID -> BundledIbmPlexMonoFontFamily
}

/**
 * Reactive UI & telemetry font token referenced across screens and cards.
 * Dynamically resolves to the active visual theme's bundled Google Font family
 * while maintaining >= 14sp readability everywhere.
 */
val RobotoMonoFontFamily: FontFamily
    get() = ActiveVisualThemeState.currentTheme.telemetryFontFamily()

fun buildAppTypography(theme: AppVisualTheme): Typography {
    val palette = theme.palette()
    val headingFont = theme.primaryFontFamily()
    val bodyFont = theme.telemetryFontFamily()
    return Typography(
        displayLarge = TextStyle(
            fontFamily = headingFont,
            fontWeight = FontWeight.Bold,
            fontSize = 26.sp,
            lineHeight = 32.sp,
            letterSpacing = (-0.4).sp,
            color = palette.textPrimary
        ),
        headlineMedium = TextStyle(
            fontFamily = headingFont,
            fontWeight = FontWeight.Bold,
            fontSize = 22.sp,
            lineHeight = 28.sp,
            letterSpacing = (-0.25).sp,
            color = palette.textPrimary
        ),
        headlineSmall = TextStyle(
            fontFamily = headingFont,
            fontWeight = FontWeight.Bold,
            fontSize = 20.sp,
            lineHeight = 26.sp,
            letterSpacing = (-0.2).sp,
            color = palette.textPrimary
        ),
        titleLarge = TextStyle(
            fontFamily = headingFont,
            fontWeight = FontWeight.Bold,
            fontSize = 18.sp,
            lineHeight = 24.sp,
            letterSpacing = (-0.15).sp,
            color = palette.textPrimary
        ),
        titleMedium = TextStyle(
            fontFamily = headingFont,
            fontWeight = FontWeight.Bold,
            fontSize = 16.sp,
            lineHeight = 22.sp,
            letterSpacing = (-0.1).sp,
            color = palette.textPrimary
        ),
        titleSmall = TextStyle(
            fontFamily = headingFont,
            fontWeight = FontWeight.SemiBold,
            fontSize = 15.sp,
            lineHeight = 21.sp,
            letterSpacing = (-0.1).sp,
            color = palette.textPrimary
        ),
        bodyLarge = TextStyle(
            fontFamily = bodyFont,
            fontWeight = FontWeight.Normal,
            fontSize = 15.sp,
            lineHeight = 21.sp,
            letterSpacing = 0.sp,
            color = palette.textPrimary
        ),
        bodyMedium = TextStyle(
            fontFamily = bodyFont,
            fontWeight = FontWeight.Normal,
            fontSize = 14.5.sp,
            lineHeight = 20.sp,
            letterSpacing = 0.sp,
            color = palette.textSecondary
        ),
        bodySmall = TextStyle(
            fontFamily = bodyFont,
            fontWeight = FontWeight.Normal,
            fontSize = 14.sp,
            lineHeight = 20.sp,
            letterSpacing = 0.sp,
            color = palette.textSecondary
        ),
        labelLarge = TextStyle(
            fontFamily = bodyFont,
            fontWeight = FontWeight.SemiBold,
            fontSize = 14.5.sp,
            lineHeight = 20.sp,
            letterSpacing = 0.sp,
            color = palette.textPrimary
        ),
        labelMedium = TextStyle(
            fontFamily = bodyFont,
            fontWeight = FontWeight.Medium,
            fontSize = 14.sp,
            lineHeight = 19.sp,
            letterSpacing = 0.sp,
            color = palette.textSecondary
        ),
        labelSmall = TextStyle(
            fontFamily = bodyFont,
            fontWeight = FontWeight.Medium,
            fontSize = 14.sp,
            lineHeight = 19.sp,
            letterSpacing = 0.sp,
            color = palette.textMuted
        )
    )
}
