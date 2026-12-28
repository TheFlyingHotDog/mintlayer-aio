package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Calculate
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.StakingPoolLeaderboardEntry
import com.example.ui.theme.AppThemeFlushCardShape
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.MintlayerGreen
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.RobotoMonoFontFamily
import com.example.ui.theme.SurfaceDark
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WhaleGold
import com.example.ui.theme.appThemeTactileSurface
import java.util.Locale
import kotlin.math.abs
import kotlin.math.pow

private fun formatCompactMlValue(value: Double): String {
    val absVal = abs(value)
    return when {
        absVal >= 1_000_000.0 -> String.format(Locale.US, "%.2fM", value / 1_000_000.0)
        absVal >= 1_000.0 -> String.format(Locale.US, "%.1fK", value / 1_000.0)
        else -> String.format(Locale.US, "%.1f", value)
    }
}

private fun formatWholeMl(value: Long): String {
    return String.format(Locale.US, "%,d", value)
}

@Composable
private fun SwapMetricBox(
    label: String,
    value: String,
    subValue: String,
    color: Color,
    leadingIcon: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Surface(
        color = SurfaceDark,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(0.5.dp, color.copy(alpha = 0.35f)),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                leadingIcon?.invoke()
                Text(
                    text = label,
                    color = TextMuted,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    softWrap = true
                )
            }
            Text(
                text = value,
                color = color,
                fontSize = 14.sp,
                fontWeight = FontWeight.Black,
                fontFamily = RobotoMonoFontFamily,
                softWrap = true
            )
            Text(
                text = subValue,
                color = TextSecondary,
                fontSize = 14.sp,
                softWrap = true
            )
        }
    }
}

