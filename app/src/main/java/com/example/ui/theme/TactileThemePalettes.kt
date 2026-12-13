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
    positiveGreen = Color(0xFF0E8A56),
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
            positiveGreen = Color(0xFF0E8A56),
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

// ==================== 13 GLOSSY ENAMEL 3D PALETTES (2 LIGHT + 11 DARK) ====================

internal val PearlPorcelainGlossPalette = VisualThemePalette(
    background = Color(0xFFE9EEF7),
    surface = Color(0xFFFFFFFF),
    surfaceElevated = Color(0xFFF2F6FC),
    surfaceHighlight = Color(0xFFDFE8F6),
    surfaceRecessed = Color(0xFFD9E2F0),
    borderSubtle = Color(0xFFBFD0E8),
    primaryAccent = Color(0xFF2563EB),
    primarySubdued = Color(0xFFDBEAFE),
    onPrimaryAccent = Color(0xFFFFFFFF),
    positiveGreen = Color(0xFF047857),
    positiveSubdued = Color(0xFFD1FAE5),
    onPositiveGreen = Color(0xFFFFFFFF),
    negativeRed = Color(0xFFB91C1C),
    negativeSubdued = Color(0xFFFEE2E2),
    warningGold = Color(0xFFB45309),
    warningSubdued = Color(0xFFFEF3C7),
    onWarningGold = Color(0xFFFFFFFF),
    purpleAccent = Color(0xFF6D28D9),
    textPrimary = Color(0xFF0F172A),
    textSecondary = Color(0xFF334155),
    textMuted = Color(0xFF475569),
    chartGridLine = Color(0xFFE0E8F4)
)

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
    purpleAccent = Color(0xFF0284C7),
    textPrimary = Color(0xFF062419),
    textSecondary = Color(0xFF1E4637),
    textMuted = Color(0xFF356351),
    chartGridLine = Color(0xFFD4EBE2)
)

internal val MintEnamelIconPalette = VisualThemePalette(
    background = Color(0xFF04120E),
    surface = Color(0xFF0A211A),
    surfaceElevated = Color(0xFF123328),
    surfaceHighlight = Color(0xFF1B4739),
    surfaceRecessed = Color(0xFF020907),
    borderSubtle = Color(0xFF2A6954),
    primaryAccent = Color(0xFF10F5B8),
    primarySubdued = Color(0xFF083D30),
    onPrimaryAccent = Color(0xFF002118),
    positiveGreen = Color(0xFF4ADE80),
    positiveSubdued = Color(0xFF0C3820),
    onPositiveGreen = Color(0xFF03210E),
    negativeRed = Color(0xFFFF5C77),
    negativeSubdued = Color(0xFF40121C),
    warningGold = Color(0xFFFBBF24),
    warningSubdued = Color(0xFF3B2E08),
    onWarningGold = Color(0xFF241A00),
    purpleAccent = Color(0xFF38BDF8),
    textPrimary = Color(0xFFECFDF5),
    textSecondary = Color(0xFFA7F3D0),
    textMuted = Color(0xFF6EE7B7),
    chartGridLine = Color(0xFF15382C)
)

internal val ObsidianCandyEmeraldPalette = VisualThemePalette(
    background = Color(0xFF060E0B),
    surface = Color(0xFF0E1D17),
    surfaceElevated = Color(0xFF162E25),
    surfaceHighlight = Color(0xFF204235),
    surfaceRecessed = Color(0xFF030705),
    borderSubtle = Color(0xFF326350),
    primaryAccent = Color(0xFF34D399),
    primarySubdued = Color(0xFF0A3828),
    onPrimaryAccent = Color(0xFF022116),
    positiveGreen = Color(0xFF6EE7B7),
    positiveSubdued = Color(0xFF0E3B2B),
    onPositiveGreen = Color(0xFF032117),
    negativeRed = Color(0xFFFB7185),
    negativeSubdued = Color(0xFF3E1420),
    warningGold = Color(0xFFFACC15),
    warningSubdued = Color(0xFF3B3008),
    onWarningGold = Color(0xFF211A00),
    purpleAccent = Color(0xFF2DD4BF),
    textPrimary = Color(0xFFF0FDF4),
    textSecondary = Color(0xFFCBD5E1),
    textMuted = Color(0xFF94A3B8),
    chartGridLine = Color(0xFF193329)
)

