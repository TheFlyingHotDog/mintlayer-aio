package com.example.ui.screens

import com.example.data.model.WalletLabelType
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PieChart
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Timeline
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.ExchangeFlow
import com.example.data.model.ExchangeHistoricalCandleSnapshot
import com.example.data.model.ExchangeWindowVolumeReconciler
import com.example.data.model.FlowType
import com.example.data.model.MarketOverview
import com.example.data.model.SupplyBaselineMode
import com.example.data.model.Trade
import com.example.data.model.TradeType
import com.example.data.repository.MintlayerRepository
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt
import com.example.ui.components.WalletLabelBadge
import com.example.ui.components.currentCardSpacing
import com.example.ui.components.formatShortMl
import com.example.ui.theme.AppThemeSubCardShape
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.FieryRed
import com.example.ui.theme.MintlayerGreen
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.PurpleAccent
import com.example.ui.theme.RobotoMonoFontFamily
import com.example.ui.theme.SurfaceDark
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.SurfaceRecessed
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.AppThemeFlushCardShape
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WhaleGold
import com.example.ui.theme.appThemeTactileSurface

// Note (P2-17 / AGENTS.md): The deprecated Forecast tab screen (`PredictiveIntelligenceScreen`) and
// CEX-only price simulator / liquidity wall radar cards have been removed. Only the pure on-chain
// supply, staking lockup, and behavioral telemetry cards remain here.

