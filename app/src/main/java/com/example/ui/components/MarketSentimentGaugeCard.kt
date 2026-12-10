package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.ExchangeFlow
import com.example.data.model.ExchangeType
import com.example.data.model.FlowType
import com.example.data.model.MarketOverview
import com.example.data.model.Trade
import com.example.data.model.TradeType
import com.example.data.model.WalletLabelType
import com.example.ui.theme.AppThemeBorderWidth
import com.example.ui.theme.appTheme3dGlossPill
import com.example.ui.theme.AppThemeFlushCardShape
import com.example.ui.theme.AppThemeSubCardShape
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.appThemeTactileSurface
import com.example.ui.theme.FieryRed
import com.example.ui.theme.MintlayerGreen
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.RobotoMonoFontFamily
import com.example.ui.theme.SurfaceDark
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WhaleGold
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

private const val SPOT_DECAY_HALF_LIFE_MS = 45.0 * 60_000.0          // 45-minute half-life for settled on-chain DEX/HTLC fills
private const val ONCHAIN_FLOW_DECAY_HALF_LIFE_MS = 3.0 * 3_600_000.0 // 3-hour half-life for on-chain staking & wallet flows
private const val SENTIMENT_LOOKBACK_WINDOW_MS = 24L * 3_600_000L     // 24-hour maximum rolling window

private const val BASE_SPOT_WEIGHT = 0.40
private const val BASE_FLOW_WEIGHT = 0.35
private const val BASE_WHALE_WEIGHT = 0.25

private data class SentimentArcZone(
    val startScore: Float,
    val endScore: Float,
    val color: Color
)

private val SENTIMENT_ARC_ZONES = listOf(
    SentimentArcZone(0f, 24.5f, FieryRed),             // 0 – 24: Heavy Distribution
    SentimentArcZone(24.5f, 44.5f, Color(0xFFFF9F1C)), // 25 – 44: Sell Pressure
    SentimentArcZone(44.5f, 55.5f, NeonCyan),          // 45 – 55: Neutral Balance
    SentimentArcZone(55.5f, 74.5f, MintlayerGreen),    // 56 – 74: Bullish Accumulation
    SentimentArcZone(74.5f, 100f, Color(0xFF10F5B8))   // 75 – 100: Strong Accumulation
)

data class MarketSentimentMetrics(
    val compositeScore: Int,
    val regimeLabel: String,
    val shortRegimeLabel: String,
    val regimeColor: Color,
    val spotRatioScore: Double,
    val buyVolumeUsd: Double,
    val sellVolumeUsd: Double,
    val netBuyUsd: Double,
    val flowTrendScore: Double,
    val outflowMl: Double,
    val inflowMl: Double,
    val netOutflowMl: Double,
    val whaleScore: Double,
    val whaleAccumUsd: Double,
    val whaleDistUsd: Double,
    val whaleAccumCount: Int,
    val whaleDistCount: Int,
    val hasSpotData: Boolean = true,
    val hasCexFlowData: Boolean = false,
    val hasWhaleData: Boolean = false,
    val effectiveSpotWeightPct: Int = 40,
    val effectiveFlowWeightPct: Int = 35,
    val effectiveWhaleWeightPct: Int = 25,
    val executedSpotTradeCount: Int = 0,
    val verifiedCexFlowCount: Int = 0
)

/**
 * Returns true for executed Mintlayer on-chain DEX (`mordr1`), HTLC atomic swap, or bridge fills,
 * excluding zero-amount rows and unexecuted resting quote projections.
 */
internal fun isExecutedSpotTradeForSentiment(trade: Trade): Boolean {
    if (trade.amount <= 0.0) return false
    if (trade.id.startsWith("dex_htlc_quote_", ignoreCase = true)) return false
    if (trade.txHash.startsWith("mempool_", ignoreCase = true)) return false
    return true
}

/**
 * Classifies an on-chain Mintlayer flow into bullish accumulation/lockup (`FlowType.WITHDRAWAL`)
 * vs. unbonding/sell distribution (`FlowType.DEPOSIT`), excluding zero-amount and self-transfer sweeps.
 */
internal fun classifyOnChainFlowSentimentDirection(flow: ExchangeFlow): FlowType? {
    if (flow.amount <= 0.0) return null
    val src = flow.sourceAddress.trim().lowercase()
    val dst = flow.destinationAddress.trim().lowercase()
    if (src.isNotBlank() && src == dst) return null
    val tag = flow.destinationTag.orEmpty()
    val isStakeIn = dst.startsWith("mpool1") || dst.startsWith("mpo1") ||
        dst.startsWith("mdelg1") || dst.startsWith("mdlg1") ||
        tag.contains("PoS Delegation Stake", ignoreCase = true) ||
        tag.contains("Staking Pool Creation", ignoreCase = true)
    if (isStakeIn) return FlowType.WITHDRAWAL
    val isUnstakeOut = src.startsWith("mdelg1") || src.startsWith("mdlg1") ||
        src.startsWith("mpool1") || src.startsWith("mpo1") ||
        tag.contains("Maturity Withdrawal", ignoreCase = true)
    if (isUnstakeOut) return FlowType.DEPOSIT
    return flow.flowType
}

