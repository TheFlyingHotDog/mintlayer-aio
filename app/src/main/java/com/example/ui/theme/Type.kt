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

/**
 * OpenType tabular numerals setting so ML/BTC balances, APY, Block Height, and Pool Stake
 * columns stay vertically aligned without horizontal jitter during live updates.
 */
const val TABULAR_NUMERALS_FEATURE_SETTINGS: String = "tnum"

fun AppVisualTheme.primaryFontFamily(): FontFamily = when (this) {
    AppVisualTheme.SYSTEM_AUTO -> BundledSoraFontFamily
    AppVisualTheme.OLED_MINT_CHROME -> BundledJetBrainsMonoFontFamily
    AppVisualTheme.OLED_LIQUID_GOLD -> BundledSyneFontFamily
    AppVisualTheme.AURORA_BOREALIS_PANE -> BundledSoraFontFamily
    AppVisualTheme.DIAMOND_ICE_CRYSTAL -> BundledPlusJakartaSansFontFamily
    AppVisualTheme.COBALT_LACQUER_DOME -> BundledSoraFontFamily
    AppVisualTheme.MINT_MILK_ENAMEL -> BundledSoraFontFamily
    AppVisualTheme.AMETHYST_GEODE_GLOSS -> BundledChakraPetchFontFamily
    AppVisualTheme.CHROMO_CLASSIC_RED_BLUE -> BundledSpaceGroteskFontFamily
    AppVisualTheme.CHROMO_SOLAR_ULTRAVIOLET -> BundledSoraFontFamily
}

fun AppVisualTheme.telemetryFontFamily(): FontFamily = when (this) {
    AppVisualTheme.SYSTEM_AUTO -> BundledPlusJakartaSansFontFamily
    AppVisualTheme.OLED_MINT_CHROME -> BundledJetBrainsMonoFontFamily
    AppVisualTheme.OLED_LIQUID_GOLD -> BundledIbmPlexMonoFontFamily
    AppVisualTheme.AURORA_BOREALIS_PANE -> BundledPlusJakartaSansFontFamily
    AppVisualTheme.DIAMOND_ICE_CRYSTAL -> BundledPlusJakartaSansFontFamily
    AppVisualTheme.COBALT_LACQUER_DOME -> BundledPlusJakartaSansFontFamily
    AppVisualTheme.MINT_MILK_ENAMEL -> BundledPlusJakartaSansFontFamily
    AppVisualTheme.AMETHYST_GEODE_GLOSS -> BundledSoraFontFamily
    AppVisualTheme.CHROMO_CLASSIC_RED_BLUE -> BundledJetBrainsMonoFontFamily
    AppVisualTheme.CHROMO_SOLAR_ULTRAVIOLET -> BundledIbmPlexMonoFontFamily
}

/**
 * Reactive UI & telemetry font token referenced across screens and cards.
 * Dynamically resolves to the active visual theme's bundled font family
 * while maintaining >= 14sp readability everywhere.
 */
val RobotoMonoFontFamily: FontFamily
    get() = ActiveVisualThemeState.currentTheme.telemetryFontFamily()

/**
 * Reactive primary display/heading font family matching the active theme.
 */
val AppHeadingFontFamily: FontFamily
    get() = ActiveVisualThemeState.currentTheme.primaryFontFamily()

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
            fontFeatureSettings = TABULAR_NUMERALS_FEATURE_SETTINGS,
            color = palette.textPrimary
        ),
        headlineMedium = TextStyle(
            fontFamily = headingFont,
            fontWeight = FontWeight.Bold,
            fontSize = 22.sp,
            lineHeight = 28.sp,
            letterSpacing = (-0.25).sp,
            fontFeatureSettings = TABULAR_NUMERALS_FEATURE_SETTINGS,
            color = palette.textPrimary
        ),
        headlineSmall = TextStyle(
            fontFamily = headingFont,
            fontWeight = FontWeight.Bold,
            fontSize = 20.sp,
            lineHeight = 26.sp,
            letterSpacing = (-0.2).sp,
            fontFeatureSettings = TABULAR_NUMERALS_FEATURE_SETTINGS,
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
            letterSpacing = (-0.05).sp,
            color = palette.textPrimary
        ),
        bodyLarge = TextStyle(
            fontFamily = bodyFont,
            fontWeight = FontWeight.Normal,
            fontSize = 15.sp,
            lineHeight = 21.sp,
            letterSpacing = 0.sp,
            fontFeatureSettings = TABULAR_NUMERALS_FEATURE_SETTINGS,
            color = palette.textPrimary
        ),
        bodyMedium = TextStyle(
            fontFamily = bodyFont,
            fontWeight = FontWeight.Normal,
            fontSize = 14.5.sp,
            lineHeight = 20.sp,
            letterSpacing = 0.sp,
            fontFeatureSettings = TABULAR_NUMERALS_FEATURE_SETTINGS,
            color = palette.textSecondary
        ),
        bodySmall = TextStyle(
            fontFamily = bodyFont,
            fontWeight = FontWeight.Normal,
            fontSize = 14.sp,
            lineHeight = 20.sp,
            letterSpacing = 0.sp,
            fontFeatureSettings = TABULAR_NUMERALS_FEATURE_SETTINGS,
            color = palette.textSecondary
        ),
        labelLarge = TextStyle(
            fontFamily = bodyFont,
            fontWeight = FontWeight.SemiBold,
            fontSize = 14.5.sp,
            lineHeight = 20.sp,
            letterSpacing = 0.2.sp,
            fontFeatureSettings = TABULAR_NUMERALS_FEATURE_SETTINGS,
            color = palette.textPrimary
        ),
        labelMedium = TextStyle(
            fontFamily = bodyFont,
            fontWeight = FontWeight.Medium,
            fontSize = 14.sp,
            lineHeight = 19.sp,
            letterSpacing = 0.25.sp,
            fontFeatureSettings = TABULAR_NUMERALS_FEATURE_SETTINGS,
            color = palette.textSecondary
        ),
        labelSmall = TextStyle(
            fontFamily = bodyFont,
            fontWeight = FontWeight.Medium,
            fontSize = 14.sp,
            lineHeight = 19.sp,
            letterSpacing = 0.25.sp,
            fontFeatureSettings = TABULAR_NUMERALS_FEATURE_SETTINGS,
            color = palette.textMuted
        )
    )
}
