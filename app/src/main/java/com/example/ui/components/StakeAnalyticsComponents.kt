package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.LockClock
import androidx.compose.material.icons.filled.Savings
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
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
import com.example.data.model.WalletYieldBenchmark
import com.example.data.model.formatBech32mIdentifier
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
        shape = AppThemeFlushCardShape,
        border = BorderStroke(1.dp, MintlayerGreen.copy(alpha = 0.45f)),
        modifier = modifier
            .fillMaxWidth()
            .appThemeTactileSurface(shape = AppThemeFlushCardShape)
            .testTag("stake_analytics_supply_nakamoto_card")
    ) {
        Column(
            modifier = Modifier.padding(spacing.cardInternalPadding),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(end = 6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Hub,
                        contentDescription = null,
                        tint = MintlayerGreen,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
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
                            fontSize = 14.sp,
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
fun StakingInflowVsMaturityOutflowCard(
    summary: StakeAnalyticsSummary,
    selectedWindow: String,
    onSelectWindow: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val spacing = currentCardSpacing()
    val isNetPositive = summary.windowNetStakeDeltaMl >= 0.0

    Surface(
        color = SurfaceDark,
        shape = AppThemeFlushCardShape,
        border = BorderStroke(1.dp, WhaleGold.copy(alpha = 0.45f)),
        modifier = modifier
            .fillMaxWidth()
            .appThemeTactileSurface(shape = AppThemeFlushCardShape)
            .testTag("stake_analytics_flow_maturity_card")
    ) {
        Column(
            modifier = Modifier.padding(spacing.cardInternalPadding),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(end = 6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.LockClock,
                        contentDescription = null,
                        tint = WhaleGold,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column {
                        Text(
                            text = "STAKING INFLOWS VS MATURITY LOCK OUTFLOWS",
                            color = TextPrimary,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.5.sp,
                            softWrap = true
                        )
                        Text(
                            text = "DelegateStaking inflows vs ~7,200-block LockThenTransfer unstaking cooldowns",
                            color = TextSecondary,
                            fontSize = 14.sp,
                            softWrap = true
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("24H", "7D", "30D").forEach { win ->
                        val active = selectedWindow.equals(win, ignoreCase = true)
                        Surface(
                            color = if (active) WhaleGold.copy(alpha = 0.22f) else SurfaceElevated,
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, if (active) WhaleGold else BorderSubtle),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clickable { onSelectWindow(win) }
                                .testTag("stake_flow_window_$win")
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = win,
                                    color = if (active) WhaleGold else TextSecondary,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp
                                )
                            }
                        }
                    }
                }
            }

            // Diverging Inflow vs Outflow Canvas
            val buckets = summary.flowBuckets
            if (buckets.isNotEmpty()) {
                val maxBucket = buckets.maxOf { maxOf(it.stakingInflowMl, it.maturityLockOutflowMl) }.coerceAtLeast(1.0)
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
                            .height(132.dp)
                            .testTag("staking_flow_diverging_canvas")
                    ) {
                        val midY = size.height * 0.52f
                        val halfH = (size.height * 0.44f)
                        drawLine(
                            color = BorderSubtle,
                            start = Offset(0f, midY),
                            end = Offset(size.width, midY),
                            strokeWidth = 1.dp.toPx()
                        )
                        val slotW = size.width / buckets.size.toFloat()
                        val barW = (slotW * 0.48f).coerceAtMost(36.dp.toPx())
                        buckets.forEachIndexed { idx, bucket ->
                            val cx = slotW * idx + slotW / 2f
                            val inH = (bucket.stakingInflowMl / maxBucket).toFloat().coerceIn(0.06f, 1f) * halfH
                            val outH = (bucket.maturityLockOutflowMl / maxBucket).toFloat().coerceIn(0.06f, 1f) * halfH
                            drawRoundRect(
                                color = MintlayerGreen,
                                topLeft = Offset(cx - barW / 2f, midY - inH),
                                size = Size(barW, inH),
                                cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
                            )
                            drawRoundRect(
                                color = WhaleGold.copy(alpha = 0.9f),
                                topLeft = Offset(cx - barW / 2f, midY + 1.dp.toPx()),
                                size = Size(barW, outH),
                                cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        buckets.forEach { b ->
                            Text(
                                text = b.label,
                                color = TextSecondary,
                                fontFamily = RobotoMonoFontFamily,
                                fontSize = 14.sp
                            )
                        }
                    }
                }
            }

            // Net Delta Footer
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(SurfaceElevated)
                    .padding(10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "Inflows: +${formatMlCompact(summary.windowTotalStakingInflowMl)} ML",
                    color = MintlayerGreen,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    softWrap = true
                )
                Text(
                    text = "Maturity Lock: -${formatMlCompact(summary.windowTotalMaturityOutflowMl)} ML",
                    color = WhaleGold,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    softWrap = true
                )
                Text(
                    text = "Net Stake (${summary.horizonWindow}): ${if (isNetPositive) "+" else ""}${formatMlCompact(summary.windowNetStakeDeltaMl)} ML",
                    color = if (isNetPositive) MintlayerGreen else FieryRed,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 14.sp,
                    softWrap = true
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TrackedWalletYieldBenchmarkCard(
    benchmark: WalletYieldBenchmark,
    onInspectOptimalPool: () -> Unit,
    onOpenFullAnalytics: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val spacing = currentCardSpacing()
    val bech32mMode = LocalBech32mDisplayMode.current
    val accentColor = when {
        benchmark.decommissionedDelegationCount > 0 -> FieryRed
        benchmark.potentialExtraAnnualMl > 50.0 -> WhaleGold
        else -> MintlayerGreen
    }

    Surface(
        color = SurfaceDark,
        shape = AppThemeFlushCardShape,
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.5f)),
        modifier = modifier
            .fillMaxWidth()
            .appThemeTactileSurface(shape = AppThemeFlushCardShape)
            .testTag("stake_analytics_wallet_benchmark_card")
    ) {
        Column(
            modifier = Modifier.padding(spacing.cardInternalPadding),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(end = 6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Savings,
                        contentDescription = null,
                        tint = accentColor,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column {
                        Text(
                            text = "TRACKED WALLET YIELD BENCHMARK",
                            color = TextPrimary,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.5.sp,
                            softWrap = true
                        )
                        if (benchmark.hasTrackedWallet) {
                            TapToCopyIdentifier(
                                rawValue = benchmark.walletAddress,
                                prefixLabel = "${benchmark.walletNickname}:",
                                prefixColor = TextSecondary,
                                copyLabel = "Benchmark Wallet Address",
                                color = NeonCyan,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.testTag("copy_benchmark_wallet_address")
                            )
                        } else {
                            Text(
                                text = "Select a Mainnet mtc1 wallet to benchmark delegation yield",
                                color = TextSecondary,
                                fontFamily = RobotoMonoFontFamily,
                                fontSize = 14.sp,
                                softWrap = true
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(accentColor.copy(alpha = 0.16f))
                        .border(1.dp, accentColor.copy(alpha = 0.55f), RoundedCornerShape(6.dp))
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                        .testTag("wallet_yield_benchmark_badge")
                ) {
                    Text(
                        text = benchmark.benchmarkBadge,
                        color = accentColor,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        softWrap = true
                    )
                }
            }

            if (benchmark.decommissionedDelegationCount > 0) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(FieryRed.copy(alpha = 0.16f))
                        .border(1.dp, FieryRed.copy(alpha = 0.65f), RoundedCornerShape(8.dp))
                        .padding(9.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.WarningAmber,
                        contentDescription = "Decommissioned Pool Alert",
                        tint = FieryRed,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "${benchmark.decommissionedDelegationCount} active delegation(s) sit in a DECOMMISSIONED Staking Pool earning 0.0% APY.",
                        color = FieryRed,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        softWrap = true,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // 3-Tier APY Comparison Bars
            val maxBarApy = maxOf(benchmark.topOptimalPoolApyPercent, benchmark.networkAvgApyPercent, benchmark.walletWeightedApyPercent, 20.0)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(SurfaceElevated)
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                BenchmarkComparisonBarRow(
                    label = "Your Weighted Net APY",
                    apyText = "${String.format(Locale.US, "%.2f%%", benchmark.walletWeightedApyPercent)} (${formatMlCompact(benchmark.walletAnnualYieldMl)} ML/yr)",
                    ratio = (benchmark.walletWeightedApyPercent / maxBarApy).toFloat(),
                    color = NeonCyan
                )
                BenchmarkComparisonBarRow(
                    label = "Mainnet Network Avg APY",
                    apyText = "${String.format(Locale.US, "%.2f%%", benchmark.networkAvgApyPercent)} Net APY",
                    ratio = (benchmark.networkAvgApyPercent / maxBarApy).toFloat(),
                    color = PurpleAccent
                )
                BenchmarkComparisonBarRow(
                    label = "#1 Optimal (${benchmark.topOptimalPoolName})",
                    apyText = "${String.format(Locale.US, "%.2f%%", benchmark.topOptimalPoolApyPercent)} (${formatMlCompact(benchmark.potentialOptimalAnnualMl)} ML/yr)",
                    ratio = (benchmark.topOptimalPoolApyPercent / maxBarApy).toFloat(),
                    color = MintlayerGreen
                )

                if (benchmark.potentialExtraAnnualMl > 1.0) {
                    Text(
                        text = "Potential Annual Yield Upside vs #1 Optimal Staking Pool: +${String.format(Locale.US, "%,.1f", benchmark.potentialExtraAnnualMl)} ML/yr (≈ +$${String.format(Locale.US, "%,.2f", benchmark.potentialExtraAnnualUsd)})",
                        color = WhaleGold,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        softWrap = true
                    )
                }
            }

            // Action Buttons
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (benchmark.topOptimalPoolId.isNotBlank()) {
                    Surface(
                        color = MintlayerGreen.copy(alpha = 0.16f),
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, MintlayerGreen),
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .clickable { onInspectOptimalPool() }
                            .testTag("benchmark_inspect_optimal_pool_btn")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.TrendingUp,
                                contentDescription = "Inspect Optimal Pool",
                                tint = MintlayerGreen,
                                modifier = Modifier.size(17.dp)
                            )
                            Text(
                                text = "INSPECT #1 OPTIMAL POOL",
                                color = MintlayerGreen,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp
                            )
                        }
                    }
                }

                onOpenFullAnalytics?.let { openHub ->
                    Surface(
                        color = NeonCyan.copy(alpha = 0.15f),
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, NeonCyan),
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .clickable { openHub() }
                            .testTag("benchmark_open_full_analytics_btn")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "OPEN FULL STAKE ANALYTICS",
                                color = NeonCyan,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp
                            )
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                                contentDescription = "Open Full Stake Analytics",
                                tint = NeonCyan,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BenchmarkComparisonBarRow(
    label: String,
    apyText: String,
    ratio: Float,
    color: Color
) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = label,
                color = TextSecondary,
                fontSize = 14.sp,
                softWrap = true
            )
            Text(
                text = apyText,
                color = color,
                fontFamily = RobotoMonoFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                softWrap = true
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(7.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(ObsidianBackground)
        ) {
            val clamped = ratio.coerceIn(0.03f, 1f)
            Box(
                modifier = Modifier
                    .weight(clamped)
                    .fillMaxHeight()
                    .background(color)
            )
            if (1f - clamped > 0.01f) {
                Box(
                    modifier = Modifier
                        .weight((1f - clamped).coerceAtLeast(0.01f))
                        .fillMaxHeight()
                        .background(Color.Transparent)
                )
            }
        }
    }
}