internal fun classifyVerifiedCexBoundaryDirection(flow: ExchangeFlow): FlowType? =
    classifyOnChainFlowSentimentDirection(flow)

internal fun computeRecencyDecayWeight(
    eventTimestampMs: Long,
    referenceNowMs: Long,
    halfLifeMs: Double
): Double {
    if (referenceNowMs <= 0L || eventTimestampMs <= 0L || halfLifeMs <= 0.0) return 1.0
    val ageMs = (referenceNowMs - eventTimestampMs).coerceAtLeast(0L).toDouble()
    return 0.5.pow(ageMs / halfLifeMs).coerceIn(0.0001, 1.0)
}

fun computeMarketSentiment(
    trades: List<Trade>,
    withdrawals: List<ExchangeFlow>,
    market: MarketOverview,
    referenceNowMs: Long? = null
): MarketSentimentMetrics {
    val fallbackPx = market.price.takeIf { it > 0.0 } ?: 0.0
    val allExecutedSpot = trades.filter { isExecutedSpotTradeForSentiment(it) }
    val allOnChainFlows = withdrawals.mapNotNull { flow ->
        val dir = classifyOnChainFlowSentimentDirection(flow) ?: return@mapNotNull null
        flow to dir
    }

    val newestObservedTs = maxOf(
        allExecutedSpot.maxOfOrNull { it.timestamp } ?: 0L,
        allOnChainFlows.maxOfOrNull { it.first.timestamp } ?: 0L
    )
    val effectiveNowMs = referenceNowMs?.takeIf { it > 0L } ?: newestObservedTs
    val cutoff24hMs = if (effectiveNowMs > SENTIMENT_LOOKBACK_WINDOW_MS) {
        effectiveNowMs - SENTIMENT_LOOKBACK_WINDOW_MS
    } else {
        0L
    }

    val spotWindow = if (cutoff24hMs > 0L) {
        allExecutedSpot.filter { it.timestamp <= 0L || it.timestamp >= cutoff24hMs }
    } else {
        allExecutedSpot
    }
    val onChainFlowWindow = if (cutoff24hMs > 0L) {
        allOnChainFlows.filter { (flow, _) -> flow.timestamp <= 0L || flow.timestamp >= cutoff24hMs }
    } else {
        allOnChainFlows
    }

    fun tradeUsd(trade: Trade): Double {
        return trade.totalUsd.takeIf { it > 0.0 }
            ?: (trade.amount * (trade.price.takeIf { it > 0.0 } ?: fallbackPx))
    }

    fun flowUsd(flow: ExchangeFlow): Double {
        return flow.totalUsd.takeIf { it > 0.0 } ?: (flow.amount * fallbackPx)
    }

    // 1. Executed Spot Buy vs. Sell Volume (Base Weight 40%, 45m exponential recency half-life)
    var buyVolumeUsd = 0.0
    var sellVolumeUsd = 0.0
    var weightedBuyUsd = 0.0
    var weightedSellUsd = 0.0
    for (trade in spotWindow) {
        val usd = tradeUsd(trade)
        if (usd <= 0.0) continue
        val w = computeRecencyDecayWeight(trade.timestamp, effectiveNowMs, SPOT_DECAY_HALF_LIFE_MS)
        if (trade.type == TradeType.BUY) {
            buyVolumeUsd += usd
            weightedBuyUsd += usd * w
        } else {
            sellVolumeUsd += usd
            weightedSellUsd += usd * w
        }
    }
    val weightedTotalSpotUsd = weightedBuyUsd + weightedSellUsd
    val hasSpotData = spotWindow.isNotEmpty() && weightedTotalSpotUsd > 0.0
    val spotRatioScore = if (hasSpotData) {
        ((weightedBuyUsd / weightedTotalSpotUsd) * 100.0).coerceIn(0.0, 100.0)
    } else {
        50.0
    }
    val netBuyUsd = buyVolumeUsd - sellVolumeUsd

    // 2. On-Chain Staking & Accumulation vs. Unbonding Flow Trend (Base Weight 35%, 3h exponential recency half-life)
    var outflowMl = 0.0
    var inflowMl = 0.0
    var weightedOutflowMl = 0.0
    var weightedInflowMl = 0.0
    for ((flow, direction) in onChainFlowWindow) {
        val w = computeRecencyDecayWeight(flow.timestamp, effectiveNowMs, ONCHAIN_FLOW_DECAY_HALF_LIFE_MS)
        if (direction == FlowType.WITHDRAWAL) {
            outflowMl += flow.amount
            weightedOutflowMl += flow.amount * w
        } else {
            inflowMl += flow.amount
            weightedInflowMl += flow.amount * w
        }
    }
    val weightedTotalFlowMl = weightedOutflowMl + weightedInflowMl
    val hasCexFlowData = onChainFlowWindow.isNotEmpty() && weightedTotalFlowMl > 0.0
    val flowTrendScore = if (hasCexFlowData) {
        ((weightedOutflowMl / weightedTotalFlowMl) * 100.0).coerceIn(0.0, 100.0)
    } else {
        50.0
    }
    val netOutflowMl = outflowMl - inflowMl

    // 3. Verified Whale Accumulation vs. Distribution (Base Weight 25%, recency-weighted)
    var whaleAccumUsd = 0.0
    var whaleDistUsd = 0.0
    var weightedWhaleAccumUsd = 0.0
    var weightedWhaleDistUsd = 0.0
    var whaleAccumCount = 0
    var whaleDistCount = 0

    for (trade in spotWindow) {
        if (!trade.isWhale && trade.amount < 15_000.0) continue
        val usd = tradeUsd(trade)
        if (usd <= 0.0) continue
        val w = computeRecencyDecayWeight(trade.timestamp, effectiveNowMs, SPOT_DECAY_HALF_LIFE_MS)
        if (trade.type == TradeType.BUY) {
            whaleAccumCount++
            whaleAccumUsd += usd
            weightedWhaleAccumUsd += usd * w
        } else {
            whaleDistCount++
            whaleDistUsd += usd
            weightedWhaleDistUsd += usd * w
        }
    }

    for ((flow, direction) in onChainFlowWindow) {
        if (!flow.isWhale && flow.amount < 25_000.0) continue
        val usd = flowUsd(flow).takeIf { it > 0.0 } ?: flow.amount
        val w = computeRecencyDecayWeight(flow.timestamp, effectiveNowMs, ONCHAIN_FLOW_DECAY_HALF_LIFE_MS)
        if (direction == FlowType.WITHDRAWAL) {
            whaleAccumCount++
            whaleAccumUsd += flowUsd(flow)
            weightedWhaleAccumUsd += usd * w
        } else {
            whaleDistCount++
            whaleDistUsd += flowUsd(flow)
            weightedWhaleDistUsd += usd * w
        }
    }

    val weightedTotalWhale = weightedWhaleAccumUsd + weightedWhaleDistUsd
    val hasWhaleData = (whaleAccumCount + whaleDistCount) > 0 && weightedTotalWhale > 0.0
    val whaleScore = if (hasWhaleData) {
        ((weightedWhaleAccumUsd / weightedTotalWhale) * 100.0).coerceIn(0.0, 100.0)
    } else {
        50.0
    }

    // Dynamic Active-Pillar Reweighting (empty pillars do not dilute active signals or copy retail scores)
    val rawSpotW = if (hasSpotData) BASE_SPOT_WEIGHT else 0.0
    val rawFlowW = if (hasCexFlowData) BASE_FLOW_WEIGHT else 0.0
    val rawWhaleW = if (hasWhaleData) BASE_WHALE_WEIGHT else 0.0
    val activeWeightSum = rawSpotW + rawFlowW + rawWhaleW

    val effSpotW = if (activeWeightSum > 0.0) rawSpotW / activeWeightSum else 0.0
    val effFlowW = if (activeWeightSum > 0.0) rawFlowW / activeWeightSum else 0.0
    val effWhaleW = if (activeWeightSum > 0.0) rawWhaleW / activeWeightSum else 0.0

    val compositeRaw = if (activeWeightSum > 0.0) {
        spotRatioScore * effSpotW + flowTrendScore * effFlowW + whaleScore * effWhaleW
    } else {
        50.0
    }
    val compositeScore = if (compositeRaw.isFinite()) {
        compositeRaw.roundToInt().coerceIn(0, 100)
    } else {
        50
    }

    // Compute clean integer display percentages that sum to 100% when >= 1 pillar is active
    val effSpotPct: Int
    val effFlowPct: Int
    val effWhalePct: Int
    if (activeWeightSum <= 0.0) {
        effSpotPct = 0
        effFlowPct = 0
        effWhalePct = 0
    } else {
        val p1 = (effSpotW * 100.0).roundToInt()
        val p2 = (effFlowW * 100.0).roundToInt()
        val p3 = (effWhaleW * 100.0).roundToInt()
        val diff = 100 - (p1 + p2 + p3)
        when {
            hasSpotData -> {
                effSpotPct = p1 + diff
                effFlowPct = p2
                effWhalePct = p3
            }
            hasCexFlowData -> {
                effSpotPct = p1
                effFlowPct = p2 + diff
                effWhalePct = p3
            }
            else -> {
                effSpotPct = p1
                effFlowPct = p2
                effWhalePct = p3 + diff
            }
        }
    }

    val (regimeLabel, shortRegimeLabel, regimeColor) = when {
        compositeScore <= 24 -> Triple("HEAVY DISTRIBUTION", "DISTRIBUTION", FieryRed)
        compositeScore <= 44 -> Triple("SELL PRESSURE", "BEARISH FLOW", Color(0xFFFF9F1C))
        compositeScore <= 55 -> Triple("NEUTRAL BALANCE", "NEUTRAL", NeonCyan)
        compositeScore <= 74 -> Triple("BULLISH ACCUMULATION", "ACCUMULATION", MintlayerGreen)
        else -> Triple("STRONG ACCUMULATION", "STRONG BUY", Color(0xFF10F5B8))
    }

    return MarketSentimentMetrics(
        compositeScore = compositeScore,
        regimeLabel = regimeLabel,
        shortRegimeLabel = shortRegimeLabel,
        regimeColor = regimeColor,
        spotRatioScore = spotRatioScore,
        buyVolumeUsd = buyVolumeUsd,
        sellVolumeUsd = sellVolumeUsd,
        netBuyUsd = netBuyUsd,
        flowTrendScore = flowTrendScore,
        outflowMl = outflowMl,
        inflowMl = inflowMl,
        netOutflowMl = netOutflowMl,
        whaleScore = whaleScore,
        whaleAccumUsd = whaleAccumUsd,
        whaleDistUsd = whaleDistUsd,
        whaleAccumCount = whaleAccumCount,
        whaleDistCount = whaleDistCount,
        hasSpotData = hasSpotData,
        hasCexFlowData = hasCexFlowData,
        hasWhaleData = hasWhaleData,
        effectiveSpotWeightPct = effSpotPct,
        effectiveFlowWeightPct = effFlowPct,
        effectiveWhaleWeightPct = effWhalePct,
        executedSpotTradeCount = spotWindow.size,
        verifiedCexFlowCount = onChainFlowWindow.size
    )
}

