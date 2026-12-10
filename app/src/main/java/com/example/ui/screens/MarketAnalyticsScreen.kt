package com.example.ui.screens
import androidx.compose.ui.text.style.TextOverflow

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import android.widget.Toast
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.ui.graphics.Color
import com.example.data.model.DexAndBridgeVenue
import com.example.data.model.DexBridgeTelemetrySummary
import com.example.data.model.ExchangeType
import com.example.data.model.SupplyBaselineMode
import com.example.data.model.WalletLabelType
import com.example.ui.theme.WhaleGold
import com.example.ui.components.ActiveStakingPositionsHost
import com.example.ui.components.BtcMlAtomicSwapRadarCard
import com.example.ui.components.DexBridgeVenueBadge
import com.example.ui.components.ExchangeBadge
import com.example.ui.components.ExchangeNetFlowTimelineChart
import com.example.ui.components.LiveExchangeWalletFlowGraph
import com.example.ui.components.NetworkStakingStatusStrip
import com.example.ui.components.PoolOpsMonitorHost
import com.example.ui.components.PoolConcentrationAndApyChartCard
import com.example.ui.components.StakingInflowVsMaturityOutflowCard
import com.example.ui.components.StakingPoolLeaderboardAndCalculatorCard
import com.example.ui.components.StakingPoolStatusExplorerCard
import com.example.ui.components.SupplyAndNakamotoDecentralizationCard
import com.example.ui.components.TapToCopyIdentifier
import com.example.ui.components.TrackedWalletYieldBenchmarkCard
import com.example.ui.components.UniformAnalyticsBreakdownRow
import com.example.ui.components.computeExchangeHorizonNetFlowSummary
import com.example.ui.components.currentCardSpacing
import com.example.ui.components.fitToSingleLine
import com.example.ui.components.formatShortMl
import java.util.Locale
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
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import com.example.ui.theme.AppThemeFlushCardShape
import com.example.ui.theme.AppThemeSubCardCornerRadius
import com.example.ui.theme.AppThemeSubCardShape
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.appTheme3dGlossPill
import com.example.ui.theme.appTheme3dSunkenWell
import com.example.ui.theme.appThemeTactileSurface
import com.example.ui.viewmodel.MintlayerSurveillanceViewModel

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MarketAnalyticsScreen(
    viewModel: MintlayerSurveillanceViewModel,
    selectedSection: Int = 0,
    onOpenPoolOperatorHub: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val spacing = currentCardSpacing()
    val listState = remember(selectedSection) { LazyListState() }
    val coroutineScope = rememberCoroutineScope()
    var selectedCalculatorPoolId by rememberSaveable { mutableStateOf<String?>(null) }
    var showRewardsCalculator by rememberSaveable { mutableStateOf(false) }
    var showNetworkAnalytics by rememberSaveable { mutableStateOf(false) }

    LazyColumn(
        state = listState,
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianBackground)
            .testTag("market_analytics_screen"),
        contentPadding = PaddingValues(spacing.listContentPadding),
        verticalArrangement = Arrangement.spacedBy(spacing.cardVerticalGap)
    ) {
        if (selectedSection == 0) {
            item(key = "analytics_flow_topology") {
                val market by viewModel.marketOverview.collectAsStateWithLifecycle()
                val withdrawals by viewModel.intelMainnetWithdrawals.collectAsStateWithLifecycle()
                val trades by viewModel.intelMainnetTrades.collectAsStateWithLifecycle()
                val historicalCandles by viewModel.exchangeHistoricalCandles.collectAsStateWithLifecycle()
                val isStreaming by viewModel.isStreaming.collectAsStateWithLifecycle()

                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .appThemeTactileSurface(shape = AppThemeFlushCardShape),
                    shape = AppThemeFlushCardShape,
                    colors = CardDefaults.cardColors(containerColor = SurfaceDark),
                    border = CardDefaults.outlinedCardBorder().copy(
                        brush = SolidColor(NeonCyan.copy(alpha = 0.45f))
                    )
                ) {
                    Column(modifier = Modifier.padding(spacing.cardInternalPadding)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Hub,
                                contentDescription = null,
                                tint = NeonCyan,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "FLOW TOPOLOGY RADAR",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = TextPrimary,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 16.5.sp,
                                    softWrap = true
                                )
                                Text(
                                    text = "Live On-Chain Wallet ↔ Staking ↔ Native DEX Conduits",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary,
                                    fontSize = 14.sp,
                                    softWrap = true
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(spacing.sectionSpacing))

                        LiveExchangeWalletFlowGraph(
                            flows = withdrawals,
                            isStreaming = isStreaming,
                            trades = trades,
                            historicalCandles = historicalCandles,
                            networkStakedSupplyMl = market.stakedSupplyMl
                        )
                    }
                }
            }

            item(key = "analytics_inflow_outflow") {
                val market by viewModel.marketOverview.collectAsStateWithLifecycle()
                val withdrawals by viewModel.intelMainnetWithdrawals.collectAsStateWithLifecycle()
                val trades by viewModel.intelMainnetTrades.collectAsStateWithLifecycle()
                val historicalCandles by viewModel.exchangeHistoricalCandles.collectAsStateWithLifecycle()
                var selectedNetflowHorizon by remember { mutableStateOf("1D") }

                val horizonSummary = remember(withdrawals, trades, historicalCandles, selectedNetflowHorizon) {
                    computeExchangeHorizonNetFlowSummary(
                        flows = withdrawals,
                        trades = trades,
                        historicalCandles = historicalCandles,
                        horizon = selectedNetflowHorizon
                    )
                }

                val useMarketFallback = selectedNetflowHorizon == "1D" &&
                    (horizonSummary.totalOutflowMl + horizonSummary.totalInflowMl) < 0.005 &&
                    (market.totalExchangeOutflow24h + market.totalExchangeInflow24h) >= 0.005

                val effOutflowMl = if (useMarketFallback) market.totalExchangeOutflow24h else horizonSummary.totalOutflowMl
                val effInflowMl = if (useMarketFallback) market.totalExchangeInflow24h else horizonSummary.totalInflowMl
                val effNetFlowMl = effOutflowMl - effInflowMl
                val totalHorizonFlow = effOutflowMl + effInflowMl

                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .appThemeTactileSurface(shape = AppThemeFlushCardShape)
                        .testTag("analytics_inflow_outflow_card"),
                    shape = AppThemeFlushCardShape,
                    colors = CardDefaults.cardColors(containerColor = SurfaceDark),
                    border = CardDefaults.outlinedCardBorder().copy(
                        brush = SolidColor(BorderSubtle)
                    )
                ) {
                    Column(modifier = Modifier.padding(spacing.cardInternalPadding)) {
                        val isExactZero = kotlin.math.abs(effNetFlowMl) < 0.005 && totalHorizonFlow < 0.005
                        val isBalanced = kotlin.math.abs(effNetFlowMl) < 0.005
                        val badgeText = when {
                            isExactZero -> "NO $selectedNetflowHorizon FLOW"
                            isBalanced -> "BALANCED"
                            effNetFlowMl > 0.0 -> "NET OUTFLOW"
                            else -> "NET INFLOW"
                        }
                        val badgeColor = when {
                            isBalanced -> NeonCyan
                            effNetFlowMl > 0.0 -> MintlayerGreen
                            else -> FieryRed
                        }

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
                                    imageVector = Icons.AutoMirrored.Filled.TrendingUp,
                                    contentDescription = null,
                                    tint = NeonCyan,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Column {
                                    Text(
                                        text = "INFLOW VS OUTFLOW",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = TextPrimary,
                                        fontFamily = RobotoMonoFontFamily,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 16.5.sp,
                                        softWrap = true
                                    )
                                    Text(
                                        text = "1D / 1W / 1M / 3M On-Chain Netflow & Staking/DEX Conduits",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TextSecondary,
                                        fontSize = 14.sp,
                                        softWrap = true
                                    )
                                }
                            }

                            Box(
                                modifier = Modifier
                                    .appTheme3dGlossPill(
                                        containerColor = badgeColor.copy(alpha = 0.22f),
                                        accentColor = badgeColor,
                                        isSelected = true,
                                        cornerRadius = 6.dp
                                    )
                                    .padding(horizontal = 9.dp, vertical = 5.dp)
                            ) {
                                Text(
                                    text = badgeText,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = badgeColor,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp,
                                    softWrap = true
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Bottom
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Text(
                                    text = "$selectedNetflowHorizon Net On-Chain Flow",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = TextSecondary,
                                    fontSize = 14.sp,
                                    softWrap = true
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                val headlineNet = when {
                                    isBalanced -> "0 ML"
                                    effNetFlowMl > 0.0 -> "+${formatShortMl(effNetFlowMl)} ML"
                                    else -> "${formatShortMl(effNetFlowMl)} ML"
                                }
                                Text(
                                    text = headlineNet,
                                    style = MaterialTheme.typography.headlineSmall,
                                    color = badgeColor,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 20.sp,
                                    softWrap = true,
                                    modifier = Modifier
                                )
                            }

                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    text = "Out: +${formatShortMl(effOutflowMl)} ML",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MintlayerGreen,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp,
                                    softWrap = true,
                                    modifier = Modifier
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = "In: -${formatShortMl(effInflowMl)} ML",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = FieryRed,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp,
                                    softWrap = true,
                                    modifier = Modifier
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(14.dp)
                                .appTheme3dSunkenWell(accentColor = NeonCyan, cornerRadius = 7.dp)
                                .padding(2.dp)
                                .clip(RoundedCornerShape(5.dp))
                        ) {
                            if (totalHorizonFlow > 0.0) {
                                if (effOutflowMl > 0.0) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .weight((effOutflowMl / totalHorizonFlow).toFloat().coerceAtLeast(0.02f))
                                            .background(MintlayerGreen)
                                    )
                                }
                                if (effInflowMl > 0.0) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .weight((effInflowMl / totalHorizonFlow).toFloat().coerceAtLeast(0.02f))
                                            .background(FieryRed)
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(spacing.sectionSpacing))

                        ExchangeNetFlowTimelineChart(
                            flows = withdrawals,
                            trades = trades,
                            historicalCandles = historicalCandles,
                            selectedWindowOverride = selectedNetflowHorizon,
                            onSelectWindow = { selectedNetflowHorizon = it }
                        )
                    }
                }
            }

            item(key = "analytics_wallet_entity_breakdown") {
                val market by viewModel.marketOverview.collectAsStateWithLifecycle()

                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .appThemeTactileSurface(shape = AppThemeFlushCardShape),
                    shape = AppThemeFlushCardShape,
                    colors = CardDefaults.cardColors(containerColor = SurfaceDark),
                    border = CardDefaults.outlinedCardBorder().copy(
                        brush = SolidColor(BorderSubtle)
                    )
                ) {
                    Column(modifier = Modifier.padding(spacing.cardInternalPadding)) {
                        Text(
                            text = "WALLET ENTITY BREAKDOWN",
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.5.sp,
                            softWrap = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "24H volume share by verified wallet cohort",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                            fontSize = 14.sp,
                            softWrap = true,
                            modifier = Modifier.fillMaxWidth()
                        )

                        Spacer(modifier = Modifier.height(12.dp))

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(14.dp)
                                .appTheme3dSunkenWell(accentColor = NeonCyan, cornerRadius = 7.dp)
                                .padding(2.dp)
                                .clip(RoundedCornerShape(5.dp))
                        ) {
                            if (market.retailVolumeSharePercent > 0.0) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .weight(market.retailVolumeSharePercent.toFloat())
                                        .background(MintlayerGreen)
                                )
                            }
                            if (market.exchangeInternalSharePercent > 0.0) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .weight(market.exchangeInternalSharePercent.toFloat())
                                        .background(NeonCyan)
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        UniformAnalyticsBreakdownRow(
                            dotColor = MintlayerGreen,
                            title = WalletLabelType.RETAIL.displayName,
                            subtitle = "Spot accumulation & staking exits",
                            rightPrimary = "${market.retailVolumeSharePercent}% Vol",
                            rightSecondary = WalletLabelType.RETAIL.shortLabel,
                            barRatio = (market.retailVolumeSharePercent / 100.0).toFloat()
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        UniformAnalyticsBreakdownRow(
                            dotColor = NeonCyan,
                            title = WalletLabelType.EXCHANGE_WALLET.displayName,
                            subtitle = "Omnibus hot vaults & routing",
                            rightPrimary = "${market.exchangeInternalSharePercent}% Vol",
                            rightSecondary = WalletLabelType.EXCHANGE_WALLET.shortLabel,
                            barRatio = (market.exchangeInternalSharePercent / 100.0).toFloat()
                        )
                    }
                }
            }
        }

        if (selectedSection == 1) {
            item(key = "analytics_dex_and_bridge_telemetry") {
                val dexBridgeSummary by viewModel.dexBridgeTelemetrySummary.collectAsStateWithLifecycle()
                DexAndBridgeTelemetryCard(summary = dexBridgeSummary)
            }

            item(key = "analytics_htlc_atomic_swap") {
                val atomicSwapOrders by viewModel.atomicSwapOrders.collectAsStateWithLifecycle()
                val bridgedEvmDexPools by viewModel.bridgedEvmDexPools.collectAsStateWithLifecycle()
                val market by viewModel.marketOverview.collectAsStateWithLifecycle()

                BtcMlAtomicSwapRadarCard(
                    orders = atomicSwapOrders,
                    spotPriceUsd = market.price,
                    onInspectWallet = { viewModel.inspectWallet(it) },
                    minAmountMl = 0.0,
                    minAmountUsd = 0.0,
                    selectedWalletLabel = null,
                    evmDexPools = bridgedEvmDexPools,
                    modifier = Modifier.testTag("intel_htlc_atomic_swap_radar_card")
                )
            }
        }

        if (selectedSection == 2) {
            item(key = "analytics_key_market_figures") {
                val market by viewModel.marketOverview.collectAsStateWithLifecycle()
                val supplyBaselineMode by viewModel.supplyBaselineMode.collectAsStateWithLifecycle()

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(spacing.cardVerticalGap)
                ) {
                    MetricTile(
                        title = "24H ON-CHAIN & BRIDGE VOLUME",
                        value = "$${String.format("%,.0f", market.volume24hUsd)}",
                        subtitle = "Mintlayer Native DEX (mordr1), HTLC & EVM Bridge",
                        shape = AppThemeFlushCardShape,
                        modifier = Modifier
                            .fillMaxWidth()
                            .appThemeTactileSurface(shape = AppThemeFlushCardShape)
                    )

                    MetricTile(
                        title = if (supplyBaselineMode == SupplyBaselineMode.ON_CHAIN_SUPPLY) {
                            "ON-CHAIN MARKET CAP"
                        } else {
                            "LIQUID FLOAT MARKET CAP"
                        },
                        value = "$${String.format("%,.0f", market.effectiveMarketCapUsd(supplyBaselineMode))}",
                        subtitle = supplyBaselineMode.shortSubtitle,
                        shape = AppThemeFlushCardShape,
                        modifier = Modifier
                            .fillMaxWidth()
                            .appThemeTactileSurface(shape = AppThemeFlushCardShape)
                    )
                }
            }

            item(key = "analytics_mintlayer_indexer_v2") {
                val market by viewModel.marketOverview.collectAsStateWithLifecycle()

                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .appThemeTactileSurface(shape = AppThemeFlushCardShape)
                        .testTag("mintlayer_indexer_telemetry_card"),
                    shape = AppThemeFlushCardShape,
                    colors = CardDefaults.cardColors(containerColor = SurfaceDark),
                    border = CardDefaults.outlinedCardBorder().copy(
                        brush = SolidColor(MintlayerGreen.copy(alpha = 0.45f))
                    )
                ) {
                    Column(modifier = Modifier.padding(spacing.cardInternalPadding)) {
                        @OptIn(ExperimentalLayoutApi::class)
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Column(modifier = Modifier.padding(end = 8.dp)) {
                                Text(
                                    text = "MINTLAYER INDEXER v2",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = TextPrimary,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 16.sp,
                                    softWrap = true
                                )
                                Text(
                                    text = "api-server.mintlayer.org • 10¹¹ Atoms",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary,
                                    fontSize = 14.sp,
                                    softWrap = true
                                )
                            }

                            Box(
                                modifier = Modifier
                                    .appTheme3dGlossPill(
                                        containerColor = MintlayerGreen.copy(alpha = 0.20f),
                                        accentColor = MintlayerGreen,
                                        isSelected = true,
                                        cornerRadius = 6.dp
                                    )
                                    .padding(horizontal = 9.dp, vertical = 5.dp)
                            ) {
                                Text(
                                    text = "#${String.format("%,d", market.latestBlockHeight)}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MintlayerGreen,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.Bold,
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
                            MetricTile(
                                title = "24H SPOT HIGH",
                                value = "$${String.format("%.5f", market.high24h)}",
                                subtitle = "Intraday Peak Price",
                                modifier = Modifier.fillMaxWidth()
                            )
                            MetricTile(
                                title = "24H SPOT LOW",
                                value = "$${String.format("%.5f", market.low24h)}",
                                subtitle = "Intraday Floor Price",
                                modifier = Modifier.fillMaxWidth()
                            )
                            MetricTile(
                                title = "ACTIVE POS POOLS",
                                value = "${market.activeStakingPools} Pools",
                                subtitle = "Mainnet mpool1 Staking Pools",
                                modifier = Modifier.fillMaxWidth()
                            )
                            MetricTile(
                                title = "MIN POOL PLEDGE",
                                value = "${String.format("%,.0f", market.minPoolPledgeMl)} ML",
                                subtitle = "Operator Stake Floor",
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .appTheme3dSunkenWell(
                                    accentColor = NeonCyan,
                                    cornerRadius = AppThemeSubCardCornerRadius
                                )
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = "LATEST BLOCK TIP HASH",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = TextMuted,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.5.sp,
                                    softWrap = true
                                )
                                TapToCopyIdentifier(
                                    rawValue = market.latestBlockId,
                                    copyLabel = "Block Tip Hash",
                                    color = NeonCyan,
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    isBech32m = false,
                                    fillWidth = false,
                                    modifier = Modifier.testTag("copy_latest_block_hash")
                                )
                            }
                            Text(
                                text = "Prefixes: mtc1 • mpool1 • mdelg1 • mmltk1 • mordr1",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary,
                                fontSize = 14.sp,
                                softWrap = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }

            item(key = "analytics_auto_discovery_listings") {
                val venueDiscoveryState by viewModel.venueDiscoveryState.collectAsStateWithLifecycle()

                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .appThemeTactileSurface(shape = AppThemeFlushCardShape)
                        .testTag("intel_auto_discovery_card"),
                    shape = AppThemeFlushCardShape,
                    colors = CardDefaults.cardColors(containerColor = SurfaceDark),
                    border = CardDefaults.outlinedCardBorder().copy(
                        brush = SolidColor(MintlayerGreen.copy(alpha = 0.45f))
                    )
                ) {
                    Column(
                        modifier = Modifier.padding(spacing.cardInternalPadding),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f).padding(end = 8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Radar,
                                    contentDescription = null,
                                    tint = MintlayerGreen,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "AUTO-DISCOVERED ON-CHAIN DEX & BRIDGE POOLS",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = TextPrimary,
                                        fontFamily = RobotoMonoFontFamily,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 15.5.sp,
                                        softWrap = true
                                    )
                                    Text(
                                        text = venueDiscoveryState.statusMessage,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TextSecondary,
                                        fontSize = 14.sp,
                                        softWrap = true
                                    )
                                }
                            }

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .heightIn(min = 48.dp)
                                    .appTheme3dGlossPill(
                                        containerColor = MintlayerGreen.copy(alpha = 0.20f),
                                        accentColor = MintlayerGreen,
                                        isSelected = true,
                                        cornerRadius = 8.dp
                                    )
                                    .clickable { viewModel.triggerVenueDiscoveryScanNow() }
                                    .padding(horizontal = 10.dp, vertical = 9.dp)
                                    .testTag("intel_scan_listings_btn")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Refresh,
                                    contentDescription = "Scan on-chain DEX and Bridge sources now",
                                    tint = MintlayerGreen,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(5.dp))
                                Text(
                                    text = if (venueDiscoveryState.isScanning) "SCANNING" else "SCAN NOW",
                                    color = MintlayerGreen,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 14.sp,
                                    softWrap = true
                                )
                            }
                        }

                        @OptIn(ExperimentalLayoutApi::class)
                        FlowRow(
                            modifier = Modifier
                                .fillMaxWidth()
                                .appTheme3dSunkenWell(
                                    accentColor = NeonCyan,
                                    cornerRadius = AppThemeSubCardCornerRadius
                                )
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "Sources: Mintlayer Mainnet API v2 (/api/v2/order) • HTLC • EVM Bridge Pools",
                                color = NeonCyan,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 14.sp,
                                softWrap = true
                            )
                            Text(
                                text = if (venueDiscoveryState.rejectedSpoofOrLowLiqCount > 0) {
                                    "Blocked ${venueDiscoveryState.rejectedSpoofOrLowLiqCount} Spoof/Dust"
                                } else {
                                    "Anti-Spoof & Liq Guard Active"
                                },
                                color = WhaleGold,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                softWrap = true
                            )
                        }

                        if (venueDiscoveryState.discoveredVenues.isEmpty()) {
                            Text(
                                text = "Mintlayer Native DEX (mordr1) active. Verified on-chain DEX pairs, BTC-ML HTLC markets, and permanent EVM Bridge pools are added automatically on detection.",
                                color = TextSecondary,
                                fontSize = 14.sp,
                                softWrap = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        } else {
                            venueDiscoveryState.discoveredVenues.forEach { venue ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .appTheme3dSunkenWell(
                                            accentColor = MintlayerGreen,
                                            cornerRadius = AppThemeSubCardCornerRadius
                                        )
                                        .padding(horizontal = 10.dp, vertical = 8.dp)
                                        .testTag("discovered_venue_row_${venue.venueId}"),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.weight(1f).padding(end = 8.dp)
                                    ) {
                                        ExchangeBadge(
                                            exchange = venue.exchangeType,
                                            overrideLabel = venue.shortCode,
                                            overrideColorHex = venue.colorHex
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "${venue.displayName} • ${venue.pairLabel} [NEW]",
                                                style = MaterialTheme.typography.titleSmall,
                                                color = TextPrimary,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 14.5.sp,
                                                softWrap = true
                                            )
                                            Text(
                                                text = "${venue.venueKind.shortBadge} • ${venue.sourceLabel}",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = TextSecondary,
                                                fontSize = 14.sp,
                                                softWrap = true
                                            )
                                        }
                                    }

                                    Column(horizontalAlignment = Alignment.End) {
                                        Text(
                                            text = "$${String.format(Locale.US, "%.4f", venue.lastPriceUsd)}",
                                            color = MintlayerGreen,
                                            fontFamily = RobotoMonoFontFamily,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 14.5.sp,
                                            softWrap = true,
                                            modifier = Modifier
                                        )
                                        Text(
                                            text = "Vol $${String.format(Locale.US, "%,.0f", venue.volume24hUsd)}",
                                            color = NeonCyan,
                                            fontFamily = RobotoMonoFontFamily,
                                            fontSize = 14.sp,
                                            softWrap = true,
                                            modifier = Modifier
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item(key = "analytics_exchange_surveillance_share") {
                val trades by viewModel.intelMainnetTrades.collectAsStateWithLifecycle()
                val withdrawals by viewModel.intelMainnetWithdrawals.collectAsStateWithLifecycle()
                val venueDiscoveryState by viewModel.venueDiscoveryState.collectAsStateWithLifecycle()

                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .appThemeTactileSurface(shape = AppThemeFlushCardShape)
                        .testTag("intel_surveillance_share_card"),
                    shape = AppThemeFlushCardShape,
                    colors = CardDefaults.cardColors(containerColor = SurfaceDark),
                    border = CardDefaults.outlinedCardBorder().copy(
                        brush = SolidColor(BorderSubtle)
                    )
                ) {
                    Column(modifier = Modifier.padding(spacing.cardInternalPadding)) {
                        Text(
                            text = "ON-CHAIN LIQUIDITY SHARE",
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp,
                            softWrap = true
                        )

                        Spacer(modifier = Modifier.height(12.dp))

                        val exchangeShares = remember(trades, withdrawals, venueDiscoveryState.activeVenues) {
                            val activeList = venueDiscoveryState.activeVenues
                            val perVenueMl = activeList.associate { venue ->
                                val mappedEx = venue.exchangeType
                                val streamTradeVol = trades.filter { t ->
                                    t.venueId.equals(venue.venueId, ignoreCase = true) ||
                                        (mappedEx != null && mappedEx != ExchangeType.DYNAMIC_LISTING && t.exchange == mappedEx)
                                }.sumOf { it.amount }
                                val streamFlowVol = withdrawals.filter { f ->
                                    f.venueId.equals(venue.venueId, ignoreCase = true) ||
                                        (mappedEx != null && mappedEx != ExchangeType.DYNAMIC_LISTING && f.exchange == mappedEx)
                                }.sumOf { it.amount }
                                val observedMl = streamTradeVol + streamFlowVol
                                val effectiveMl = if (observedMl > 0.0) {
                                    observedMl
                                } else if (!venue.isBaselineCore && venue.lastPriceUsd > 0.00001 && venue.volume24hUsd > 0.0) {
                                    venue.volume24hUsd / venue.lastPriceUsd
                                } else {
                                    0.0
                                }
                                venue.venueId to effectiveMl
                            }
                            val rawTotalVol = perVenueMl.values.sum()
                            activeList.map { venue ->
                                val volMl = perVenueMl[venue.venueId] ?: 0.0
                                val pct = if (rawTotalVol > 0.0) (volMl / rawTotalVol) * 100.0 else 0.0
                                val shareStr = "${formatShortMl(volMl)} ML • ${String.format(Locale.US, "%.1f%%", pct)}"
                                val statusStr = when {
                                    venue.exchangeType == ExchangeType.MINTLAYER_DEX -> "Native Protocol Order Book (${venue.pairLabel})"
                                    else -> "Verified ${venue.venueKind.shortBadge} (${venue.pairLabel})"
                                }
                                Triple(venue, shareStr, statusStr)
                            }
                        }

                        exchangeShares.forEach { (venue, share, status) ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 8.dp)
                                    .testTag("intel_share_venue_${venue.venueId}"),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.weight(1f).padding(end = 10.dp)
                                ) {
                                    ExchangeBadge(
                                        exchange = venue.exchangeType,
                                        overrideLabel = if (venue.isBaselineCore) null else venue.shortCode,
                                        overrideColorHex = venue.colorHex
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = venue.displayName,
                                            style = MaterialTheme.typography.titleSmall,
                                            color = TextPrimary,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 14.5.sp,
                                            softWrap = true
                                        )
                                        Text(
                                            text = status,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = TextSecondary,
                                            fontSize = 14.sp,
                                            softWrap = true
                                        )
                                    }
                                }

                                Text(
                                    text = share,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = NeonCyan,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 15.5.sp,
                                    softWrap = true,
                                    modifier = Modifier
                                )
                            }
                        }
                    }
                }
            }
        }

        if (selectedSection == 3) {
            item(key = "analytics_staking_status_strip") {
                val networkStakingStats by viewModel.networkStakingStats.collectAsStateWithLifecycle()
                NetworkStakingStatusStrip(stats = networkStakingStats)
            }

            item(key = "analytics_staking_active_positions") {
                val poolLeaderboard by viewModel.stakingPoolLeaderboard.collectAsStateWithLifecycle()
                ActiveStakingPositionsHost(
                    viewModel = viewModel,
                    pools = poolLeaderboard
                )
            }

            if (onOpenPoolOperatorHub == null) {
                item(key = "analytics_staking_poolops_monitor") {
                    PoolOpsMonitorHost(viewModel = viewModel)
                }
            }

            item(key = "analytics_staking_calculator_toggle") {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .appThemeTactileSurface(shape = AppThemeFlushCardShape)
                        .clickable { showRewardsCalculator = !showRewardsCalculator }
                        .testTag("delegate_rewards_calculator_toggle"),
                    shape = AppThemeFlushCardShape,
                    colors = CardDefaults.cardColors(containerColor = SurfaceDark),
                    border = CardDefaults.outlinedCardBorder().copy(
                        brush = SolidColor(BorderSubtle)
                    )
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(spacing.cardInternalPadding),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier.weight(1f).padding(end = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = "STAKING REWARDS CALCULATOR",
                                color = MintlayerGreen,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp
                            )
                            Text(
                                text = "Estimate daily, monthly & annual ML rewards",
                                color = TextSecondary,
                                fontSize = 12.sp
                            )
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = if (showRewardsCalculator) "HIDE" else "SHOW",
                                color = MintlayerGreen,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp
                            )
                            Icon(
                                imageVector = if (showRewardsCalculator) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                contentDescription = null,
                                tint = MintlayerGreen,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }

            if (showRewardsCalculator) {
                item(key = "analytics_staking_rewards_calculator") {
                    val poolLeaderboard by viewModel.stakingPoolLeaderboard.collectAsStateWithLifecycle()
                    val market by viewModel.marketOverview.collectAsStateWithLifecycle()
                    val vaultProfile by viewModel.nonCustodialVaultProfile.collectAsStateWithLifecycle()
                    val walletSnap by viewModel.nonCustodialSnapshot.collectAsStateWithLifecycle()
                    val hideBalances by viewModel.hideBalances.collectAsStateWithLifecycle()
                    val defaultStakeMl = (walletSnap?.totalControlledMl ?: 10_000.0).coerceAtLeast(10_000.0)
                    StakingPoolLeaderboardAndCalculatorCard(
                        pools = poolLeaderboard,
                        spotPriceUsd = market.price,
                        initialStakeMl = defaultStakeMl,
                        focusedWalletLabel = vaultProfile?.walletName,
                        onInspectWallet = { viewModel.openWalletInLiveTracker(it) },
                        showLeaderboard = false,
                        networkStakingStats = null,
                        selectedPoolIdOverride = selectedCalculatorPoolId,
                        onSelectPoolId = { selectedCalculatorPoolId = it },
                        hideBalances = hideBalances
                    )
                }
            }

            item(key = "analytics_staking_optional_network_toggle") {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .appThemeTactileSurface(shape = AppThemeFlushCardShape)
                        .clickable { showNetworkAnalytics = !showNetworkAnalytics }
                        .testTag("delegate_advanced_analytics_toggle"),
                    shape = AppThemeFlushCardShape,
                    colors = CardDefaults.cardColors(containerColor = SurfaceDark),
                    border = CardDefaults.outlinedCardBorder().copy(
                        brush = SolidColor(BorderSubtle)
                    )
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(spacing.cardInternalPadding),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier.weight(1f).padding(end = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = "NETWORK STAKING ANALYTICS",
                                color = NeonCyan,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp
                            )
                            Text(
                                text = "Supply & pool decentralization charts",
                                color = TextSecondary,
                                fontSize = 12.sp
                            )
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = if (showNetworkAnalytics) "HIDE" else "SHOW",
                                color = NeonCyan,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp
                            )
                            Icon(
                                imageVector = if (showNetworkAnalytics) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                contentDescription = null,
                                tint = NeonCyan,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }

            if (showNetworkAnalytics) {
                item(key = "analytics_staking_supply_nakamoto") {
                    val stakeAnalyticsSummary by viewModel.stakeAnalyticsSummary.collectAsStateWithLifecycle()
                    SupplyAndNakamotoDecentralizationCard(
                        summary = stakeAnalyticsSummary
                    )
                }

                item(key = "analytics_staking_pool_concentration") {
                    val stakeAnalyticsSummary by viewModel.stakeAnalyticsSummary.collectAsStateWithLifecycle()
                    val poolLeaderboard by viewModel.stakingPoolLeaderboard.collectAsStateWithLifecycle()
                    PoolConcentrationAndApyChartCard(
                        summary = stakeAnalyticsSummary,
                        onInspectPoolById = { poolId ->
                            poolLeaderboard.firstOrNull { it.poolId.equals(poolId, ignoreCase = true) }
                                ?.let { viewModel.inspectStakingPool(it) }
                        }
                    )
                }
            }

            item(key = "analytics_staking_pool_explorer") {
                val poolLeaderboard by viewModel.stakingPoolLeaderboard.collectAsStateWithLifecycle()
                val market by viewModel.marketOverview.collectAsStateWithLifecycle()
                val watchedPoolIds by viewModel.watchedStakingPoolIds.collectAsStateWithLifecycle()
                val vaultProfile by viewModel.nonCustodialVaultProfile.collectAsStateWithLifecycle()
                val context = LocalContext.current
                StakingPoolStatusExplorerCard(
                    pools = poolLeaderboard,
                    spotPriceUsd = market.price,
                    selectedCalculatorPoolId = selectedCalculatorPoolId,
                    onInspectPool = { viewModel.inspectStakingPool(it) },
                    onTrackOperatorWallet = { viewModel.openWalletInLiveTracker(it) },
                    onSelectForCalculator = { pool ->
                        selectedCalculatorPoolId = pool.poolId
                        showRewardsCalculator = true
                        coroutineScope.launch {
                            listState.animateScrollToItem(2)
                        }
                    },
                    onRefreshPools = { viewModel.refreshStakingPoolsNow() },
                    watchedPoolIds = watchedPoolIds,
                    onToggleWatchPool = { viewModel.toggleWatchedStakingPool(it) },
                    onCreateDelegation = { pool ->
                        if (!viewModel.openCreateDelegationSheet(pool)) {
                            val msg = if (vaultProfile == null) {
                                "Create or import a non-custodial wallet in the Wallet tab to delegate ML."
                            } else {
                                "Syncing HD wallet UTXOs… tap Create Delegation again in a moment."
                            }
                            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                        }
                    }
                )
            }
        }
    }
}

