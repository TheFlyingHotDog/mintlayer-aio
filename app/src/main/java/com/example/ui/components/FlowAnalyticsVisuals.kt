package com.example.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.DexAndBridgeVenue
import com.example.data.model.DiscoveredVenueKind
import com.example.data.model.ExchangeFlow
import com.example.data.model.ExchangeHistoricalCandleSnapshot
import com.example.data.model.ExchangeType
import com.example.data.model.ExchangeWindowVolumeReconciler
import com.example.data.model.FlowType
import com.example.data.model.Trade
import com.example.data.model.TradeType
import com.example.data.repository.MintlayerRepository
import com.example.ui.theme.AppThemeSubCardCornerRadius
import com.example.ui.theme.AppThemeSubCardShape
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.FieryRed
import com.example.ui.theme.MintlayerGreen
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.PurpleAccent
import com.example.ui.theme.RobotoMonoFontFamily
import com.example.ui.theme.SurfaceDark
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.SurfaceRecessed
import com.example.ui.theme.TextMuted
import com.example.ui.theme.appTheme3dGlossPill
import com.example.ui.theme.appTheme3dSunkenWell
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WhaleGold
import java.util.Locale
import kotlin.math.abs

private data class ActiveConduitPulse(
    val eventId: String,
    val channelIndex: Int, // 0 = Native DEX (mordr1), 1 = Staking Pools (mpool1), 2 = HTLC & EVM Bridge, 3 = Mainnet Wallets (mtc1)
    val walletCohortIndex: Int, // 0 = Self-Custody, 1 = DEX & Bridge, 2 = PoS Staking
    val isSellOrUnbond: Boolean, // false = Buy / Stake / Accumulation, true = Sell / Unbond / Outflow
    val summaryLabel: String
)

private enum class TopologyPeriod(
    val shortLabel: String,
    val titleLabel: String,
    val durationMs: Long
) {
    FOUR_HOURS(
        shortLabel = "4HR",
        titleLabel = "4H FLOW",
        durationMs = 4L * 3_600_000L
    ),
    ONE_DAY(
        shortLabel = "1D",
        titleLabel = "24H FLOW",
        durationMs = 24L * 3_600_000L
    ),
    ONE_WEEK(
        shortLabel = "1W",
        titleLabel = "1W FLOW",
        durationMs = 7L * 24L * 3_600_000L
    ),
    ONE_MONTH(
        shortLabel = "1M",
        titleLabel = "1M FLOW",
        durationMs = 30L * 24L * 3_600_000L
    )
}

private data class TopologyWindowMetrics(
    val periodTotalMl: Double,
    val selfCustodyMl: Double,
    val dexBridgeMl: Double,
    val posStakingMl: Double,
    val posStakeInMl: Double,
    val posUnstakeOutMl: Double,
    val sellUnbondMl: Double,
    val selfCustodyShare: Double,
    val dexBridgeShare: Double,
    val posStakingShare: Double,
    val sellUnbondShare: Double,
    val nativeDexFlowMl: Double,
    val stakingPoolFlowMl: Double,
    val bridgeHtlcFlowMl: Double,
    val mainnetWalletFlowMl: Double,
    val nativeDexSharePct: Double,
    val stakingPoolSharePct: Double,
    val bridgeHtlcSharePct: Double,
    val mainnetWalletSharePct: Double,
    val pairOutflowMl: List<List<Double>>,
    val pairInflowMl: List<List<Double>>,
    val dominantTitle: String,
    val dominantSubNote: String,
    val dominantColor: Color
)

private fun resolveOnChainChannelIndex(flow: ExchangeFlow): Int = when {
    isStakingFlowEvent(flow) -> 1
    flow.dexOrBridgeVenue != null && flow.dexOrBridgeVenue != DexAndBridgeVenue.NATIVE_DEX -> 2
    flow.exchange == ExchangeType.MINTLAYER_DEX ||
        flow.dexOrBridgeVenue == DexAndBridgeVenue.NATIVE_DEX ||
        !flow.orderIdBech32.isNullOrBlank() -> 0
    else -> 3
}

private fun resolveOnChainTradeChannelIndex(trade: Trade): Int = when {
    trade.dexOrBridgeVenue != null && trade.dexOrBridgeVenue != DexAndBridgeVenue.NATIVE_DEX -> 2
    trade.exchange == ExchangeType.MINTLAYER_DEX ||
        trade.dexOrBridgeVenue == DexAndBridgeVenue.NATIVE_DEX ||
        !trade.orderIdBech32.isNullOrBlank() -> 0
    else -> 3
}

private fun isStakingInflowEvent(flow: ExchangeFlow): Boolean {
    val dst = flow.destinationAddress.lowercase()
    val tag = flow.destinationTag.orEmpty()
    return dst.startsWith("mpool1") ||
        dst.startsWith("mpo1") ||
        dst.startsWith("mdelg1") ||
        dst.startsWith("mdlg1") ||
        tag.contains("PoS Delegation Stake", ignoreCase = true) ||
        tag.contains("Staking Pool Creation", ignoreCase = true)
}

private fun isStakingUnstakeEvent(flow: ExchangeFlow): Boolean {
    if (isStakingInflowEvent(flow)) return false
    val src = flow.sourceAddress.lowercase()
    val tag = flow.destinationTag.orEmpty()
    return src.startsWith("mdelg1") ||
        src.startsWith("mdlg1") ||
        src.startsWith("mpool1") ||
        src.startsWith("mpo1") ||
        tag.contains("Maturity Withdrawal", ignoreCase = true)
}

private fun isStakingFlowEvent(flow: ExchangeFlow): Boolean =
    isStakingInflowEvent(flow) || isStakingUnstakeEvent(flow)

/**
 * 1. Real-Time Mintlayer On-Chain Liquidity Flow Topology (Sankey / Conduit Visualizer)
 * 100% live timestamp-windowed native on-chain telemetry across Native DEX (mordr1),
 * PoS Staking Pools (mpool1/mdelg1), HTLC & EVM Bridge, and Self-Custody Mainnet Wallets (mtc1).
 */