@Composable
fun TopBarSentimentPill(
    metrics: MarketSentimentMetrics,
    isExpanded: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val animatedIconScore by animateFloatAsState(
        targetValue = metrics.compositeScore.toFloat(),
        animationSpec = tween(durationMillis = 480, easing = FastOutSlowInEasing),
        label = "topBarSentimentDialIconScore"
    )
    val slotBackground by animateColorAsState(
        targetValue = if (isExpanded) metrics.regimeColor.copy(alpha = 0.18f) else SurfaceElevated,
        animationSpec = tween(durationMillis = 220),
        label = "topBarSentimentSlotBg"
    )

    Box(
        modifier = modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .clip(RectangleShape)
            .appTheme3dGlossPill(
                containerColor = slotBackground,
                accentColor = metrics.regimeColor,
                cornerRadius = 11.dp,
                isSelected = isExpanded,
                insetDp = 2.dp
            )
            .clickable { onClick() }
            .semantics {
                contentDescription = "Market Sentiment ${metrics.compositeScore} out of 100, ${metrics.regimeLabel}. Tap to ${if (isExpanded) "collapse" else "expand"} dial gauge."
            }
            .testTag("header_sentiment_pill"),
        contentAlignment = Alignment.Center
    ) {
        MiniSemicircleGaugeIcon(
            score = animatedIconScore,
            accentColor = metrics.regimeColor,
            modifier = Modifier.size(width = 26.dp, height = 17.dp)
        )
        if (isExpanded) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(2.5.dp)
                    .background(metrics.regimeColor)
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MarketSentimentExpandableDialPanel(
    metrics: MarketSentimentMetrics,
    tradesCount: Int,
    withdrawalsCount: Int,
    maxPanelHeight: Dp = 420.dp,
    isFullScreen: Boolean = false,
    onClose: () -> Unit = {},
    swipeController: SwipeUpDismissController? = null,
    modifier: Modifier = Modifier
) {
    val spacing = currentCardSpacing()
    val sentimentScrollState = rememberScrollState()
    val animatedScore by animateFloatAsState(
        targetValue = metrics.compositeScore.toFloat(),
        animationSpec = tween(durationMillis = 650, easing = FastOutSlowInEasing),
        label = "expandedSentimentDialScore"
    )

    val cardSizeModifier = if (isFullScreen) {
        modifier.fillMaxSize()
    } else {
        modifier
            .fillMaxWidth()
            .heightIn(max = maxPanelHeight)
    }

    Card(
        modifier = cardSizeModifier
            .appThemeTactileSurface(shape = AppThemeFlushCardShape)
            .testTag("radar_sentiment_dial_card"),
        shape = AppThemeFlushCardShape,
        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
        border = if (isFullScreen) {
            null
        } else {
            CardDefaults.outlinedCardBorder().copy(
                brush = SolidColor(metrics.regimeColor.copy(alpha = 0.55f))
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(sentimentScrollState)
                .padding(spacing.cardInternalPadding)
                .testTag("radar_sentiment_scrollable_column"),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .swipeUpHeaderZone(swipeController)
                    .testTag("radar_sentiment_header_zone"),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = "LIVE ON-CHAIN SENTIMENT DIAL",
                    style = MaterialTheme.typography.labelMedium,
                    color = TextPrimary,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 15.sp,
                    softWrap = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = "Recency-Weighted (24h): ${metrics.executedSpotTradeCount} On-Chain Fills • ${metrics.verifiedCexFlowCount} Staking & Wallet Flows",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary,
                    fontFamily = RobotoMonoFontFamily,
                    fontSize = 14.sp,
                    softWrap = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            SemicircleSpeedometerDial(
                animatedScore = animatedScore,
                displayScore = metrics.compositeScore,
                regimeLabel = metrics.regimeLabel,
                regimeColor = metrics.regimeColor,
                netBuyUsd = metrics.netBuyUsd,
                netOutflowMl = metrics.netOutflowMl,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("radar_sentiment_canvas")
            )

            HorizontalDivider(color = BorderSubtle, thickness = 1.dp)

            val spotWeightTag = if (metrics.hasSpotData) "${metrics.effectiveSpotWeightPct}%" else "INACTIVE"
            val flowWeightTag = if (metrics.hasCexFlowData) "${metrics.effectiveFlowWeightPct}%" else "INACTIVE"
            val whaleWeightTag = if (metrics.hasWhaleData) "${metrics.effectiveWhaleWeightPct}%" else "INACTIVE"

            SentimentPillarRow(
                title = "1. ON-CHAIN DEX BUY VS SELL ($spotWeightTag)",
                score = if (metrics.hasSpotData) metrics.spotRatioScore.roundToInt() else 50,
                scoreBadgeText = if (metrics.hasSpotData) "${metrics.spotRatioScore.roundToInt()}% BUY" else "NEUTRAL • NO DATA",
                metricSummary = "DEX Buy Vol: $${formatCompactValue(metrics.buyVolumeUsd)}  vs  Sell Vol: $${formatCompactValue(metrics.sellVolumeUsd)}",
                accentColor = when {
                    !metrics.hasSpotData -> TextSecondary
                    metrics.spotRatioScore >= 50.0 -> MintlayerGreen
                    else -> FieryRed
                }
            )

            SentimentPillarRow(
                title = "2. STAKING & ON-CHAIN NETFLOW ($flowWeightTag)",
                score = if (metrics.hasCexFlowData) metrics.flowTrendScore.roundToInt() else 50,
                scoreBadgeText = if (metrics.hasCexFlowData) "${metrics.flowTrendScore.roundToInt()}% ACCUM" else "NEUTRAL • NO DATA",
                metricSummary = "Stake/Accum: ${formatCompactValue(metrics.outflowMl)} ML  vs  Unbond/Out: ${formatCompactValue(metrics.inflowMl)} ML",
                accentColor = when {
                    !metrics.hasCexFlowData -> TextSecondary
                    metrics.flowTrendScore >= 50.0 -> NeonCyan
                    else -> Color(0xFFFF9F1C)
                }
            )

            SentimentPillarRow(
                title = "3. WHALE ACCUMULATION ($whaleWeightTag)",
                score = if (metrics.hasWhaleData) metrics.whaleScore.roundToInt() else 50,
                scoreBadgeText = if (metrics.hasWhaleData) "${metrics.whaleScore.roundToInt()}% ACCUM" else "NEUTRAL • NO DATA",
                metricSummary = "Whale Buy/Stake: ${metrics.whaleAccumCount} ($${formatCompactValue(metrics.whaleAccumUsd)})  vs  Sell/Unbond: ${metrics.whaleDistCount}",
                accentColor = when {
                    !metrics.hasWhaleData -> TextSecondary
                    metrics.whaleScore >= 50.0 -> WhaleGold
                    else -> FieryRed
                }
            )

            if (isFullScreen) {
                HorizontalDivider(color = BorderSubtle, thickness = 1.dp)

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(SurfaceElevated.copy(alpha = 0.7f))
                        .border(1.dp, BorderSubtle, RoundedCornerShape(8.dp))
                        .padding(10.dp)
                        .testTag("radar_sentiment_regime_scale_card"),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "5-REGIME COMPOSITE SCALE (0 – 100)",
                        color = NeonCyan,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        softWrap = true
                    )
                    val regimes = listOf(
                        Triple("0–24", "Heavy Distribution", FieryRed),
                        Triple("25–44", "Sell Pressure", Color(0xFFFF9F1C)),
                        Triple("45–55", "Neutral Balance", NeonCyan),
                        Triple("56–74", "Bullish Accumulation", MintlayerGreen),
                        Triple("75–100", "Strong Accumulation", Color(0xFF10F5B8))
                    )
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        regimes.forEach { (rangeStr, labelStr, regColor) ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(regColor.copy(alpha = 0.14f))
                                    .border(1.dp, regColor.copy(alpha = 0.45f), RoundedCornerShape(6.dp))
                                    .padding(horizontal = 8.dp, vertical = 5.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(regColor)
                                )
                                Text(
                                    text = "$rangeStr $labelStr",
                                    color = regColor,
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
        }
    }
}

@Composable
fun MarketSentimentBannerAndDial(
    trades: List<Trade>,
    withdrawals: List<ExchangeFlow>,
    market: MarketOverview,
    isExpanded: Boolean,
    onToggleExpand: () -> Unit,
    modifier: Modifier = Modifier
) {
    val metrics = remember(trades, withdrawals, market) {
        computeMarketSentiment(trades, withdrawals, market)
    }
    val spacing = currentCardSpacing()

    val animatedScore by animateFloatAsState(
        targetValue = metrics.compositeScore.toFloat(),
        animationSpec = tween(durationMillis = 650, easing = FastOutSlowInEasing),
        label = "sentimentDialScore"
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = spacing.listContentPadding, vertical = 3.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(SurfaceElevated)
                .border(
                    width = 1.dp,
                    color = if (isExpanded) metrics.regimeColor.copy(alpha = 0.65f) else BorderSubtle,
                    shape = RoundedCornerShape(10.dp)
                )
                .clickable { onToggleExpand() }
                .padding(horizontal = 10.dp, vertical = 6.dp)
                .semantics {
                    contentDescription = "Market Sentiment ${metrics.compositeScore} out of 100, ${metrics.regimeLabel}. Tap to ${if (isExpanded) "collapse" else "expand"} dial gauge."
                }
                .testTag("radar_sentiment_banner"),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 8.dp)
            ) {
                MiniSemicircleGaugeIcon(
                    score = animatedScore,
                    accentColor = metrics.regimeColor,
                    modifier = Modifier.size(width = 26.dp, height = 16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "SENTIMENT",
                    style = MaterialTheme.typography.labelMedium,
                    color = TextSecondary,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    softWrap = true
                )
                Spacer(modifier = Modifier.width(6.dp))
                Box(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .clip(RoundedCornerShape(6.dp))
                        .background(metrics.regimeColor.copy(alpha = 0.15f))
                        .border(1.dp, metrics.regimeColor.copy(alpha = 0.45f), RoundedCornerShape(6.dp))
                        .padding(horizontal = 7.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = "${metrics.compositeScore}/100 • ${metrics.regimeLabel}",
                        color = metrics.regimeColor,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 14.sp,
                        softWrap = true,
                        modifier = Modifier
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(SurfaceDark)
                    .border(1.dp, BorderSubtle, RoundedCornerShape(6.dp))
                    .padding(horizontal = 8.dp, vertical = 4.dp)
                    .testTag("radar_sentiment_toggle_btn")
            ) {
                Text(
                    text = "DIAL",
                    color = NeonCyan,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    softWrap = true
                )
                Spacer(modifier = Modifier.width(2.dp))
                Icon(
                    imageVector = if (isExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = if (isExpanded) "Collapse sentiment dial" else "Expand sentiment dial",
                    tint = NeonCyan,
                    modifier = Modifier.size(16.dp)
                )
            }
        }

        AnimatedVisibility(
            visible = isExpanded,
            enter = expandVertically(animationSpec = tween(260)) + fadeIn(animationSpec = tween(220)),
            exit = shrinkVertically(animationSpec = tween(220)) + fadeOut(animationSpec = tween(180))
        ) {
            MarketSentimentExpandableDialPanel(
                metrics = metrics,
                tradesCount = trades.size,
                withdrawalsCount = withdrawals.size,
                maxPanelHeight = 390.dp,
                onClose = onToggleExpand,
                modifier = Modifier.padding(top = 6.dp)
            )
        }
    }
}

@Composable
internal fun MiniSemicircleGaugeIcon(
    score: Float,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val strokeWidth = 2.8.dp.toPx()
        val pivotRadius = 2.4.dp.toPx()
        val maxRadiusFromWidth = (size.width - strokeWidth) / 2f
        val maxRadiusFromHeight = (size.height - pivotRadius - strokeWidth / 2f)
        val arcRadius = minOf(maxRadiusFromWidth, maxRadiusFromHeight).coerceAtLeast(3f)
        val arcDiameter = arcRadius * 2f
        val pivot = Offset(size.width / 2f, size.height - pivotRadius)
        val topLeft = Offset(pivot.x - arcRadius, pivot.y - arcRadius)
        val arcSize = Size(arcDiameter, arcDiameter)

        // Subtle 5-regime background semicircle zones so the icon clearly reads as a live dial
        SENTIMENT_ARC_ZONES.forEach { zone ->
            val zoneStart = 180f + (zone.startScore / 100f) * 180f + 1.2f
            val zoneSweep = (((zone.endScore - zone.startScore) / 100f) * 180f - 2.4f).coerceAtLeast(2f)
            drawArc(
                color = zone.color.copy(alpha = 0.28f),
                startAngle = zoneStart,
                sweepAngle = zoneSweep,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokeWidth, cap = StrokeCap.Butt)
            )
        }

        // Active live score sweep arc
        val clampedScore = score.coerceIn(0f, 100f)
        val activeSweep = (clampedScore / 100f) * 180f
        if (activeSweep > 0.5f) {
            drawArc(
                color = accentColor,
                startAngle = 180f,
                sweepAngle = activeSweep,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
            )
        }

        // Live needle from bottom center of semicircle
        val angleRad = (180.0 + (clampedScore / 100.0) * 180.0) * (PI / 180.0)
        val needleLen = arcRadius * 0.84f
        val tip = Offset(
            x = pivot.x + (cos(angleRad) * needleLen).toFloat(),
            y = pivot.y + (sin(angleRad) * needleLen).toFloat()
        )
        drawLine(
            color = TextPrimary,
            start = pivot,
            end = tip,
            strokeWidth = 2.dp.toPx(),
            cap = StrokeCap.Round
        )
        drawCircle(
            color = accentColor.copy(alpha = 0.35f),
            radius = pivotRadius * 1.45f,
            center = pivot
        )
        drawCircle(
            color = accentColor,
            radius = pivotRadius,
            center = pivot
        )
    }
}

@Composable
private fun SemicircleSpeedometerDial(
    animatedScore: Float,
    displayScore: Int,
    regimeLabel: String,
    regimeColor: Color,
    netBuyUsd: Double,
    netOutflowMl: Double,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(SurfaceElevated.copy(alpha = 0.65f))
            .border(1.dp, BorderSubtle, RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Scale Header: 0 (Distribution) ... 50 (Neutral) ... 100 (Accumulation) with balanced weights
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "0 • DISTRIBUTION",
                color = FieryRed,
                fontFamily = RobotoMonoFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                softWrap = true,
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 4.dp)
            )
            Text(
                text = "50",
                color = NeonCyan,
                fontFamily = RobotoMonoFontFamily,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 14.sp,
                softWrap = true
            )
            Text(
                text = "ACCUMULATION • 100",
                color = MintlayerGreen,
                fontFamily = RobotoMonoFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                softWrap = true,
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 4.dp)
            )
        }

        Spacer(modifier = Modifier.height(4.dp))

        // 180-Degree Speedometer Canvas
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(106.dp),
            contentAlignment = Alignment.BottomCenter
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(106.dp)
            ) {
                val strokeWidth = 14.dp.toPx()
                val horizontalPad = 24.dp.toPx()
                val maxDiameterByWidth = size.width - horizontalPad * 2f
                val maxDiameterByHeight = (size.height - 16.dp.toPx()) * 2f
                val diameter = minOf(maxDiameterByWidth, maxDiameterByHeight).coerceAtLeast(60f)
                val radius = diameter / 2f

                val pivotX = size.width / 2f
                val pivotY = size.height - 10.dp.toPx()
                val arcTopLeft = Offset(pivotX - radius, pivotY - radius)
                val arcSize = Size(diameter, diameter)

                // Draw 5 proportional color zones aligned 1:1 with the 5 regime score cutoffs (0–24, 25–44, 45–55, 56–74, 75–100)
                val halfGapDeg = 1.2f
                SENTIMENT_ARC_ZONES.forEachIndexed { index, zone ->
                    val rawStartDeg = 180f + (zone.startScore / 100f) * 180f
                    val rawEndDeg = 180f + (zone.endScore / 100f) * 180f
                    val startPad = if (index == 0) 0f else halfGapDeg
                    val endPad = if (index == SENTIMENT_ARC_ZONES.lastIndex) 0f else halfGapDeg
                    val startAngle = rawStartDeg + startPad
                    val segmentSweep = (rawEndDeg - endPad - startAngle).coerceAtLeast(2f)

                    // Dimmed background zone segment
                    drawArc(
                        color = zone.color.copy(alpha = 0.25f),
                        startAngle = startAngle,
                        sweepAngle = segmentSweep,
                        useCenter = false,
                        topLeft = arcTopLeft,
                        size = arcSize,
                        style = Stroke(width = strokeWidth, cap = StrokeCap.Butt)
                    )

                    // Bright active overlay for portions <= animatedScore
                    if (animatedScore > zone.startScore) {
                        val fillFraction = ((animatedScore - zone.startScore) / (zone.endScore - zone.startScore))
                            .coerceIn(0f, 1f)
                        drawArc(
                            color = zone.color,
                            startAngle = startAngle,
                            sweepAngle = segmentSweep * fillFraction,
                            useCenter = false,
                            topLeft = arcTopLeft,
                            size = arcSize,
                            style = Stroke(width = strokeWidth, cap = StrokeCap.Butt)
                        )
                    }
                }

                // Draw radial tick marks around inner rim (every 10 points)
                val innerTickRadius = radius - strokeWidth * 0.85f
                for (step in 0..10) {
                    val tickAngleDeg = 180.0 + step * 18.0
                    val tickRad = tickAngleDeg * (PI / 180.0)
                    val isMajor = step % 5 == 0
                    val tickLen = if (isMajor) 8.dp.toPx() else 4.dp.toPx()
                    val startPt = Offset(
                        x = pivotX + (cos(tickRad) * innerTickRadius).toFloat(),
                        y = pivotY + (sin(tickRad) * innerTickRadius).toFloat()
                    )
                    val endPt = Offset(
                        x = pivotX + (cos(tickRad) * (innerTickRadius - tickLen)).toFloat(),
                        y = pivotY + (sin(tickRad) * (innerTickRadius - tickLen)).toFloat()
                    )
                    drawLine(
                        color = if (isMajor) TextSecondary else BorderSubtle,
                        start = startPt,
                        end = endPt,
                        strokeWidth = if (isMajor) 2.dp.toPx() else 1.2.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                }

                // Draw Speedometer Needle pointing to animatedScore
                val clampedScore = animatedScore.coerceIn(0f, 100f)
                val needleAngleDeg = 180.0 + (clampedScore / 100.0) * 180.0
                val needleRad = needleAngleDeg * (PI / 180.0)
                val perpRad = needleRad + PI / 2.0

                val needleLength = radius - strokeWidth * 0.35f
                val baseHalfWidth = 4.5.dp.toPx()

                val tip = Offset(
                    x = pivotX + (cos(needleRad) * needleLength).toFloat(),
                    y = pivotY + (sin(needleRad) * needleLength).toFloat()
                )
                val baseLeft = Offset(
                    x = pivotX + (cos(perpRad) * baseHalfWidth).toFloat(),
                    y = pivotY + (sin(perpRad) * baseHalfWidth).toFloat()
                )
                val baseRight = Offset(
                    x = pivotX - (cos(perpRad) * baseHalfWidth).toFloat(),
                    y = pivotY - (sin(perpRad) * baseHalfWidth).toFloat()
                )

                // Subtle glow line along needle
                drawLine(
                    color = regimeColor.copy(alpha = 0.45f),
                    start = Offset(pivotX, pivotY),
                    end = tip,
                    strokeWidth = 6.dp.toPx(),
                    cap = StrokeCap.Round
                )

                // Tapered needle polygon
                val needlePath = Path().apply {
                    moveTo(tip.x, tip.y)
                    lineTo(baseLeft.x, baseLeft.y)
                    lineTo(baseRight.x, baseRight.y)
                    close()
                }
                drawPath(
                    path = needlePath,
                    color = TextPrimary
                )

                // Center Pivot Hub
                drawCircle(
                    color = regimeColor,
                    radius = 8.dp.toPx(),
                    center = Offset(pivotX, pivotY)
                )
                drawCircle(
                    color = SurfaceDark,
                    radius = 3.5.dp.toPx(),
                    center = Offset(pivotX, pivotY)
                )
            }
        }

        // Score & Regime Readout directly under needle hub
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = "$displayScore",
                color = regimeColor,
                fontFamily = RobotoMonoFontFamily,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 22.sp,
                softWrap = true
            )
            Text(
                text = "/100",
                color = TextMuted,
                fontFamily = RobotoMonoFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                softWrap = true
            )
            Spacer(modifier = Modifier.width(10.dp))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(regimeColor.copy(alpha = 0.16f))
                    .border(1.dp, regimeColor.copy(alpha = 0.5f), RoundedCornerShape(6.dp))
                    .padding(horizontal = 8.dp, vertical = 3.dp)
            ) {
                Text(
                    text = regimeLabel,
                    color = regimeColor,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 14.sp,
                    softWrap = true,
                    modifier = Modifier
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        // Separate Full-Width Lines for Net Spot USD and Net CEX Exit ML
        val netSpotSign = if (netBuyUsd >= 0) "+" else "-"
        val netSpotColor = if (netBuyUsd >= 0) MintlayerGreen else FieryRed
        val netFlowSign = if (netOutflowMl >= 0) "+" else "-"
        val netFlowColor = if (netOutflowMl >= 0) NeonCyan else Color(0xFFFF9F1C)

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(SurfaceDark.copy(alpha = 0.7f))
                .border(1.dp, BorderSubtle, RoundedCornerShape(8.dp))
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Net Spot Delta (Buy vs Sell)",
                    color = TextSecondary,
                    fontFamily = RobotoMonoFontFamily,
                    fontSize = 14.sp,
                    softWrap = true,
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp)
                )
                Text(
                    text = "$netSpotSign$${formatCompactValue(kotlin.math.abs(netBuyUsd))}",
                    color = netSpotColor,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    softWrap = true
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Net On-Chain Flow (Stake vs Unbond)",
                    color = TextSecondary,
                    fontFamily = RobotoMonoFontFamily,
                    fontSize = 14.sp,
                    softWrap = true,
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp)
                )
                Text(
                    text = "$netFlowSign${formatCompactValue(kotlin.math.abs(netOutflowMl))} ML",
                    color = netFlowColor,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    softWrap = true
                )
            }
        }
    }
}