internal val CobaltLacquerDomePalette = VisualThemePalette(
    background = Color(0xFF050B1C),
    surface = Color(0xFF0D1B3B),
    surfaceElevated = Color(0xFF162B59),
    surfaceHighlight = Color(0xFF203E7A),
    surfaceRecessed = Color(0xFF020610),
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

internal val CrimsonSupercarGlossPalette = VisualThemePalette(
    background = Color(0xFF120508),
    surface = Color(0xFF220B12),
    surfaceElevated = Color(0xFF33121C),
    surfaceHighlight = Color(0xFF471A28),
    surfaceRecessed = Color(0xFF090204),
    borderSubtle = Color(0xFF73293F),
    primaryAccent = Color(0xFFFF4D6D),
    primarySubdued = Color(0xFF47101E),
    onPrimaryAccent = Color(0xFFFFFFFF),
    positiveGreen = Color(0xFF2EE59D),
    positiveSubdued = Color(0xFF0B3625),
    onPositiveGreen = Color(0xFF022114),
    negativeRed = Color(0xFFFF6B35),
    negativeSubdued = Color(0xFF42160A),
    warningGold = Color(0xFFFDE047),
    warningSubdued = Color(0xFF40360A),
    onWarningGold = Color(0xFF241D00),
    purpleAccent = Color(0xFFF472B6),
    textPrimary = Color(0xFFFFF1F5),
    textSecondary = Color(0xFFFECDD8),
    textMuted = Color(0xFFFDA4BA),
    chartGridLine = Color(0xFF381420)
)

internal val MidnightSapphireGelPalette = VisualThemePalette(
    background = Color(0xFF03091A),
    surface = Color(0xFF091736),
    surfaceElevated = Color(0xFF122754),
    surfaceHighlight = Color(0xFF1B3975),
    surfaceRecessed = Color(0xFF01050F),
    borderSubtle = Color(0xFF2E58A6),
    primaryAccent = Color(0xFF00E5FF),
    primarySubdued = Color(0xFF083A4F),
    onPrimaryAccent = Color(0xFF001F29),
    positiveGreen = Color(0xFF34D399),
    positiveSubdued = Color(0xFF0A362B),
    onPositiveGreen = Color(0xFF022118),
    negativeRed = Color(0xFFFB7185),
    negativeSubdued = Color(0xFF401424),
    warningGold = Color(0xFFFBBF24),
    warningSubdued = Color(0xFF3D2E08),
    onWarningGold = Color(0xFF241A00),
    purpleAccent = Color(0xFF818CF8),
    textPrimary = Color(0xFFF0F9FF),
    textSecondary = Color(0xFFBAE6FD),
    textMuted = Color(0xFF7DD3FC),
    chartGridLine = Color(0xFF152D5E)
)

internal val AmberResinCapsulePalette = VisualThemePalette(
    background = Color(0xFF120A04),
    surface = Color(0xFF211409),
    surfaceElevated = Color(0xFF301E0E),
    surfaceHighlight = Color(0xFF422A14),
    surfaceRecessed = Color(0xFF0A0502),
    borderSubtle = Color(0xFF6B4623),
    primaryAccent = Color(0xFFFFB703),
    primarySubdued = Color(0xFF402C05),
    onPrimaryAccent = Color(0xFF241800),
    positiveGreen = Color(0xFF4ADE80),
    positiveSubdued = Color(0xFF0F361E),
    onPositiveGreen = Color(0xFF04210F),
    negativeRed = Color(0xFFFF5A36),
    negativeSubdued = Color(0xFF40140A),
    warningGold = Color(0xFFFDE047),
    warningSubdued = Color(0xFF403608),
    onWarningGold = Color(0xFF241E00),
    purpleAccent = Color(0xFFFB923C),
    textPrimary = Color(0xFFFFF7ED),
    textSecondary = Color(0xFFFED7AA),
    textMuted = Color(0xFFFDBA74),
    chartGridLine = Color(0xFF332010)
)

internal val UltravioletVinylPalette = VisualThemePalette(
    background = Color(0xFF0C061A),
    surface = Color(0xFF180E33),
    surfaceElevated = Color(0xFF25174D),
    surfaceHighlight = Color(0xFF342169),
    surfaceRecessed = Color(0xFF06030E),
    borderSubtle = Color(0xFF593BA3),
    primaryAccent = Color(0xFFD8B4FE),
    primarySubdued = Color(0xFF341E59),
    onPrimaryAccent = Color(0xFF1B0938),
    positiveGreen = Color(0xFF2DD4BF),
    positiveSubdued = Color(0xFF0A3833),
    onPositiveGreen = Color(0xFF02211D),
    negativeRed = Color(0xFFFB7185),
    negativeSubdued = Color(0xFF401422),
    warningGold = Color(0xFFFBBF24),
    warningSubdued = Color(0xFF3D2E08),
    onWarningGold = Color(0xFF241A00),
    purpleAccent = Color(0xFFE879F9),
    textPrimary = Color(0xFFFAF5FF),
    textSecondary = Color(0xFFE9D5FF),
    textMuted = Color(0xFFC4B5FD),
    chartGridLine = Color(0xFF2A1A54)
)

internal val JadeCeramicGlossPalette = VisualThemePalette(
    background = Color(0xFF06110C),
    surface = Color(0xFF0E2219),
    surfaceElevated = Color(0xFF173326),
    surfaceHighlight = Color(0xFF214735),
    surfaceRecessed = Color(0xFF030906),
    borderSubtle = Color(0xFF366951),
    primaryAccent = Color(0xFFFDE047),
    primarySubdued = Color(0xFF3D350A),
    onPrimaryAccent = Color(0xFF241E00),
    positiveGreen = Color(0xFF34D399),
    positiveSubdued = Color(0xFF0C3828),
    onPositiveGreen = Color(0xFF032116),
    negativeRed = Color(0xFFFB7185),
    negativeSubdued = Color(0xFF3E141E),
    warningGold = Color(0xFFFBBF24),
    warningSubdued = Color(0xFF3B2E08),
    onWarningGold = Color(0xFF241A00),
    purpleAccent = Color(0xFF5EEAD4),
    textPrimary = Color(0xFFF0FDF4),
    textSecondary = Color(0xFFBBF7D0),
    textMuted = Color(0xFF86EFAC),
    chartGridLine = Color(0xFF1B382A)
)

internal val TitaniumGlossShellPalette = VisualThemePalette(
    background = Color(0xFF0B0E14),
    surface = Color(0xFF161C26),
    surfaceElevated = Color(0xFF202938),
    surfaceHighlight = Color(0xFF2B374B),
    surfaceRecessed = Color(0xFF06080C),
    borderSubtle = Color(0xFF455775),
    primaryAccent = Color(0xFF38BDF8),
    primarySubdued = Color(0xFF10344A),
    onPrimaryAccent = Color(0xFF031D2B),
    positiveGreen = Color(0xFF34D399),
    positiveSubdued = Color(0xFF0B3627),
    onPositiveGreen = Color(0xFF032116),
    negativeRed = Color(0xFFFB7185),
    negativeSubdued = Color(0xFF3F1420),
    warningGold = Color(0xFFFBBF24),
    warningSubdued = Color(0xFF3D2E08),
    onWarningGold = Color(0xFF241A00),
    purpleAccent = Color(0xFF818CF8),
    textPrimary = Color(0xFFF8FAFC),
    textSecondary = Color(0xFFCBD5E1),
    textMuted = Color(0xFF94A3B8),
    chartGridLine = Color(0xFF242E3F)
)

internal val CherryEspressoGlazePalette = VisualThemePalette(
    background = Color(0xFF120B09),
    surface = Color(0xFF211512),
    surfaceElevated = Color(0xFF301F1B),
    surfaceHighlight = Color(0xFF422B25),
    surfaceRecessed = Color(0xFF0A0504),
    borderSubtle = Color(0xFF6B463D),
    primaryAccent = Color(0xFFFB923C),
    primarySubdued = Color(0xFF42220A),
    onPrimaryAccent = Color(0xFF261100),
    positiveGreen = Color(0xFF34D399),
    positiveSubdued = Color(0xFF0E3628),
    onPositiveGreen = Color(0xFF032116),
    negativeRed = Color(0xFFF87171),
    negativeSubdued = Color(0xFF3E1515),
    warningGold = Color(0xFFFCD34D),
    warningSubdued = Color(0xFF40320A),
    onWarningGold = Color(0xFF241A00),
    purpleAccent = Color(0xFFFDA4AF),
    textPrimary = Color(0xFFFFF7ED),
    textSecondary = Color(0xFFE7D5C4),
    textMuted = Color(0xFFC2A993),
    chartGridLine = Color(0xFF33211C)
)

internal val CyberLimeEnamelPalette = VisualThemePalette(
    background = Color(0xFF0A0E08),
    surface = Color(0xFF141C11),
    surfaceElevated = Color(0xFF1F2B1A),
    surfaceHighlight = Color(0xFF2B3B24),
    surfaceRecessed = Color(0xFF050804),
    borderSubtle = Color(0xFF46613B),
    primaryAccent = Color(0xFFA3E635),
    primarySubdued = Color(0xFF26380B),
    onPrimaryAccent = Color(0xFF131F00),
    positiveGreen = Color(0xFF4ADE80),
    positiveSubdued = Color(0xFF10361E),
    onPositiveGreen = Color(0xFF04210E),
    negativeRed = Color(0xFFFF5A36),
    negativeSubdued = Color(0xFF3E160C),
    warningGold = Color(0xFFFACC15),
    warningSubdued = Color(0xFF3B3008),
    onWarningGold = Color(0xFF211A00),
    purpleAccent = Color(0xFF2DD4BF),
    textPrimary = Color(0xFFF7FEE7),
    textSecondary = Color(0xFFD9F99D),
    textMuted = Color(0xFFA3B88C),
    chartGridLine = Color(0xFF24301E)
)

// ==================== 7 JEWEL PRISM 3D PALETTES (1 LIGHT + 6 DARK) ====================

internal val RoseOpalCrystalPalette = VisualThemePalette(
    background = Color(0xFFF8ECF2),
    surface = Color(0xFFFFFBFE),
    surfaceElevated = Color(0xFFF7EEF4),
    surfaceHighlight = Color(0xFFEEDCE8),
    surfaceRecessed = Color(0xFFEAD8E4),
    borderSubtle = Color(0xFFD4B2C8),
    primaryAccent = Color(0xFFBE185D),
    primarySubdued = Color(0xFFFCE7F3),
    onPrimaryAccent = Color(0xFFFFFFFF),
    positiveGreen = Color(0xFF047857),
    positiveSubdued = Color(0xFFD1FAE5),
    onPositiveGreen = Color(0xFFFFFFFF),
    negativeRed = Color(0xFFB91C1C),
    negativeSubdued = Color(0xFFFEE2E2),
    warningGold = Color(0xFFB45309),
    warningSubdued = Color(0xFFFEF3C7),
    onWarningGold = Color(0xFFFFFFFF),
    purpleAccent = Color(0xFF2563EB),
    textPrimary = Color(0xFF23101E),
    textSecondary = Color(0xFF4A2540),
    textMuted = Color(0xFF6B3B5E),
    chartGridLine = Color(0xFFE8D5E1)
)

internal val RubyFacetIconPalette = VisualThemePalette(
    background = Color(0xFF140409),
    surface = Color(0xFF260913),
    surfaceElevated = Color(0xFF380F1E),
    surfaceHighlight = Color(0xFF4D172B),
    surfaceRecessed = Color(0xFF0B0205),
    borderSubtle = Color(0xFF7D2847),
    primaryAccent = Color(0xFFFF477E),
    primarySubdued = Color(0xFF4A1024),
    onPrimaryAccent = Color(0xFFFFFFFF),
    positiveGreen = Color(0xFF34D399),
    positiveSubdued = Color(0xFF0B3828),
    onPositiveGreen = Color(0xFF032116),
    negativeRed = Color(0xFFFF6B35),
    negativeSubdued = Color(0xFF45160C),
    warningGold = Color(0xFFFFD166),
    warningSubdued = Color(0xFF423109),
    onWarningGold = Color(0xFF241A00),
    purpleAccent = Color(0xFFFBBF24),
    textPrimary = Color(0xFFFFF1F5),
    textSecondary = Color(0xFFFECDD8),
    textMuted = Color(0xFFFDA4BA),
    chartGridLine = Color(0xFF3D1222)
)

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

internal val TourmalineLagoonPalette = VisualThemePalette(
    background = Color(0xFF031212),
    surface = Color(0xFF082424),
    surfaceElevated = Color(0xFF103638),
    surfaceHighlight = Color(0xFF184A4D),
    surfaceRecessed = Color(0xFF010909),
    borderSubtle = Color(0xFF297378),
    primaryAccent = Color(0xFF00F5D4),
    primarySubdued = Color(0xFF073B36),
    onPrimaryAccent = Color(0xFF00211C),
    positiveGreen = Color(0xFF4ADE80),
    positiveSubdued = Color(0xFF0D3820),
    onPositiveGreen = Color(0xFF04210F),
    negativeRed = Color(0xFFFF6B8B),
    negativeSubdued = Color(0xFF401422),
    warningGold = Color(0xFFFBBF24),
    warningSubdued = Color(0xFF3B2E08),
    onWarningGold = Color(0xFF241A00),
    purpleAccent = Color(0xFF38BDF8),
    textPrimary = Color(0xFFECFEFF),
    textSecondary = Color(0xFFA7F3D0),
    textMuted = Color(0xFF5EEAD4),
    chartGridLine = Color(0xFF143B3D)
)

internal val TopazSolarGemPalette = VisualThemePalette(
    background = Color(0xFF140904),
    surface = Color(0xFF241208),
    surfaceElevated = Color(0xFF361C0E),
    surfaceHighlight = Color(0xFF4A2714),
    surfaceRecessed = Color(0xFF0B0402),
    borderSubtle = Color(0xFF784222),
    primaryAccent = Color(0xFFFF9F1C),
    primarySubdued = Color(0xFF422606),
    onPrimaryAccent = Color(0xFF241300),
    positiveGreen = Color(0xFF34D399),
    positiveSubdued = Color(0xFF0C3828),
    onPositiveGreen = Color(0xFF032116),
    negativeRed = Color(0xFFFF4D6D),
    negativeSubdued = Color(0xFF42101C),
    warningGold = Color(0xFFFDE047),
    warningSubdued = Color(0xFF403608),
    onWarningGold = Color(0xFF241E00),
    purpleAccent = Color(0xFFFF5C8A),
    textPrimary = Color(0xFFFFF7ED),
    textSecondary = Color(0xFFFED7AA),
    textMuted = Color(0xFFFDBA74),
    chartGridLine = Color(0xFF381D0F)
)

internal val TanzaniteIonPrismPalette = VisualThemePalette(
    background = Color(0xFF06071C),
    surface = Color(0xFF101338),
    surfaceElevated = Color(0xFF191F54),
    surfaceHighlight = Color(0xFF252D73),
    surfaceRecessed = Color(0xFF030410),
    borderSubtle = Color(0xFF414FA8),
    primaryAccent = Color(0xFF60A5FA),
    primarySubdued = Color(0xFF142B59),
    onPrimaryAccent = Color(0xFF04142E),
    positiveGreen = Color(0xFF2EE59D),
    positiveSubdued = Color(0xFF093625),
    onPositiveGreen = Color(0xFF022115),
    negativeRed = Color(0xFFFB7185),
    negativeSubdued = Color(0xFF401424),
    warningGold = Color(0xFFFBBF24),
    warningSubdued = Color(0xFF3D2E08),
    onWarningGold = Color(0xFF241A00),
    purpleAccent = Color(0xFFC084FC),
    textPrimary = Color(0xFFF8FAFC),
    textSecondary = Color(0xFFDBEAFE),
    textMuted = Color(0xFF93C5FD),
    chartGridLine = Color(0xFF1D245E)
)

internal val DragonfruitNeonGemPalette = VisualThemePalette(
    background = Color(0xFF110521),
    surface = Color(0xFF1D0B38),
    surfaceElevated = Color(0xFF2B1352),
    surfaceHighlight = Color(0xFF3B1C6E),
    surfaceRecessed = Color(0xFF090212),
    borderSubtle = Color(0xFF6332AD),
    primaryAccent = Color(0xFFFF2E93),
    primarySubdued = Color(0xFF4A0E31),
    onPrimaryAccent = Color(0xFFFFFFFF),
    positiveGreen = Color(0xFF00F5D4),
    positiveSubdued = Color(0xFF073B3A),
    onPositiveGreen = Color(0xFF022420),
    negativeRed = Color(0xFFFF5C77),
    negativeSubdued = Color(0xFF471020),
    warningGold = Color(0xFFFFD166),
    warningSubdued = Color(0xFF423109),
    onWarningGold = Color(0xFF261A00),
    purpleAccent = Color(0xFF38BDF8),
    textPrimary = Color(0xFFFDF4FF),
    textSecondary = Color(0xFFE9D5FF),
    textMuted = Color(0xFFD8B4FE),
    chartGridLine = Color(0xFF301659)
)

fun AppVisualTheme.tactileSpec(): VisualThemeTactileSpec = when (this) {
    // 1 System Dynamic 3D Glass
    AppVisualTheme.SYSTEM_AUTO -> VisualThemeTactileSpec(
        finishMode = TactileFinishMode.LIQUID_GLASS,
        shadowElevation = 9.dp,
        ledgeHeightDp = 3.4.dp,
        topRimAlpha = 0.68f,
        bottomBevelAlpha = 0.56f,
        innerSheenAlpha = 0.17f,
        glassRefractionAlpha = 0.15f,
        prismBounceAlpha = 0.28f
    )

    // 13 Glossy Enamel 3D Themes
    AppVisualTheme.PEARL_PORCELAIN_GLOSS,
    AppVisualTheme.MINT_MILK_ENAMEL -> VisualThemeTactileSpec(
        finishMode = TactileFinishMode.GLOSSY_ENAMEL,
        shadowElevation = 9.dp,
        ledgeHeightDp = 3.5.dp,
        topRimAlpha = 0.92f,
        bottomBevelAlpha = 0.44f,
        innerSheenAlpha = 0.22f,
        glassRefractionAlpha = 0.10f,
        prismBounceAlpha = 0.26f
    )
    AppVisualTheme.MINT_ENAMEL_ICON,
    AppVisualTheme.OBSIDIAN_CANDY_EMERALD,
    AppVisualTheme.CRIMSON_SUPERCAR_GLOSS,
    AppVisualTheme.ULTRAVIOLET_VINYL -> VisualThemeTactileSpec(
        finishMode = TactileFinishMode.GLOSSY_ENAMEL,
        shadowElevation = 10.dp,
        ledgeHeightDp = 3.8.dp,
        topRimAlpha = 0.74f,
        bottomBevelAlpha = 0.68f,
        innerSheenAlpha = 0.18f,
        glassRefractionAlpha = 0.10f,
        prismBounceAlpha = 0.30f
    )
    AppVisualTheme.COBALT_LACQUER_DOME,
    AppVisualTheme.MIDNIGHT_SAPPHIRE_GEL -> VisualThemeTactileSpec(
        finishMode = TactileFinishMode.GLOSSY_ENAMEL,
        shadowElevation = 12.dp,
        ledgeHeightDp = 4.0.dp,
        topRimAlpha = 0.78f,
        bottomBevelAlpha = 0.72f,
        innerSheenAlpha = 0.19f,
        glassRefractionAlpha = 0.11f,
        prismBounceAlpha = 0.32f
    )
    AppVisualTheme.AMBER_RESIN_CAPSULE,
    AppVisualTheme.JADE_CERAMIC_GLOSS,
    AppVisualTheme.TITANIUM_GLOSS_SHELL,
    AppVisualTheme.CHERRY_ESPRESSO_GLAZE,
    AppVisualTheme.CYBER_LIME_ENAMEL -> VisualThemeTactileSpec(
        finishMode = TactileFinishMode.GLOSSY_ENAMEL,
        shadowElevation = 9.dp,
        ledgeHeightDp = 3.5.dp,
        topRimAlpha = 0.70f,
        bottomBevelAlpha = 0.64f,
        innerSheenAlpha = 0.17f,
        glassRefractionAlpha = 0.09f,
        prismBounceAlpha = 0.28f
    )

    // 13 Liquid Glass 3D Themes
    AppVisualTheme.DIAMOND_ICE_CRYSTAL,
    AppVisualTheme.CLOUD_FROSTED_ALABASTER -> VisualThemeTactileSpec(
        finishMode = TactileFinishMode.LIQUID_GLASS,
        shadowElevation = 9.dp,
        ledgeHeightDp = 3.4.dp,
        topRimAlpha = 0.94f,
        bottomBevelAlpha = 0.40f,
        innerSheenAlpha = 0.21f,
        glassRefractionAlpha = 0.19f,
        prismBounceAlpha = 0.30f
    )
    AppVisualTheme.AURORA_BOREALIS_PANE -> VisualThemeTactileSpec(
        finishMode = TactileFinishMode.LIQUID_GLASS,
        shadowElevation = 12.dp,
        ledgeHeightDp = 3.8.dp,
        topRimAlpha = 0.76f,
        bottomBevelAlpha = 0.62f,
        innerSheenAlpha = 0.18f,
        glassRefractionAlpha = 0.17f,
        prismBounceAlpha = 0.36f
    )
    AppVisualTheme.ARCTIC_LIQUID_GLASS,
    AppVisualTheme.ABYSSAL_SEA_GLASS,
    AppVisualTheme.NEBULA_FROSTED_VIOLET,
    AppVisualTheme.BORDEAUX_WINE_CRYSTAL,
    AppVisualTheme.STARLIGHT_INDIGO_VAPOR -> VisualThemeTactileSpec(
        finishMode = TactileFinishMode.LIQUID_GLASS,
        shadowElevation = 10.dp,
        ledgeHeightDp = 3.6.dp,
        topRimAlpha = 0.72f,
        bottomBevelAlpha = 0.60f,
        innerSheenAlpha = 0.17f,
        glassRefractionAlpha = 0.16f,
        prismBounceAlpha = 0.32f
    )
    AppVisualTheme.SMOKED_QUARTZ_LENS,
    AppVisualTheme.GLACIAL_CYAN_DEW,
    AppVisualTheme.FOREST_MIST_GLASS,
    AppVisualTheme.RAINDROP_SLATE_GLASS,
    AppVisualTheme.HORIZON_TEAL_FROST -> VisualThemeTactileSpec(
        finishMode = TactileFinishMode.LIQUID_GLASS,
        shadowElevation = 9.dp,
        ledgeHeightDp = 3.4.dp,
        topRimAlpha = 0.68f,
        bottomBevelAlpha = 0.58f,
        innerSheenAlpha = 0.16f,
        glassRefractionAlpha = 0.15f,
        prismBounceAlpha = 0.30f
    )

    // 7 Jewel Prism 3D Themes
    AppVisualTheme.ROSE_OPAL_CRYSTAL -> VisualThemeTactileSpec(
        finishMode = TactileFinishMode.JEWEL_PRISM,
        shadowElevation = 9.dp,
        ledgeHeightDp = 3.5.dp,
        topRimAlpha = 0.92f,
        bottomBevelAlpha = 0.42f,
        innerSheenAlpha = 0.21f,
        glassRefractionAlpha = 0.16f,
        prismBounceAlpha = 0.44f
    )
    AppVisualTheme.RUBY_FACET_ICON,
    AppVisualTheme.AMETHYST_GEODE_GLOSS,
    AppVisualTheme.TANZANITE_ION_PRISM,
    AppVisualTheme.DRAGONFRUIT_NEON_GEM -> VisualThemeTactileSpec(
        finishMode = TactileFinishMode.JEWEL_PRISM,
        shadowElevation = 12.dp,
        ledgeHeightDp = 4.0.dp,
        topRimAlpha = 0.80f,
        bottomBevelAlpha = 0.70f,
        innerSheenAlpha = 0.19f,
        glassRefractionAlpha = 0.15f,
        prismBounceAlpha = 0.48f
    )
    AppVisualTheme.TOURMALINE_LAGOON,
    AppVisualTheme.TOPAZ_SOLAR_GEM -> VisualThemeTactileSpec(
        finishMode = TactileFinishMode.JEWEL_PRISM,
        shadowElevation = 10.dp,
        ledgeHeightDp = 3.7.dp,
        topRimAlpha = 0.76f,
        bottomBevelAlpha = 0.66f,
        innerSheenAlpha = 0.18f,
        glassRefractionAlpha = 0.14f,
        prismBounceAlpha = 0.44f
    )

    // 6 OLED 3D Chrome & Mirror Glass Themes
    AppVisualTheme.SOLAR_QUARTZ_CHROME -> VisualThemeTactileSpec(
        finishMode = TactileFinishMode.CHROME_MIRROR,
        shadowElevation = 8.dp,
        ledgeHeightDp = 3.4.dp,
        topRimAlpha = 0.88f,
        bottomBevelAlpha = 0.44f,
        innerSheenAlpha = 0.18f,
        glassRefractionAlpha = 0.13f,
        prismBounceAlpha = 0.34f
    )
    AppVisualTheme.OLED_MINT_CHROME,
    AppVisualTheme.OLED_INFRARED_GLASS,
    AppVisualTheme.OLED_LIQUID_GOLD,
    AppVisualTheme.OLED_CYBER_SAPPHIRE,
    AppVisualTheme.OLED_PLATINUM_MERCURY -> VisualThemeTactileSpec(
        finishMode = TactileFinishMode.CHROME_MIRROR,
        shadowElevation = 8.dp,
        ledgeHeightDp = 3.6.dp,
        topRimAlpha = 0.82f,
        bottomBevelAlpha = 0.74f,
        innerSheenAlpha = 0.15f,
        glassRefractionAlpha = 0.12f,
        prismBounceAlpha = 0.40f
    )

    // 10 Chromostereopsis (3D Optical Depth) Themes
    AppVisualTheme.CHROMO_CLASSIC_RED_BLUE,
    AppVisualTheme.CHROMO_CRIMSON_ABYSS,
    AppVisualTheme.CHROMO_SOLAR_ULTRAVIOLET,
    AppVisualTheme.CHROMO_NEON_CYBER,
    AppVisualTheme.CHROMO_BLOOD_AND_ICE,
    AppVisualTheme.CHROMO_INFERNO_DEPTH,
    AppVisualTheme.CHROMO_LASER_RUBY,
    AppVisualTheme.CHROMO_PLASMA_GOLD,
    AppVisualTheme.CHROMO_CORAL_TRENCH,
    AppVisualTheme.CHROMO_INFRARED_VOID -> VisualThemeTactileSpec(
        finishMode = TactileFinishMode.CHROMOSTEREOPSIS,
        shadowElevation = 0.dp,
        ledgeHeightDp = 3.4.dp,
        topRimAlpha = 0.0f,
        bottomBevelAlpha = 0.72f,
        innerSheenAlpha = 0.0f,
        glassRefractionAlpha = 0.0f,
        prismBounceAlpha = 0.0f
    )
}

/**
 * Plane +1: Hardware-accelerated cached 3D Raised Slab & Rounded Bevel surface renderer for cards,
 * trade/flow rows, analytics panels, dialogs, and floating menu sheets across all 50 themes.
 *
 * - On flush edge-to-edge slabs (`shape === RectangleShape`), renders zero squircle corners:
 *   instead sculpting a full-width 3D rounded top specular bevel, strong upper gloss/glass
 *   reflections, subtle side bevel contours, a physical 3D extruded bottom thickness ledge, and
 *   a recessed cast-shadow groove between stacked slabs.
 * - On floating rounded cards/menus (`8dp–12dp`), renders deep cast shadows, dual-ring 3D rounded
 *   bevels, top gloss arcs, diagonal glass refraction, and an extruded 3D bottom lip.
 */
fun Modifier.appThemeTactileSurface(
    shape: Shape = AppThemeCardShape,
    theme: AppVisualTheme = ActiveVisualThemeState.currentTheme
): Modifier {
    val spec = theme.tactileSpec()
    val palette = theme.palette()
    val geometry = theme.geometry()
    val isLight = theme.effectiveIsLight()
    val isFlushEdgeToEdge = shape === RectangleShape

    val shadowMod = if (!isFlushEdgeToEdge && spec.shadowElevation > 0.dp) {
        val spot = if (isLight) {
            Color(0xFF0F172A).copy(alpha = 0.28f)
        } else {
            Color.Black.copy(alpha = 0.86f)
        }
        Modifier.shadow(
            elevation = spec.shadowElevation,
            shape = shape,
            clip = false,
            ambientColor = spot,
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
                    red = (palette.primaryAccent.red * 0.32f + 0.68f).coerceIn(0f, 1f),
                    green = (palette.primaryAccent.green * 0.32f + 0.68f).coerceIn(0f, 1f),
                    blue = (palette.primaryAccent.blue * 0.32f + 0.68f).coerceIn(0f, 1f),
                    alpha = 1f
                )
            }

            val ledgePx = spec.ledgeHeightDp.toPx().coerceAtMost(h * 0.14f)
            val shadowGroovePx = if (isFlushEdgeToEdge) 2.2.dp.toPx().coerceAtMost(h * 0.08f) else 0f
            val topBevelRollPx = 6.5.dp.toPx().coerceAtMost(h * 0.22f)
            val sideBevelPx = 3.5.dp.toPx().coerceAtMost(w * 0.05f)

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

            // Curved upper 3D gloss crown arc (kept in top ~30% so text stays ultra-crisp)
            val domeHeight = (bezelH * 0.32f).coerceIn(10f, 76.dp.toPx())
            val convexDomePath = Path().apply {
                moveTo(bezelLeft, bezelTop)
                lineTo(bezelRight, bezelTop)
                lineTo(bezelRight, bezelTop + domeHeight * 0.62f)
                quadraticTo(
                    bezelLeft + bezelW * 0.5f,
                    bezelTop + domeHeight * 1.10f,
                    bezelLeft,
                    bezelTop + domeHeight * 0.72f
                )
                close()
            }

            val domeBrush = Brush.verticalGradient(
                colorStops = arrayOf(
                    0.00f to specularTint.copy(alpha = spec.innerSheenAlpha),
                    0.35f to specularTint.copy(alpha = spec.innerSheenAlpha * 0.30f),
                    1.00f to Color.Transparent
                ),
                startY = bezelTop,
                endY = bezelTop + domeHeight * 1.10f
            )

            // Sculpted 3D rounded top bevel cushion roll-off
            val topRoundedBevelBrush = Brush.verticalGradient(
                colorStops = arrayOf(
                    0.00f to specularTint.copy(alpha = (spec.topRimAlpha * 0.68f).coerceIn(0f, 1f)),
                    0.26f to palette.primaryAccent.copy(alpha = (spec.topRimAlpha * 0.32f).coerceIn(0f, 1f)),
                    0.62f to specularTint.copy(alpha = (spec.innerSheenAlpha * 0.24f).coerceIn(0f, 1f)),
                    1.00f to Color.Transparent
                ),
                startY = bezelTop,
                endY = bezelTop + topBevelRollPx
            )

            val leftBevelBrush = Brush.horizontalGradient(
                colors = listOf(
                    specularTint.copy(alpha = if (isLight) 0.45f else 0.22f),
                    Color.Transparent
                ),
                startX = bezelLeft,
                endX = bezelLeft + sideBevelPx
            )

            val rightBevelBrush = Brush.horizontalGradient(
                colors = listOf(
                    Color.Transparent,
                    if (isLight) palette.borderSubtle.copy(alpha = 0.36f) else Color.Black.copy(alpha = 0.42f)
                ),
                startX = bezelRight - sideBevelPx,
                endX = bezelRight
            )

            // Medium diagonal liquid-glass / jewel prism light streak
            val refractionBrush = Brush.linearGradient(
                colorStops = arrayOf(
                    0.00f to specularTint.copy(alpha = spec.glassRefractionAlpha * 0.56f),
                    0.18f to Color.Transparent,
                    0.42f to specularTint.copy(alpha = spec.glassRefractionAlpha * 0.64f),
                    0.52f to palette.primaryAccent.copy(alpha = spec.glassRefractionAlpha * 0.36f),
                    0.68f to Color.Transparent,
                    1.00f to palette.purpleAccent.copy(alpha = spec.prismBounceAlpha * 0.24f)
                ),
                start = Offset(bezelLeft, bezelTop),
                end = Offset(bezelRight, bezelBottom)
            )

            // Physical 3D extruded bottom thickness wall (ledge)
            val ledgeTopY = (bezelBottom - ledgePx).coerceAtLeast(bezelTop)
            val ledgeWallTopColor = if (isLight) {
                Color(
                    red = (palette.borderSubtle.red * 0.78f + palette.primaryAccent.red * 0.22f).coerceIn(0f, 1f),
                    green = (palette.borderSubtle.green * 0.78f + palette.primaryAccent.green * 0.22f).coerceIn(0f, 1f),
                    blue = (palette.borderSubtle.blue * 0.78f + palette.primaryAccent.blue * 0.22f).coerceIn(0f, 1f),
                    alpha = (spec.bottomBevelAlpha * 1.15f).coerceIn(0.28f, 0.72f)
                )
            } else {
                Color(
                    red = (palette.surfaceRecessed.red * 0.70f).coerceIn(0f, 1f),
                    green = (palette.surfaceRecessed.green * 0.70f).coerceIn(0f, 1f),
                    blue = (palette.surfaceRecessed.blue * 0.70f).coerceIn(0f, 1f),
                    alpha = (spec.bottomBevelAlpha * 1.12f).coerceIn(0.48f, 0.88f)
                )
            }
            val ledgeWallBottomColor = if (isLight) {
                Color(0xFF0F172A).copy(alpha = (spec.bottomBevelAlpha * 0.85f).coerceIn(0.22f, 0.56f))
            } else {
                Color.Black.copy(alpha = 0.88f)
            }
            val ledgeWallBrush = Brush.verticalGradient(
                colors = listOf(ledgeWallTopColor, ledgeWallBottomColor),
                startY = ledgeTopY,
                endY = bezelBottom
            )

            val shadowGrooveBrush = Brush.verticalGradient(
                colors = listOf(
                    if (isLight) Color(0xFF0F172A).copy(alpha = 0.26f) else Color.Black.copy(alpha = 0.92f),
                    if (isLight) palette.background.copy(alpha = 0.75f) else Color.Black.copy(alpha = 0.65f)
                ),
                startY = bezelBottom,
                endY = h
            )

            val rimTopLeft = if (isLight) {
                Color.White.copy(alpha = spec.topRimAlpha)
            } else {
                specularTint.copy(alpha = spec.topRimAlpha)
            }
            val rimMid = palette.primaryAccent.copy(alpha = (spec.topRimAlpha * 0.62f).coerceIn(0f, 1f))
            val rimBottomRight = when (spec.finishMode) {
                TactileFinishMode.JEWEL_PRISM -> palette.purpleAccent.copy(alpha = spec.prismBounceAlpha)
                TactileFinishMode.CHROME_MIRROR -> palette.primaryAccent.copy(alpha = spec.prismBounceAlpha)
                TactileFinishMode.LIQUID_GLASS -> specularTint.copy(alpha = spec.prismBounceAlpha * 0.75f)
                TactileFinishMode.GLOSSY_ENAMEL -> palette.borderSubtle.copy(alpha = 0.70f)
                TactileFinishMode.CHROMOSTEREOPSIS -> palette.borderSubtle
            }

            val rimBrush = Brush.linearGradient(
                colorStops = arrayOf(
                    0.0f to rimTopLeft,
                    0.36f to rimMid,
                    0.70f to palette.borderSubtle.copy(alpha = 0.45f),
                    1.0f to rimBottomRight
                ),
                start = Offset(bezelLeft, bezelTop),
                end = Offset(bezelRight, bezelBottom)
            )

            val innerRidgeInset = 1.6.dp.toPx()
            val innerRidgeCorner = (cornerPx - innerRidgeInset).coerceAtLeast(0f)
            val innerRidgeBrush = Brush.verticalGradient(
                colors = listOf(
                    Color.White.copy(alpha = if (isLight) 0.75f else 0.34f),
                    Color.Transparent
                ),
                startY = bezelTop + innerRidgeInset,
                endY = bezelTop + (bezelH * 0.42f)
            )

            val rimStrokeWidth = if (spec.finishMode == TactileFinishMode.CHROME_MIRROR) {
                1.75.dp.toPx()
            } else {
                1.45.dp.toPx()
            }
            val sheenBlendMode = BlendMode.SrcOver

            onDrawWithContent {
                drawContent()
                if (w > 8f && h > 8f) {
                    if (spec.finishMode == TactileFinishMode.CHROMOSTEREOPSIS) {
                        // Preserve pure #000000 / #050508 optical plane separation without white gloss wash.
                        // Flush cards already render their own 1.dp Recede (default) or Pop (active) borders;
                        // floating rounded cards receive a crisp 1.dp Recede depth rim.
                        if (isFlushEdgeToEdge) {
                            if (shadowGroovePx > 0f && h > shadowGroovePx * 3f) {
                                drawRect(
                                    color = Color(0xFF000000),
                                    topLeft = Offset(0f, bezelBottom),
                                    size = Size(w, shadowGroovePx)
                                )
                            }
                        } else {
                            drawRoundRect(
                                color = palette.borderSubtle,
                                topLeft = Offset(bezelLeft, bezelTop),
                                size = Size(bezelW, bezelH),
                                cornerRadius = CornerRadius(cornerPx, cornerPx),
                                style = Stroke(width = 1.dp.toPx())
                            )
                        }
                    } else {
                        clipPath(clipSlabPath) {
                            // 1. Diagonal liquid-glass / jewel prism refraction band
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

                            // 2. Strong upper convex gloss reflection dome
                            drawPath(
                                path = convexDomePath,
                                brush = domeBrush,
                                blendMode = sheenBlendMode
                            )

                            // 3. Sculpted 3D rounded top & side bevel roll-offs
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

                            // 4. Physical 3D extruded bottom thickness ledge + bevel crease line
                            if (bezelH > ledgePx * 2.5f) {
                                drawRect(
                                    brush = ledgeWallBrush,
                                    topLeft = Offset(bezelLeft, ledgeTopY),
                                    size = Size(bezelW, ledgePx)
                                )
                                drawLine(
                                    color = palette.primaryAccent.copy(alpha = if (isLight) 0.28f else 0.36f),
                                    start = Offset(bezelLeft, ledgeTopY),
                                    end = Offset(bezelRight, ledgeTopY),
                                    strokeWidth = 1.dp.toPx()
                                )
                            }
                        }

                        if (isFlushEdgeToEdge) {
                            // Crisp top specular crest line + recessed cast-shadow groove underneath slab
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
                            // Dual-ring 3D rounded bevel rim on floating cards & menu sheets (no squircle)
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
 * Plane +2: Bold 3D Extruded Keycap, Button, Navigation Slot, and Status Pill renderer.
 * Draws full-strength 3D physical thickness ledges, cast drop shadows, convex cylinder body
 * gradients, strong top gloss domes, and 3D rounded bevel rims *behind* foreground icons/labels
 * so text stays 100% sharp while preserving exact outer touch-target bounds (`boundsInRoot`).
 */
fun Modifier.appTheme3dGlossPill(
    containerColor: Color,
    accentColor: Color = NeonCyan,
    cornerRadius: Dp = 7.dp,
    isSelected: Boolean = false,
    insetDp: Dp = 0.dp,
    theme: AppVisualTheme = ActiveVisualThemeState.currentTheme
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
        // Clamp to clean non-squircle 3D rounded bevel corner
        val maxBevelCorner = 10.dp.toPx().coerceAtMost(minOf(w, h) * 0.42f)
        val radiusPx = cornerRadius.toPx().coerceAtMost(maxBevelCorner)

        val shadowDropPx = (h * 0.08f).coerceIn(1.2.dp.toPx(), 2.4.dp.toPx())
        val ledgeHeight = (h * 0.19f).coerceIn(2.2.dp.toPx(), 4.2.dp.toPx())
        val faceBottom = (bottom - shadowDropPx).coerceAtLeast(top + 2f)
        val faceH = (faceBottom - top).coerceAtLeast(2f)

        val outerShadowRect = RoundRect(
            rect = Rect(left, top + shadowDropPx, right, bottom),
            cornerRadius = CornerRadius(radiusPx, radiusPx)
        )
        val outerShadowPath = Path().apply { addRoundRect(outerShadowRect) }

        val pillFaceRect = RoundRect(
            rect = Rect(left, top, right, faceBottom),
            cornerRadius = CornerRadius(radiusPx, radiusPx)
        )
        val pillFacePath = Path().apply { addRoundRect(pillFaceRect) }

        val domeH = (faceH * 0.50f).coerceAtLeast(4f)
        val domePath = Path().apply {
            moveTo(left, top)
            lineTo(right, top)
            lineTo(right, top + domeH * 0.68f)
            quadraticTo(left + w * 0.5f, top + domeH * 1.14f, left, top + domeH * 0.76f)
            close()
        }

        val resolvedContainer = if (containerColor.alpha < 0.05f) {
            palette.surfaceElevated
        } else {
            containerColor
        }

        val crownColor = if (isSelected) {
            Color(
                red = (resolvedContainer.red * 0.72f + 0.28f).coerceIn(0f, 1f),
                green = (resolvedContainer.green * 0.72f + 0.28f).coerceIn(0f, 1f),
                blue = (resolvedContainer.blue * 0.72f + 0.28f).coerceIn(0f, 1f),
                alpha = resolvedContainer.alpha.coerceAtLeast(0.88f)
            )
        } else if (isLight) {
            Color(
                red = (resolvedContainer.red * 0.85f + 0.15f).coerceIn(0f, 1f),
                green = (resolvedContainer.green * 0.85f + 0.15f).coerceIn(0f, 1f),
                blue = (resolvedContainer.blue * 0.85f + 0.15f).coerceIn(0f, 1f),
                alpha = resolvedContainer.alpha.coerceAtLeast(0.92f)
            )
        } else {
            Color(
                red = (palette.surfaceHighlight.red * 0.68f + accentColor.red * 0.18f + 0.14f).coerceIn(0f, 1f),
                green = (palette.surfaceHighlight.green * 0.68f + accentColor.green * 0.18f + 0.14f).coerceIn(0f, 1f),
                blue = (palette.surfaceHighlight.blue * 0.68f + accentColor.blue * 0.18f + 0.14f).coerceIn(0f, 1f),
                alpha = resolvedContainer.alpha.coerceAtLeast(0.75f)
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
                red = (resolvedContainer.red * 0.65f).coerceIn(0f, 1f),
                green = (resolvedContainer.green * 0.65f).coerceIn(0f, 1f),
                blue = (resolvedContainer.blue * 0.65f).coerceIn(0f, 1f),
                alpha = resolvedContainer.alpha.coerceAtLeast(0.86f)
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
            isSelected && isLight -> 0.32f
            isSelected -> 0.24f
            isLight -> 0.34f
            else -> 0.18f
        }
        val glossDomeBrush = Brush.verticalGradient(
            colors = listOf(
                Color.White.copy(alpha = glossBoost),
                Color.White.copy(alpha = glossBoost * 0.26f),
                Color.Transparent
            ),
            startY = top,
            endY = top + domeH * 1.14f
        )

        val glassStreakBrush = Brush.linearGradient(
            colorStops = arrayOf(
                0.0f to Color.White.copy(alpha = if (isSelected) 0.17f else 0.11f),
                0.32f to Color.Transparent,
                0.52f to accentColor.copy(alpha = if (isSelected) 0.16f else 0.10f),
                1.0f to Color.Transparent
            ),
            start = Offset(left, top),
            end = Offset(right, faceBottom)
        )

        // Physical 3D lower thickness ledge color
        val ledgeTopY = (faceBottom - ledgeHeight).coerceAtLeast(top)
        val ledgeColorTop = if (isSelected) {
            Color(
                red = (accentColor.red * 0.48f).coerceIn(0f, 1f),
                green = (accentColor.green * 0.48f).coerceIn(0f, 1f),
                blue = (accentColor.blue * 0.48f).coerceIn(0f, 1f),
                alpha = 0.88f
            )
        } else if (isLight) {
            palette.borderSubtle.copy(alpha = 0.78f)
        } else {
            Color.Black.copy(alpha = 0.68f)
        }
        val ledgeColorBottom = if (isLight) {
            Color(0xFF0F172A).copy(alpha = 0.34f)
        } else {
            Color.Black.copy(alpha = 0.88f)
        }
        val ledgeBrush = Brush.verticalGradient(
            colors = listOf(ledgeColorTop, ledgeColorBottom),
            startY = ledgeTopY,
            endY = faceBottom
        )

        val rimTop = when {
            isSelected -> Color.White.copy(alpha = 0.92f)
            isLight -> Color.White.copy(alpha = 0.96f)
            else -> Color(
                red = (accentColor.red * 0.45f + 0.55f).coerceIn(0f, 1f),
                green = (accentColor.green * 0.45f + 0.55f).coerceIn(0f, 1f),
                blue = (accentColor.blue * 0.45f + 0.55f).coerceIn(0f, 1f),
                alpha = 0.76f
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
                0.45f to accentColor.copy(alpha = if (isSelected) 0.85f else 0.48f),
                1.0f to rimBottom
            ),
            start = Offset(left, top),
            end = Offset(right, faceBottom)
        )
        val strokePx = if (isSelected) 1.65.dp.toPx() else 1.25.dp.toPx()
        val dropShadowColor = if (isLight) {
            Color(0xFF0F172A).copy(alpha = if (isSelected) 0.26f else 0.18f)
        } else {
            Color.Black.copy(alpha = if (isSelected) 0.82f else 0.72f)
        }

        onDrawWithContent {
            if (w > 4f && h > 4f) {
                if (spec.finishMode == TactileFinishMode.CHROMOSTEREOPSIS) {
                    // Chromostereopsis 3D optical keycap: pure #000000 channel behind, #050508 or Pop fill,
                    // crisp 1.dp Pop outline when selected and crisp 1.dp Recede outline when inactive.
                    if (insetPx > 0f) {
                        drawRect(color = palette.background)
                    }
                    val chromoFill = if (isSelected) resolvedContainer else palette.surface
                    val chromoBorder = if (isSelected) accentColor else palette.borderSubtle
                    drawRoundRect(
                        color = chromoFill,
                        topLeft = Offset(left, top),
                        size = Size(w, h),
                        cornerRadius = CornerRadius(radiusPx, radiusPx)
                    )
                    drawRoundRect(
                        color = chromoBorder,
                        topLeft = Offset(left, top),
                        size = Size(w, h),
                        cornerRadius = CornerRadius(radiusPx, radiusPx),
                        style = Stroke(width = 1.dp.toPx())
                    )
                } else {
                    // Recessed channel fill behind flush bar keycaps
                    if (insetPx > 0f) {
                        drawRect(color = palette.surfaceRecessed)
                    }

                    // 1. Cast drop shadow underneath the 3D keycap
                    drawPath(path = outerShadowPath, color = dropShadowColor)

                    // 2. Sculpted 3D convex body + top gloss + diagonal glass + physical bottom ledge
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

                        if (faceH > ledgeHeight * 1.8f) {
                            drawRect(
                                brush = ledgeBrush,
                                topLeft = Offset(left, ledgeTopY),
                                size = Size(w, ledgeHeight)
                            )
                        }
                    }

                    // 3. 3D Rounded Bevel Rim
                    drawRoundRect(
                        brush = rimBrush,
                        topLeft = Offset(left, top),
                        size = Size(w, faceH),
                        cornerRadius = CornerRadius(radiusPx, radiusPx),
                        style = Stroke(width = strokePx)
                    )
                }
            }
            drawContent()
        }
    }
}

/**
 * Plane -1: Carved 3D Sunken Inner Box / Recessed Data Well renderer.
 * Renders a concave recessed background, dark top & left inner cast shadows (as if the surrounding
 * raised card casts an overhang shadow into the cavity), and a bright bottom-right specular
 * catchlight rim *behind* foreground text and icons.
 */
fun Modifier.appTheme3dSunkenWell(
    containerColor: Color = Color.Unspecified,
    accentColor: Color = NeonCyan,
    cornerRadius: Dp = 7.dp,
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
        val maxCorner = 10.dp.toPx().coerceAtMost(minOf(w, h) * 0.42f)
        val radiusPx = cornerRadius.toPx().coerceAtMost(maxCorner)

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
                red = (containerColor.red * 0.94f + palette.surfaceRecessed.red * 0.06f).coerceIn(0f, 1f),
                green = (containerColor.green * 0.94f + palette.surfaceRecessed.green * 0.06f).coerceIn(0f, 1f),
                blue = (containerColor.blue * 0.94f + palette.surfaceRecessed.blue * 0.06f).coerceIn(0f, 1f),
                alpha = 1f
            )
        } else {
            Color(
                red = (palette.surfaceRecessed.red * 0.72f + containerColor.red * 0.28f).coerceIn(0f, 1f),
                green = (palette.surfaceRecessed.green * 0.72f + containerColor.green * 0.28f).coerceIn(0f, 1f),
                blue = (palette.surfaceRecessed.blue * 0.72f + containerColor.blue * 0.28f).coerceIn(0f, 1f),
                alpha = 1f
            )
        }

        val lowerWellTone = if (isLight) {
            palette.surface
        } else {
            palette.surface.copy(alpha = 0.96f)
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
                if (isLight) Color(0xFF0F172A).copy(alpha = 0.22f) else Color.Black.copy(alpha = 0.74f),
                Color.Transparent
            ),
            startY = top,
            endY = top + topInnerShadowH
        )

        val leftShadowBrush = Brush.horizontalGradient(
            colors = listOf(
                if (isLight) Color(0xFF0F172A).copy(alpha = 0.16f) else Color.Black.copy(alpha = 0.56f),
                Color.Transparent
            ),
            startX = left,
            endX = left + leftInnerShadowW
        )

        // Inverted sunken bevel rim: dark undercut at top-left, bright specular catchlight at bottom-right
        val rimDarkTopLeft = if (isLight) {
            palette.borderSubtle.copy(alpha = 0.92f)
        } else {
            Color.Black.copy(alpha = 0.86f)
        }
        val rimBrightBottomRight = if (isLight) {
            Color.White.copy(alpha = 0.95f)
        } else {
            Color(
                red = (accentColor.red * 0.55f + 0.45f).coerceIn(0f, 1f),
                green = (accentColor.green * 0.55f + 0.45f).coerceIn(0f, 1f),
                blue = (accentColor.blue * 0.55f + 0.45f).coerceIn(0f, 1f),
                alpha = 0.56f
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
                        style = Stroke(width = 1.25.dp.toPx())
                    )
                }
            }
            drawContent()
        }
    }
}