@Composable
fun LiveExchangeWalletFlowGraph(
    flows: List<ExchangeFlow>,
    isStreaming: Boolean,
    trades: List<Trade> = emptyList(),
    historicalCandles: ExchangeHistoricalCandleSnapshot = ExchangeHistoricalCandleSnapshot(),
    networkStakedSupplyMl: Double = 0.0,
    nowTimestampMs: Long? = null,
    modifier: Modifier = Modifier
) {
    var selectedMode by remember { mutableIntStateOf(0) } // 0 = All Flows, 1 = Accumulation / Stake, 2 = Sell / Unbond
    var selectedPeriod by remember { mutableStateOf(TopologyPeriod.ONE_DAY) }

    var seenFlowId by remember { mutableStateOf(flows.firstOrNull()?.id) }
    var seenTradeId by remember { mutableStateOf(trades.firstOrNull()?.id) }

    var activePulse by remember { mutableStateOf<ActiveConduitPulse?>(null) }
    val pulseProgress = remember { Animatable(0f) }
    var isAnimatingTx by remember { mutableStateOf(false) }

    val latestFlow = flows.firstOrNull()
    val latestTrade = trades.firstOrNull()

    LaunchedEffect(latestFlow?.id, isStreaming) {
        if (!isStreaming || latestFlow == null) return@LaunchedEffect
        if (latestFlow.id != seenFlowId) {
            seenFlowId = latestFlow.id
            val chIdx = resolveOnChainChannelIndex(latestFlow)
            val isSellOrUnbond = isStakingUnstakeEvent(latestFlow) || latestFlow.flowType == FlowType.DEPOSIT
            val wIdx = when {
                latestFlow.dexOrBridgeVenue != null || latestFlow.exchange == ExchangeType.MINTLAYER_DEX -> 1
                isStakingFlowEvent(latestFlow) -> 2
                else -> 0
            }
            val cohortName = when (wIdx) {
                1 -> "DEX/Bridge"
                2 -> "Stake"
                else -> "Custody"
            }
            val channelShort = when (chIdx) {
                0 -> "Native DEX"
                1 -> "Staking"
                2 -> "HTLC/Bridge"
                else -> "Mainnet mtc1"
            }
            val dirArrow = if (isSellOrUnbond) "$cohortName → $channelShort" else "$channelShort → $cohortName"

            activePulse = ActiveConduitPulse(
                eventId = latestFlow.id,
                channelIndex = chIdx,
                walletCohortIndex = wIdx,
                isSellOrUnbond = isSellOrUnbond,
                summaryLabel = "● ${formatShortMl(latestFlow.amount)} ML ($dirArrow)"
            )
            isAnimatingTx = true
            pulseProgress.snapTo(0f)
            pulseProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 1150, easing = FastOutSlowInEasing)
            )
            isAnimatingTx = false
        }
    }

    LaunchedEffect(latestTrade?.id, isStreaming) {
        if (!isStreaming || latestTrade == null) return@LaunchedEffect
        if (latestTrade.id != seenTradeId) {
            seenTradeId = latestTrade.id
            val chIdx = resolveOnChainTradeChannelIndex(latestTrade)
            val isSell = latestTrade.type == TradeType.SELL
            val wIdx = if (latestTrade.dexOrBridgeVenue != null || latestTrade.exchange == ExchangeType.MINTLAYER_DEX) 1 else 0
            val cohortName = if (wIdx == 1) "DEX/Bridge" else "Custody"
            val channelShort = latestTrade.dexOrBridgeVenue?.shortName
                ?: latestTrade.venueDisplayName?.takeIf { it.isNotBlank() }
                ?: "Mintlayer DEX"
            val dirArrow = if (isSell) "$cohortName → $channelShort" else "$channelShort → $cohortName"

            activePulse = ActiveConduitPulse(
                eventId = latestTrade.id,
                channelIndex = chIdx,
                walletCohortIndex = wIdx,
                isSellOrUnbond = isSell,
                summaryLabel = "● ${formatShortMl(latestTrade.amount)} ML ($dirArrow)"
            )
            isAnimatingTx = true
            pulseProgress.snapTo(0f)
            pulseProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 1150, easing = FastOutSlowInEasing)
            )
            isAnimatingTx = false
        }
    }

    val metrics = remember(flows, trades, historicalCandles, selectedPeriod, selectedMode, nowTimestampMs) {
        val refNowMs = MintlayerRepository.resolveTelemetryReferenceNowMs(
            trades = trades,
            flows = flows,
            explicitNowMs = nowTimestampMs
        )
        val cutoffMs = refNowMs - selectedPeriod.durationMs
        val windowEndMs = refNowMs + 60_000L

        val windowFlows = flows.filter { f ->
            f.timestamp in cutoffMs..windowEndMs &&
                when (selectedMode) {
                    1 -> isStakingInflowEvent(f) || f.flowType == FlowType.WITHDRAWAL
                    2 -> isStakingUnstakeEvent(f) || f.flowType == FlowType.DEPOSIT
                    else -> true
                }
        }
        val windowTrades = trades.filter { t ->
            t.timestamp in cutoffMs..windowEndMs &&
                when (selectedMode) {
                    1 -> t.type == TradeType.BUY
                    2 -> t.type == TradeType.SELL
                    else -> true
                }
        }

        var selfCustodyMl = 0.0
        var dexBridgeMl = 0.0
        var posStakingMl = 0.0
        var posStakeInMl = 0.0
        var posUnstakeOutMl = 0.0
        var sellUnbondMl = 0.0
        val pairOutflow = Array(4) { DoubleArray(3) }
        val pairInflow = Array(4) { DoubleArray(3) }

        for (f in windowFlows) {
            val chIdx = resolveOnChainChannelIndex(f)
            val isUnbondOrSell = isStakingUnstakeEvent(f) || f.flowType == FlowType.DEPOSIT
            when {
                isStakingFlowEvent(f) -> {
                    posStakingMl += f.amount
                    if (isStakingInflowEvent(f)) {
                        posStakeInMl += f.amount
                        pairOutflow[chIdx][2] += f.amount
                    } else {
                        posUnstakeOutMl += f.amount
                        sellUnbondMl += f.amount
                        pairInflow[chIdx][2] += f.amount
                    }
                }
                f.dexOrBridgeVenue != null || f.exchange == ExchangeType.MINTLAYER_DEX || !f.orderIdBech32.isNullOrBlank() -> {
                    dexBridgeMl += f.amount
                    if (isUnbondOrSell) {
                        sellUnbondMl += f.amount
                        pairInflow[chIdx][1] += f.amount
                    } else {
                        pairOutflow[chIdx][1] += f.amount
                    }
                }
                isUnbondOrSell -> {
                    sellUnbondMl += f.amount
                    pairInflow[chIdx][0] += f.amount
                }
                else -> {
                    selfCustodyMl += f.amount
                    pairOutflow[chIdx][0] += f.amount
                }
            }
        }

        for (t in windowTrades) {
            val chIdx = resolveOnChainTradeChannelIndex(t)
            val isDexOrBridge = t.dexOrBridgeVenue != null || t.exchange == ExchangeType.MINTLAYER_DEX || !t.orderIdBech32.isNullOrBlank()
            if (isDexOrBridge) {
                dexBridgeMl += t.amount
                if (t.type == TradeType.SELL) {
                    sellUnbondMl += t.amount
                    pairInflow[chIdx][1] += t.amount
                } else {
                    pairOutflow[chIdx][1] += t.amount
                }
            } else {
                if (t.type == TradeType.SELL) {
                    sellUnbondMl += t.amount
                    pairInflow[chIdx][0] += t.amount
                } else {
                    selfCustodyMl += t.amount
                    pairOutflow[chIdx][0] += t.amount
                }
            }
        }

        val totalMl = selfCustodyMl + dexBridgeMl + posStakingMl + sellUnbondMl
        val selfShare = if (totalMl > 0.0) (selfCustodyMl / totalMl) * 100.0 else 0.0
        val dexShare = if (totalMl > 0.0) (dexBridgeMl / totalMl) * 100.0 else 0.0
        val stakeShare = if (totalMl > 0.0) (posStakingMl / totalMl) * 100.0 else 0.0
        val sellUnbondShare = if (totalMl > 0.0) (sellUnbondMl / totalMl) * 100.0 else 0.0

        val nativeDexMl = pairOutflow[0].sum() + pairInflow[0].sum()
        val stakingPoolMl = pairOutflow[1].sum() + pairInflow[1].sum()
        val bridgeHtlcMl = pairOutflow[2].sum() + pairInflow[2].sum()
        val mainnetWalletMl = pairOutflow[3].sum() + pairInflow[3].sum()
        val channelTotalMl = nativeDexMl + stakingPoolMl + bridgeHtlcMl + mainnetWalletMl

        val nativeDexSharePct = if (channelTotalMl > 0.0) (nativeDexMl / channelTotalMl) * 100.0 else 0.0
        val stakingPoolSharePct = if (channelTotalMl > 0.0) (stakingPoolMl / channelTotalMl) * 100.0 else 0.0
        val bridgeHtlcSharePct = if (channelTotalMl > 0.0) (bridgeHtlcMl / channelTotalMl) * 100.0 else 0.0
        val mainnetWalletSharePct = if (channelTotalMl > 0.0) (mainnetWalletMl / channelTotalMl) * 100.0 else 0.0

        val (domTitle, domSub, domColor) = if (totalMl <= 0.0) {
            Triple(
                "No Activity in ${selectedPeriod.shortLabel} Window",
                "0 ML observed • Waiting for live Mainnet DEX, Staking or UTXO flows",
                NeonCyan
            )
        } else {
            val cohorts = listOf(
                Triple("Self-Custody Accumulation", selfShare to "Direct mtc1 whale & self-custody receipts", MintlayerGreen),
                Triple("Native DEX & Bridge Flow", dexShare to "mordr1 DEX, BTC-ML HTLC & EVM Bridge UTXOs", PurpleAccent),
                Triple("PoS Staking Delegation", stakeShare to "Delegated in mpool1 & mdelg1 pools", NeonCyan),
                Triple("DEX Sell & Maturity Unbond", sellUnbondShare to "Settled DEX sells & delegation unbonding", FieryRed)
            )
            val top = cohorts.maxByOrNull { it.second.first }!!
            Triple(
                top.first,
                "${String.format(Locale.US, "%.1f", top.second.first)}% of ${selectedPeriod.shortLabel} flow • ${top.second.second}",
                top.third
            )
        }

        TopologyWindowMetrics(
            periodTotalMl = totalMl,
            selfCustodyMl = selfCustodyMl,
            dexBridgeMl = dexBridgeMl,
            posStakingMl = posStakingMl,
            posStakeInMl = posStakeInMl,
            posUnstakeOutMl = posUnstakeOutMl,
            sellUnbondMl = sellUnbondMl,
            selfCustodyShare = selfShare,
            dexBridgeShare = dexShare,
            posStakingShare = stakeShare,
            sellUnbondShare = sellUnbondShare,
            nativeDexFlowMl = nativeDexMl,
            stakingPoolFlowMl = stakingPoolMl,
            bridgeHtlcFlowMl = bridgeHtlcMl,
            mainnetWalletFlowMl = mainnetWalletMl,
            nativeDexSharePct = nativeDexSharePct,
            stakingPoolSharePct = stakingPoolSharePct,
            bridgeHtlcSharePct = bridgeHtlcSharePct,
            mainnetWalletSharePct = mainnetWalletSharePct,
            pairOutflowMl = pairOutflow.map { it.toList() },
            pairInflowMl = pairInflow.map { it.toList() },
            dominantTitle = domTitle,
            dominantSubNote = domSub,
            dominantColor = domColor
        )
    }

    var selectedVaultIndex by remember { mutableStateOf<Int?>(null) }
    var selectedCohortIndex by remember { mutableStateOf<Int?>(null) }
    val hasActiveIsolation = selectedVaultIndex != null || selectedCohortIndex != null

    Column(modifier = modifier.fillMaxWidth()) {
        // Past Time Period Selector (1HR, 4HR, 1D, 7D)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "WINDOW",
                style = MaterialTheme.typography.labelMedium,
                color = TextMuted,
                fontFamily = RobotoMonoFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                softWrap = true,
                modifier = Modifier
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TopologyPeriod.entries.forEach { period ->
                    val isSelected = selectedPeriod == period
                    Box(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (isSelected) NeonCyan.copy(alpha = 0.22f) else SurfaceElevated)
                            .border(
                                1.dp,
                                if (isSelected) NeonCyan else BorderSubtle,
                                RoundedCornerShape(6.dp)
                            )
                            .clickable { selectedPeriod = period }
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                            .testTag("topology_period_${period.shortLabel}"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = period.shortLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (isSelected) NeonCyan else TextSecondary,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                            softWrap = true
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Conduit Direction Filter Pills
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf(
                0 to "ALL FLOWS",
                1 to "BUY / STAKE",
                2 to "SELL / UNBOND"
            ).forEach { (idx, label) ->
                val isSelected = selectedMode == idx
                val pillColor = when (idx) {
                    1 -> MintlayerGreen
                    2 -> FieryRed
                    else -> NeonCyan
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (isSelected) pillColor.copy(alpha = 0.2f) else SurfaceElevated)
                        .border(1.dp, if (isSelected) pillColor else BorderSubtle, RoundedCornerShape(8.dp))
                        .clickable { selectedMode = idx }
                        .padding(horizontal = 8.dp, vertical = 8.dp)
                        .testTag("flow_graph_mode_$idx"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isSelected) pillColor else TextSecondary,
                        fontWeight = FontWeight.Bold,
                        fontFamily = RobotoMonoFontFamily,
                        fontSize = 14.sp,
                        softWrap = true,
                        modifier = Modifier
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        // Live Stream Status Banner above Canvas
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(SurfaceElevated)
                .padding(horizontal = 10.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = when {
                    !isStreaming -> "○ STREAM PAUSED • ${selectedPeriod.titleLabel}"
                    isAnimatingTx && activePulse != null -> activePulse!!.summaryLabel
                    else -> "● LIVE CONDUIT RADAR • ${selectedPeriod.titleLabel}"
                },
                style = MaterialTheme.typography.labelMedium,
                color = when {
                    !isStreaming -> TextMuted
                    isAnimatingTx -> MintlayerGreen
                    else -> NeonCyan
                },
                fontFamily = RobotoMonoFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                softWrap = true,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        // Header Row above Topology Canvas
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "ON-CHAIN CONDUITS (4)",
                style = MaterialTheme.typography.labelMedium,
                color = NeonCyan,
                fontFamily = RobotoMonoFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                softWrap = true,
                modifier = Modifier
            )
            Text(
                text = "WALLET COHORTS (3)",
                style = MaterialTheme.typography.labelMedium,
                color = PurpleAccent,
                fontFamily = RobotoMonoFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                softWrap = true,
                modifier = Modifier
            )
        }

        Spacer(modifier = Modifier.height(6.dp))

        // Expanded Labeled 3-Zone Live Conduit Radar + Flow Legend Strip
        val dexAccent = MintlayerGreen
        val stakingAccent = NeonCyan
        val bridgeAccent = PurpleAccent
        val walletAccent = WhaleGold
        val selfCustodyAccent = MintlayerGreen
        val dexBridgeAccent = PurpleAccent
        val posStakingAccent = NeonCyan
        val sellUnbondAccent = FieryRed
        val gridLineColor = BorderSubtle

        val vaultNodes = listOf(
            Triple("Native DEX", "${formatShortMl(metrics.nativeDexFlowMl)} ML", dexAccent to "topology_conduit_node_native_dex"),
            Triple("PoS Pools", "${formatShortMl(metrics.stakingPoolFlowMl)} ML", stakingAccent to "topology_conduit_node_staking_pools"),
            Triple("HTLC/Bridge", "${formatShortMl(metrics.bridgeHtlcFlowMl)} ML", bridgeAccent to "topology_conduit_node_htlc_bridge"),
            Triple("Mainnet mtc1", "${formatShortMl(metrics.mainnetWalletFlowMl)} ML", walletAccent to "topology_conduit_node_mainnet_wallets")
        )
        val cohortNodes = listOf(
            Triple("Self-Custody", "${formatShortMl(metrics.selfCustodyMl)} ML", selfCustodyAccent to "topology_cohort_node_self_custody"),
            Triple("DEX / Bridge", "${formatShortMl(metrics.dexBridgeMl)} ML", dexBridgeAccent to "topology_cohort_node_dex_bridge"),
            Triple("PoS Staking", "${formatShortMl(metrics.posStakingMl)} ML", posStakingAccent to "topology_cohort_node_pos_staking")
        )

        var diagramRootY by remember { mutableFloatStateOf(0f) }
        val measuredVaultCenterYs = remember { mutableStateListOf(0f, 0f, 0f, 0f) }
        val measuredCohortCenterYs = remember { mutableStateListOf(0f, 0f, 0f) }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(AppThemeSubCardShape)
                .background(SurfaceElevated.copy(alpha = 0.72f))
                .border(1.dp, BorderSubtle, AppThemeSubCardShape)
                .testTag("live_exchange_wallet_flow_canvas")
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min)
                    .heightIn(min = 316.dp)
                    .padding(horizontal = 8.dp, vertical = 10.dp)
                    .onGloballyPositioned { coords ->
                        diagramRootY = coords.positionInRoot().y
                    },
                verticalAlignment = Alignment.CenterVertically
            ) {
                // LEFT ZONE: 4 Labeled Interactive CEX Vault Nodes
                Column(
                    modifier = Modifier
                        .weight(0.36f)
                        .fillMaxHeight(),
                    verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically)
                ) {
                    vaultNodes.forEachIndexed { idx, (vaultName, volText, colorAndTag) ->
                        val (accent, tag) = colorAndTag
                        val isSelected = selectedVaultIndex == idx
                        val isDimmed = selectedVaultIndex != null && !isSelected
                        TopologyRadarNodeChip(
                            title = vaultName,
                            volumeText = volText,
                            accentColor = accent,
                            isLeftSide = true,
                            isSelected = isSelected,
                            isDimmed = isDimmed,
                            onClick = {
                                selectedVaultIndex = if (selectedVaultIndex == idx) null else idx
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .onGloballyPositioned { coords ->
                                    measuredVaultCenterYs[idx] =
                                        (coords.positionInRoot().y - diagramRootY) + coords.size.height / 2f
                                }
                                .testTag(tag)
                        )
                    }
                }

                // CENTER ZONE: Measured-Anchor Animated Bezier Conduit Canvas
                Box(
                    modifier = Modifier
                        .weight(0.28f)
                        .fillMaxHeight()
                        .padding(horizontal = 2.dp)
                        .testTag("topology_bezier_conduit_zone")
                ) {
                    val currentPulse = activePulse
                    val cohortShares = remember(metrics.selfCustodyShare, metrics.dexBridgeShare, metrics.posStakingShare) {
                        listOf(
                            metrics.selfCustodyShare.toFloat(),
                            metrics.dexBridgeShare.toFloat(),
                            metrics.posStakingShare.toFloat()
                        )
                    }
                    val maxShare = cohortShares.maxOrNull()?.coerceAtLeast(1f) ?: 1f
                    val maxPairOut = remember(metrics.pairOutflowMl) {
                        metrics.pairOutflowMl.flatten().maxOrNull()?.takeIf { it > 0.0 } ?: 1.0
                    }
                    val maxPairIn = remember(metrics.pairInflowMl) {
                        metrics.pairInflowMl.flatten().maxOrNull()?.takeIf { it > 0.0 } ?: 1.0
                    }

                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val currentProgress = pulseProgress.value
                        val w = size.width
                        val h = size.height
                        if (w <= 1f || h <= 1f) return@Canvas

                        val leftPortX = 4.dp.toPx().coerceAtMost(w * 0.15f)
                        val rightPortX = (w - 4.dp.toPx()).coerceAtLeast(w * 0.85f)

                        val exYs = List(4) { idx ->
                            val measured = measuredVaultCenterYs[idx]
                            val fallback = h * ((idx + 0.5f) / 4f)
                            (if (measured > 1f) measured else fallback).coerceIn(10.dp.toPx(), (h - 10.dp.toPx()).coerceAtLeast(10.dp.toPx()))
                        }
                        val walletYs = List(3) { idx ->
                            val measured = measuredCohortCenterYs[idx]
                            val fallback = when (idx) {
                                0 -> h * 0.14f
                                1 -> h * 0.50f
                                else -> h * 0.86f
                            }
                            (if (measured > 1f) measured else fallback).coerceIn(10.dp.toPx(), (h - 10.dp.toPx()).coerceAtLeast(10.dp.toPx()))
                        }

                        val exColors = listOf(dexAccent, stakingAccent, bridgeAccent, walletAccent)
                        val walletColors = listOf(selfCustodyAccent, dexBridgeAccent, posStakingAccent)

                        val vStep = w / 5f
                        for (i in 1..4) {
                            drawLine(
                                color = gridLineColor.copy(alpha = 0.20f),
                                start = Offset(i * vStep, 0f),
                                end = Offset(i * vStep, h),
                                strokeWidth = 1.dp.toPx()
                            )
                        }

                        exYs.forEachIndexed { exIdx, startY ->
                            walletYs.forEachIndexed { wIdx, endY ->
                                val isPairIsolated = (selectedVaultIndex == null || selectedVaultIndex == exIdx) &&
                                    (selectedCohortIndex == null || selectedCohortIndex == wIdx)

                                val outColor = walletColors[wIdx]
                                val inColor = sellUnbondAccent
                                val pairOutMl = metrics.pairOutflowMl[exIdx][wIdx]
                                val pairInMl = metrics.pairInflowMl[exIdx][wIdx]

                                val hasCohortFlow = pairOutMl > 0.0 || cohortShares[wIdx] > 0f
                                val weightFactor = when {
                                    pairOutMl > 0.0 -> (pairOutMl / maxPairOut).toFloat().coerceIn(0.40f, 1.0f)
                                    cohortShares[wIdx] > 0f -> (cohortShares[wIdx] / maxShare).coerceIn(0.32f, 0.85f)
                                    else -> 0.24f
                                }

                                if (selectedMode == 0 || selectedMode == 1) {
                                    val isThisOutflowActive = isAnimatingTx &&
                                        currentPulse != null &&
                                        !currentPulse.isSellOrUnbond &&
                                        currentPulse.channelIndex == exIdx &&
                                        currentPulse.walletCohortIndex == wIdx &&
                                        (!hasActiveIsolation || isPairIsolated)

                                    val baseStroke = (1.5f + 2.6f * weightFactor).dp.toPx()
                                    val isolatedBoost = if (hasActiveIsolation && isPairIsolated) 1.2.dp.toPx() else 0f
                                    val strokeW = if (isThisOutflowActive) 5.2.dp.toPx() else (baseStroke + isolatedBoost)
                                    val alphaOverride = when {
                                        !hasActiveIsolation -> null
                                        isPairIsolated -> if (pairOutMl > 0.0 || hasCohortFlow) 0.84f else 0.56f
                                        else -> 0.07f
                                    }

                                    drawBezierConduit(
                                        start = Offset(leftPortX, startY - 2.5.dp.toPx()),
                                        end = Offset(rightPortX, endY - 3.dp.toPx()),
                                        color = outColor,
                                        strokeWidth = strokeW,
                                        highlightDominant = hasCohortFlow && weightFactor >= 0.92f,
                                        phase = currentProgress,
                                        reverseDirection = false,
                                        animate = isThisOutflowActive,
                                        alphaOverride = alphaOverride
                                    )
                                }

                                if (selectedMode == 0 || selectedMode == 2) {
                                    val isThisInflowActive = isAnimatingTx &&
                                        currentPulse != null &&
                                        currentPulse.isSellOrUnbond &&
                                        currentPulse.channelIndex == exIdx &&
                                        currentPulse.walletCohortIndex == wIdx &&
                                        (!hasActiveIsolation || isPairIsolated)

                                    val inWeight = if (pairInMl > 0.0) {
                                        (pairInMl / maxPairIn).toFloat().coerceIn(0.38f, 1.0f)
                                    } else {
                                        0.25f
                                    }
                                    val baseInStroke = (1.5f + 2.2f * inWeight).dp.toPx()
                                    val isolatedBoost = if (hasActiveIsolation && isPairIsolated) 1.1.dp.toPx() else 0f
                                    val strokeW = if (isThisInflowActive) 4.8.dp.toPx() else (baseInStroke + isolatedBoost)
                                    val alphaOverride = when {
                                        !hasActiveIsolation -> null
                                        isPairIsolated -> if (pairInMl > 0.0 || metrics.sellUnbondMl > 0.0) 0.82f else 0.48f
                                        else -> 0.06f
                                    }

                                    drawBezierConduit(
                                        start = Offset(leftPortX, startY + 3.5.dp.toPx()),
                                        end = Offset(rightPortX, endY + 4.dp.toPx()),
                                        color = inColor,
                                        strokeWidth = strokeW,
                                        highlightDominant = (selectedMode == 2 && metrics.sellUnbondMl > 0.0) || pairInMl > 0.0,
                                        phase = currentProgress,
                                        reverseDirection = true,
                                        animate = isThisInflowActive,
                                        alphaOverride = alphaOverride
                                    )
                                }
                            }
                        }

                        exYs.forEachIndexed { idx, y ->
                            val c = exColors[idx]
                            val activeNode = selectedVaultIndex == null || selectedVaultIndex == idx
                            val nodeAlpha = if (activeNode) 1f else 0.25f
                            drawCircle(color = c.copy(alpha = 0.28f * nodeAlpha), radius = 7.dp.toPx(), center = Offset(leftPortX, y))
                            drawCircle(color = c.copy(alpha = nodeAlpha), radius = 3.6.dp.toPx(), center = Offset(leftPortX, y))
                        }
                        walletYs.forEachIndexed { idx, y ->
                            val c = walletColors[idx]
                            val activeNode = selectedCohortIndex == null || selectedCohortIndex == idx
                            val nodeAlpha = if (activeNode) 1f else 0.25f
                            drawCircle(color = c.copy(alpha = 0.28f * nodeAlpha), radius = 7.5.dp.toPx(), center = Offset(rightPortX, y))
                            drawCircle(color = c.copy(alpha = nodeAlpha), radius = 3.8.dp.toPx(), center = Offset(rightPortX, y))
                        }
                    }
                }

                // RIGHT ZONE: 3 Labeled Interactive Wallet Cohort Nodes
                Column(
                    modifier = Modifier
                        .weight(0.36f)
                        .fillMaxHeight(),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    cohortNodes.forEachIndexed { idx, (cohortName, volText, colorAndTag) ->
                        val (accent, tag) = colorAndTag
                        val isSelected = selectedCohortIndex == idx
                        val isDimmed = selectedCohortIndex != null && !isSelected
                        TopologyRadarNodeChip(
                            title = cohortName,
                            volumeText = volText,
                            accentColor = accent,
                            isLeftSide = false,
                            isSelected = isSelected,
                            isDimmed = isDimmed,
                            onClick = {
                                selectedCohortIndex = if (selectedCohortIndex == idx) null else idx
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .onGloballyPositioned { coords ->
                                    measuredCohortCenterYs[idx] =
                                        (coords.positionInRoot().y - diagramRootY) + coords.size.height / 2f
                                }
                                .testTag(tag)
                        )
                    }
                }
            }

            HorizontalDivider(
                thickness = 1.dp,
                color = BorderSubtle.copy(alpha = 0.6f)
            )

            // Bottom Flow Direction & Node Isolation Legend Strip
            @OptIn(ExperimentalLayoutApi::class)
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(SurfaceDark.copy(alpha = 0.45f))
                    .padding(horizontal = 10.dp, vertical = 8.dp)
                    .testTag("topology_radar_legend_strip"),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(MintlayerGreen)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = "Buy / Stake",
                            style = MaterialTheme.typography.labelSmall,
                            color = MintlayerGreen,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                            softWrap = true
                        )
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(FieryRed)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = "Sell / Unbond",
                            style = MaterialTheme.typography.labelSmall,
                            color = FieryRed,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                            softWrap = true
                        )
                    }
                }

                if (hasActiveIsolation) {
                    val vaultFilterLabel = selectedVaultIndex?.let { vaultNodes[it].first }
                    val cohortFilterLabel = selectedCohortIndex?.let { cohortNodes[it].first }
                    val filterSummary = when {
                        vaultFilterLabel != null && cohortFilterLabel != null -> "$vaultFilterLabel ↔ $cohortFilterLabel"
                        vaultFilterLabel != null -> vaultFilterLabel
                        else -> cohortFilterLabel.orEmpty()
                    }
                    Box(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(6.dp))
                            .background(NeonCyan.copy(alpha = 0.18f))
                            .border(1.dp, NeonCyan, RoundedCornerShape(6.dp))
                            .clickable {
                                selectedVaultIndex = null
                                selectedCohortIndex = null
                            }
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                            .testTag("topology_isolation_reset_chip"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Filter: $filterSummary • Reset",
                            style = MaterialTheme.typography.labelSmall,
                            color = NeonCyan,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                            softWrap = true,
                            modifier = Modifier
                        )
                    }
                } else {
                    Text(
                        text = "Tap node to isolate",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary,
                        fontFamily = RobotoMonoFontFamily,
                        fontSize = 14.sp,
                        softWrap = true
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        // Theme-Aligned Native On-Chain Conduits (Uniform Progress Rows matching App UI)
        val maxChannelFlowMl = maxOf(
            metrics.nativeDexFlowMl,
            metrics.stakingPoolFlowMl,
            metrics.bridgeHtlcFlowMl,
            metrics.mainnetWalletFlowMl
        )
        Text(
            text = "ON-CHAIN CONDUITS (${selectedPeriod.shortLabel})",
            style = MaterialTheme.typography.labelMedium,
            color = NeonCyan,
            fontFamily = RobotoMonoFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 14.sp,
            softWrap = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("exchange_vault_conduits_header")
        )
        Spacer(modifier = Modifier.height(8.dp))
        val dexBuyMl = metrics.pairOutflowMl.getOrNull(0)?.sum() ?: 0.0
        val dexSellMl = metrics.pairInflowMl.getOrNull(0)?.sum() ?: 0.0
        val stakeInMl = metrics.pairOutflowMl.getOrNull(1)?.sum() ?: 0.0
        val stakeOutMl = metrics.pairInflowMl.getOrNull(1)?.sum() ?: 0.0
        val bridgeInMl = metrics.pairOutflowMl.getOrNull(2)?.sum() ?: 0.0
        val bridgeOutMl = metrics.pairInflowMl.getOrNull(2)?.sum() ?: 0.0
        val walletInMl = metrics.pairOutflowMl.getOrNull(3)?.sum() ?: 0.0
        val walletOutMl = metrics.pairInflowMl.getOrNull(3)?.sum() ?: 0.0

        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            UniformAnalyticsBreakdownRow(
                dotColor = MintlayerGreen,
                title = "Native DEX (mordr1)",
                subtitle = "Buy +${formatShortMl(dexBuyMl)} • Sell -${formatShortMl(dexSellMl)}",
                rightPrimary = "${formatShortMl(metrics.nativeDexFlowMl)} ML",
                rightSecondary = "${String.format(Locale.US, "%.1f", metrics.nativeDexSharePct)}% Share",
                barRatio = if (maxChannelFlowMl > 0.0) (metrics.nativeDexFlowMl / maxChannelFlowMl).toFloat() else 0f,
                modifier = Modifier.testTag("onchain_conduit_native_dex")
            )
            UniformAnalyticsBreakdownRow(
                dotColor = NeonCyan,
                title = "PoS Staking Pools (mpool1)",
                subtitle = "Staked +${formatShortMl(stakeInMl)} • Unbond -${formatShortMl(stakeOutMl)}",
                rightPrimary = "${formatShortMl(metrics.stakingPoolFlowMl)} ML",
                rightSecondary = "${String.format(Locale.US, "%.1f", metrics.stakingPoolSharePct)}% Share",
                barRatio = if (maxChannelFlowMl > 0.0) (metrics.stakingPoolFlowMl / maxChannelFlowMl).toFloat() else 0f,
                modifier = Modifier.testTag("onchain_conduit_staking_pools")
            )
            UniformAnalyticsBreakdownRow(
                dotColor = PurpleAccent,
                title = "HTLC & EVM Bridge",
                subtitle = "In +${formatShortMl(bridgeInMl)} • Out -${formatShortMl(bridgeOutMl)}",
                rightPrimary = "${formatShortMl(metrics.bridgeHtlcFlowMl)} ML",
                rightSecondary = "${String.format(Locale.US, "%.1f", metrics.bridgeHtlcSharePct)}% Share",
                barRatio = if (maxChannelFlowMl > 0.0) (metrics.bridgeHtlcFlowMl / maxChannelFlowMl).toFloat() else 0f,
                modifier = Modifier.testTag("onchain_conduit_htlc_bridge")
            )
            UniformAnalyticsBreakdownRow(
                dotColor = WhaleGold,
                title = "Mainnet Wallets (mtc1)",
                subtitle = "Accum +${formatShortMl(walletInMl)} • Out -${formatShortMl(walletOutMl)}",
                rightPrimary = "${formatShortMl(metrics.mainnetWalletFlowMl)} ML",
                rightSecondary = "${String.format(Locale.US, "%.1f", metrics.mainnetWalletSharePct)}% Share",
                barRatio = if (maxChannelFlowMl > 0.0) (metrics.mainnetWalletFlowMl / maxChannelFlowMl).toFloat() else 0f,
                modifier = Modifier.testTag("onchain_conduit_mainnet_wallets")
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        // Dominant Transaction Type Callout Box for the Selected Period (Live Derived)
        val domColor = metrics.dominantColor
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(AppThemeSubCardShape)
                .background(domColor.copy(alpha = 0.12f))
                .border(1.dp, domColor.copy(alpha = 0.5f), AppThemeSubCardShape)
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "DOMINANT (${selectedPeriod.shortLabel})",
                    style = MaterialTheme.typography.labelMedium,
                    color = domColor,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    softWrap = true,
                    modifier = Modifier.weight(1f).padding(end = 8.dp)
                )
                Text(
                    text = "${formatShortMl(metrics.periodTotalMl)} ML TOTAL",
                    style = MaterialTheme.typography.labelMedium,
                    color = TextPrimary,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    softWrap = true,
                    modifier = Modifier
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = metrics.dominantTitle,
                style = MaterialTheme.typography.titleMedium,
                color = TextPrimary,
                fontFamily = RobotoMonoFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp,
                softWrap = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = metrics.dominantSubNote,
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
                fontSize = 14.sp,
                softWrap = true,
                modifier = Modifier.fillMaxWidth()
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        Text(
            text = "ON-CHAIN COHORT ROUTING (${selectedPeriod.shortLabel})",
            style = MaterialTheme.typography.labelMedium,
            color = PurpleAccent,
            fontFamily = RobotoMonoFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 14.sp,
            softWrap = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("on_chain_cohort_routing_header")
        )
        Spacer(modifier = Modifier.height(8.dp))

        val maxCohortMl = maxOf(
            metrics.selfCustodyMl,
            metrics.dexBridgeMl,
            metrics.posStakingMl,
            metrics.sellUnbondMl
        )
        UniformAnalyticsBreakdownRow(
            dotColor = MintlayerGreen,
            title = "Self-Custody Accumulation",
            subtitle = "Direct mtc1 whale & cold wallet receipts",
            rightPrimary = "${formatShortMl(metrics.selfCustodyMl)} ML",
            rightSecondary = "${String.format(Locale.US, "%.1f", metrics.selfCustodyShare)}%",
            barRatio = if (maxCohortMl > 0.0) (metrics.selfCustodyMl / maxCohortMl).toFloat() else 0f,
            modifier = Modifier.testTag("cohort_routing_row_self_custody")
        )
        Spacer(modifier = Modifier.height(8.dp))
        UniformAnalyticsBreakdownRow(
            dotColor = PurpleAccent,
            title = "DEX & Bridge Settlements",
            subtitle = "Native mordr1, HTLC & EVM Bridge UTXOs",
            rightPrimary = "${formatShortMl(metrics.dexBridgeMl)} ML",
            rightSecondary = "${String.format(Locale.US, "%.1f", metrics.dexBridgeShare)}%",
            barRatio = if (maxCohortMl > 0.0) (metrics.dexBridgeMl / maxCohortMl).toFloat() else 0f,
            modifier = Modifier.testTag("cohort_routing_row_dex_bridge")
        )
        Spacer(modifier = Modifier.height(8.dp))
        val posStakingSubtitle = when {
            metrics.posStakingMl > 0.0 ->
                "Staked +${formatShortMl(metrics.posStakeInMl)} • Unstaked -${formatShortMl(metrics.posUnstakeOutMl)}"
            networkStakedSupplyMl > 0.0 ->
                "0 new in ${selectedPeriod.shortLabel} • ${formatShortMl(networkStakedSupplyMl)} ML Network Staked"
            else ->
                "0 new in ${selectedPeriod.shortLabel} • Tap 1W / 1M for recent stakes"
        }
        UniformAnalyticsBreakdownRow(
            dotColor = NeonCyan,
            title = "PoS Staking Delegation",
            subtitle = posStakingSubtitle,
            rightPrimary = "${formatShortMl(metrics.posStakingMl)} ML",
            rightSecondary = "${String.format(Locale.US, "%.1f", metrics.posStakingShare)}%",
            barRatio = if (maxCohortMl > 0.0) (metrics.posStakingMl / maxCohortMl).toFloat() else 0f,
            modifier = Modifier.testTag("cohort_routing_row_pos_staking")
        )
        Spacer(modifier = Modifier.height(8.dp))
        UniformAnalyticsBreakdownRow(
            dotColor = FieryRed,
            title = "DEX Sell & Unbonding Flow",
            subtitle = "Settled DEX sells & delegation unbonding",
            rightPrimary = "${formatShortMl(metrics.sellUnbondMl)} ML",
            rightSecondary = "${String.format(Locale.US, "%.1f", metrics.sellUnbondShare)}%",
            barRatio = if (maxCohortMl > 0.0) (metrics.sellUnbondMl / maxCohortMl).toFloat() else 0f,
            modifier = Modifier.testTag("cohort_routing_row_cex_deposit")
        )
    }
}

@Composable
private fun TopologyRadarNodeChip(
    title: String,
    volumeText: String,
    accentColor: Color,
    isLeftSide: Boolean,
    isSelected: Boolean,
    isDimmed: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .heightIn(min = 68.dp)
            .alpha(if (isDimmed) 0.58f else 1f)
            .clip(AppThemeSubCardShape)
            .background(
                if (isSelected) accentColor.copy(alpha = 0.16f)
                else SurfaceDark.copy(alpha = 0.90f)
            )
            .border(
                width = if (isSelected) 1.5.dp else 1.dp,
                color = if (isSelected) accentColor else BorderSubtle.copy(alpha = 0.85f),
                shape = AppThemeSubCardShape
            )
            .semantics {
                role = Role.Button
                selected = isSelected
            }
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (!isLeftSide) {
            Box(
                modifier = Modifier
                    .size(12.dp)
                    .clip(CircleShape)
                    .background(accentColor.copy(alpha = 0.24f)),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(accentColor)
                )
            }
            Spacer(modifier = Modifier.width(6.dp))
        }

        Column(
            modifier = Modifier.weight(1f),
            horizontalAlignment = if (isLeftSide) Alignment.Start else Alignment.End,
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                color = TextPrimary,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                softWrap = true,
                textAlign = if (isLeftSide) androidx.compose.ui.text.style.TextAlign.Start else androidx.compose.ui.text.style.TextAlign.End,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = volumeText,
                style = MaterialTheme.typography.labelMedium,
                color = accentColor,
                fontFamily = RobotoMonoFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                softWrap = true,
                textAlign = if (isLeftSide) androidx.compose.ui.text.style.TextAlign.Start else androidx.compose.ui.text.style.TextAlign.End,
                modifier = Modifier.fillMaxWidth()
            )
        }

        if (isLeftSide) {
            Spacer(modifier = Modifier.width(6.dp))
            Box(
                modifier = Modifier
                    .size(12.dp)
                    .clip(CircleShape)
                    .background(accentColor.copy(alpha = 0.24f)),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(accentColor)
                )
            }
        }
    }
}