@Composable
private fun SentimentPillarRow(
    title: String,
    score: Int,
    scoreBadgeText: String,
    metricSummary: String,
    accentColor: Color
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(SurfaceElevated.copy(alpha = 0.55f))
            .border(1.dp, BorderSubtle, RoundedCornerShape(8.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        // Line 1: Full Pillar Title on Left + Compact Score Badge on Right
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                color = TextPrimary,
                fontFamily = RobotoMonoFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                softWrap = true,
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 8.dp)
            )
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(5.dp))
                    .background(accentColor.copy(alpha = 0.16f))
                    .border(1.dp, accentColor.copy(alpha = 0.5f), RoundedCornerShape(5.dp))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Text(
                    text = scoreBadgeText,
                    color = accentColor,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 14.sp,
                    softWrap = true
                )
            }
        }

        // Line 2: Progress Bar (0..100)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(CircleShape)
                .background(SurfaceDark)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(fraction = (score.coerceIn(4, 100) / 100f))
                    .fillMaxHeight()
                    .clip(CircleShape)
                    .background(accentColor)
            )
        }

        // Line 3: Full-Width Detailed Volume Comparison
        Text(
            text = metricSummary,
            color = TextSecondary,
            fontFamily = RobotoMonoFontFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 14.sp,
            softWrap = true,
            modifier = Modifier
                .fillMaxWidth()
        )
    }
}

private fun formatCompactValue(value: Double): String {
    return when {
        value >= 1_000_000.0 -> String.format(Locale.US, "%.2fM", value / 1_000_000.0)
        value >= 1_000.0 -> String.format(Locale.US, "%.1fK", value / 1_000.0)
        else -> String.format(Locale.US, "%.0f", value)
    }
}
