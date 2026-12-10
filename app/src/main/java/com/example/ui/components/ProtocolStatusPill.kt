package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.MintlayerGreen
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.PurpleAccent
import com.example.ui.theme.RobotoMonoFontFamily
import com.example.ui.theme.WhaleGold

/**
 * Standardized protocol status pills used across Wallet, Trade/Bridge, Stake, and Explorer/Radar.
 */
enum class ProtocolStatusPillKind(val label: String, val color: Color) {
    MEMPOOL("MEMPOOL", WhaleGold),
    CONFIRMED("CONFIRMED", MintlayerGreen),
    ON_CHAIN_DEX("ON-CHAIN DEX", MintlayerGreen),
    STAKED("STAKED", NeonCyan),
    ATOMIC_SWAP("ATOMIC SWAP", WhaleGold),
    BRIDGE("BRIDGE", PurpleAccent)
}

@Composable
fun ProtocolStatusPill(
    kind: ProtocolStatusPillKind,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(kind.color.copy(alpha = 0.16f))
            .border(1.dp, kind.color.copy(alpha = 0.75f), RoundedCornerShape(6.dp))
            .padding(horizontal = 7.dp, vertical = 2.dp)
            .testTag("status_pill_${kind.name}")
    ) {
        Text(
            text = kind.label,
            color = kind.color,
            fontFamily = RobotoMonoFontFamily,
            fontWeight = FontWeight.Black,
            fontSize = 11.5.sp,
            maxLines = Int.MAX_VALUE
        )
    }
}