private fun DrawScope.drawBezierConduit(
    start: Offset,
    end: Offset,
    color: Color,
    strokeWidth: Float,
    highlightDominant: Boolean,
    phase: Float,
    reverseDirection: Boolean,
    animate: Boolean,
    alphaOverride: Float? = null
) {
    val ctrl1 = Offset(start.x + (end.x - start.x) * 0.42f, start.y)
    val ctrl2 = Offset(start.x + (end.x - start.x) * 0.58f, end.y)

    val path = Path().apply {
        moveTo(start.x, start.y)
        cubicTo(ctrl1.x, ctrl1.y, ctrl2.x, ctrl2.y, end.x, end.y)
    }

    val baseAlpha = alphaOverride ?: when {
        animate -> 0.78f
        highlightDominant -> 0.48f
        else -> 0.25f
    }

    drawPath(
        path = path,
        color = color.copy(alpha = baseAlpha.coerceIn(0f, 1f)),
        style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
    )

    if (animate) {
        val t = if (reverseDirection) 1f - phase else phase
        val pos = cubicBezierPoint(start, ctrl1, ctrl2, end, t)

        drawCircle(
            color = color.copy(alpha = 0.38f),
            radius = strokeWidth * 2.5f,
            center = pos
        )
        drawCircle(
            color = color,
            radius = strokeWidth * 1.25f,
            center = pos
        )
    }
}

