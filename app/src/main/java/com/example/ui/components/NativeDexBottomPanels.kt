package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.AtomicSwapOrder
import com.example.data.model.Trade
import com.example.data.model.TradeType
import com.example.data.model.VenueOrderBookDepthSnapshot
import com.example.ui.theme.AppThemeCardShape
import com.example.ui.theme.AppThemeFlushCardShape
import com.example.ui.theme.AppThemeSubCardCornerRadius
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.FieryRed
import com.example.ui.theme.MintlayerGreen
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.OnAccentSecondary
import com.example.ui.theme.RobotoMonoFontFamily
import com.example.ui.theme.SurfaceDark
import com.example.ui.theme.SurfaceRecessed
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WhaleGold
import com.example.ui.theme.appTheme3dSunkenWell
import com.example.ui.theme.appThemeTactileSurface
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun NativeDexOrderBookSection(
    dexOrders: List<AtomicSwapOrder>,
    dexOrderBook: VenueOrderBookDepthSnapshot?,
    spotPriceUsd: Double,
    onFillOrder: ((AtomicSwapOrder) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val spacing = currentCardSpacing()
    val openOrders = remember(dexOrders) {
        dexOrders.filter {
            !it.isRealHtlcContract && !it.htlcState.startsWith("CONCLUDED", ignoreCase = true)
        }
    }
    val availablePairs = remember(openOrders) {
        val pairs = openOrders.map { order ->
            val counter = order.counterTokenSymbol.trim().uppercase(Locale.US).ifBlank {
                if (order.giveAssetSymbol.equals("ML", ignoreCase = true)) order.askAssetSymbol else order.giveAssetSymbol
            }
            "ML/$counter"
        }.distinct().sorted()
        listOf("ALL") + pairs
    }
    var selectedPair by remember { mutableStateOf("ALL") }
    val effectivePair = if (selectedPair in availablePairs) selectedPair else "ALL"
    val filteredOrders = remember(openOrders, effectivePair) {
        if (effectivePair == "ALL") {
            openOrders
        } else {
            openOrders.filter { order ->
                val counter = order.counterTokenSymbol.trim().uppercase(Locale.US).ifBlank {
                    if (order.giveAssetSymbol.equals("ML", ignoreCase = true)) order.askAssetSymbol else order.giveAssetSymbol
                }
                "ML/$counter".equals(effectivePair, ignoreCase = true)
            }
        }
    }
    val totalLockedMl = remember(filteredOrders) { filteredOrders.sumOf { it.lockedMlAmount.coerceAtLeast(0.0) } }
    val totalBidsMl = dexOrderBook?.bids?.sumOf { it.amountMl } ?: 0.0
    val totalAsksMl = dexOrderBook?.asks?.sumOf { it.amountMl } ?: 0.0
    val totalBookMl = (totalBidsMl + totalAsksMl).coerceAtLeast(1.0)
    val bidPct = ((totalBidsMl / totalBookMl) * 100.0).coerceIn(0.0, 100.0)
    val askPct = (100.0 - bidPct).coerceIn(0.0, 100.0)

    Card(
        modifier = modifier
            .fillMaxWidth()
            .appThemeTactileSurface(shape = AppThemeCardShape, accentColor = MintlayerGreen)
            .testTag("native_dex_order_book_card"),
        shape = AppThemeCardShape,
        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
        border = CardDefaults.outlinedCardBorder().copy(brush = SolidColor(MintlayerGreen.copy(alpha = 0.45f)))
    ) {
        Column(
            modifier = Modifier.padding(spacing.cardInternalPadding),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Tactile3dSectionHeader(
                title = "NATIVE DEX ORDER BOOK (MORDR1)",
                subtitle = "Locked: ${formatShortMl(totalLockedMl)} ML • Bid ${String.format(Locale.US, "%.1f", bidPct)}% / Ask ${String.format(Locale.US, "%.1f", askPct)}%",
                iconKind = Mintlayer3dIconKind.DEX_NATIVE_ORDERBOOK,
                accentColor = MintlayerGreen,
                titleColor = MintlayerGreen,
                trailing = {
                    TabularKpiText(
                        text = "${filteredOrders.size} LIVE",
                        color = NeonCyan,
                        fontSize = 13.5.sp
                    )
                }
            )
            if (availablePairs.size > 1) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    availablePairs.forEach { pair ->
                        val active = pair == effectivePair
                        Tactile3dPill(
                            label = pair,
                            selected = active,
                            onClick = { selectedPair = pair },
                            accentColor = MintlayerGreen,
                            selectedContentColor = OnAccentSecondary,
                            unselectedContainerColor = SurfaceRecessed,
                            cornerRadius = 7.dp,
                            minHeight = 36.dp,
                            fontSize = 12.sp,
                            modifier = Modifier.testTag("dex_pair_filter_${pair.replace("/", "_").lowercase(Locale.US)}")
                        )
                    }
                }
            }
            HorizontalDivider(color = BorderSubtle.copy(alpha = 0.65f), thickness = 1.dp)

            if (filteredOrders.isEmpty()) {
                Text(
                    text = "No open mordr1 limit orders currently indexed for $selectedPair on Mainnet /api/v2/order.",
                    color = TextSecondary,
                    fontSize = 14.sp
                )
            } else {
                filteredOrders.take(12).forEach { order ->
                    val isBuyingMl = order.askAssetSymbol.equals("ML", ignoreCase = true)
                    val sideColor = if (isBuyingMl) MintlayerGreen else FieryRed
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1.2f)) {
                            Text(
                                text = "${order.giveAssetSymbol} → ${order.askAssetSymbol}",
                                color = sideColor,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp
                            )
                            Text(
                                text = "${order.orderIdBech32.take(14)}… • ${order.htlcState}",
                                color = TextMuted,
                                fontFamily = RobotoMonoFontFamily,
                                fontSize = 12.sp
                            )
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            horizontalAlignment = Alignment.End
                        ) {
                            Text(
                                text = "${formatShortMl(order.mlAmount)} ML",
                                color = TextPrimary,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp
                            )
                            Text(
                                text = "${String.format(Locale.US, "%.1f", order.fillProgressPercent)}% filled",
                                color = if (order.fillProgressPercent > 0.0) WhaleGold else TextSecondary,
                                fontFamily = RobotoMonoFontFamily,
                                fontSize = 12.sp
                            )
                        }
                        val isAskExplicitlyExhausted =
                            (order.askBalanceAtoms != null && order.askBalanceAtoms <= java.math.BigInteger.ZERO) ||
                            (order.initiallyAskedAmount > 0.0 && order.askAmount <= 0.0)
                        val isGiveExplicitlyExhausted =
                            order.initiallyGivenAmount > 0.0 && order.giveAmount <= 0.0
                        val isFillableOrder = !isAskExplicitlyExhausted &&
                            !isGiveExplicitlyExhausted &&
                            !order.htlcState.startsWith("FROZEN", ignoreCase = true) &&
                            !order.htlcState.startsWith("FILLED", ignoreCase = true) &&
                            !order.htlcState.startsWith("CONCLUDED", ignoreCase = true)
                        if (onFillOrder != null && isFillableOrder && order.orderIdBech32.startsWith("mordr1", ignoreCase = true)) {
                            Spacer(modifier = Modifier.width(8.dp))
                            Tactile3dButton(
                                onClick = { onFillOrder(order) },
                                containerColor = MintlayerGreen,
                                contentColor = OnAccentSecondary,
                                cornerRadius = 8.dp,
                                minHeight = 36.dp,
                                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                modifier = Modifier.testTag("dex_fill_order_btn_${order.orderIdBech32}")
                            ) {
                                Text(
                                    text = "FILL",
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.Black,
                                    fontSize = 12.sp
                                )
                            }
                        }
                    }
                    HorizontalDivider(color = BorderSubtle.copy(alpha = 0.45f), thickness = 0.5.dp)
                }
            }
        }
    }
}

