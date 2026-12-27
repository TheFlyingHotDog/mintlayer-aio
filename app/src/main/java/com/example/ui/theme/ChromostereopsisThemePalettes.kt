package com.example.ui.theme

import androidx.compose.ui.graphics.Color

// ==================== CURATED CHROMOSTEREOPSIS (3D OPTICAL DEPTH) PALETTES ====================
// Every palette enforces:
// - Pure #000000 canvas/background (triggers the 3D chromostereopsis optical illusion)
// - #050508 card/surface with 1.dp borders (Recede for default cards, Pop for active/selected cards)
// - #FFFFFF primary text/balances/addresses and #B8C0CC secondary labels
// - Pop (Foreground) mapped to primaryAccent (primary buttons, active nav, key badges, highlights)
// - Recede (Depth) mapped to borderSubtle, chartGridLine, and purpleAccent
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
    onPop = Color(0xFF000000),
    popSubdued = Color(0xFF2B0609)
)

// 2. Chromo: Solar Ultraviolet — Pop #FF7A00 | Recede #6A00FF
internal val ChromoSolarUltravioletPalette = chromostereopsisPalette(
    pop = Color(0xFFFF7A00),
    recede = Color(0xFF6A00FF),
    onPop = Color(0xFF000000),
    popSubdued = Color(0xFF2B1500)
)