@Composable
internal fun CirculatingSupplyBreakdownCard(
    market: MarketOverview,
    flows: List<ExchangeFlow>,
    baselineMode: SupplyBaselineMode = SupplyBaselineMode.ON_CHAIN_SUPPLY,
    onSelectBaselineMode: (SupplyBaselineMode) -> Unit = {}
) {
    val onChainCirculating = market.circulatingSupplyMl
    val activeSupply = market.effectiveSupplyMl(baselineMode)
    val activeMarketCapUsd = market.effectiveMarketCapUsd(baselineMode)
    val premintedSupply = market.premintedSupplyMl
    val maxSupply = market.maxSupplyMl.coerceAtLeast(1.0)
    val burnedMl = market.burnedSupplyMl

    val recentOutflows = remember(flows) {
        flows.filter { it.isExternalCexWithdrawal }.sumOf { it.amount }
    }
    val recentDeposits = remember(flows) {
        flows.filter { it.isExternalCexDeposit }.sumOf { it.amount }
    }

    val stakedMl = market.stakedSupplyMl.coerceAtLeast(0.0)
    val unstakedCapMl = (onChainCirculating - stakedMl).coerceAtLeast(0.0)
    val cexFloatMl = (market.exchangeLiquidSupplyMl - (recentOutflows - recentDeposits) * 0.05)
        .coerceIn(0.0, unstakedCapMl)
    val selfCustodyMl = (onChainCirculating - stakedMl - cexFloatMl).coerceAtLeast(0.0)

    val isOnChainMode = baselineMode == SupplyBaselineMode.ON_CHAIN_SUPPLY
    val cohortDenominator = if (isOnChainMode) {
        (stakedMl + selfCustodyMl + cexFloatMl).coerceAtLeast(1.0)
    } else {
        (selfCustodyMl + cexFloatMl).coerceAtLeast(1.0)
    }

    val stakedPct = if (isOnChainMode) ((stakedMl / cohortDenominator) * 100.0) else 0.0
    val selfCustodyPct = ((selfCustodyMl / cohortDenominator) * 100.0)
    val cexFloatPct = ((cexFloatMl / cohortDenominator) * 100.0)
    val activeOfMaxPct = ((activeSupply / maxSupply) * 100.0)

    val spacing = currentCardSpacing()
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .appThemeTactileSurface(shape = AppThemeFlushCardShape)
            .testTag("circulating_supply_breakdown_card"),
        shape = AppThemeFlushCardShape,
        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
        border = CardDefaults.outlinedCardBorder().copy(
            brush = SolidColor(NeonCyan.copy(alpha = 0.5f))
        )
    ) {
        Column(modifier = Modifier.padding(spacing.cardInternalPadding)) {
            @OptIn(ExperimentalLayoutApi::class)
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(end = 8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.PieChart,
                        contentDescription = null,
                        tint = NeonCyan,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column {
                        Text(
                            text = "CIRCULATING SUPPLY",
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp,
                            softWrap = true
                        )
                        Text(
                            text = "Mintlayer API v2 • Block #${String.format(Locale.US, "%,d", market.latestBlockHeight)}",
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
                        .background(MintlayerGreen.copy(alpha = 0.18f))
                        .border(1.dp, MintlayerGreen.copy(alpha = 0.5f), RoundedCornerShape(6.dp))
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                        .testTag("supply_pct_of_max_badge")
                ) {
                    Text(
                        text = "${String.format(Locale.US, "%.1f", activeOfMaxPct)}% MAX",
                        style = MaterialTheme.typography.labelSmall,
                        color = MintlayerGreen,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        softWrap = true
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Interactive Baseline Mode Segmented Toggle (48dp touch targets, >= 13.5sp readable labels)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(SurfaceElevated)
                    .border(1.dp, BorderSubtle, RoundedCornerShape(10.dp))
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                SupplyBaselineTogglePill(
                    label = "ON-CHAIN SUPPLY",
                    isSelected = isOnChainMode,
                    accentColor = NeonCyan,
                    onClick = { onSelectBaselineMode(SupplyBaselineMode.ON_CHAIN_SUPPLY) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("supply_baseline_toggle_onchain")
                )
                SupplyBaselineTogglePill(
                    label = "UNSTAKED FLOAT",
                    isSelected = !isOnChainMode,
                    accentColor = MintlayerGreen,
                    onClick = { onSelectBaselineMode(SupplyBaselineMode.UNSTAKED_FLOAT) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("supply_baseline_toggle_unstaked")
                )
            }

            Spacer(modifier = Modifier.height(spacing.sectionSpacing))

            // Full-Width Stacked Supply KPI Rows (No side-by-side cramping)
            Column(verticalArrangement = Arrangement.spacedBy(spacing.itemRowVerticalPadding)) {
                SupplyMetricBox(
                    label = if (isOnChainMode) "ON-CHAIN CIRCULATING" else "UNSTAKED LIQUID FLOAT",
                    amountText = "${String.format(Locale.US, "%,.2f", activeSupply / 1_000_000.0)}M ML",
                    subText = if (isOnChainMode) {
                        "API v2 Circulating (Preminted + Minted − Burned)"
                    } else {
                        "API v2 Circulating minus PoS Staked"
                    },
                    accentColor = NeonCyan,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("supply_active_baseline_row")
                )
                SupplyMetricBox(
                    label = if (isOnChainMode) "ON-CHAIN MARKET CAP" else "LIQUID FLOAT MARKET CAP",
                    amountText = "$${String.format(Locale.US, "%,.0f", activeMarketCapUsd)}",
                    subText = "Spot $${String.format(Locale.US, "%.5f", market.price)} × Active Supply",
                    accentColor = MintlayerGreen,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("supply_active_mcap_row")
                )
                SupplyMetricBox(
                    label = "PREMINTED GENESIS",
                    amountText = "${String.format(Locale.US, "%,.0f", premintedSupply / 1_000_000.0)}M ML",
                    subText = "Genesis Total Supply",
                    accentColor = TextPrimary,
                    modifier = Modifier.fillMaxWidth()
                )
                SupplyMetricBox(
                    label = "BURNED ON-CHAIN",
                    amountText = "${String.format(Locale.US, "%,.0f", burnedMl)} ML",
                    subText = "Permanent Supply Burn",
                    accentColor = FieryRed,
                    modifier = Modifier.fillMaxWidth()
                )
                SupplyMetricBox(
                    label = "MAXIMUM SUPPLY CAP",
                    amountText = "${String.format(Locale.US, "%,.0f", maxSupply / 1_000_000.0)}M ML",
                    subText = "10¹¹ Atoms per 1 ML",
                    accentColor = WhaleGold,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Spacer(modifier = Modifier.height(spacing.sectionSpacing))

            Text(
                text = if (isOnChainMode) "ON-CHAIN COHORT ALLOCATION" else "LIQUID FLOAT COHORT ALLOCATION",
                style = MaterialTheme.typography.labelMedium,
                color = TextSecondary,
                fontFamily = RobotoMonoFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                softWrap = true,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(12.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(SurfaceElevated)
            ) {
                if (isOnChainMode && stakedPct > 0.0) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .weight(stakedPct.toFloat())
                            .background(MintlayerGreen)
                    )
                }
                if (selfCustodyPct > 0.0) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .weight(selfCustodyPct.toFloat())
                            .background(NeonCyan)
                    )
                }
                if (cexFloatPct > 0.0) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .weight(cexFloatPct.toFloat())
                            .background(FieryRed)
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            SupplyCohortRow(
                dotColor = MintlayerGreen,
                title = "PoS Staking & Delegations",
                amountMl = stakedMl,
                percentText = if (isOnChainMode) {
                    "${String.format(Locale.US, "%.1f", stakedPct)}%"
                } else {
                    "EXCLUDED (LOCKED)"
                },
                impactNote = "mpool1 & mdelg1 (${market.activeStakingPools} staking pools)",
                modifier = Modifier.testTag("cohort_pos_staking_row")
            )
            Spacer(modifier = Modifier.height(8.dp))
            SupplyCohortRow(
                dotColor = NeonCyan,
                title = "Self-Custody Cold Storage",
                amountMl = selfCustodyMl,
                percentText = "${String.format(Locale.US, "%.1f", selfCustodyPct)}%",
                impactNote = "mtc1 Bech32m cold storage",
                modifier = Modifier.testTag("cohort_self_custody_row")
            )
            Spacer(modifier = Modifier.height(8.dp))
            SupplyCohortRow(
                dotColor = WhaleGold,
                title = "Native DEX & HTLC Locked ML",
                amountMl = cexFloatMl,
                percentText = "${String.format(Locale.US, "%.1f", cexFloatPct)}%",
                impactNote = "Mintlayer mordr1 order book & HTLC escrow",
                modifier = Modifier.testTag("cohort_cex_float_row")
            )
        }
    }
}

@Composable
internal fun OnChainSupplyAndStakingLockupCard(
    market: MarketOverview,
    dexOrders: List<com.example.data.model.AtomicSwapOrder>,
    bridgedEvmDexPools: List<com.example.data.model.BridgedEvmDexPoolSnapshot> = emptyList(),
    modifier: Modifier = Modifier
) {
    val spacing = currentCardSpacing()
    val circulatingMl = market.circulatingSupplyMl.coerceAtLeast(1.0)
    val stakedMl = market.stakedSupplyMl.coerceAtLeast(0.0)
    val stakedRatioPct = market.stakedSupplyRatioPercent
    val burnedMl = market.burnedSupplyMl.coerceAtLeast(0.0)
    val migrationDeltaMl = market.postMigrationSupplyDeltaMl
    val migrationDeltaPct = market.postMigrationSupplyDeltaPercent
    val openNativeOrders = remember(dexOrders) {
        dexOrders.filter { !it.isRealHtlcContract && it.htlcState != "CONCLUDED / FILLED" }
    }
    val openHtlcCount = remember(dexOrders) { dexOrders.count { it.isRealHtlcContract } }
    val dexLockedMl = maxOf(
        market.dexLockedSupplyMl,
        openNativeOrders.sumOf { it.lockedMlAmount.coerceAtLeast(0.0) }
    )
    val liquidUnstakedMl = (circulatingMl - stakedMl - dexLockedMl).coerceAtLeast(0.0)
    val evmPoolCount = maxOf(bridgedEvmDexPools.size, market.activeEvmBridgePoolsCount)
    val evmLiqUsd = maxOf(bridgedEvmDexPools.sumOf { it.liquidityUsd }, market.evmBridgedLiquidityUsd)
    val evmVolUsd = maxOf(bridgedEvmDexPools.sumOf { it.volume24hUsd }, market.evmBridgedVolume24hUsd)

    Card(
        modifier = modifier
            .fillMaxWidth()
            .appThemeTactileSurface(shape = AppThemeFlushCardShape)
            .testTag("onchain_supply_staking_lockup_card"),
        shape = AppThemeFlushCardShape,
        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
        border = CardDefaults.outlinedCardBorder().copy(brush = SolidColor(MintlayerGreen.copy(alpha = 0.45f)))
    ) {
        Column(modifier = Modifier.padding(spacing.cardInternalPadding)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "NATIVE MAINNET SUPPLY & STAKING LOCKUP",
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.5.sp
                    )
                    Text(
                        text = "Post-Nov 1, 2026 native ML supply, burn delta, PoS lockup & permanent EVM bridge",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        fontSize = 13.5.sp
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(MintlayerGreen.copy(alpha = 0.16f))
                        .border(1.dp, MintlayerGreen.copy(alpha = 0.5f), RoundedCornerShape(6.dp))
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = "${String.format(Locale.US, "%.1f", stakedRatioPct)}% STAKED",
                        color = MintlayerGreen,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            SupplyCohortRow(
                dotColor = MintlayerGreen,
                title = "PoS Staked Supply (mpool1 & mdelg1)",
                amountMl = stakedMl,
                percentText = "${String.format(Locale.US, "%.2f", stakedRatioPct)}%",
                impactNote = "${market.activeStakingPools} active staking pools • Block #${market.latestBlockHeight}"
            )
            Spacer(modifier = Modifier.height(8.dp))
            SupplyCohortRow(
                dotColor = NeonCyan,
                title = "Post-Nov 2026 Liquid Float (mtc1)",
                amountMl = liquidUnstakedMl,
                percentText = "${String.format(Locale.US, "%.2f", (liquidUnstakedMl / circulatingMl) * 100.0)}%",
                impactNote = "Burned: ${formatShortMl(burnedMl)} ML • Supply Δ: ${if (migrationDeltaMl >= 0) "+" else ""}${formatShortMl(migrationDeltaMl)} ML (${String.format(Locale.US, "%+.2f%%", migrationDeltaPct)})"
            )
            Spacer(modifier = Modifier.height(8.dp))
            SupplyCohortRow(
                dotColor = WhaleGold,
                title = "On-Chain DEX & HTLC Locked ML",
                amountMl = dexLockedMl,
                percentText = "${openNativeOrders.size} mordr1 • $openHtlcCount HTLC",
                impactNote = "Live /api/v2/order escrow • Mempool: ${market.pendingMempoolTxCount} pending tx"
            )
            Spacer(modifier = Modifier.height(8.dp))
            SupplyCohortRow(
                dotColor = PurpleAccent,
                title = "Permanent EVM Bridge / New ERC-20 ML",
                amountMl = if (market.price > 0.00001) evmLiqUsd / market.price else 0.0,
                percentText = if (evmPoolCount > 0) "$evmPoolCount LIVE POOLS" else "LEGACY ERC-20 EXCLUDED",
                impactNote = "Liq ${String.format(Locale.US, "$%,.0f", evmLiqUsd)} • 24h Vol ${String.format(Locale.US, "$%,.0f", evmVolUsd)} • Pre-Nov 2026 ERC-20 filtered"
            )
        }
    }
}

@Composable
private fun SupplyBaselineTogglePill(
    label: String,
    isSelected: Boolean,
    accentColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (isSelected) accentColor.copy(alpha = 0.2f) else Color.Transparent)
            .border(
                width = 1.dp,
                color = if (isSelected) accentColor else Color.Transparent,
                shape = RoundedCornerShape(8.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = if (isSelected) accentColor else TextSecondary,
            fontFamily = RobotoMonoFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 14.sp,
            softWrap = true
        )
    }
}

@Composable
private fun SupplyMetricBox(
    label: String,
    amountText: String,
    subText: String,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    val spacing = currentCardSpacing()
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(SurfaceElevated)
            .border(1.dp, BorderSubtle, RoundedCornerShape(8.dp))
            .padding(horizontal = spacing.subCardPadding, vertical = spacing.itemRowVerticalPadding),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 10.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = TextPrimary,
                fontFamily = RobotoMonoFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                softWrap = true
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subText,
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
                fontSize = 14.sp,
                softWrap = true
            )
        }
        Text(
            text = amountText,
            style = MaterialTheme.typography.titleMedium,
            color = accentColor,
            fontFamily = RobotoMonoFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 16.5.sp,
            softWrap = true,
            modifier = Modifier
        )
    }
}

