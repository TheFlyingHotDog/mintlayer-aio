package com.example.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.AppThemeChipCornerRadius
import com.example.ui.theme.AppThemeChipShape
import com.example.ui.theme.MintlayerGreen
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.PurpleAccent
import com.example.ui.theme.RobotoMonoFontFamily
import com.example.ui.theme.WhaleGold
import com.example.ui.theme.appTheme3dGlossPill

/**
 * Standardized protocol status pills used across Wallet, Trade/Bridge, Stake, and Explorer/Radar.
 * Resolves colors dynamically from the active visual theme tokens on every composition.
 */
enum class ProtocolStatusPillKind(val label: String) {
    MEMPOOL("MEMPOOL"),
    CONFIRMED("CONFIRMED"),
    ON_CHAIN_DEX("ON-CHAIN DEX"),
    STAKED("STAKED"),
    ATOMIC_SWAP("ATOMIC SWAP"),
    BRIDGE("BRIDGE");

    val color: Color
        get() = when (this) {
            MEMPOOL -> WhaleGold
            CONFIRMED -> MintlayerGreen
            ON_CHAIN_DEX -> MintlayerGreen
            STAKED -> NeonCyan
            ATOMIC_SWAP -> WhaleGold
            BRIDGE -> PurpleAccent
        }
}

@Composable
fun ProtocolStatusPill(
    kind: ProtocolStatusPillKind,
    modifier: Modifier = Modifier
) {
    val accent = kind.color
    Box(
        modifier = modifier
            .clip(AppThemeChipShape)
            .appTheme3dGlossPill(
                containerColor = accent.copy(alpha = 0.18f),
                accentColor = accent,
                cornerRadius = AppThemeChipCornerRadius,
                isSelected = false
            )
            .padding(horizontal = 8.dp, vertical = 3.dp)
            .testTag("status_pill_${kind.name}")
    ) {
        Text(
            text = kind.label,
            color = accent,
            fontFamily = RobotoMonoFontFamily,
            fontWeight = FontWeight.Black,
            fontSize = 11.5.sp,
            maxLines = Int.MAX_VALUE
        )
    }
}