@Composable
fun MetricTile(
    title: String,
    value: String,
    subtitle: String,
    shape: Shape = AppThemeSubCardShape,
    modifier: Modifier = Modifier
) {
    val spacing = currentCardSpacing()
    val isInnerSunken = shape !== RectangleShape
    Card(
        modifier = if (isInnerSunken) {
            modifier.appTheme3dSunkenWell(
                accentColor = NeonCyan,
                cornerRadius = AppThemeSubCardCornerRadius
            )
        } else {
            modifier
        },
        shape = shape,
        colors = CardDefaults.cardColors(
            containerColor = if (isInnerSunken) Color.Transparent else SurfaceDark
        ),
        border = if (isInnerSunken) {
            null
        } else {
            CardDefaults.outlinedCardBorder().copy(
                brush = SolidColor(BorderSubtle)
            )
        }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = spacing.subCardPadding,
                    end = spacing.subCardPadding,
                    top = spacing.itemRowVerticalPadding,
                    bottom = if (isInnerSunken) spacing.itemRowVerticalPadding else spacing.itemRowVerticalPadding + 4.dp
                ),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 10.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelMedium,
                    color = TextPrimary,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    softWrap = true
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    fontSize = 14.sp,
                    softWrap = true
                )
            }
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                color = NeonCyan,
                fontFamily = RobotoMonoFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 17.sp,
                softWrap = true,
                modifier = Modifier
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DexAndBridgeTelemetryCard(
    summary: DexBridgeTelemetrySummary,
    modifier: Modifier = Modifier
) {
    val spacing = currentCardSpacing()
    val maxVenueVol = remember(summary) {
        summary.venueMetrics.maxOfOrNull { it.volumeMl }?.coerceAtLeast(1.0) ?: 1.0
    }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .appThemeTactileSurface(shape = AppThemeFlushCardShape)
            .testTag("dex_bridge_telemetry_card"),
        shape = AppThemeFlushCardShape,
        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
        border = CardDefaults.outlinedCardBorder().copy(
            brush = SolidColor(MintlayerGreen.copy(alpha = 0.45f))
        )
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
                    modifier = Modifier.padding(end = 8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.SwapHoriz,
                        contentDescription = null,
                        tint = MintlayerGreen,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column {
                        Text(
                            text = "DEX & CROSS-CHAIN BRIDGE TELEMETRY",
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp,
                            softWrap = true
                        )
                        Text(
                            text = "Native DEX (mordr1), RioSwap HTLC, EVM Bridge & ZK Thunder L3",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                            fontSize = 14.sp,
                            softWrap = true
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .appTheme3dGlossPill(
                            containerColor = MintlayerGreen.copy(alpha = 0.20f),
                            accentColor = MintlayerGreen,
                            isSelected = true,
                            cornerRadius = 6.dp
                        )
                        .padding(horizontal = 9.dp, vertical = 5.dp)
                ) {
                    Text(
                        text = "${String.format(Locale.US, "%.1f", summary.decentralizedShareOfTrackedPct)}% DEX/BRIDGE SHARE",
                        color = MintlayerGreen,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        softWrap = true
                    )
                }
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MetricTile(
                    title = "DECENTRALIZED & BRIDGE VOLUME",
                    value = "${formatShortMl(summary.totalDecentralizedVolumeMl)} ML",
                    subtitle = "${summary.activeNativeDexOrders} mordr1 Orders • ${summary.activeRioSwapHtlcs} RioSwap HTLCs • ${summary.activeEvmPoolsCount} EVM Pools",
                    modifier = Modifier.fillMaxWidth()
                )
                MetricTile(
                    title = "INDEXED DEX & POOL LIQUIDITY",
                    value = "$${String.format(Locale.US, "%,.0f", summary.totalDecentralizedLiquidityUsd)}",
                    subtitle = "Mainnet Indexer v2 + Verified DexScreener Pools (Legacy ERC-20 Excluded)",
                    modifier = Modifier.fillMaxWidth()
                )
            }

            summary.venueMetrics.forEach { metric ->
                val accent = when (metric.venue) {
                    DexAndBridgeVenue.NATIVE_DEX -> MintlayerGreen
                    DexAndBridgeVenue.RIOSWAP_HTLC -> WhaleGold
                    DexAndBridgeVenue.EVM_BRIDGE_DEX -> NeonCyan
                    DexAndBridgeVenue.ZK_THUNDER_BRIDGE -> PurpleAccent
                    DexAndBridgeVenue.KYA_AGENT_SETTLEMENT -> Color(metric.venue.colorHex)
                    DexAndBridgeVenue.AI_COPERNICUS_MWS -> Color(metric.venue.colorHex)
                }
                UniformAnalyticsBreakdownRow(
                    dotColor = accent,
                    title = metric.venue.displayName,
                    subtitle = "${metric.venue.subtitle} • ${metric.statusLabel}",
                    rightPrimary = "${formatShortMl(metric.volumeMl)} ML",
                    rightSecondary = "$${String.format(Locale.US, "%,.0f", metric.liquidityUsd)} Liq",
                    barRatio = if (metric.volumeMl > 0.0) {
                        (metric.volumeMl / maxVenueVol).toFloat().coerceIn(0.06f, 1f)
                    } else {
                        0f
                    }
                )
            }
        }
    }
}