private fun cubicBezierPoint(p0: Offset, p1: Offset, p2: Offset, p3: Offset, t: Float): Offset {
    val u = 1f - t
    val tt = t * t
    val uu = u * u
    val uuu = uu * u
    val ttt = tt * t

    val x = uuu * p0.x + 3 * uu * t * p1.x + 3 * u * tt * p2.x + ttt * p3.x
    val y = uuu * p0.y + 3 * uu * t * p1.y + 3 * u * tt * p2.y + ttt * p3.y
    return Offset(x, y)
}

@Composable
fun resolveThemeVenueAccent(exchange: ExchangeType): Color = when (exchange) {
    ExchangeType.GATE_IO -> MintlayerGreen
    ExchangeType.MEXC -> NeonCyan
    ExchangeType.BITGET -> PurpleAccent
    ExchangeType.BINGX -> WhaleGold
    else -> NeonCyan
}

/**
 * Shared uniform row component with large readable typography (>= 14.sp), theme-matched sub-card geometry,
 * and true zero-state progress track.
 */
@Composable
fun UniformAnalyticsBreakdownRow(
    dotColor: Color,
    title: String,
    subtitle: String,
    rightPrimary: String,
    rightSecondary: String,
    barRatio: Float? = null,
    modifier: Modifier = Modifier,
    bottomContent: (@Composable () -> Unit)? = null
) {
    val spacing = currentCardSpacing()
    Column(
        modifier = modifier
            .fillMaxWidth()
            .appTheme3dSunkenWell(
                accentColor = dotColor,
                cornerRadius = AppThemeSubCardCornerRadius
            )
            .padding(horizontal = spacing.subCardPadding, vertical = spacing.itemRowVerticalPadding)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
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
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.5.sp,
                        softWrap = true,
                        modifier = Modifier
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        fontSize = 14.sp,
                        softWrap = true,
                        modifier = Modifier
                    )
                }
            }

            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = rightPrimary,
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
                    text = rightSecondary,
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary,
                    fontFamily = RobotoMonoFontFamily,
                    fontSize = 14.sp,
                    softWrap = true,
                    modifier = Modifier
                )
            }
        }
        if (barRatio != null) {
            Spacer(modifier = Modifier.height(8.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(SurfaceRecessed)
            ) {
                if (barRatio > 0.001f) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(barRatio.coerceIn(0f, 1f))
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(dotColor)
                    )
                }
            }
        }
        if (bottomContent != null) {
            Spacer(modifier = Modifier.height(8.dp))
            bottomContent()
        }
    }
}