@Composable
fun NativeDexDepthSection(
    dexOrderBook: VenueOrderBookDepthSnapshot?,
    spotPriceUsd: Double,
    modifier: Modifier = Modifier
) {
    val spacing = currentCardSpacing()
    val bids = dexOrderBook?.bids.orEmpty()
    val asks = dexOrderBook?.asks.orEmpty()
    Card(
        modifier = modifier
            .fillMaxWidth()
            .appThemeTactileSurface(shape = AppThemeCardShape, accentColor = NeonCyan)
            .testTag("native_dex_depth_card"),
        shape = AppThemeCardShape,
        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
        border = CardDefaults.outlinedCardBorder().copy(brush = SolidColor(NeonCyan.copy(alpha = 0.45f)))
    ) {
        Column(
            modifier = Modifier.padding(spacing.cardInternalPadding),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Tactile3dSectionHeader(
                title = "ON-CHAIN MORDR1 LIQUIDITY DEPTH",
                subtitle = "Bids: ${bids.size} (${formatShortMl(bids.sumOf { it.amountMl })} ML) • Asks: ${asks.size} (${formatShortMl(asks.sumOf { it.amountMl })} ML) • Ref ${String.format(Locale.US, "$%.5f", spotPriceUsd)}",
                iconKind = Mintlayer3dIconKind.DEPTH_HEATMAP,
                accentColor = NeonCyan,
                titleColor = NeonCyan
            )
            if (bids.isEmpty() && asks.isEmpty()) {
                Text(
                    text = "Awaiting active mordr1 bid/ask liquidity from Mintlayer Mainnet API v2.",
                    color = TextSecondary,
                    fontSize = 14.sp
                )
            } else {
                val bidColor = MintlayerGreen
                val askColor = FieryRed
                val midLineColor = BorderSubtle
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(144.dp)
                        .clip(RoundedCornerShape(AppThemeSubCardCornerRadius))
                        .appTheme3dSunkenWell(
                            containerColor = SurfaceRecessed,
                            accentColor = NeonCyan,
                            cornerRadius = AppThemeSubCardCornerRadius
                        )
                        .drawWithCache {
                            val midX = size.width * 0.5f
                            val maxCum = maxOf(
                                bids.sumOf { it.amountMl },
                                asks.sumOf { it.amountMl },
                                1.0
                            )
                            val bidPath = if (bids.isNotEmpty()) {
                                Path().apply {
                                    moveTo(midX, size.height)
                                    var cum = 0.0
                                    bids.forEachIndexed { idx, lvl ->
                                        cum += lvl.amountMl
                                        val x = midX - ((idx + 1).toFloat() / bids.size.coerceAtLeast(1)) * (midX - 8f)
                                        val y = size.height - ((cum / maxCum).toFloat() * (size.height - 14f))
                                        lineTo(x, y)
                                    }
                                    lineTo(8f, size.height)
                                    close()
                                }
                            } else null
                            val bidFill = Brush.verticalGradient(
                                listOf(bidColor.copy(alpha = 0.36f), bidColor.copy(alpha = 0.04f))
                            )
                            val askPath = if (asks.isNotEmpty()) {
                                Path().apply {
                                    moveTo(midX, size.height)
                                    var cum = 0.0
                                    asks.forEachIndexed { idx, lvl ->
                                        cum += lvl.amountMl
                                        val x = midX + ((idx + 1).toFloat() / asks.size.coerceAtLeast(1)) * (midX - 8f)
                                        val y = size.height - ((cum / maxCum).toFloat() * (size.height - 14f))
                                        lineTo(x, y)
                                    }
                                    lineTo(size.width - 8f, size.height)
                                    close()
                                }
                            } else null
                            val askFill = Brush.verticalGradient(
                                listOf(askColor.copy(alpha = 0.36f), askColor.copy(alpha = 0.04f))
                            )
                            val curveStroke = Stroke(width = 2.dp.toPx())
                            onDrawBehind {
                                bidPath?.let { p ->
                                    drawPath(path = p, brush = bidFill)
                                    drawPath(path = p, color = bidColor, style = curveStroke)
                                }
                                askPath?.let { p ->
                                    drawPath(path = p, brush = askFill)
                                    drawPath(path = p, color = askColor, style = curveStroke)
                                }
                                drawLine(
                                    color = midLineColor,
                                    start = Offset(midX, 0f),
                                    end = Offset(midX, size.height),
                                    strokeWidth = 1.5f
                                )
                            }
                        }
                )
            }
        }
    }
}