@Composable
private fun SupplyCohortRow(
    dotColor: Color,
    title: String,
    amountMl: Double,
    percentText: String,
    impactNote: String,
    modifier: Modifier = Modifier
) {
    val spacing = currentCardSpacing()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(SurfaceElevated.copy(alpha = 0.55f))
            .padding(horizontal = spacing.subCardPadding, vertical = spacing.itemRowVerticalPadding),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.weight(1f).padding(end = 10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(9.dp)
                    .clip(CircleShape)
                    .background(dotColor)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.5.sp,
                    softWrap = true
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = impactNote,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    fontSize = 14.sp,
                    softWrap = true
                )
            }
        }

        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = "${String.format(Locale.US, "%,.2f", amountMl / 1_000_000.0)}M ML",
                style = MaterialTheme.typography.titleSmall,
                color = dotColor,
                fontFamily = RobotoMonoFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp,
                softWrap = true,
                modifier = Modifier
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = percentText,
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
                fontFamily = RobotoMonoFontFamily,
                fontSize = 14.sp,
                softWrap = true,
                modifier = Modifier
            )
        }
    }
}

@Composable
internal fun TraderBehaviorPredictionCard(
    trades: List<Trade>,
    flows: List<ExchangeFlow>,
    market: MarketOverview,
    historicalCandles: ExchangeHistoricalCandleSnapshot = ExchangeHistoricalCandleSnapshot(),
    nowTimestampMs: Long? = null
) {
    var selectedHorizon by remember { mutableIntStateOf(0) }

    val horizonLabelShort = when (selectedHorizon) {
        0 -> "1W"
        1 -> "1M"
        else -> "3M"
    }
    val horizonDurationMs = when (selectedHorizon) {
        0 -> 7L * 24L * 3_600_000L
        1 -> 30L * 24L * 3_600_000L
        else -> 90L * 24L * 3_600_000L
    }

    val refNowMs = remember(trades, flows, nowTimestampMs) {
        MintlayerRepository.resolveTelemetryReferenceNowMs(
            trades = trades,
            flows = flows,
            explicitNowMs = nowTimestampMs
        )
    }
    val cutoffMs = refNowMs - horizonDurationMs
    val windowEndMs = refNowMs + 60_000L

    val windowTrades = remember(trades, cutoffMs, windowEndMs) {
        trades.filter { it.timestamp in cutoffMs..windowEndMs }
    }
    val windowFlows = remember(flows, cutoffMs, windowEndMs) {
        flows.filter { it.timestamp in cutoffMs..windowEndMs }
    }

    val (reconciledBuyMl, reconciledSellMl) = remember(windowTrades) {
        val sumBuy = windowTrades.filter { it.type == TradeType.BUY }.sumOf { it.amount }
        val sumSell = windowTrades.filter { it.type == TradeType.SELL }.sumOf { it.amount }
        sumBuy to sumSell
    }

    val (retailOutMl, retailInMl) = remember(
        windowFlows,
        windowTrades
    ) {
        val directRetailOut = windowFlows
            .filter { it.flowType == FlowType.WITHDRAWAL }
            .sumOf { it.amount } +
            windowTrades
                .filter { it.type == TradeType.BUY && it.walletLabel == WalletLabelType.RETAIL }
                .sumOf { it.amount }
        val directRetailIn = windowFlows
            .filter { it.flowType == FlowType.DEPOSIT }
            .sumOf { it.amount } +
            windowTrades
                .filter { it.type == TradeType.SELL && it.walletLabel == WalletLabelType.RETAIL }
                .sumOf { it.amount }

        directRetailOut to directRetailIn
    }
    val totalRetailMl = retailOutMl + retailInMl

    val (retailAction, retailProbPct, retailColor) = remember(retailOutMl, retailInMl, totalRetailMl) {
        if (totalRetailMl < 0.005) {
            Triple("Neutral Hold • Awaiting Live Flow", 50, NeonCyan)
        } else {
            val accShare = retailOutMl / totalRetailMl
            val distShare = retailInMl / totalRetailMl
            when {
                accShare >= 0.55 -> Triple(
                    "Accumulate & Delegate to mpool1",
                    (accShare * 100.0).roundToInt().coerceIn(55, 95),
                    MintlayerGreen
                )
                distShare >= 0.55 -> Triple(
                    "Unbond / DEX Sell Distribution",
                    (distShare * 100.0).roundToInt().coerceIn(55, 95),
                    FieryRed
                )
                else -> Triple("Balanced Two-Way Staker Flow", 50, WhaleGold)
            }
        }
    }

    val retailRationale = when {
        totalRetailMl < 0.005 ->
            "No verified self-custody staking inflows, unbonds, or native DEX fills observed in $horizonLabelShort window (0 ML)."
        retailInMl < 0.005 ->
            "Observed $horizonLabelShort accumulation totals +${formatShortMl(retailOutMl)} ML vs 0 ML distribution, favoring PoS delegation."
        retailOutMl < 0.005 ->
            "Observed $horizonLabelShort unbonding & DEX sells total -${formatShortMl(retailInMl)} ML vs 0 ML accumulation."
        else ->
            "Observed $horizonLabelShort accumulation (+${formatShortMl(retailOutMl)} ML) vs distribution (-${formatShortMl(retailInMl)} ML) yields a ${String.format(Locale.US, "%.2f", retailOutMl / retailInMl)}x ratio."
    }

    val (dexOutMl, dexInMl) = remember(reconciledBuyMl, reconciledSellMl, windowFlows, market) {
        val streamOut = reconciledBuyMl + windowFlows.filter { it.flowType == FlowType.WITHDRAWAL }.sumOf { it.amount }
        val streamIn = reconciledSellMl + windowFlows.filter { it.flowType == FlowType.DEPOSIT }.sumOf { it.amount }
        if (streamOut + streamIn < 0.005 &&
            (market.totalExchangeOutflow24h > 0.005 || market.totalExchangeInflow24h > 0.005)
        ) {
            market.totalExchangeOutflow24h to market.totalExchangeInflow24h
        } else {
            streamOut to streamIn
        }
    }
    val totalDexMl = dexOutMl + dexInMl
    val netDexMl = dexOutMl - dexInMl

    val (vaultAction, vaultProbPct, vaultColor) = remember(dexOutMl, dexInMl, totalDexMl) {
        if (totalDexMl < 0.005) {
            Triple("Neutral On-Chain Equilibrium", 50, NeonCyan)
        } else {
            val outShare = dexOutMl / totalDexMl
            val inShare = dexInMl / totalDexMl
            when {
                outShare >= 0.55 -> Triple(
                    "DEX Ask Depth Thinning (Supply Squeeze)",
                    (outShare * 100.0).roundToInt().coerceIn(55, 95),
                    MintlayerGreen
                )
                inShare >= 0.55 -> Triple(
                    "DEX & Bridge Ask Replenishment",
                    (inShare * 100.0).roundToInt().coerceIn(55, 95),
                    FieryRed
                )
                else -> Triple("Balanced On-Chain DEX Turnover", 50, WhaleGold)
            }
        }
    }

    val netHorizonLabel = when {
        abs(netDexMl) < 0.005 -> "0 ML"
        netDexMl > 0.0 -> "+${formatShortMl(netDexMl)} ML"
        else -> "${formatShortMl(netDexMl)} ML"
    }
    val vaultRationale = if (totalDexMl < 0.005) {
        "Observed $horizonLabelShort native DEX & on-chain netflow is 0 ML (Buy/Stake +0 • Sell/Unbond -0)."
    } else {
        "Observed $horizonLabelShort native DEX & on-chain netflow is $netHorizonLabel (Buy/Stake +${formatShortMl(dexOutMl)} • Sell/Unbond -${formatShortMl(dexInMl)})."
    }

    val spacing = currentCardSpacing()
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .appThemeTactileSurface(shape = AppThemeFlushCardShape)
            .testTag("trader_behavior_prediction_card"),
        shape = AppThemeFlushCardShape,
        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
        border = CardDefaults.outlinedCardBorder().copy(
            brush = SolidColor(PurpleAccent.copy(alpha = 0.5f))
        )
    ) {
        Column(modifier = Modifier.padding(spacing.cardInternalPadding)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.Psychology,
                    contentDescription = null,
                    tint = PurpleAccent,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "ON-CHAIN COHORT FORECAST",
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                        softWrap = true
                    )
                    Text(
                        text = "1W / 1M / 3M conviction for Self-Custody Stakers & DEX Makers",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        fontSize = 14.sp,
                        softWrap = true
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(
                    "NEXT 1 WEEK FORECAST" to "7-Day Native DEX (mordr1) & Staking Window",
                    "NEXT 1 MONTH FORECAST" to "30-Day Supply Lockup & Accumulation Window",
                    "NEXT 3 MONTHS FORECAST" to "90-Day Quarterly Staking & Bridge Window"
                ).forEachIndexed { idx, (label, subtitle) ->
                    val isSelected = selectedHorizon == idx
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (isSelected) PurpleAccent.copy(alpha = 0.22f) else SurfaceElevated)
                            .border(1.dp, if (isSelected) PurpleAccent else BorderSubtle, RoundedCornerShape(8.dp))
                            .clickable { selectedHorizon = idx }
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                            .testTag("behavior_horizon_$idx"),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelLarge,
                                color = if (isSelected) PurpleAccent else TextPrimary,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                softWrap = true
                            )
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary,
                                fontSize = 14.sp,
                                softWrap = true
                            )
                        }
                        Text(
                            text = if (isSelected) "SELECTED" else "VIEW",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (isSelected) PurpleAccent else TextSecondary,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                            softWrap = true
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            CohortPredictionItem(
                labelType = WalletLabelType.RETAIL,
                predictedAction = retailAction,
                probabilityPct = retailProbPct,
                rationale = retailRationale,
                accentColor = retailColor
            )

            Spacer(modifier = Modifier.height(10.dp))

            CohortPredictionItem(
                labelType = WalletLabelType.EXCHANGE_WALLET,
                predictedAction = vaultAction,
                probabilityPct = vaultProbPct,
                rationale = vaultRationale,
                accentColor = vaultColor,
                badgeTitleOverride = "DEX & BRIDGE MAKERS"
            )
        }
    }
}