val NETFLOW_HORIZONS = listOf("1D", "1W", "1M", "3M")

data class ExchangeHorizonNetFlowSummary(
    val horizon: String,
    val horizonTitle: String,
    val durationMs: Long,
    val bucketCount: Int,
    val buckets: List<Pair<Double, Double>>,
    val venueBreakdown: List<Triple<ExchangeType, Double, Double>>,
    val totalOutflowMl: Double,
    val totalInflowMl: Double,
    val netOutflowMl: Double,
    val peakOutflowBucketMl: Double,
    val peakInflowBucketMl: Double,
    val referenceNowMs: Long
)

fun computeExchangeHorizonNetFlowSummary(
    flows: List<ExchangeFlow>,
    trades: List<Trade> = emptyList(),
    historicalCandles: ExchangeHistoricalCandleSnapshot = ExchangeHistoricalCandleSnapshot(),
    horizon: String = "1D",
    nowTimestampMs: Long? = null
): ExchangeHorizonNetFlowSummary {
    val normalizedHorizon = when (horizon.uppercase(Locale.US)) {
        "1W" -> "1W"
        "1M" -> "1M"
        "3M" -> "3M"
        else -> "1D"
    }
    val durationMs = when (normalizedHorizon) {
        "1W" -> 7L * 24L * 3_600_000L
        "1M" -> 30L * 24L * 3_600_000L
        "3M" -> 90L * 24L * 3_600_000L
        else -> 24L * 3_600_000L
    }
    val bucketCount = when (normalizedHorizon) {
        "1W" -> 14
        "1M" -> 30
        "3M" -> 18
        else -> 24
    }
    val horizonTitle = "$normalizedHorizon On-Chain Netflow"

    val refNowMs = MintlayerRepository.resolveTelemetryReferenceNowMs(
        trades = trades,
        flows = flows,
        explicitNowMs = nowTimestampMs
    )
    val windowStartMs = refNowMs - durationMs
    val windowEndMs = refNowMs + 60_000L

    val windowTrades = trades.filter {
        it.timestamp in windowStartMs..windowEndMs
    }
    val windowFlows = flows.filter {
        it.timestamp in windowStartMs..windowEndMs
    }

    val activeVenues = ExchangeType.activeInStreams(windowTrades, windowFlows)
        .distinct()
        .ifEmpty { listOf(ExchangeType.MINTLAYER_DEX) }

    val spanMs = (durationMs / bucketCount).coerceAtLeast(1L)
    val buckets = List(bucketCount) { b ->
        val sliceStart = windowStartMs + b * spanMs
        val sliceEnd = if (b == bucketCount - 1) windowEndMs else (windowStartMs + (b + 1) * spanMs)
        var sliceBuyOrStake = 0.0
        var sliceSellOrUnbond = 0.0
        for (t in windowTrades) {
            val inSlice = if (b == bucketCount - 1) {
                t.timestamp in sliceStart..sliceEnd
            } else {
                t.timestamp in sliceStart until sliceEnd
            }
            if (inSlice) {
                if (t.type == TradeType.BUY) sliceBuyOrStake += t.amount
                else sliceSellOrUnbond += t.amount
            }
        }
        for (f in windowFlows) {
            val inSlice = if (b == bucketCount - 1) {
                f.timestamp in sliceStart..sliceEnd
            } else {
                f.timestamp in sliceStart until sliceEnd
            }
            if (inSlice) {
                val isSellOrUnbond = isStakingUnstakeEvent(f) || f.flowType == FlowType.DEPOSIT
                if (isSellOrUnbond) sliceSellOrUnbond += f.amount
                else sliceBuyOrStake += f.amount
            }
        }
        sliceBuyOrStake to sliceSellOrUnbond
    }

    val venueBreakdown = activeVenues.map { venue ->
        val tradeBuyMl = windowTrades
            .filter { it.exchange == venue && it.type == TradeType.BUY }
            .sumOf { it.amount }
        val tradeSellMl = windowTrades
            .filter { it.exchange == venue && it.type == TradeType.SELL }
            .sumOf { it.amount }
        val flowBuyStakeMl = windowFlows
            .filter { (it.exchange ?: ExchangeType.MINTLAYER_DEX) == venue && !(isStakingUnstakeEvent(it) || it.flowType == FlowType.DEPOSIT) }
            .sumOf { it.amount }
        val flowSellUnbondMl = windowFlows
            .filter { (it.exchange ?: ExchangeType.MINTLAYER_DEX) == venue && (isStakingUnstakeEvent(it) || it.flowType == FlowType.DEPOSIT) }
            .sumOf { it.amount }
        Triple(venue, tradeBuyMl + flowBuyStakeMl, tradeSellMl + flowSellUnbondMl)
    }

    val totalOut = venueBreakdown.sumOf { it.second }
    val totalIn = venueBreakdown.sumOf { it.third }

    return ExchangeHorizonNetFlowSummary(
        horizon = normalizedHorizon,
        horizonTitle = horizonTitle,
        durationMs = durationMs,
        bucketCount = bucketCount,
        buckets = buckets,
        venueBreakdown = venueBreakdown,
        totalOutflowMl = totalOut,
        totalInflowMl = totalIn,
        netOutflowMl = totalOut - totalIn,
        peakOutflowBucketMl = buckets.maxOfOrNull { it.first } ?: 0.0,
        peakInflowBucketMl = buckets.maxOfOrNull { it.second } ?: 0.0,
        referenceNowMs = refNowMs
    )
}