@Composable
fun NativeDexRecentFillsSection(
    trades: List<Trade>,
    modifier: Modifier = Modifier
) {
    val spacing = currentCardSpacing()
    val timeFmt = remember { SimpleDateFormat("HH:mm:ss", Locale.US) }
    val recentOnChainFills = remember(trades) { trades.take(18) }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .appThemeTactileSurface(shape = AppThemeCardShape)
            .testTag("native_dex_recent_fills_card"),
        shape = AppThemeCardShape,
        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
        border = CardDefaults.outlinedCardBorder().copy(brush = SolidColor(BorderSubtle))
    ) {
        Column(
            modifier = Modifier.padding(spacing.cardInternalPadding),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Tactile3dSectionHeader(
                title = "RECENT ON-CHAIN DEX & HTLC FILLS",
                subtitle = "Live FillOrder (mordr1) & atomic swap executions",
                iconKind = Mintlayer3dIconKind.DEX_SWAP_BRIDGE,
                accentColor = MintlayerGreen
            )
            if (recentOnChainFills.isEmpty()) {
                Text(
                    text = "Listening for live FillOrder (mordr1) and HTLC swap executions on Mintlayer Mainnet.",
                    color = TextSecondary,
                    fontSize = 14.sp
                )
            } else {
                recentOnChainFills.forEach { trade ->
                    val isBuy = trade.type == TradeType.BUY
                    val isMempool = trade.originProofTier.equals("MEMPOOL_UNCONFIRMED", ignoreCase = true)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1.1f)) {
                            Text(
                                text = "${timeFmt.format(Date(trade.timestamp))} • ${if (isMempool) "MEMPOOL" else "ON-CHAIN DEX"}",
                                color = if (isMempool) WhaleGold else MintlayerGreen,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp
                            )
                            Text(
                                text = trade.behaviorSubTag,
                                color = TextSecondary,
                                fontSize = 12.sp,
                                maxLines = Int.MAX_VALUE
                            )
                        }
                        Text(
                            text = "${if (isBuy) "+" else "-"}${formatShortMl(trade.amount)} ML",
                            color = if (isBuy) MintlayerGreen else FieryRed,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp
                        )
                    }
                    HorizontalDivider(color = BorderSubtle.copy(alpha = 0.45f), thickness = 0.5.dp)
                }
            }
        }
    }
}