@Composable
private fun CohortPredictionItem(
    labelType: WalletLabelType,
    predictedAction: String,
    probabilityPct: Int,
    rationale: String,
    accentColor: Color,
    badgeTitleOverride: String? = null
) {
    val spacing = currentCardSpacing()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(SurfaceElevated.copy(alpha = 0.7f))
            .border(1.dp, accentColor.copy(alpha = 0.4f), RoundedCornerShape(8.dp))
            .padding(spacing.subCardPadding)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (badgeTitleOverride != null) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(NeonCyan.copy(alpha = 0.16f))
                        .border(1.dp, NeonCyan.copy(alpha = 0.5f), RoundedCornerShape(6.dp))
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = badgeTitleOverride,
                        style = MaterialTheme.typography.labelSmall,
                        color = NeonCyan,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp
                    )
                }
            } else {
                WalletLabelBadge(labelType = labelType, compact = true)
            }

            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(accentColor.copy(alpha = 0.2f))
                    .padding(horizontal = 8.dp, vertical = 3.dp)
            ) {
                Text(
                    text = "$probabilityPct% PROBABLE",
                    style = MaterialTheme.typography.labelSmall,
                    color = accentColor,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    softWrap = true
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = predictedAction,
            style = MaterialTheme.typography.titleSmall,
            color = TextPrimary,
            fontFamily = RobotoMonoFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 15.sp,
            softWrap = true,
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(modifier = Modifier.height(4.dp))

        Text(
            text = rationale,
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary,
            fontSize = 14.sp,
            lineHeight = 19.sp
        )

        Spacer(modifier = Modifier.height(8.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(SurfaceRecessed)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(probabilityPct / 100f)
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(accentColor)
            )
        }
    }
}