@Composable
fun StakingPoolLeaderboardAndCalculatorCard(
    pools: List<StakingPoolLeaderboardEntry>,
    spotPriceUsd: Double,
    initialStakeMl: Double = 100_000.0,
    focusedWalletLabel: String? = null,
    selectedPoolIdOverride: String? = null,
    onSelectPoolId: ((String) -> Unit)? = null,
    hideBalances: Boolean = false,
    modifier: Modifier = Modifier
) {
    val spacing = currentCardSpacing()
    val effectiveInitialStake = if (hideBalances) 100_000.0 else initialStakeMl
    var stakeAmountMl by remember(effectiveInitialStake) {
        mutableStateOf(effectiveInitialStake.coerceIn(10_000.0, 5_000_000.0))
    }
    var selectedPoolIndex by remember { mutableStateOf(0) }
    LaunchedEffect(selectedPoolIdOverride, pools) {
        if (!selectedPoolIdOverride.isNullOrBlank()) {
            val matchedIdx = pools.indexOfFirst { it.poolId.equals(selectedPoolIdOverride, ignoreCase = true) }
            if (matchedIdx >= 0) {
                selectedPoolIndex = matchedIdx
            }
        }
    }
    var horizonDays by remember { mutableStateOf(365) } // 30, 90, 365, 730
    var autoCompound by remember { mutableStateOf(true) }

    val activePool = pools.getOrNull(selectedPoolIndex) ?: pools.firstOrNull()
    val netApyDecimal = (activePool?.effectiveApyPercent ?: 0.0) / 100.0

    val projectedRewardMl = remember(stakeAmountMl, netApyDecimal, horizonDays, autoCompound) {
        val years = horizonDays / 365.0
        if (autoCompound) {
            stakeAmountMl * ((1.0 + netApyDecimal / 365.0).pow(horizonDays.toDouble()) - 1.0)
        } else {
            stakeAmountMl * netApyDecimal * years
        }
    }
    val dailyRewardMl = remember(stakeAmountMl, netApyDecimal) {
        (stakeAmountMl * netApyDecimal) / 365.0
    }
    val monthlyRewardMl = remember(stakeAmountMl, netApyDecimal) {
        (stakeAmountMl * netApyDecimal) / 12.0
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("staking_pool_leaderboard_and_calculator"),
        verticalArrangement = Arrangement.spacedBy(0.dp)
    ) {
        // Delegator PoS Yield & Compounding Simulator Card
        Surface(
            color = SurfaceElevated,
            shape = AppThemeFlushCardShape,
            border = BorderStroke(1.dp, MintlayerGreen.copy(alpha = 0.4f)),
            modifier = Modifier
                .fillMaxWidth()
                .appThemeTactileSurface(shape = AppThemeFlushCardShape)
                .testTag("pos_yield_calculator_card")
        ) {
            Column(
                modifier = Modifier.padding(spacing.cardInternalPadding),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Calculate,
                            contentDescription = "PoS Staking Yield Calculator",
                            tint = MintlayerGreen,
                            modifier = Modifier.size(20.dp)
                        )
                        Column {
                            Text(
                                text = "MINTLAYER POS DELEGATION YIELD CALCULATOR",
                                color = TextPrimary,
                                fontSize = 14.sp,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Black,
                                letterSpacing = 0.5.sp,
                                softWrap = true
                            )
                            Text(
                                text = if (!focusedWalletLabel.isNullOrBlank()) {
                                    "Simulating net delegation yield for $focusedWalletLabel after staking pool margin ratio & cost per block"
                                } else {
                                    "Interactive Mainnet PoS delegation & epoch compounding reward simulator"
                                },
                                color = TextSecondary,
                                fontSize = 14.sp,
                                softWrap = true
                            )
                        }
                    }
                    Surface(
                        color = MintlayerGreen.copy(alpha = 0.16f),
                        shape = RoundedCornerShape(6.dp),
                        border = BorderStroke(0.5.dp, MintlayerGreen.copy(alpha = 0.5f))
                    ) {
                        Text(
                            text = if (activePool != null) {
                                String.format(Locale.US, "%.2f%% NET APY", activePool.effectiveApyPercent)
                            } else {
                                "SYNCING APY…"
                            },
                            color = MintlayerGreen,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Black,
                            fontFamily = RobotoMonoFontFamily,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }

                // Active Staking Pool Selector Strip
                if (pools.isNotEmpty()) {
                    Text(
                        text = "SELECT STAKING POOL (mpool1...):",
                        color = TextMuted,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        pools.forEachIndexed { idx, pool ->
                            val isSelected = idx == selectedPoolIndex
                            Surface(
                                color = if (isSelected) MintlayerGreen.copy(alpha = 0.2f) else SurfaceDark,
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(
                                    1.dp,
                                    if (isSelected) MintlayerGreen else BorderSubtle
                                ),
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 36.dp)
                                    .clickable {
                                        selectedPoolIndex = idx
                                        onSelectPoolId?.invoke(pool.poolId)
                                    }
                                    .testTag("calc_pool_chip_${pool.rank}")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = "#${pool.rank} ${pool.poolName}",
                                        color = if (isSelected) MintlayerGreen else TextPrimary,
                                        fontSize = 14.sp,
                                        fontWeight = if (isSelected) FontWeight.ExtraBold else FontWeight.SemiBold,
                                        softWrap = true
                                    )
                                    Text(
                                        text = "(${String.format(Locale.US, "%.1f%%", pool.effectiveApyPercent)})",
                                        color = NeonCyan,
                                        fontSize = 14.sp,
                                        fontFamily = RobotoMonoFontFamily,
                                        fontWeight = FontWeight.Bold,
                                        softWrap = true
                                    )
                                }
                            }
                        }
                    }
                }

                // Stake Amount Presets + Slider
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "DELEGATED STAKE AMOUNT:",
                            color = TextSecondary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "${formatWholeMl(stakeAmountMl.toLong())} ML ($${formatCompactMlValue(stakeAmountMl * spotPriceUsd)})",
                            color = NeonCyan,
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.Black,
                            fontFamily = RobotoMonoFontFamily
                        )
                    }

                    // Preset Stake Chips
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val presets = buildList {
                            if (!hideBalances && initialStakeMl >= 10_000.0) {
                                add(initialStakeMl to "WALLET (${formatCompactMlValue(initialStakeMl)} ML)")
                            }
                            add(40_000.0 to "40K ML (1 POOL MIN)")
                            add(100_000.0 to "100K ML")
                            add(500_000.0 to "500K ML")
                            add(1_500_000.0 to "1.5M ML WHALE")
                        }
                        presets.forEachIndexed { idx, (amount, label) ->
                            val isActive = abs(stakeAmountMl - amount) < 500.0
                            Surface(
                                color = if (isActive) NeonCyan.copy(alpha = 0.2f) else SurfaceDark,
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(1.dp, if (isActive) NeonCyan else BorderSubtle),
                                modifier = Modifier
                                    .clickable { stakeAmountMl = amount.coerceIn(10_000.0, 5_000_000.0) }
                                    .testTag("stake_preset_chip_$idx")
                            ) {
                                Text(
                                    text = label,
                                    color = if (isActive) NeonCyan else TextSecondary,
                                    fontSize = 14.sp,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    softWrap = true,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                )
                            }
                        }
                    }

                    Slider(
                        value = stakeAmountMl.toFloat(),
                        onValueChange = { stakeAmountMl = it.toDouble() },
                        valueRange = 10_000f..5_000_000f,
                        colors = SliderDefaults.colors(
                            thumbColor = MintlayerGreen,
                            activeTrackColor = MintlayerGreen,
                            inactiveTrackColor = ObsidianBackground
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("stake_amount_slider")
                    )
                }

                // Horizon & Auto-Compound Selector Row
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val horizons = listOf(
                        30 to "30 DAYS",
                        90 to "90 DAYS",
                        365 to "1 YEAR",
                        730 to "2 YEARS"
                    )
                    horizons.forEach { (days, label) ->
                        val isSelected = horizonDays == days
                        Surface(
                            color = if (isSelected) WhaleGold.copy(alpha = 0.2f) else SurfaceDark,
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, if (isSelected) WhaleGold else BorderSubtle),
                            modifier = Modifier
                                .clickable { horizonDays = days }
                                .testTag("calc_horizon_${days}d")
                        ) {
                            Text(
                                text = label,
                                color = if (isSelected) WhaleGold else TextSecondary,
                                fontSize = 14.sp,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                softWrap = true,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                    }

                    Surface(
                        color = if (autoCompound) MintlayerGreen.copy(alpha = 0.2f) else SurfaceDark,
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, if (autoCompound) MintlayerGreen else BorderSubtle),
                        modifier = Modifier
                            .clickable { autoCompound = !autoCompound }
                            .testTag("calc_autocompound_toggle")
                    ) {
                        Text(
                            text = if (autoCompound) "COMPOUND: ON" else "COMPOUND: OFF",
                            color = if (autoCompound) MintlayerGreen else TextSecondary,
                            fontSize = 14.sp,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.ExtraBold,
                            softWrap = true,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                }

                // Projected Yield Output Grid
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SwapMetricBox(
                        label = "DAILY REWARD",
                        value = "+${String.format(Locale.US, "%.1f", dailyRewardMl)} ML",
                        subValue = "+$${String.format(Locale.US, "%.2f", dailyRewardMl * spotPriceUsd)} / day",
                        color = NeonCyan,
                        leadingIcon = { CoinOrTokenIcon(symbol = "ML", size = 15.dp) },
                        modifier = Modifier.weight(1f)
                    )
                    SwapMetricBox(
                        label = "MONTHLY REWARD",
                        value = "+${formatCompactMlValue(monthlyRewardMl)} ML",
                        subValue = "+$${String.format(Locale.US, "%.2f", monthlyRewardMl * spotPriceUsd)} / mo",
                        color = WhaleGold,
                        leadingIcon = { CoinOrTokenIcon(symbol = "ML", size = 15.dp) },
                        modifier = Modifier.weight(1f)
                    )
                    SwapMetricBox(
                        label = "${horizonDays}D NET YIELD",
                        value = "+${formatCompactMlValue(projectedRewardMl)} ML",
                        subValue = "Total: $${formatCompactMlValue((stakeAmountMl + projectedRewardMl) * spotPriceUsd)}",
                        color = MintlayerGreen,
                        leadingIcon = { CoinOrTokenIcon(symbol = "ML", size = 15.dp) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}