/**
 * 2. Detailed Diverging Exchange Inflow vs Outflow Timeline Bar Chart + Per-Venue Breakdown
 * Supports 1D (1 Day), 1W (1 Week), 1M (1 Month), and 6M (6 Months) horizons reconciled across
 * multi-exchange historical OHLCV candles, live CEX spot fills, and verified external CEX UTXO flows.
 */
@Composable
fun ExchangeNetFlowTimelineChart(
    flows: List<ExchangeFlow>,
    trades: List<Trade> = emptyList(),
    historicalCandles: ExchangeHistoricalCandleSnapshot = ExchangeHistoricalCandleSnapshot(),
    selectedWindowOverride: String? = null,
    onSelectWindow: ((String) -> Unit)? = null,
    nowTimestampMs: Long? = null,
    modifier: Modifier = Modifier
) {
    var internalSelectedWindow by remember { mutableStateOf("1D") }
    val selectedWindow = selectedWindowOverride ?: internalSelectedWindow

    val summary = remember(flows, trades, historicalCandles, selectedWindow, nowTimestampMs) {
        computeExchangeHorizonNetFlowSummary(
            flows = flows,
            trades = trades,
            historicalCandles = historicalCandles,
            horizon = selectedWindow,
            nowTimestampMs = nowTimestampMs
        )
    }

    val buckets = summary.buckets
    val maxBucketVal = remember(buckets) {
        buckets.maxOfOrNull { maxOf(it.first, it.second) }?.takeIf { it > 0.0 } ?: 1.0
    }

    val peakOutflowMl = summary.peakOutflowBucketMl
    val peakInflowMl = summary.peakInflowBucketMl
    val totalWindowOutMl = summary.totalOutflowMl
    val totalWindowInMl = summary.totalInflowMl
    val netWindowDrainMl = summary.netOutflowMl

    val ratioText = when {
        totalWindowOutMl <= 0.0 && totalWindowInMl <= 0.0 -> "0.00x"
        totalWindowInMl <= 0.0 -> "100% Out"
        else -> "${String.format(Locale.US, "%.2f", totalWindowOutMl / totalWindowInMl)}x"
    }
    val ratioSubText = when {
        totalWindowOutMl <= 0.0 && totalWindowInMl <= 0.0 -> "No On-Chain Flow in ${summary.horizon}"
        abs(netWindowDrainMl) < 0.005 -> "Balanced Buy & Sell Flow"
        netWindowDrainMl > 0.0 -> "Net On-Chain Accumulation"
        else -> "Net Sell / Unbonding Pressure"
    }

    Column(modifier = modifier.fillMaxWidth()) {
        // Time Window Selector Row (1D, 1W, 1M, 3M)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "HORIZON",
                style = MaterialTheme.typography.labelMedium,
                color = TextMuted,
                fontFamily = RobotoMonoFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                softWrap = true,
                modifier = Modifier
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NETFLOW_HORIZONS.forEach { tf ->
                    val isSelected = summary.horizon == tf
                    Box(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .appTheme3dGlossPill(
                                containerColor = if (isSelected) NeonCyan.copy(alpha = 0.24f) else SurfaceElevated,
                                accentColor = NeonCyan,
                                isSelected = isSelected,
                                cornerRadius = 6.dp
                            )
                            .clickable {
                                internalSelectedWindow = tf
                                onSelectWindow?.invoke(tf)
                            }
                            .padding(horizontal = 12.dp, vertical = 7.dp)
                            .testTag("netflow_horizon_$tf"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = tf,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (isSelected) NeonCyan else TextSecondary,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                            softWrap = true
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Full-Width Stacked KPI Rows
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SmallKpiBox(
                label = "PEAK BUY / STAKE BUCKET",
                value = if (peakOutflowMl > 0.0) "+${formatShortMl(peakOutflowMl)} ML" else "0 ML",
                subValue = "Max bucket DEX buy + staking inflow",
                valueColor = MintlayerGreen,
                modifier = Modifier.fillMaxWidth()
            )
            SmallKpiBox(
                label = "PEAK SELL / UNBOND BUCKET",
                value = if (peakInflowMl > 0.0) "-${formatShortMl(peakInflowMl)} ML" else "0 ML",
                subValue = "Max bucket DEX sell + maturity unbond",
                valueColor = FieryRed,
                modifier = Modifier.fillMaxWidth()
            )
            SmallKpiBox(
                label = "ACCUMULATION / SELL RATIO",
                value = ratioText,
                subValue = ratioSubText,
                valueColor = NeonCyan,
                modifier = Modifier.fillMaxWidth()
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        // Top Legend Header above chart
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "▲ BUY / STAKE",
                style = MaterialTheme.typography.labelMedium,
                color = MintlayerGreen,
                fontFamily = RobotoMonoFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                softWrap = true,
                modifier = Modifier.weight(1f).padding(end = 8.dp)
            )
            Text(
                text = "── CUMULATIVE NET",
                style = MaterialTheme.typography.labelMedium,
                color = NeonCyan,
                fontFamily = RobotoMonoFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                softWrap = true,
                modifier = Modifier
            )
        }

        Spacer(modifier = Modifier.height(6.dp))

        // Diverging Bar + Cumulative Netflow Curve Canvas
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(195.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(SurfaceElevated.copy(alpha = 0.65f))
                .border(1.dp, BorderSubtle, RoundedCornerShape(8.dp))
                .padding(horizontal = 10.dp, vertical = 12.dp)
                .testTag("exchange_net_flow_timeline_chart")
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val midY = h * 0.50f

                val dashEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)
                drawLine(
                    color = MintlayerGreen.copy(alpha = 0.22f),
                    start = Offset(0f, midY * 0.45f),
                    end = Offset(w, midY * 0.45f),
                    strokeWidth = 1.dp.toPx(),
                    pathEffect = dashEffect
                )
                drawLine(
                    color = FieryRed.copy(alpha = 0.22f),
                    start = Offset(0f, midY + (h - midY) * 0.55f),
                    end = Offset(w, midY + (h - midY) * 0.55f),
                    strokeWidth = 1.dp.toPx(),
                    pathEffect = dashEffect
                )
                drawLine(
                    color = BorderSubtle,
                    start = Offset(0f, midY),
                    end = Offset(w, midY),
                    strokeWidth = 1.5.dp.toPx()
                )

                val count = buckets.size.coerceAtLeast(1)
                val slotWidth = w / count
                val barWidth = (slotWidth * 0.58f).coerceAtLeast(3.5.dp.toPx())

                val netPoints = mutableListOf<Offset>()
                var runningNet = 0.0
                val maxCumulativeAbs = buckets
                    .runningFold(0.0) { acc, (o, i) -> acc + (o - i) }
                    .maxOfOrNull { abs(it) }
                    ?.takeIf { it > 0.0 }
                    ?: maxBucketVal

                buckets.forEachIndexed { idx, (outVal, inVal) ->
                    val x = idx * slotWidth + (slotWidth - barWidth) / 2f
                    val centerX = x + barWidth / 2f

                    if (outVal > 0.0) {
                        val outHeight = ((outVal / maxBucketVal).toFloat() * (midY - 6.dp.toPx()))
                            .coerceAtLeast(2.5.dp.toPx())
                        drawRoundRect(
                            brush = Brush.verticalGradient(
                                colors = listOf(MintlayerGreen, MintlayerGreen.copy(alpha = 0.38f)),
                                startY = midY - outHeight,
                                endY = midY
                            ),
                            topLeft = Offset(x, midY - outHeight),
                            size = Size(barWidth, outHeight),
                            cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
                        )
                    }

                    if (inVal > 0.0) {
                        val inHeight = ((inVal / maxBucketVal).toFloat() * (h - midY - 6.dp.toPx()))
                            .coerceAtLeast(2.5.dp.toPx())
                        drawRoundRect(
                            brush = Brush.verticalGradient(
                                colors = listOf(FieryRed.copy(alpha = 0.38f), FieryRed),
                                startY = midY,
                                endY = midY + inHeight
                            ),
                            topLeft = Offset(x, midY),
                            size = Size(barWidth, inHeight),
                            cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
                        )
                    }

                    runningNet += (outVal - inVal)
                    val normalizedNet = if (maxCumulativeAbs > 0.0) {
                        (runningNet / maxCumulativeAbs).toFloat().coerceIn(-0.88f, 0.88f)
                    } else {
                        0f
                    }
                    val netY = midY - normalizedNet * (midY - 10.dp.toPx())
                    netPoints.add(Offset(centerX, netY))
                }

                if (netPoints.size >= 2) {
                    val netPath = Path().apply {
                        moveTo(netPoints.first().x, netPoints.first().y)
                        for (i in 1 until netPoints.size) {
                            lineTo(netPoints[i].x, netPoints[i].y)
                        }
                    }
                    drawPath(
                        path = netPath,
                        color = NeonCyan,
                        style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round)
                    )
                    netPoints.forEach { pt ->
                        drawCircle(
                            color = NeonCyan,
                            radius = 2.6.dp.toPx(),
                            center = pt
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        // Bottom Legend Footer below chart
        val isWindowFlat = abs(netWindowDrainMl) < 0.005
        val netFooterText = when {
            isWindowFlat -> "NET (${summary.horizon}): 0 ML"
            netWindowDrainMl > 0.0 -> "NET (${summary.horizon}): +${formatShortMl(netWindowDrainMl)} ML"
            else -> "NET (${summary.horizon}): ${formatShortMl(netWindowDrainMl)} ML"
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "▼ SELL / UNBOND",
                style = MaterialTheme.typography.labelMedium,
                color = FieryRed,
                fontFamily = RobotoMonoFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                softWrap = true,
                modifier = Modifier.weight(1f).padding(end = 8.dp)
            )
            Text(
                text = netFooterText,
                style = MaterialTheme.typography.labelMedium,
                color = when {
                    isWindowFlat -> NeonCyan
                    netWindowDrainMl > 0.0 -> MintlayerGreen
                    else -> FieryRed
                },
                fontFamily = RobotoMonoFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                softWrap = true,
                modifier = Modifier
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        val hourlyVelocityByVenue = remember(trades, flows, summary.referenceNowMs) {
            computeExchangeHourlyVelocityMap(
                trades = trades,
                flows = flows,
                nowTimestampMs = summary.referenceNowMs
            )
        }

        summary.venueBreakdown.forEachIndexed { idx, (ex, exOut, exIn) ->
            val netEx = exOut - exIn
            val isNoActivity = exOut < 0.005 && exIn < 0.005
            val isBalanced = abs(netEx) < 0.005
            val outFormatted = formatShortMl(exOut)
            val inFormatted = formatShortMl(exIn)
            val primaryNetLabel = when {
                isBalanced -> "0 ML"
                netEx > 0.0 -> "+${formatShortMl(netEx)} ML"
                else -> "${formatShortMl(netEx)} ML"
            }
            val secondaryStatusLabel = when {
                isNoActivity -> "No Flow (${summary.horizon})"
                isBalanced -> "Balanced Flow"
                netEx > 0.0 -> "Net Outflow"
                else -> "Net Inflow"
            }
            val velocitySnapshot = hourlyVelocityByVenue[ex]

            UniformAnalyticsBreakdownRow(
                dotColor = resolveThemeVenueAccent(ex),
                title = "${ex.displayName} Netflow",
                subtitle = "Out +$outFormatted • In -$inFormatted",
                rightPrimary = primaryNetLabel,
                rightSecondary = secondaryStatusLabel,
                barRatio = if (exOut + exIn > 0.0) (exOut / (exOut + exIn)).toFloat() else 0f,
                modifier = Modifier.testTag("netflow_venue_row_${ex.name.lowercase()}"),
                bottomContent = if (velocitySnapshot != null) {
                    {
                        ExchangeHourlyVelocitySparklineStrip(
                            snapshot = velocitySnapshot,
                            tagPrefix = "netflow"
                        )
                    }
                } else null
            )
            if (idx < summary.venueBreakdown.lastIndex) {
                Spacer(modifier = Modifier.height(8.dp))
            }
        }
    }
}

@Composable
private fun SmallKpiBox(
    label: String,
    value: String,
    subValue: String,
    valueColor: Color,
    modifier: Modifier = Modifier
) {
    val spacing = currentCardSpacing()
    Row(
        modifier = modifier
            .appTheme3dSunkenWell(
                accentColor = valueColor,
                cornerRadius = AppThemeSubCardCornerRadius
            )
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
                softWrap = true,
                modifier = Modifier
                    .fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subValue,
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
                fontSize = 14.sp,
                softWrap = true,
                modifier = Modifier
                    .fillMaxWidth()
            )
        }

        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            color = valueColor,
            fontFamily = RobotoMonoFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 16.5.sp,
            softWrap = true,
            modifier = Modifier
        )
    }
}

fun formatShortMl(amount: Double): String {
    val a = abs(amount)
    if (a < 0.005) return "0"
    val formatted = when {
        a >= 1_000_000.0 -> String.format(Locale.US, "%.2fM", a / 1_000_000.0)
        a >= 1_000.0 -> String.format(Locale.US, "%.1fK", a / 1_000.0)
        a >= 10.0 -> String.format(Locale.US, "%.0f", a)
        else -> String.format(Locale.US, "%.2f", a)
    }
    return if (amount < 0.0) "-$formatted" else formatted
}
