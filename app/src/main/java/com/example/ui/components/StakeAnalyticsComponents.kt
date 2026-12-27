package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.AppThemeFlushCardShape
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
                            text = "Mainnet PoS supply lockup, Maturity Lock cooldown & Nakamoto consensus resilience",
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

            // 4-Slice Supply Bar
            val stakedW = summary.stakedShareOfCirculatingPercent.toFloat().coerceAtLeast(3f)
            val selfW = summary.selfCustodyLiquidSharePercent.toFloat().coerceAtLeast(2f)
            val cexW = summary.cexReserveSharePercent.toFloat().coerceAtLeast(2f)
            val matW = summary.maturityLockedSharePercent.toFloat().coerceAtLeast(2f)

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
                    Box(Modifier.weight(stakedW).fillMaxHeight().background(MintlayerGreen))
                    Box(Modifier.weight(selfW).fillMaxHeight().background(NeonCyan))
                    Box(Modifier.weight(cexW).fillMaxHeight().background(FieryRed))
                    Box(Modifier.weight(matW).fillMaxHeight().background(WhaleGold))
                }

                SupplySliceRow(
                    dotColor = MintlayerGreen,
                    label = "Staked (Operator Pledge + Delegations)",
                    mlValue = "${formatMlCompact(summary.stakedSupplyMl)} ML",
                    pctValue = "${String.format(Locale.US, "%.1f%%", summary.stakedShareOfCirculatingPercent)} Circ."
                )
                SupplySliceRow(
                    dotColor = NeonCyan,
                    label = "Self-Custody Liquid UTXOs (mtc1)",
                    mlValue = "${formatMlCompact(summary.selfCustodyLiquidMl)} ML",
                    pctValue = "${String.format(Locale.US, "%.1f%%", summary.selfCustodyLiquidSharePercent)} Circ."
                )
                SupplySliceRow(
                    dotColor = FieryRed,
                    label = "CEX Liquid Order-Book Float",
                    mlValue = "${formatMlCompact(summary.cexReserveLiquidMl)} ML",
                    pctValue = "${String.format(Locale.US, "%.1f%%", summary.cexReserveSharePercent)} Circ."
                )
                SupplySliceRow(
                    dotColor = WhaleGold,
                    label = "Maturity Lock Cooldown (~7,200 Blocks)",
                    mlValue = "${formatMlCompact(summary.maturityLockedEstimateMl)} ML",
                    pctValue = "${String.format(Locale.US, "%.2f%%", summary.maturityLockedSharePercent)} Circ."
                )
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
    val bech32mMode = LocalBech32mDisplayMode.current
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
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.BarChart,
                    contentDescription = null,
                    tint = NeonCyan,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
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
                        text = "Total ML staked per Staking Pool (bars) vs Net Delegator APY curve (gold line)",
                        color = TextSecondary,
                        fontSize = 14.sp,
                        softWrap = true
                    )
                }
            }

            if (items.isNotEmpty()) {
                val maxStake = items.maxOf { it.stakedMl }.coerceAtLeast(1.0)
                val maxApy = 22.0

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(ObsidianBackground)
                        .border(1.dp, BorderSubtle, RoundedCornerShape(10.dp))
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(136.dp)
                            .testTag("pool_concentration_apy_canvas")
                    ) {
                        val count = items.size
                        val slotW = size.width / count.toFloat()
                        val barW = (slotW * 0.56f).coerceAtMost(42.dp.toPx())
                        val chartH = size.height - 8.dp.toPx()
                        val apyPath = Path()

                        items.forEachIndexed { idx, pool ->
                            val centerX = slotW * idx + slotW / 2f
                            val barRatio = (pool.stakedMl / maxStake).toFloat().coerceIn(0.05f, 1f)
                            val barH = chartH * barRatio
                            val barColor = when {
                                pool.isDecommissioned -> FieryRed.copy(alpha = 0.7f)
                                pool.saturationPercent >= 85.0 -> WhaleGold.copy(alpha = 0.85f)
                                else -> NeonCyan.copy(alpha = 0.8f)
                            }
                            drawRoundRect(
                                color = barColor,
                                topLeft = Offset(centerX - barW / 2f, size.height - barH),
                                size = Size(barW, barH),
                                cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                            )

                            val apyY = size.height - (chartH * (pool.effectiveApyPercent / maxApy).toFloat().coerceIn(0.03f, 0.96f))
                            if (idx == 0) {
                                apyPath.moveTo(centerX, apyY)
                            } else {
                                apyPath.lineTo(centerX, apyY)
                            }
                        }

                        if (items.size >= 2) {
                            drawPath(
                                path = apyPath,
                                color = MintlayerGreen,
                                style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round)
                            )
                        }

                        items.forEachIndexed { idx, pool ->
                            val centerX = slotW * idx + slotW / 2f
                            val apyY = size.height - (chartH * (pool.effectiveApyPercent / maxApy).toFloat().coerceIn(0.03f, 0.96f))
                            drawCircle(
                                color = if (pool.isDecommissioned) FieryRed else WhaleGold,
                                radius = 4.dp.toPx(),
                                center = Offset(centerX, apyY)
                            )
                        }
                    }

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
                    tier.avgApyPercent >= 19.2 -> MintlayerGreen
                    tier.avgApyPercent >= 18.4 -> NeonCyan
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
