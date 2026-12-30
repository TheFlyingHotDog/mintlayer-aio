package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.StakeAnalyticsSummary
import com.example.ui.theme.AppThemeCardShape
import com.example.ui.theme.AppThemeFlushCardShape
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.FieryRed
import com.example.ui.theme.MintlayerGreen
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.PurpleAccent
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

private fun formatMlCompact(ml: Double): String {
    val absMl = abs(ml)
    return when {
        absMl >= 1_000_000.0 -> String.format(Locale.US, "%.2fM", ml / 1_000_000.0)
        absMl >= 1_000.0 -> String.format(Locale.US, "%.1fK", ml / 1_000.0)
        else -> String.format(Locale.US, "%.1f", ml)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SupplyAndNakamotoDecentralizationCard(
    summary: StakeAnalyticsSummary,
    modifier: Modifier = Modifier
) {
    val spacing = currentCardSpacing()
    val badgeColor = when {
        summary.nakamoto33Count >= 12 -> MintlayerGreen
        summary.nakamoto33Count >= 5 -> NeonCyan
        else -> WhaleGold
    }

    Surface(
        color = SurfaceDark,
        shape = AppThemeCardShape,
        border = BorderStroke(1.dp, MintlayerGreen.copy(alpha = 0.45f)),
        modifier = modifier
            .fillMaxWidth()
            .appThemeTactileSurface(shape = AppThemeCardShape, accentColor = MintlayerGreen)
            .testTag("stake_analytics_supply_nakamoto_card")
    ) {
        Column(
            modifier = Modifier.padding(spacing.cardInternalPadding),
            verticalArrangement = Arrangement.spacedBy(spacing.sectionSpacing)
        ) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(end = 6.dp)
                ) {
                    Mintlayer3dIconBadge(
                        kind = Mintlayer3dIconKind.STAKING_POOLS,
                        badgeSize = 36.dp,
                        iconSize = 20.dp,
                        accentColor = MintlayerGreen
                    )
                    Column {
                        Text(
                            text = "STAKED VS LIQUID SUPPLY & DECENTRALIZATION",
                            style = MaterialTheme.typography.titleSmall,
                            color = TextPrimary,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.5.sp,
                            softWrap = true
                        )
                        Text(
                            text = "Mainnet API v2 verified PoS supply lockup, Native DEX liquidity & Nakamoto resilience",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                            fontSize = 13.5.sp,
                            softWrap = true
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(badgeColor.copy(alpha = 0.16f))
                        .border(1.dp, badgeColor.copy(alpha = 0.55f), RoundedCornerShape(6.dp))
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                        .testTag("nakamoto_decentralization_badge")
                ) {
                    Text(
                        text = summary.decentralizationBadge,
                        color = badgeColor,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        softWrap = true
                    )
                }
            }

            // Strictly provable Mainnet API v2 Supply Breakdown (Staked + Unstaked Liquid + Native DEX mordr1 = 100% Circulating)
            val safeCirc = summary.circulatingSupplyMl.coerceAtLeast(1.0)
            val stakedMl = summary.stakedSupplyMl.coerceIn(0.0, safeCirc)
            val dexLockedMl = summary.cexReserveLiquidMl.coerceIn(0.0, (safeCirc - stakedMl).coerceAtLeast(0.0))
            val unstakedLiquidMl = (safeCirc - stakedMl - dexLockedMl).coerceAtLeast(0.0)
            val stakedPct = ((stakedMl / safeCirc) * 100.0).coerceIn(0.0, 100.0)
            val unstakedPct = ((unstakedLiquidMl / safeCirc) * 100.0).coerceIn(0.0, 100.0)
            val dexPct = ((dexLockedMl / safeCirc) * 100.0).coerceIn(0.0, 100.0)

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(SurfaceElevated)
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(12.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(ObsidianBackground)
                ) {
                    if (stakedPct > 0.0) {
                        Box(Modifier.weight(stakedPct.toFloat()).fillMaxHeight().background(MintlayerGreen))
                    }
                    if (unstakedPct > 0.0) {
                        Box(Modifier.weight(unstakedPct.toFloat()).fillMaxHeight().background(NeonCyan))
                    }
                    if (dexPct > 0.0) {
                        Box(Modifier.weight(dexPct.toFloat().coerceAtLeast(0.5f)).fillMaxHeight().background(WhaleGold))
                    }
                }

                SupplySliceRow(
                    dotColor = MintlayerGreen,
                    label = "Staked (Operator Pledge + Delegations)",
                    mlValue = "${formatMlCompact(stakedMl)} ML",
                    pctValue = "${String.format(Locale.US, "%.1f%%", stakedPct)} Circ."
                )
                SupplySliceRow(
                    dotColor = NeonCyan,
                    label = "Unstaked Liquid Supply (Ex-Staked)",
                    mlValue = "${formatMlCompact(unstakedLiquidMl)} ML",
                    pctValue = "${String.format(Locale.US, "%.1f%%", unstakedPct)} Circ."
                )
                SupplySliceRow(
                    dotColor = WhaleGold,
                    label = "Native DEX Locked (mordr1 Orders)",
                    mlValue = "${formatMlCompact(dexLockedMl)} ML",
                    pctValue = if (dexLockedMl > 0.0) {
                        "${String.format(Locale.US, "%.2f%%", dexPct)} Circ."
                    } else {
                        "Live API v2"
                    }
                )
                if (summary.burnedSupplyMl > 0.0) {
                    Text(
                        text = "Burned (excluded from circulating): ${formatMlCompact(summary.burnedSupplyMl)} ML • Mainnet API v2",
                        color = TextMuted,
                        fontFamily = RobotoMonoFontFamily,
                        fontSize = 11.5.sp,
                        softWrap = true
                    )
                }
            }

            // Nakamoto Consensus Safety Metrics
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(SurfaceElevated)
                    .border(1.dp, BorderSubtle, RoundedCornerShape(10.dp))
                    .padding(10.dp)
                    .testTag("nakamoto_consensus_metrics_box"),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "NAKAMOTO CONSENSUS DECENTRALIZATION INDEX",
                    color = NeonCyan,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    softWrap = true
                )
                NakamotoStatLine(
                    title = "33.3% Byzantine Safety Threshold",
                    value = "${summary.nakamoto33Count} Staking Pools",
                    accent = MintlayerGreen
                )
                NakamotoStatLine(
                    title = "50.0% PoS Majority Threshold",
                    value = "${summary.nakamoto50Count} Staking Pools",
                    accent = NeonCyan
                )
                NakamotoStatLine(
                    title = "Top-5 Staking Pools Concentration",
                    value = "${String.format(Locale.US, "%.1f%%", summary.top5PoolsSharePercent)} of Total Stake",
                    accent = WhaleGold
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PoolConcentrationAndApyChartCard(
    summary: StakeAnalyticsSummary,
    onInspectPoolById: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val spacing = currentCardSpacing()
    val items = summary.topPoolConcentrations

    Surface(
        color = SurfaceDark,
        shape = AppThemeFlushCardShape,
        border = BorderStroke(1.dp, NeonCyan.copy(alpha = 0.42f)),
        modifier = modifier
            .fillMaxWidth()
            .appThemeTactileSurface(shape = AppThemeFlushCardShape)
            .testTag("stake_analytics_concentration_apy_card")
    ) {
        Column(
            modifier = Modifier.padding(spacing.cardInternalPadding),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Mintlayer3dIconBadge(
                    kind = Mintlayer3dIconKind.HOLOGRAPHIC_CHARTS,
                    badgeSize = 36.dp,
                    iconSize = 20.dp,
                    accentColor = NeonCyan
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "TOP POOL STAKE CONCENTRATION & APY TIERS",
                        color = TextPrimary,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.5.sp,
                        softWrap = true
                    )
                    Text(
                        text = "Total ML staked per Staking Pool (bars) vs Net Delegator APY curve (green line)",
                        color = TextSecondary,
                        fontSize = 13.5.sp,
                        softWrap = true
                    )
                }
            }

            if (items.isNotEmpty()) {
                val maxStake = items.maxOf { it.stakedMl }.coerceAtLeast(1.0)
                val maxApy = (items.maxOf { it.effectiveApyPercent } * 1.15).coerceAtLeast(5.0)
                val chartGreen = MintlayerGreen
                val chartCyan = NeonCyan
                val chartGold = WhaleGold
                val chartRed = FieryRed

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(ObsidianBackground)
                        .border(1.dp, BorderSubtle, RoundedCornerShape(10.dp))
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(136.dp)
                            .testTag("pool_concentration_apy_canvas")
                            .drawWithCache {
                                val count = items.size
                                val slotW = size.width / count.toFloat()
                                val barW = (slotW * 0.56f).coerceAtMost(42.dp.toPx())
                                val chartH = size.height - 8.dp.toPx()
                                val cornerR = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                                val lineStroke = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round)
                                val dotRadius = 4.dp.toPx()
                                val apyPath = Path()
                                val barRects = ArrayList<Triple<Offset, Size, Color>>(count)
                                val dotCenters = ArrayList<Pair<Offset, Color>>(count)

                                items.forEachIndexed { idx, pool ->
                                    val centerX = slotW * idx + slotW / 2f
                                    val barRatio = (pool.stakedMl / maxStake).toFloat().coerceIn(0.05f, 1f)
                                    val barH = chartH * barRatio
                                    val barColor = when {
                                        pool.isDecommissioned -> chartRed.copy(alpha = 0.7f)
                                        pool.saturationPercent >= 100.0 -> chartRed.copy(alpha = 0.85f)
                                        pool.saturationPercent >= 85.0 -> chartGold.copy(alpha = 0.85f)
                                        else -> chartCyan.copy(alpha = 0.8f)
                                    }
                                    barRects.add(
                                        Triple(
                                            Offset(centerX - barW / 2f, size.height - barH),
                                            Size(barW, barH),
                                            barColor
                                        )
                                    )
                                    val apyY = size.height - (chartH * (pool.effectiveApyPercent / maxApy).toFloat().coerceIn(0.03f, 0.96f))
                                    if (idx == 0) {
                                        apyPath.moveTo(centerX, apyY)
                                    } else {
                                        apyPath.lineTo(centerX, apyY)
                                    }
                                    dotCenters.add(
                                        Offset(centerX, apyY) to if (pool.isDecommissioned) chartRed else chartGold
                                    )
                                }

                                onDrawBehind {
                                    barRects.forEach { (topLeft, rectSize, color) ->
                                        drawRoundRect(
                                            color = color,
                                            topLeft = topLeft,
                                            size = rectSize,
                                            cornerRadius = cornerR
                                        )
                                    }
                                    if (items.size >= 2) {
                                        drawPath(path = apyPath, color = chartGreen, style = lineStroke)
                                    }
                                    dotCenters.forEach { (center, color) ->
                                        drawCircle(color = color, radius = dotRadius, center = center)
                                    }
                                }
                            }
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        items.forEach { pool ->
                            Text(
                                text = "#${pool.rank}",
                                color = if (pool.isDecommissioned) FieryRed else TextSecondary,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp
                            )
                        }
                    }
                }

                // Tappable Concentration Summary Rows
                items.take(4).forEach { item ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(SurfaceElevated)
                            .clickable { onInspectPoolById(item.poolId) }
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "#${item.rank} ${item.poolName}",
                                    color = TextPrimary,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp,
                                    softWrap = true,
                                    modifier = Modifier.weight(1f, fill = false).padding(end = 6.dp)
                                )
                                Text(
                                    text = "${formatMlCompact(item.stakedMl)} ML (${String.format(Locale.US, "%.1f%%", item.networkStakeSharePercent)})",
                                    color = TextSecondary,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontSize = 14.sp
                                )
                            }
                            TapToCopyIdentifier(
                                rawValue = item.poolId,
                                copyLabel = "Staking Pool ID",
                                color = NeonCyan,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.testTag("copy_concentration_pool_${item.poolId}")
                            )
                        }
                        Text(
                            text = if (item.isDecommissioned) "0.0% APY" else "${String.format(Locale.US, "%.2f%%", item.effectiveApyPercent)} APY",
                            color = if (item.isDecommissioned) FieryRed else MintlayerGreen,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 14.sp
                        )
                    }
                }
            }

            HorizontalDivider(color = BorderSubtle)

            Text(
                text = "NET DELEGATOR APY DISTRIBUTION TIERS",
                color = PurpleAccent,
                fontFamily = RobotoMonoFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                softWrap = true
            )

            summary.apyTierBuckets.forEach { tier ->
                val tierColor = when {
                    tier.avgApyPercent <= 0.0 -> FieryRed
                    tier.tierLabel.startsWith("Prime", ignoreCase = true) -> MintlayerGreen
                    tier.tierLabel.startsWith("Standard", ignoreCase = true) -> NeonCyan
                    else -> WhaleGold
                }
                FlowRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(SurfaceElevated)
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "${tier.tierLabel} (${tier.poolCount} Pools)",
                        color = TextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        softWrap = true
                    )
                    Text(
                        text = "${formatMlCompact(tier.totalStakeMl)} ML • ${String.format(Locale.US, "%.2f%%", tier.avgApyPercent)}",
                        color = tierColor,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        softWrap = true
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SupplySliceRow(
    dotColor: Color,
    label: String,
    mlValue: String,
    pctValue: String
) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(dotColor)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                color = TextPrimary,
                fontSize = 14.sp,
                softWrap = true
            )
        }
        Text(
            text = "$mlValue • $pctValue",
            color = dotColor,
            fontFamily = RobotoMonoFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 14.sp,
            softWrap = true
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NakamotoStatLine(
    title: String,
    value: String,
    accent: Color
) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = title,
            color = TextSecondary,
            fontSize = 14.sp,
            softWrap = true
        )
        Text(
            text = value,
            color = accent,
            fontFamily = RobotoMonoFontFamily,
            fontWeight = FontWeight.ExtraBold,
            fontSize = 14.sp,
            softWrap = true
        )
    }
}
