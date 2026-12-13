package com.example.ui.theme

import androidx.compose.ui.graphics.Color

// ==================== 10 CHROMOSTEREOPSIS (3D OPTICAL DEPTH) PALETTES ====================
// Every palette enforces:
// - Pure #000000 canvas/background (triggers the 3D chromostereopsis optical illusion)
// - #050508 card/surface with 1.dp borders (Recede for default cards, Pop for active/selected cards)
// - #FFFFFF primary text/balances/addresses and #B8C0CC secondary labels
// - Pop (Foreground) mapped to primaryAccent (primary buttons, active nav, key badges, highlights)
// - Recede (Depth) mapped to borderSubtle, chartGridLine, and purpleAccent (card outlines, inactive icons, gridlines, secondary accents)
// - Strictly achromatic/dark-pop onPrimaryAccent & primarySubdued (NEVER Pop text on Recede bg or vice versa)

private fun chromostereopsisPalette(
    pop: Color,
    recede: Color,
    onPop: Color,
    popSubdued: Color
): VisualThemePalette = VisualThemePalette(
    background = Color(0xFF000000),
    surface = Color(0xFF050508),
    surfaceElevated = Color(0xFF0A0A10),
    surfaceHighlight = Color(0xFF12121A),
    surfaceRecessed = Color(0xFF000000),
    borderSubtle = recede,
    primaryAccent = pop,
    primarySubdued = popSubdued,
    onPrimaryAccent = onPop,
    positiveGreen = Color(0xFF22E58A),
    positiveSubdued = Color(0xFF062919),
    onPositiveGreen = Color(0xFF001A0E),
    negativeRed = Color(0xFFFF4D5A),
    negativeSubdued = Color(0xFF33090E),
    warningGold = Color(0xFFFFC933),
    warningSubdued = Color(0xFF332604),
    onWarningGold = Color(0xFF1A1200),
    purpleAccent = recede,
    textPrimary = Color(0xFFFFFFFF),
    textSecondary = Color(0xFFB8C0CC),
    textMuted = Color(0xFF8C96A6),
    chartGridLine = recede
)

// 1. Chromo: Classic Red/Blue — Pop #FF1E27 | Recede #1A4BFF
internal val ChromoClassicRedBluePalette = chromostereopsisPalette(
    pop = Color(0xFFFF1E27),
    recede = Color(0xFF1A4BFF),
    onPop = Color(0xFFFFFFFF),
    popSubdued = Color(0xFF2B0609)
)

// 2. Chromo: Crimson Abyss — Pop #FF003C | Recede #3B00FF
internal val ChromoCrimsonAbyssPalette = chromostereopsisPalette(
    pop = Color(0xFFFF003C),
    recede = Color(0xFF3B00FF),
    onPop = Color(0xFFFFFFFF),
    popSubdued = Color(0xFF2B030D)
)

// 3. Chromo: Solar Ultraviolet — Pop #FF7A00 | Recede #6A00FF
internal val ChromoSolarUltravioletPalette = chromostereopsisPalette(
    pop = Color(0xFFFF7A00),
    recede = Color(0xFF6A00FF),
    onPop = Color(0xFF000000),
    popSubdued = Color(0xFF2B1500)
)

// 4. Chromo: Neon Cyber — Pop #FF007F | Recede #0044FF
internal val ChromoNeonCyberPalette = chromostereopsisPalette(
    pop = Color(0xFFFF007F),
    recede = Color(0xFF0044FF),
    onPop = Color(0xFFFFFFFF),
    popSubdued = Color(0xFF2B0317)
)

// 5. Chromo: Blood & Ice — Pop #FF2A00 | Recede #00C8FF
internal val ChromoBloodAndIcePalette = chromostereopsisPalette(
    pop = Color(0xFFFF2A00),
    recede = Color(0xFF00C8FF),
    onPop = Color(0xFFFFFFFF),
    popSubdued = Color(0xFF2B0800)
)

// 6. Chromo: Inferno Depth — Pop #FF5500 | Recede #142BFF
internal val ChromoInfernoDepthPalette = chromostereopsisPalette(
    pop = Color(0xFFFF5500),
    recede = Color(0xFF142BFF),
    onPop = Color(0xFF000000),
    popSubdued = Color(0xFF2B0F00)
)

// 7. Chromo: Laser Ruby — Pop #E60026 | Recede #0066FF
internal val ChromoLaserRubyPalette = chromostereopsisPalette(
    pop = Color(0xFFE60026),
    recede = Color(0xFF0066FF),
    onPop = Color(0xFFFFFFFF),
    popSubdued = Color(0xFF260309)
)

// 8. Chromo: Plasma Gold — Pop #FFB800 | Recede #5500FF
internal val ChromoPlasmaGoldPalette = chromostereopsisPalette(
    pop = Color(0xFFFFB800),
    recede = Color(0xFF5500FF),
    onPop = Color(0xFF000000),
    popSubdued = Color(0xFF2B1F00)
)

// 9. Chromo: Coral Trench — Pop #FF3B30 | Recede #007AFF
internal val ChromoCoralTrenchPalette = chromostereopsisPalette(
    pop = Color(0xFFFF3B30),
    recede = Color(0xFF007AFF),
    onPop = Color(0xFFFFFFFF),
    popSubdued = Color(0xFF2B0B09)
)

// 10. Chromo: Infrared Void — Pop #D90429 | Recede #480CA8
internal val ChromoInfraredVoidPalette = chromostereopsisPalette(
    pop = Color(0xFFD90429),
    recede = Color(0xFF480CA8),
    onPop = Color(0xFFFFFFFF),
    popSubdued = Color(0xFF240309)
)