@Composable
internal fun PriceTrajectoryForecastConeCard(
    market: MarketOverview,
    flows: List<ExchangeFlow>,
    trades: List<Trade> = emptyList(),
    nowTimestampMs: Long? = null
) {
    val curPrice = market.price.coerceAtLeast(0.001)

    val (bullTarget, baseTarget, bearTarget, bullSub, baseSub, bearSub) = remember(
        market,
        flows,
        trades,
        curPrice,
        nowTimestampMs
    ) {
        val refNowMs = MintlayerRepository.resolveTelemetryReferenceNowMs(
            trades = trades,
            flows = flows,
            explicitNowMs = nowTimestampMs
        )
        val cutoff24hMs = refNowMs - 24L * 3_600_000L

        val range24hRatio = if (market.high24h > market.low24h && market.low24h > 0.0) {
            (market.high24h - market.low24h) / curPrice
        } else {
            val spark = market.sparklinePoints
            if (spark.size >= 2) {
                val minP = spark.minOrNull() ?: curPrice
                val maxP = spark.maxOrNull() ?: curPrice
                if (maxP > minP) (maxP - minP) / curPrice else 0.0
            } else {
                0.0
            }
        }
        val vol30d = if (range24hRatio > 0.0005) {
            (range24hRatio * sqrt(30.0) * 0.65).coerceIn(0.15, 0.75)
        } else {
            0.20
        }

        val streamOut24h = trades
            .filter {
                it.timestamp in cutoff24hMs..(refNowMs + 60_000L) &&
                    it.type == TradeType.BUY
            }
            .sumOf { it.amount } +
            flows
                .filter { it.timestamp in cutoff24hMs..(refNowMs + 60_000L) && it.flowType == FlowType.WITHDRAWAL }
                .sumOf { it.amount }

        val streamIn24h = trades
            .filter {
                it.timestamp in cutoff24hMs..(refNowMs + 60_000L) &&
                    it.type == TradeType.SELL
            }
            .sumOf { it.amount } +
            flows
                .filter { it.timestamp in cutoff24hMs..(refNowMs + 60_000L) && it.flowType == FlowType.DEPOSIT }
                .sumOf { it.amount }

        val effOut = if (streamOut24h + streamIn24h > 0.005) streamOut24h else market.totalExchangeOutflow24h
        val effIn = if (streamOut24h + streamIn24h > 0.005) streamIn24h else market.totalExchangeInflow24h
        val totalFlow24h = effOut + effIn

        val flowSkew = if (totalFlow24h > 0.005) {
            ((effOut - effIn) / totalFlow24h).coerceIn(-1.0, 1.0)
        } else {
            0.0
        }
        val priceMomentumSkew = (market.change24h / 25.0).coerceIn(-0.4, 0.4)
        val skew = if (totalFlow24h > 0.005) {
            (flowSkew * 0.85 + priceMomentumSkew * 0.15).coerceIn(-1.0, 1.0)
        } else if (abs(market.change24h) >= 0.25) {
            priceMomentumSkew
        } else {
            0.0
        }

        val bullPct: Double
        val basePct: Double
        val bearPct: Double
        val bullNote: String
        val baseNote: String
        val bearNote: String

        when {
            abs(skew) < 0.02 -> {
                basePct = 0.0
                bullPct = vol30d
                bearPct = -vol30d
                bullNote = "+${String.format(Locale.US, "%.1f", bullPct * 100.0)}% (Upper Volatility Band)"
                baseNote = "0.0% (Balanced Equilibrium)"
                bearNote = "${String.format(Locale.US, "%.1f", bearPct * 100.0)}% (Lower Volatility Band)"
            }
            skew > 0.0 -> {
                basePct = skew * vol30d * 0.60
                bullPct = (vol30d * (1.0 + 0.85 * skew)).coerceAtMost(1.25)
                bearPct = (-vol30d * (1.0 - 0.45 * skew)).coerceAtMost(-0.04)
                bullNote = "+${String.format(Locale.US, "%.1f", bullPct * 100.0)}% (Rapid Staking Lockup)"
                baseNote = "+${String.format(Locale.US, "%.1f", basePct * 100.0)}% (Net Accumulation Drift)"
                bearNote = "${String.format(Locale.US, "%.1f", bearPct * 100.0)}% (Unbonding Pullback)"
            }
            else -> {
                basePct = skew * vol30d * 0.60
                bullPct = (vol30d * (1.0 + 0.45 * skew)).coerceAtLeast(0.04)
                bearPct = (-vol30d * (1.0 + 0.85 * abs(skew))).coerceAtLeast(-0.85)
                bullNote = "+${String.format(Locale.US, "%.1f", bullPct * 100.0)}% (Relief Rebound Cap)"
                baseNote = "${String.format(Locale.US, "%.1f", basePct * 100.0)}% (Net Sell / Unbond Pressure)"
                bearNote = "${String.format(Locale.US, "%.1f", bearPct * 100.0)}% (DEX Sell & Unbond Wave)"
            }
        }

        ConeProjectionSummary(
            bullTarget = curPrice * (1.0 + bullPct),
            baseTarget = curPrice * (1.0 + basePct),
            bearTarget = (curPrice * (1.0 + bearPct)).coerceAtLeast(curPrice * 0.05),
            bullSub = bullNote,
            baseSub = baseNote,
            bearSub = bearNote
        )
    }

    val spacing = currentCardSpacing()
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .appThemeTactileSurface(shape = AppThemeFlushCardShape)
            .testTag("price_trajectory_cone_card"),
        shape = AppThemeFlushCardShape,
        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
        border = CardDefaults.outlinedCardBorder().copy(
            brush = SolidColor(BorderSubtle)
        )
    ) {
        Column(modifier = Modifier.padding(spacing.cardInternalPadding)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.Timeline,
                    contentDescription = null,
                    tint = MintlayerGreen,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "30-DAY PRICE TRAJECTORY CONE",
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                        softWrap = true
                    )
                    Text(
                        text = "Dynamic volatility & 24H on-chain netflow projection",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        fontSize = 14.sp,
                        softWrap = true
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "HISTORICAL",
                    style = MaterialTheme.typography.labelMedium,
                    color = TextSecondary,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp
                )
                Text(
                    text = "30D FORECAST CONE →",
                    style = MaterialTheme.typography.labelMedium,
                    color = NeonCyan,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp
                )
            }

            Spacer(modifier = Modifier.height(6.dp))

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(155.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(SurfaceElevated.copy(alpha = 0.65f))
                    .border(1.dp, BorderSubtle, RoundedCornerShape(8.dp))
                    .padding(10.dp)
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val w = size.width
                    val h = size.height
                    val splitX = w * 0.42f

                    val priceSpan = (bullTarget - bearTarget).coerceAtLeast(curPrice * 0.02)
                    fun priceToY(p: Double): Float {
                        val norm = ((p - bearTarget) / priceSpan).toFloat().coerceIn(0f, 1f)
                        return h * (0.86f - norm * 0.72f)
                    }

                    val bullEndY = priceToY(bullTarget)
                    val bearEndY = priceToY(bearTarget)
                    val startY = priceToY(curPrice)
                    val baseEndY = priceToY(baseTarget)

                    drawLine(
                        color = NeonCyan.copy(alpha = 0.45f),
                        start = Offset(splitX, 0f),
                        end = Offset(splitX, h),
                        strokeWidth = 1.2.dp.toPx()
                    )

                    val spark = market.sparklinePoints
                    val histPath = Path().apply {
                        if (spark.size >= 2) {
                            val minPt = spark.minOrNull()?.toFloat() ?: 0f
                            val maxPt = spark.maxOrNull()?.toFloat() ?: 1f
                            val rangePt = (maxPt - minPt).coerceAtLeast(1e-6f)
                            val lastPt = spark.last().toFloat()
                            val bandTop = h * 0.22f
                            val bandBottom = h * 0.84f
                            val bandHeight = (bandBottom - bandTop).coerceAtLeast(1f)
                            val rawLastY = bandBottom - ((lastPt - minPt) / rangePt) * bandHeight
                            val yShift = startY - rawLastY
                            spark.forEachIndexed { idx, ptDouble ->
                                val pt = ptDouble.toFloat()
                                val x = if (idx == spark.lastIndex) {
                                    splitX
                                } else {
                                    (idx.toFloat() / spark.lastIndex.toFloat()) * splitX
                                }
                                val rawY = bandBottom - ((pt - minPt) / rangePt) * bandHeight
                                val y = if (idx == spark.lastIndex) {
                                    startY
                                } else {
                                    (rawY + yShift).coerceIn(h * 0.10f, h * 0.90f)
                                }
                                if (idx == 0) moveTo(x, y) else lineTo(x, y)
                            }
                        } else {
                            moveTo(0f, startY)
                            lineTo(splitX, startY)
                        }
                    }
                    drawPath(
                        path = histPath,
                        color = NeonCyan,
                        style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round)
                    )

                    val conePath = Path().apply {
                        moveTo(splitX, startY)
                        cubicTo(
                            splitX + (w - splitX) * 0.45f, startY - (startY - bullEndY) * 0.55f,
                            splitX + (w - splitX) * 0.75f, bullEndY + 8.dp.toPx(),
                            w, bullEndY
                        )
                        lineTo(w, bearEndY)
                        cubicTo(
                            splitX + (w - splitX) * 0.75f, bearEndY - 4.dp.toPx(),
                            splitX + (w - splitX) * 0.45f, startY + (bearEndY - startY) * 0.45f,
                            splitX, startY
                        )
                        close()
                    }
                    drawPath(
                        path = conePath,
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                MintlayerGreen.copy(alpha = 0.22f),
                                NeonCyan.copy(alpha = 0.12f),
                                FieryRed.copy(alpha = 0.16f)
                            )
                        )
                    )

                    val bullPath = Path().apply {
                        moveTo(splitX, startY)
                        cubicTo(
                            splitX + (w - splitX) * 0.45f, startY - (startY - bullEndY) * 0.55f,
                            splitX + (w - splitX) * 0.75f, bullEndY + 8.dp.toPx(),
                            w, bullEndY
                        )
                    }
                    drawPath(
                        path = bullPath,
                        color = MintlayerGreen,
                        style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round)
                    )

                    val basePath = Path().apply {
                        moveTo(splitX, startY)
                        cubicTo(
                            splitX + (w - splitX) * 0.45f, startY + (baseEndY - startY) * 0.45f,
                            splitX + (w - splitX) * 0.75f, baseEndY,
                            w, baseEndY
                        )
                    }
                    drawPath(
                        path = basePath,
                        color = NeonCyan,
                        style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
                    )

                    val bearPath = Path().apply {
                        moveTo(splitX, startY)
                        cubicTo(
                            splitX + (w - splitX) * 0.45f, startY + (bearEndY - startY) * 0.45f,
                            splitX + (w - splitX) * 0.75f, bearEndY - 4.dp.toPx(),
                            w, bearEndY
                        )
                    }
                    drawPath(
                        path = bearPath,
                        color = FieryRed,
                        style = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round)
                    )

                    drawCircle(
                        color = Color.White,
                        radius = 4.dp.toPx(),
                        center = Offset(splitX, startY)
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SupplyMetricBox(
                    label = "BULL SQUEEZE TARGET",
                    amountText = "$${String.format(Locale.US, "%.5f", bullTarget)}",
                    subText = bullSub,
                    accentColor = MintlayerGreen,
                    modifier = Modifier.fillMaxWidth()
                )
                SupplyMetricBox(
                    label = "BASE CASE TARGET",
                    amountText = "$${String.format(Locale.US, "%.5f", baseTarget)}",
                    subText = baseSub,
                    accentColor = NeonCyan,
                    modifier = Modifier.fillMaxWidth()
                )
                SupplyMetricBox(
                    label = "BEAR INFLOW FLOOR",
                    amountText = "$${String.format(Locale.US, "%.5f", bearTarget)}",
                    subText = bearSub,
                    accentColor = FieryRed,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

private data class ConeProjectionSummary(
    val bullTarget: Double,
    val baseTarget: Double,
    val bearTarget: Double,
    val bullSub: String,
    val baseSub: String,
    val bearSub: String
)
